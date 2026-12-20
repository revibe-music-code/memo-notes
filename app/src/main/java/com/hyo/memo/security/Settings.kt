package com.hyo.memo.security

import android.content.Context
import android.util.Base64
import java.security.MessageDigest

class Settings(ctx: Context) {
    private val p = ctx.getSharedPreferences("memo_settings", Context.MODE_PRIVATE)

    var theme: String
        get() = p.getString("theme", "system") ?: "system"
        set(v) { p.edit().putString("theme", v).apply() }

    var lockTimeoutSec: Int
        get() = p.getInt("lock_timeout", 30)
        set(v) { p.edit().putInt("lock_timeout", v).apply() }

    var biometric: Boolean
        get() = p.getBoolean("biometric", false)
        set(v) { p.edit().putBoolean("biometric", v).apply() }

    var secureScreen: Boolean
        get() = p.getBoolean("secure_screen", true)
        set(v) { p.edit().putBoolean("secure_screen", v).apply() }

    var aiProvider: String
        get() = p.getString("ai_provider", "gemini") ?: "gemini"
        set(v) { p.edit().putString("ai_provider", v).apply() }

    fun aiModel(provider: String): String =
        p.getString("ai_model_$provider", if (provider == "gemini") "gemini-2.5-flash" else "gpt-4o-mini")!!

    fun setAiModel(provider: String, model: String) { p.edit().putString("ai_model_$provider", model.trim()).apply() }

    /** Chaves distintas por provedor, cifradas pelo Keystore; saem do aparelho apenas ao chamar aquele provedor. */
    fun apiKey(provider: String): String? = p.getString("ai_key_$provider", null)?.let { Crypto.decrypt(it) }

    fun setApiKey(provider: String, value: String?) {
        require(provider == "gemini" || provider == "openai")
        val key = "ai_key_$provider"
        if (value.isNullOrBlank()) p.edit().remove(key).apply()
        else p.edit().putString(key, Crypto.encrypt(value.trim())).apply()
    }

    // ---- Atualizações (GitHub Releases) ----
    var lastUpdateCheckAt: Long
        get() = p.getLong("update_last_check_at", 0L)
        set(v) { p.edit().putLong("update_last_check_at", v).apply() }

    /** Tag dispensada pelo usuário ("Agora não") — não volta a avisar a mesma versão. */
    var dismissedUpdateVersion: String?
        get() = p.getString("update_dismissed_version", null)
        set(v) { p.edit().putString("update_dismissed_version", v).apply() }

    val pinEnabled: Boolean get() = p.contains("pin_hash")
    val pinLength: Int get() = p.getInt("pin_len", 6)
    var pinFailures: Int
        get() = p.getInt("pin_failures", 0)
        set(v) { p.edit().putInt("pin_failures", v).apply() }
    var pinBlockedUntil: Long
        get() = p.getLong("pin_blocked_until", 0L)
        set(v) { p.edit().putLong("pin_blocked_until", v).apply() }

    fun setPin(pin: String) {
        require(pin.length in 6..8 && pin.all(Char::isDigit)) { "O PIN deve ter de 6 a 8 dígitos." }
        val salt = Crypto.randomBytes(16)
        val hash = Crypto.pbkdf2(pin.toCharArray(), salt, 150_000, 256)
        p.edit()
            .putString("pin_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("pin_hash", Crypto.encrypt(Base64.encodeToString(hash, Base64.NO_WRAP)))
            .putInt("pin_len", pin.length)
            .remove("pin_failures").remove("pin_blocked_until")
            .apply()
    }

    fun verifyPin(pin: String): Boolean {
        val salt = p.getString("pin_salt", null)?.let { Base64.decode(it, Base64.NO_WRAP) } ?: return false
        val stored = p.getString("pin_hash", null)?.let { Crypto.decrypt(it) } ?: return false
        val h = Base64.encodeToString(Crypto.pbkdf2(pin.toCharArray(), salt, 150_000, 256), Base64.NO_WRAP)
        return MessageDigest.isEqual(h.toByteArray(), stored.toByteArray())
    }

    fun clearPin() {
        p.edit().remove("pin_salt").remove("pin_hash").remove("pin_len")
            .remove("pin_failures").remove("pin_blocked_until").putBoolean("biometric", false).apply()
    }
}
