package com.hyo.memo.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.hyo.memo.security.Crypto
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

object AttachStore {
    private const val MAX_ATTACHMENT_BYTES = 10 * 1024 * 1024
    private const val PREVIEW_MAX_AGE_MS = 5 * 60 * 1000L

    fun dir(ctx: Context): File = File(ctx.filesDir, "attachments").apply { mkdirs() }

    /** Copies a selected item into app-private storage, encrypted with AES-GCM. */
    fun import(ctx: Context, uri: Uri): Triple<String, String, String>? {
        val cr = ctx.contentResolver
        val mime = cr.getType(uri) ?: "application/octet-stream"
        var name = "arquivo"
        cr.query(uri, null, null, null, null)?.use {
            if (it.moveToFirst()) {
                val i = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (i >= 0) name = it.getString(i) ?: name
            }
        }
        val input = cr.openInputStream(uri) ?: return null
        val bytes = input.use { readBounded(it) }
        return store(ctx, bytes, name, mime)
    }

    fun store(ctx: Context, plain: ByteArray, originalName: String, mime: String): Triple<String, String, String> {
        require(plain.size <= MAX_ATTACHMENT_BYTES) { "Cada anexo pode ter no máximo 10 MB." }
        val safe = originalName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(120).ifBlank { "arquivo" }
        val target = File(dir(ctx), "${UUID.randomUUID()}_$safe.enc")
        val temp = File(dir(ctx), "${target.name}.tmp")
        try {
            temp.writeBytes(Crypto.encryptAttachment(plain))
            check(temp.renameTo(target)) { "Não foi possível salvar o anexo." }
        } catch (e: Exception) {
            temp.delete(); target.delete(); throw e
        }
        return Triple(target.name, originalName.take(255), mime.take(255))
    }

    /** Encrypted on disk. Canonical-path validation prevents corrupted metadata from escaping the private directory. */
    fun file(ctx: Context, a: Attachment): File {
        val base = dir(ctx).canonicalFile
        val candidate = File(base, a.path).canonicalFile
        require(candidate.parentFile == base) { "Caminho de anexo inválido." }
        return candidate
    }

    /** Decrypts an image for in-memory preview only; callers must not persist or disk-cache these bytes. */
    fun previewBytes(ctx: Context, a: Attachment): ByteArray =
        Crypto.decryptAttachment(file(ctx, a).readBytes())

    /** Creates a private, short-lived plaintext file solely for another app to open. */
    fun temporaryOpenFile(ctx: Context, a: Attachment): File {
        val cacheDir = File(ctx.cacheDir, "memo-preview").apply { mkdirs() }.canonicalFile
        cacheDir.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > PREVIEW_MAX_AGE_MS) it.delete() }
        val safeName = a.path.replace(Regex("[^A-Za-z0-9._-]"), "_").take(140)
        val target = File(cacheDir, "${a.id}_$safeName.open").canonicalFile
        require(target.parentFile == cacheDir) { "Caminho de anexo temporário inválido." }
        val plain = Crypto.decryptAttachment(file(ctx, a).readBytes())
        try {
            target.writeBytes(plain)
            target.setLastModified(System.currentTimeMillis())
        } catch (e: Exception) { target.delete(); throw e }
        return target
    }

    fun clearPreviews(ctx: Context) { File(ctx.cacheDir, "memo-preview").deleteRecursively() }

    private fun readBounded(input: java.io.InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            require(total <= MAX_ATTACHMENT_BYTES) { "Cada anexo pode ter no máximo 10 MB." }
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }
}
