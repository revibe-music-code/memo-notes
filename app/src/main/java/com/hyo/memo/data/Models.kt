package com.hyo.memo.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import com.hyo.memo.security.Crypto
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Entity(tableName = "folders")
data class Folder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "notes")
data class Note(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String = "",
    val content: String = "",
    val folderId: Long? = null,
    val favorite: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "note_versions")
data class NoteVersion(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val noteId: Long,
    val title: String,
    val content: String,
    val savedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "diary_entries")
data class DiaryEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: Long,
    val title: String = "",
    val content: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "attachments")
data class Attachment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ownerType: String, // "note" ou "diary"
    val ownerId: Long,
    val path: String,      // nome do arquivo dentro de filesDir/attachments
    val name: String,
    val mime: String
)

@Entity(tableName = "reminders")
data class Reminder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val note: String = "",
    val triggerAt: Long,
    val done: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY updatedAt DESC") fun all(): Flow<List<Note>>
    @Query("SELECT * FROM notes WHERE id = :id") suspend fun get(id: Long): Note?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(n: Note): Long
    @Query("DELETE FROM notes WHERE id = :id") suspend fun delete(id: Long)
    @Query("UPDATE notes SET folderId = NULL WHERE folderId = :fid") suspend fun clearFolder(fid: Long)
    @Query("SELECT * FROM notes") suspend fun snapshot(): List<Note>
    @Query("DELETE FROM notes") suspend fun clear()
}

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders ORDER BY name COLLATE NOCASE") fun all(): Flow<List<Folder>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(f: Folder): Long
    @Query("DELETE FROM folders WHERE id = :id") suspend fun delete(id: Long)
    @Query("SELECT * FROM folders") suspend fun snapshot(): List<Folder>
    @Query("DELETE FROM folders") suspend fun clear()
}

@Dao
interface VersionDao {
    @Insert suspend fun insert(v: NoteVersion)
    @Query("SELECT * FROM note_versions WHERE noteId = :id ORDER BY savedAt DESC") fun forNote(id: Long): Flow<List<NoteVersion>>
    @Query("SELECT * FROM note_versions WHERE noteId = :id ORDER BY savedAt DESC LIMIT 1") suspend fun last(id: Long): NoteVersion?
    @Query("DELETE FROM note_versions WHERE noteId = :id AND id NOT IN (SELECT id FROM note_versions WHERE noteId = :id ORDER BY savedAt DESC LIMIT 20)")
    suspend fun trim(id: Long)
    @Query("DELETE FROM note_versions WHERE noteId = :id") suspend fun deleteFor(id: Long)
    @Query("DELETE FROM note_versions") suspend fun clear()
}

@Dao
interface DiaryDao {
    @Query("SELECT * FROM diary_entries ORDER BY date DESC, createdAt DESC") fun all(): Flow<List<DiaryEntry>>
    @Query("SELECT * FROM diary_entries WHERE id = :id") suspend fun get(id: Long): DiaryEntry?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: DiaryEntry): Long
    @Query("DELETE FROM diary_entries WHERE id = :id") suspend fun delete(id: Long)
    @Query("SELECT * FROM diary_entries") suspend fun snapshot(): List<DiaryEntry>
    @Query("DELETE FROM diary_entries") suspend fun clear()
}

@Dao
interface AttachmentDao {
    @Query("SELECT * FROM attachments WHERE ownerType = :t AND ownerId = :id ORDER BY id") fun forOwner(t: String, id: Long): Flow<List<Attachment>>
    @Query("SELECT * FROM attachments WHERE ownerType = :t AND ownerId = :id") suspend fun listFor(t: String, id: Long): List<Attachment>
    @Insert suspend fun insert(a: Attachment): Long
    @Query("DELETE FROM attachments WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM attachments WHERE ownerType = :t AND ownerId = :id") suspend fun deleteFor(t: String, id: Long)
    @Query("SELECT * FROM attachments") suspend fun snapshot(): List<Attachment>
    @Query("DELETE FROM attachments") suspend fun clear()
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders ORDER BY triggerAt") fun all(): Flow<List<Reminder>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(r: Reminder): Long
    @Query("DELETE FROM reminders WHERE id = :id") suspend fun delete(id: Long)
    @Query("SELECT * FROM reminders WHERE done = 0 AND triggerAt > :now") suspend fun pending(now: Long): List<Reminder>
    @Query("SELECT * FROM reminders") suspend fun snapshot(): List<Reminder>
    @Query("DELETE FROM reminders") suspend fun clear()
}

@Database(
    entities = [Folder::class, Note::class, NoteVersion::class, DiaryEntry::class, Attachment::class, Reminder::class],
    version = 1,
    exportSchema = false
)
abstract class MemoDb : RoomDatabase() {
    abstract fun notes(): NoteDao
    abstract fun folders(): FolderDao
    abstract fun versions(): VersionDao
    abstract fun diary(): DiaryDao
    abstract fun attachments(): AttachmentDao
    abstract fun reminders(): ReminderDao

    companion object {
        @Volatile private var inst: MemoDb? = null
        fun get(ctx: Context): MemoDb = inst ?: synchronized(this) {
            inst ?: run {
                System.loadLibrary("sqlcipher")
                val passphrase = Crypto.databasePassphrase(ctx.applicationContext)
                val factory = SupportOpenHelperFactory(passphrase)
                Room.databaseBuilder(ctx.applicationContext, MemoDb::class.java, "memo.db")
                    .openHelperFactory(factory)
                    .build()
                    .also { inst = it }
            }
        }
    }
}
