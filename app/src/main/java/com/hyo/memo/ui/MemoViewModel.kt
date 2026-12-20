package com.hyo.memo.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hyo.memo.MemoApp
import com.hyo.memo.backup.Backup
import com.hyo.memo.data.*
import com.hyo.memo.reminders.ReminderScheduler
import com.hyo.memo.security.Crypto
import com.hyo.memo.security.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

sealed interface Filter {
    data object All : Filter
    data object Fav : Filter
    data class InFolder(val id: Long) : Filter
}

class MemoViewModel(app: Application) : AndroidViewModel(app) {
    private val appCtx: Application = app
    private val db = (app as MemoApp).db
    val settings = Settings(app)

    val notes = db.notes().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val folders = db.folders().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val diary = db.diary().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val reminders = db.reminders().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    var filter by mutableStateOf<Filter>(Filter.All)

    // ---- Aparência / segurança ----
    var theme by mutableStateOf(settings.theme); private set
    var pinEnabled by mutableStateOf(settings.pinEnabled); private set
    var biometric by mutableStateOf(settings.biometric); private set
    var lockTimeout by mutableIntStateOf(settings.lockTimeoutSec); private set
    var secure by mutableStateOf(settings.secureScreen); private set
    var locked by mutableStateOf(settings.pinEnabled)

    /** Marcado antes de abrir seletores/permissões do sistema para não bloquear o app ao voltar. */
    var external = false

    fun launch(block: suspend () -> Unit) { viewModelScope.launch { block() } }

    fun updateTheme(v: String) { settings.theme = v; theme = v }
    fun updateLockTimeout(v: Int) { settings.lockTimeoutSec = v; lockTimeout = v }
    fun updateBiometric(v: Boolean) { settings.biometric = v; biometric = v }
    fun updateSecure(v: Boolean) { settings.secureScreen = v; secure = v }
    fun setPin(pin: String) { settings.setPin(pin); pinEnabled = true; locked = false }
    fun removePin() { settings.clearPin(); pinEnabled = false; biometric = false; locked = false }

    fun onForeground(sinceStopMs: Long) {
        if (external) { external = false; return }
        if (settings.pinEnabled && !locked && sinceStopMs >= lockTimeout * 1000L) locked = true
    }

    /** Retorna null se desbloqueou, ou a mensagem de erro. */
    fun tryUnlock(pin: String): String? {
        val now = System.currentTimeMillis()
        val blockedUntil = settings.pinBlockedUntil
        if (now < blockedUntil) return "Aguarde ${(blockedUntil - now) / 1000 + 1}s para tentar de novo"
        return if (settings.verifyPin(pin)) {
            settings.pinFailures = 0
            settings.pinBlockedUntil = 0L
            locked = false
            null
        } else {
            val failures = settings.pinFailures + 1
            settings.pinFailures = failures
            if (failures >= 5) settings.pinBlockedUntil = now + 30_000L * (failures - 4).coerceAtMost(20)
            "PIN incorreto"
        }
    }

    // ---- Notas ----
    suspend fun getNote(id: Long) = db.notes().get(id)

    suspend fun saveNote(n: Note): Long {
        val now = System.currentTimeMillis()
        val old = if (n.id != 0L) db.notes().get(n.id) else null
        val id = db.notes().upsert(n.copy(createdAt = old?.createdAt ?: now, updatedAt = now))
        val last = db.versions().last(id)
        val changed = last == null || last.content != n.content || last.title != n.title
        if (n.content.isNotBlank() && changed && (last == null || now - last.savedAt > 5 * 60_000)) {
            db.versions().insert(NoteVersion(noteId = id, title = n.title, content = n.content, savedAt = now))
            db.versions().trim(id)
        }
        return id
    }

    suspend fun deleteNote(id: Long) {
        db.attachments().listFor("note", id).forEach { AttachStore.dir(appCtx).resolve(it.path).delete() }
        db.attachments().deleteFor("note", id)
        db.versions().deleteFor(id)
        db.notes().delete(id)
    }

    suspend fun toggleFavorite(n: Note) { db.notes().upsert(n.copy(favorite = !n.favorite)) }

    suspend fun createNote(title: String, content: String): Long = saveNote(Note(title = title, content = content))

    suspend fun replaceContent(id: Long, newContent: String) {
        val old = db.notes().get(id) ?: return
        db.versions().insert(NoteVersion(noteId = id, title = old.title, content = old.content))
        db.notes().upsert(old.copy(content = newContent, updatedAt = System.currentTimeMillis()))
    }

    fun versions(noteId: Long) = db.versions().forNote(noteId)

    // ---- Pastas ----
    fun addFolder(name: String) = launch { db.folders().upsert(Folder(name = name.trim())) }
    fun renameFolder(f: Folder, name: String) = launch { db.folders().upsert(f.copy(name = name.trim())) }
    fun deleteFolder(f: Folder) = launch {
        db.notes().clearFolder(f.id); db.folders().delete(f.id)
        if (filter == Filter.InFolder(f.id)) filter = Filter.All
    }

    // ---- Diário ----
    suspend fun getDiary(id: Long) = db.diary().get(id)
    suspend fun saveDiary(e: DiaryEntry): Long {
        val now = System.currentTimeMillis()
        val old = if (e.id != 0L) db.diary().get(e.id) else null
        return db.diary().upsert(e.copy(createdAt = old?.createdAt ?: now, updatedAt = now))
    }
    suspend fun deleteDiary(id: Long) {
        db.attachments().listFor("diary", id).forEach { AttachStore.dir(appCtx).resolve(it.path).delete() }
        db.attachments().deleteFor("diary", id)
        db.diary().delete(id)
    }

    // ---- Anexos ----
    fun attachments(type: String, id: Long) = db.attachments().forOwner(type, id)

    suspend fun addAttachment(type: String, ownerId: Long, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val r = runCatching { AttachStore.import(appCtx, uri) }.getOrNull() ?: return@withContext false
        db.attachments().insert(Attachment(ownerType = type, ownerId = ownerId, path = r.first, name = r.second, mime = r.third))
        true
    }

    suspend fun removeAttachment(a: Attachment) {
        AttachStore.file(appCtx, a).delete(); db.attachments().delete(a.id)
    }

    // ---- Lembretes ----
    suspend fun saveReminder(r: Reminder) {
        val id = db.reminders().upsert(r)
        ReminderScheduler.cancel(appCtx, id)
        val saved = r.copy(id = id)
        if (!saved.done) ReminderScheduler.schedule(appCtx, saved)
    }

    suspend fun deleteReminder(r: Reminder) {
        ReminderScheduler.cancel(appCtx, r.id); db.reminders().delete(r.id)
    }

    // ---- Backup ----
    suspend fun buildBackup(password: CharArray?): ByteArray {
        val json = Backup.export(appCtx, db).toString().toByteArray()
        return if (password == null) json else withContext(Dispatchers.Default) { Crypto.encryptWithPassword(json, password) }
    }

    suspend fun checkBackupPassword(bytes: ByteArray, password: CharArray): Boolean =
        withContext(Dispatchers.Default) { Crypto.decryptWithPassword(bytes, password) != null }

    suspend fun restoreBackup(bytes: ByteArray, password: CharArray?, replace: Boolean): Result<Unit> = runCatching {
        val plain = if (Crypto.isEncrypted(bytes)) {
            requireNotNull(password) { "Informe a senha do backup." }
            withContext(Dispatchers.Default) { Crypto.decryptWithPassword(bytes, password) }
                ?: error("Senha incorreta ou arquivo corrompido.")
        } else bytes
        Backup.restore(appCtx, db, JSONObject(String(plain)), replace)
    }
}
