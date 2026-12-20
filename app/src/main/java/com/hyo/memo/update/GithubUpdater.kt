package com.hyo.memo.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.hyo.memo.config.AppConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile

/** Informações de um Release do GitHub resumidas para a UI de atualização. */
data class ReleaseInfo(
    val tag: String,          // ex.: v2.0.2
    val name: String,         // título do release
    val notes: String,        // corpo (notas de versão)
    val apkUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val sha256Hex: String?,   // hash publicado no próprio release (asset .sha256 ou corpo)
    val htmlUrl: String,      // página do release no GitHub
    val publishedAt: String
)

/**
 * Atualizador baseado nos GitHub Releases do repositório oficial (AppConfig).
 *
 * Segurança: baixa o APK, verifica SHA-256 publicado pelo projeto, confere
 * pacote/versão/assinatura contra o app instalado e só então abre o instalador
 * oficial do Android. Sem instalação silenciosa e sem contornar proteções.
 */
object GithubUpdater {

    private const val USER_AGENT = "Memo-Android-Updater (HYO)"

    // ---------- Versões ----------

    /** Compara tags como "v2.0.10" com a versão instalada ("2.0.1"). */
    fun isNewerVersion(remoteTag: String, installedVersion: String): Boolean {
        val a = parseVersion(remoteTag)
        val b = parseVersion(installedVersion)
        val n = maxOf(a.size, b.size)
        for (i in 0 until n) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun parseVersion(v: String): List<Int> =
        v.trim().trimStart('v', 'V')
            .substringBefore('-').substringBefore('_').substringBefore('+')
            .split('.')
            .map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }

    // ---------- Consulta ao último release ----------

    suspend fun fetchLatest(): Result<ReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            require(AppConfig.githubConfigured) { "Repositório do GitHub não configurado no app." }
            val conn = (URL(AppConfig.latestReleaseApiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", USER_AGENT)
            }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            require(code in 200..299) {
                if (code == 404) "Nenhum release publicado no repositório ainda."
                else "O GitHub respondeu erro $code ao verificar atualizações."
            }
            parseRelease(JSONObject(body))
        }
    }

    private fun parseRelease(root: JSONObject): ReleaseInfo {
        val tag = root.optString("tag_name").ifBlank { root.optString("name") }
        require(tag.isNotBlank()) { "O release mais recente não informa a versão." }
        val assets = root.optJSONArray("assets") ?: org.json.JSONArray()
        var apkName = ""
        var apkUrl = ""
        var apkSize = 0L
        var shaAssetUrl = ""
        var checksumScore = -1
        var apkScore = -1
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name")
            val url = a.optString("browser_download_url")
            val lower = name.lowercase(Locale.US)
            if (lower.endsWith(".apk") && url.isNotBlank()) {
                // Prefere APKs "release"/arm64; ignora debug/símbolos se houver escolha.
                var score = 0
                if ("debug" in lower) score -= 10
                if ("release" in lower) score += 5
                if ("arm64" in lower || "arm-v8a" in lower) score += 3
                if (score > apkScore) {
                    apkScore = score; apkName = name; apkUrl = url; apkSize = a.optLong("size")
                }
            }
            if ((lower.contains("sha256") || lower.contains("checksum") || lower.endsWith(".sha256")) && url.isNotBlank()) {
                val score = when {
                    lower.endsWith(".sha256") -> 3
                    "sha256" in lower -> 2
                    else -> 1
                }
                if (score > checksumScore) { checksumScore = score; shaAssetUrl = url }
            }
        }
        require(apkUrl.isNotBlank()) { "O release $tag não traz nenhum APK para baixar." }
        val notes = root.optString("body")
        var sha: String? = null
        if (shaAssetUrl.isNotBlank()) {
            sha = runCatching { shaFromTextAsset(shaAssetUrl, apkName) }.getOrNull()
        }
        if (sha == null) sha = shaFromBody(notes, apkName)
        return ReleaseInfo(
            tag = tag,
            name = root.optString("name").ifBlank { tag },
            notes = notes,
            apkUrl = apkUrl,
            apkFileName = apkName,
            apkSizeBytes = apkSize,
            sha256Hex = sha,
            htmlUrl = root.optString("html_url"),
            publishedAt = root.optString("published_at")
        )
    }

    private fun shaFromTextAsset(url: String, apkName: String): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 30_000
            setRequestProperty("User-Agent", USER_AGENT)
        }
        if (conn.responseCode !in 200..299) return null
        val text = conn.inputStream.bufferedReader().use { it.readText() }
        return extractSha256(text, apkName)
    }

    private fun shaFromBody(body: String, apkName: String): String? {
        if (body.isBlank()) return null
        // Linha que cita o APK e um hash de 64 hex; ou menção explícita a SHA-256.
        val forApk = Regex("([a-fA-F0-9]{64})[^\\n]*${Regex.escape(apkName)}").find(body)
        if (forApk != null) return forApk.groupValues[1].lowercase(Locale.US)
        if (body.contains("sha-256", true) || body.contains("sha256", true)) {
            return Regex("([a-fA-F0-9]{64})").find(body)?.groupValues?.get(1)?.lowercase(Locale.US)
        }
        return null
    }

    private fun extractSha256(text: String, apkName: String): String? {
        val forApk = Regex("([a-fA-F0-9]{64})[^\\n]*${Regex.escape(apkName)}").find(text)
        if (forApk != null) return forApk.groupValues[1].lowercase(Locale.US)
        return Regex("([a-fA-F0-9]{64})").find(text)?.groupValues?.get(1)?.lowercase(Locale.US)
    }

    // ---------- Download ----------

    /** Baixa o APK para o cache do app. [onProgress]: 0f–1f (ou -1f quando o tamanho é desconhecido). */
    suspend fun downloadApk(
        context: Context,
        release: ReleaseInfo,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val out = File(dir, release.apkNameOrDefault())
            if (out.exists()) out.delete()
            val conn = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000; readTimeout = 60_000
                setRequestProperty("User-Agent", USER_AGENT)
            }
            require(conn.responseCode in 200..299) { "Falha ao baixar (HTTP ${conn.responseCode})." }
            val total = conn.contentLengthLong // pode ser -1
            var downloaded = 0L
            conn.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        downloaded += n
                        onProgress(if (total > 0) downloaded.toFloat() / total else -1f)
                    }
                }
            }
            onProgress(1f)
            require(out.length() > 0) { "O download terminou vazio." }
            out
        }
    }

    private fun ReleaseInfo.apkNameOrDefault(): String =
        apkFileName.ifBlank { "memo-$tag.apk" }

    // ---------- Verificação de integridade e assinatura ----------

    fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Verifica, nesta ordem: SHA-256 publicado, estrutura de APK, pacote igual ao
     * instalado, versão mais nova (versionCode) e MESMA assinatura de quem instalou.
     * Qualquer divergência aborta a atualização.
     */
    fun verifyDownload(context: Context, file: File, release: ReleaseInfo): Result<Unit> {
        val expected = release.sha256Hex?.trim()?.lowercase(Locale.US)
        if (expected.isNullOrBlank()) {
            return Result.failure(IllegalStateException(
                "Este release não publicou o SHA-256 do APK. Por segurança a instalação foi cancelada — baixe manualmente pela página do release."
            ))
        }
        val actual = sha256Of(file)
        if (!actual.equals(expected, ignoreCase = true)) {
            return Result.failure(IllegalStateException(
                "O SHA-256 do arquivo baixado não confere com o publicado. A instalação foi cancelada."
            ))
        }
        runCatching { ZipFile(file) }.getOrElse {
            return Result.failure(IllegalStateException("O arquivo baixado não é um APK válido."))
        }.use { zip ->
            if (zip.getEntry("AndroidManifest.xml") == null) {
                return Result.failure(IllegalStateException("O arquivo baixado não é um APK válido."))
            }
        }
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28)
            PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        val archive = pm.getPackageArchiveInfo(file.absolutePath, flags)
            ?: return Result.failure(IllegalStateException("Não foi possível ler o APK baixado."))
        if (archive.packageName != context.packageName) {
            return Result.failure(IllegalStateException("O pacote baixado não é o Memo. A instalação foi cancelada."))
        }
        val installed = pm.getPackageInfo(context.packageName, flags)
        fun longVersion(p: android.content.pm.PackageInfo): Long =
            if (Build.VERSION.SDK_INT >= 28) p.longVersionCode
            else @Suppress("DEPRECATION") p.versionCode.toLong()
        if (longVersion(archive) <= longVersion(installed)) {
            return Result.failure(IllegalStateException("A versão baixada não é mais recente que a instalada."))
        }
        val appInfo = archive.applicationInfo
        if (appInfo != null && Build.VERSION.SDK_INT < appInfo.minSdkVersion) {
            return Result.failure(IllegalStateException("Esta versão exige um Android mais recente."))
        }
        if (!sameSigningCertificate(archive, installed)) {
            return Result.failure(IllegalStateException(
                "A assinatura do APK é diferente da versão instalada. A atualização foi cancelada para proteger seus dados."
            ))
        }
        return Result.success(Unit)
    }

    @Suppress("DEPRECATION")
    private fun sameSigningCertificate(a: android.content.pm.PackageInfo, b: android.content.pm.PackageInfo): Boolean {
        fun certs(p: android.content.pm.PackageInfo): List<String> =
            if (Build.VERSION.SDK_INT >= 28) {
                p.signingInfo?.apkContentsSigners?.map { it.toString() } ?: emptyList()
            } else {
                p.signatures?.map { it.toString() } ?: emptyList()
            }
        val ca = certs(a); val cb = certs(b)
        return ca.isNotEmpty() && ca == cb
    }

    // ---------- Instalação (instalador oficial, mediante confirmação do usuário) ----------

    /** Abre o instalador do Android para o APK já verificado. Retorna false se não conseguiu. */
    fun openInstaller(context: Context, file: File): Boolean {
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openInBrowser(context: Context, url: String): Boolean {
        if (url.isBlank()) return false
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent); true }.getOrDefault(false)
    }

    fun formatBytes(bytes: Long): String = when {
        bytes <= 0L -> "tamanho desconhecido"
        bytes < 1024 -> "$bytes B"
        bytes < 1024L * 1024 -> "${bytes / 1024} KB"
        else -> String.format(Locale("pt", "BR"), "%.1f MB", bytes / (1024.0 * 1024.0))
    }
}
