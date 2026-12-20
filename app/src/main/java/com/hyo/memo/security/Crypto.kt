package com.hyo.memo.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object Crypto {
    private const val ALIAS = "memo_master_key"
    private const val DB_KEY_PREF = "memo_db_passphrase_enc"
    private val rnd = SecureRandom()
    private val MAGIC = "MEMOBK1".toByteArray()
    private val ATTACHMENT_MAGIC = "MEMOATT1".toByteArray()

    private fun masterKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return g.generateKey()
    }

    /** Cifra texto com a chave guardada no Android Keystore (não exportável). */
    fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, masterKey())
        val ct = c.doFinal(plain.toByteArray())
        return Base64.encodeToString(c.iv + ct, Base64.NO_WRAP)
    }

    fun decrypt(s: String): String? = try {
        val raw = Base64.decode(s, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, masterKey(), GCMParameterSpec(128, raw, 0, 12))
        String(c.doFinal(raw, 12, raw.size - 12))
    } catch (e: Exception) { null }

    fun pbkdf2(pass: CharArray, salt: ByteArray, iterations: Int, bits: Int): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pass, salt, iterations, bits)).encoded

    fun randomBytes(n: Int): ByteArray = ByteArray(n).also { rnd.nextBytes(it) }

    /** Creates once, then decrypts the random SQLCipher passphrase using the non-exportable Android Keystore key. */
    fun databasePassphrase(ctx: Context): ByteArray = synchronized(this) {
        val prefs = ctx.getSharedPreferences("memo_cipher", Context.MODE_PRIVATE)
        val stored = prefs.getString(DB_KEY_PREF, null)
        val encoded = if (stored != null) {
            decrypt(stored)?.also { require(it.startsWith("db-v1:")) { "Formato da chave do banco inválido." } }
                ?: throw IllegalStateException("Não foi possível recuperar a chave do banco. Não desinstale nem limpe os dados; restaure um backup criptografado.")
        } else {
            require(!ctx.getDatabasePath("memo.db").exists()) {
                "Foi encontrado um banco anterior sem a chave de cifragem deste Memo. Não limpe nem desinstale o app. Abra a versão anterior e exporte um backup antes de migrar; nenhum dado foi apagado."
            }
            val fresh = "db-v1:" + Base64.encodeToString(randomBytes(32), Base64.NO_WRAP)
            check(prefs.edit().putString(DB_KEY_PREF, encrypt(fresh)).commit()) { "Não foi possível salvar a chave do banco." }
            fresh
        }
        Base64.decode(encoded.removePrefix("db-v1:"), Base64.NO_WRAP)
    }

    /** Encrypts attachment bytes with AES-256-GCM and a domain-separated AAD. */
    fun encryptAttachment(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, masterKey())
        c.updateAAD(ATTACHMENT_MAGIC)
        return ATTACHMENT_MAGIC + c.iv + c.doFinal(plain)
    }

    fun decryptAttachment(blob: ByteArray): ByteArray {
        require(blob.size > ATTACHMENT_MAGIC.size + 28 && blob.copyOfRange(0, ATTACHMENT_MAGIC.size).contentEquals(ATTACHMENT_MAGIC)) {
            "Formato de anexo cifrado inválido."
        }
        val ivOffset = ATTACHMENT_MAGIC.size
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, masterKey(), GCMParameterSpec(128, blob, ivOffset, 12))
        c.updateAAD(ATTACHMENT_MAGIC)
        return c.doFinal(blob, ivOffset + 12, blob.size - ivOffset - 12)
    }

    // ---- Backup protegido por senha: MAGIC | salt(16) | iv(12) | AES-256-GCM(dados) ----
    // O GCM autentica o conteúdo: senha errada ou arquivo alterado falham na verificação.
    fun isEncrypted(blob: ByteArray): Boolean =
        blob.size > MAGIC.size + 28 && blob.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)

    fun encryptWithPassword(data: ByteArray, pass: CharArray): ByteArray {
        val salt = randomBytes(16)
        val iv = randomBytes(12)
        val key = SecretKeySpec(pbkdf2(pass, salt, 210_000, 256), "AES")
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        c.updateAAD(MAGIC)
        return MAGIC + salt + iv + c.doFinal(data)
    }

    fun decryptWithPassword(blob: ByteArray, pass: CharArray): ByteArray? {
        if (!isEncrypted(blob)) return null
        return try {
            val o = MAGIC.size
            val salt = blob.copyOfRange(o, o + 16)
            val iv = blob.copyOfRange(o + 16, o + 28)
            val key = SecretKeySpec(pbkdf2(pass, salt, 210_000, 256), "AES")
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            c.updateAAD(MAGIC)
            c.doFinal(blob, o + 28, blob.size - o - 28)
        } catch (e: Exception) { null }
    }
}
