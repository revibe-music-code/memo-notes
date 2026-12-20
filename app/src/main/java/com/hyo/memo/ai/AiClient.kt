package com.hyo.memo.ai

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Requests go directly from the device to the selected provider after explicit user confirmation. */
object AiClient {
    data class Turn(val role: String, val text: String)

    suspend fun ask(
        provider: String,
        key: String,
        model: String,
        systemInstruction: String,
        turns: List<Turn>,
        image: ByteArray? = null,
        imageMime: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(provider == "gemini" || provider == "openai") { "Provedor de IA inválido." }
            require(model.matches(Regex("[A-Za-z0-9._:-]{1,100}"))) { "Nome de modelo inválido." }
            require(turns.isNotEmpty() && turns.size <= 12 && turns.sumOf { it.text.length } <= 50000) { "A conversa excedeu o limite de contexto." }
            require(image == null || image.size <= 5 * 1024 * 1024) { "A imagem pode ter no máximo 5 MB." }
            val url: String
            val body: String
            val headers: Map<String, String>
            if (provider == "gemini") {
                url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
                val contents = JSONArray()
                turns.forEachIndexed { index, turn ->
                    val parts = JSONArray().put(JSONObject().put("text", turn.text))
                    if (index == turns.lastIndex && image != null) {
                        require(imageMime in setOf("image/jpeg", "image/png", "image/webp", "image/heic", "image/heif")) {
                            "Formato de imagem não aceito pelo provedor."
                        }
                        parts.put(JSONObject().put("inline_data", JSONObject()
                            .put("mime_type", imageMime)
                            .put("data", Base64.encodeToString(image, Base64.NO_WRAP))))
                    }
                    contents.put(JSONObject().put("role", if (turn.role == "assistant") "model" else "user").put("parts", parts))
                }
                val request = JSONObject()
                    .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction))))
                    .put("contents", contents)
                body = request.toString()
                headers = mapOf("x-goog-api-key" to key)
            } else {
                url = "https://api.openai.com/v1/chat/completions"
                val messages = JSONArray().put(JSONObject().put("role", "system").put("content", systemInstruction))
                turns.forEachIndexed { index, turn ->
                    val role = if (turn.role == "assistant") "assistant" else "user"
                    val content: Any = if (index == turns.lastIndex && image != null) {
                        require(imageMime in setOf("image/jpeg", "image/png", "image/webp", "image/gif")) {
                            "Formato de imagem não aceito pelo provedor."
                        }
                        JSONArray()
                            .put(JSONObject().put("type", "text").put("text", turn.text))
                            .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put(
                                "url", "data:$imageMime;base64,${Base64.encodeToString(image, Base64.NO_WRAP)}")))
                    } else turn.text
                    messages.put(JSONObject().put("role", role).put("content", content))
                }
                body = JSONObject().put("model", model).put("messages", messages).toString()
                headers = mapOf("Authorization" to "Bearer $key")
            }
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20000
                readTimeout = 90000
                doOutput = true
                useCaches = false
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            try {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val resp = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
                if (code !in 200..299) {
                    val msg = runCatching { JSONObject(resp).getJSONObject("error").getString("message") }.getOrDefault(resp.take(200))
                    error("Erro $code: $msg")
                }
                val j = JSONObject(resp)
                if (provider == "gemini") {
                    j.getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
                        .getJSONArray("parts").let { parts ->
                            (0 until parts.length()).mapNotNull { i -> parts.optJSONObject(i)?.optString("text")?.takeIf(String::isNotBlank) }
                                .joinToString("\n")
                        }
                } else {
                    j.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
                }
            } finally { conn.disconnect() }
        }
    }
}
