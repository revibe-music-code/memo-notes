package com.hyo.memo.backup

import android.content.Context
import android.util.Base64
import androidx.room.withTransaction
import com.hyo.memo.data.*
import com.hyo.memo.reminders.ReminderScheduler
import com.hyo.memo.security.Crypto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object Backup {
    private const val MAX_RECORDS = 5000
    private const val MAX_ATTACHMENT_BYTES = 10 * 1024 * 1024
    private const val MAX_TOTAL_ATTACHMENT_BYTES = 20 * 1024 * 1024

    suspend fun export(ctx: Context, db: MemoDb): JSONObject = withContext(Dispatchers.IO) {
        val root = JSONObject().put("app", "memo").put("version", 1).put("exportedAt", System.currentTimeMillis())
        root.put("folders", JSONArray().also { a ->
            db.folders().snapshot().forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("createdAt", it.createdAt)) }
        })
        root.put("notes", JSONArray().also { a ->
            db.notes().snapshot().forEach {
                a.put(JSONObject().put("id", it.id).put("title", it.title).put("content", it.content)
                    .put("folderId", it.folderId ?: JSONObject.NULL).put("favorite", it.favorite)
                    .put("createdAt", it.createdAt).put("updatedAt", it.updatedAt))
            }
        })
        root.put("diary", JSONArray().also { a ->
            db.diary().snapshot().forEach {
                a.put(JSONObject().put("id", it.id).put("date", it.date).put("title", it.title).put("content", it.content)
                    .put("createdAt", it.createdAt).put("updatedAt", it.updatedAt))
            }
        })
        root.put("reminders", JSONArray().also { a ->
            db.reminders().snapshot().forEach {
                a.put(JSONObject().put("id", it.id).put("title", it.title).put("note", it.note)
                    .put("triggerAt", it.triggerAt).put("done", it.done).put("createdAt", it.createdAt))
            }
        })
        var totalBytes = 0L
        root.put("attachments", JSONArray().also { a ->
            db.attachments().snapshot().forEach {
                val f = AttachStore.file(ctx, it)
                require(f.isFile && f.length() > 0L) { "Um anexo referenciado está ausente; o backup foi cancelado para evitar perda silenciosa." }
                val data = run {
                    val plain = Crypto.decryptAttachment(f.readBytes())
                    require(plain.size <= MAX_ATTACHMENT_BYTES) { "Um anexo excede o limite de 10 MB." }
                    totalBytes += plain.size
                    require(totalBytes <= MAX_TOTAL_ATTACHMENT_BYTES) { "Os anexos excedem o limite total de 20 MB." }
                    Base64.encodeToString(plain, Base64.NO_WRAP)
                }
                a.put(JSONObject().put("ownerType", it.ownerType).put("ownerId", it.ownerId)
                    .put("name", it.name).put("mime", it.mime).put("data", data))
            }
        })
        root
    }

    /** Valida os limites antes de alterar o banco; substituição só remove arquivos antigos após commit. */
    suspend fun restore(ctx: Context, db: MemoDb, root: JSONObject, replace: Boolean) = withContext(Dispatchers.IO) {
        require(root.optString("app") == "memo") { "Este arquivo não é um backup do Memo." }
        fun records(name: String): JSONArray = (root.optJSONArray(name) ?: JSONArray()).also {
            require(it.length() <= MAX_RECORDS) { "O backup excede o limite de registros ($MAX_RECORDS por categoria)." }
        }
        val folders = records("folders")
        val notes = records("notes")
        val diary = records("diary")
        val rem = records("reminders")
        val atts = records("attachments")
        val decodedAttachments = ArrayList<Pair<JSONObject, ByteArray>>()
        var totalBytes = 0L
        for (i in 0 until atts.length()) {
            val o = atts.getJSONObject(i)
            val type = o.getString("ownerType")
            require(type == "note" || type == "diary") { "Tipo de anexo inválido." }
            val encoded = o.optString("data")
            require(encoded.isNotEmpty()) { "O backup contém um anexo vazio ou incompleto." }
            require(encoded.length <= ((MAX_ATTACHMENT_BYTES + 2) / 3) * 4 + 8) { "Um anexo excede o limite de 10 MB." }
            val bytes = Base64.decode(encoded, Base64.DEFAULT)
            require(bytes.size <= MAX_ATTACHMENT_BYTES) { "Um anexo excede o limite de 10 MB." }
            totalBytes += bytes.size
            require(totalBytes <= MAX_TOTAL_ATTACHMENT_BYTES) { "Os anexos excedem o limite total de 20 MB." }
            decodedAttachments += o to bytes
        }

        val newReminders = mutableListOf<Reminder>()
        val oldFiles = if (replace) db.attachments().snapshot().map { AttachStore.file(ctx, it) } else emptyList()
        val oldReminders = if (replace) db.reminders().snapshot() else emptyList()
        val createdFiles = mutableListOf<File>()
        try {
            if (replace) db.reminders().snapshot().forEach { ReminderScheduler.cancel(ctx, it.id) }
            db.withTransaction {
                if (replace) {
                    db.attachments().clear(); db.versions().clear(); db.reminders().clear()
                    db.diary().clear(); db.notes().clear(); db.folders().clear()
                }
                val fmap = mutableMapOf<Long, Long>()
                val nmap = mutableMapOf<Long, Long>()
                val dmap = mutableMapOf<Long, Long>()
                for (i in 0 until folders.length()) {
                    val o = folders.getJSONObject(i)
                    fmap[o.getLong("id")] = db.folders().upsert(Folder(0, o.getString("name"), o.optLong("createdAt")))
                }
                for (i in 0 until notes.length()) {
                    val o = notes.getJSONObject(i)
                    val fid = if (o.isNull("folderId")) null else fmap[o.getLong("folderId")]
                    nmap[o.getLong("id")] = db.notes().upsert(
                        Note(0, o.optString("title"), o.optString("content"), fid, o.optBoolean("favorite"), o.optLong("createdAt"), o.optLong("updatedAt"))
                    )
                }
                for (i in 0 until diary.length()) {
                    val o = diary.getJSONObject(i)
                    dmap[o.getLong("id")] = db.diary().upsert(
                        DiaryEntry(0, o.getLong("date"), o.optString("title"), o.optString("content"), o.optLong("createdAt"), o.optLong("updatedAt"))
                    )
                }
                for (i in 0 until rem.length()) {
                    val o = rem.getJSONObject(i)
                    val r = Reminder(0, o.getString("title"), o.optString("note"), o.getLong("triggerAt"), o.optBoolean("done"), o.optLong("createdAt"))
                    newReminders += r.copy(id = db.reminders().upsert(r))
                }
                for ((o, bytes) in decodedAttachments) {
                    val type = o.getString("ownerType")
                    val owner = (if (type == "note") nmap else dmap)[o.getLong("ownerId")]
                        ?: error("O backup contém um anexo sem nota ou entrada correspondente.")
                    val stored = AttachStore.store(ctx, bytes, o.optString("name", "arquivo"), o.optString("mime", "application/octet-stream"))
                    val row = Attachment(0, type, owner, stored.first, stored.second, stored.third)
                    createdFiles += AttachStore.file(ctx, row)
                    db.attachments().insert(row)
                }
            }
        } catch (e: Exception) {
            createdFiles.forEach { it.delete() }
            if (replace) oldReminders.forEach { runCatching { ReminderScheduler.schedule(ctx, it) } }
            throw e
        }
        if (replace) oldFiles.forEach { runCatching { it.delete() } }
        newReminders.forEach { ReminderScheduler.schedule(ctx, it) }
    }
}
