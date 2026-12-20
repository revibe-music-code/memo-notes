package com.hyo.memo.ui

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hyo.memo.config.AppConfig
import com.hyo.memo.security.Settings
import com.hyo.memo.update.GithubUpdater
import com.hyo.memo.update.ReleaseInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private const val AUTO_CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000L

/**
 * Estado do fluxo de atualização (verificação manual/automática, download e instalação).
 * Sem instalação silenciosa: o download é confirmado e o instalador é o do Android.
 */
class UpdateController {
    var available by mutableStateOf<ReleaseInfo?>(null)
    var checking by mutableStateOf(false)
    var downloading by mutableStateOf(false)
    var progress by mutableStateOf<Float?>(null) // 0..1; null = indeterminado durante o download
    var error by mutableStateOf<String?>(null)
    var notConfigured by mutableStateOf(false)

    /** Verificação automática no máximo 1x/dia; silenciosa sem rede e sem repo configurado. */
    fun autoCheck(context: Context, scope: CoroutineScope, settings: Settings) {
        if (checking || !AppConfig.githubConfigured) return
        val now = System.currentTimeMillis()
        if (now - settings.lastUpdateCheckAt < AUTO_CHECK_INTERVAL_MS) return
        settings.lastUpdateCheckAt = now // marca a tentativa: não martela o GitHub offline
        checking = true
        scope.launch {
            GithubUpdater.fetchLatest().onSuccess { rel ->
                if (GithubUpdater.isNewerVersion(rel.tag, AppConfig.appVersionName) &&
                    settings.dismissedUpdateVersion != rel.tag
                ) available = rel
            }
            checking = false
        }
    }

    /** Verificação manual a partir de Ajustes; [onMessage] recebe o resultado legível. */
    fun manualCheck(context: Context, scope: CoroutineScope, settings: Settings, onMessage: (String) -> Unit) {
        if (!AppConfig.githubConfigured) { notConfigured = true; return }
        if (checking) return
        checking = true
        onMessage("Verificando atualizações…")
        scope.launch {
            GithubUpdater.fetchLatest()
                .onSuccess { rel ->
                    settings.lastUpdateCheckAt = System.currentTimeMillis()
                    if (GithubUpdater.isNewerVersion(rel.tag, AppConfig.appVersionName)) {
                        available = rel
                        onMessage("Nova versão ${rel.tag} disponível.")
                    } else {
                        available = null
                        onMessage("Você já está na versão mais recente (${AppConfig.appVersionName}).")
                    }
                }
                .onFailure {
                    onMessage(it.message ?: "Não foi possível verificar atualizações (sem conexão?).")
                }
            checking = false
        }
    }

    fun dismiss(settings: Settings) {
        settings.dismissedUpdateVersion = available?.tag
        available = null
        if (!downloading) error = null
    }

    fun startDownload(
        context: Context,
        scope: CoroutineScope,
        beforeInstall: () -> Unit
    ) {
        val rel = available ?: return
        if (downloading) return
        downloading = true
        progress = null
        error = null
        scope.launch {
            val file = GithubUpdater.downloadApk(context, rel) { p ->
                progress = if (p < 0f) null else p
            }.getOrElse {
                downloading = false
                error = it.message ?: "Falha ao baixar a atualização."
                return@launch
            }
            progress = 1f
            val verified = GithubUpdater.verifyDownload(context, file, rel)
            downloading = false
            verified.onSuccess {
                available = null
                beforeInstall() // evita religar o bloqueio por PIN ao voltar do instalador
                if (!GithubUpdater.openInstaller(context, file)) {
                    error = "Não foi possível abrir o instalador. Abra a página do release e baixe o APK oficial."
                    GithubUpdater.openInBrowser(context, rel.htmlUrl)
                }
            }.onFailure {
                error = it.message ?: "A atualização foi cancelada por segurança."
                runCatching { file.delete() }
            }
        }
    }
}

@Composable
fun rememberUpdateController(): UpdateController = remember { UpdateController() }

/** Diálogos de atualização: versão disponível, repositório não configurado e progresso. */
@Composable
fun UpdateDialogs(controller: UpdateController, settings: Settings, beforeInstall: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    if (controller.notConfigured) {
        AlertDialog(
            onDismissRequest = { controller.notConfigured = false },
            title = { Text("Atualizações não configuradas") },
            text = {
                Text(
                    "O endereço do repositório do GitHub ainda não foi definido no app " +
                        "(GITHUB_OWNER/GITHUB_REPO em gradle.properties). " +
                        "Informe o repositório oficial ao responsável para ativar a verificação de atualizações."
                )
            },
            confirmButton = {
                TextButton(onClick = { controller.notConfigured = false }) { Text("Entendi") }
            }
        )
        return
    }

    val rel = controller.available ?: return
    AlertDialog(
        onDismissRequest = { if (!controller.downloading) controller.dismiss(settings) },
        title = { Text("Nova versão disponível: ${rel.tag}") },
        text = {
            Column(Modifier.heightIn(max = 340.dp)) {
                Text("Versão instalada: ${AppConfig.appVersionName}")
                Text("Download: ${GithubUpdater.formatBytes(rel.apkSizeBytes)} (${rel.apkFileName})")
                if (rel.sha256Hex != null) {
                    Text("Integridade: SHA-256 publicado no release ✓")
                } else {
                    Text("Atenção: este release não publicou SHA-256; a instalação pelo app será bloqueada por segurança.")
                }
                if (rel.notes.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text(rel.notes)
                    }
                }
                if (controller.error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(controller.error!!, color = androidx.compose.material3.MaterialTheme.colorScheme.error)
                }
                if (controller.downloading) {
                    Spacer(Modifier.height(12.dp))
                    Text("Baixando…")
                    val p = controller.progress
                    if (p != null) {
                        LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                        Text("${(p * 100).toInt()}%")
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    Text("Verificando SHA-256 e assinatura ao concluir…", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !controller.downloading,
                onClick = { controller.startDownload(context, scope, beforeInstall) }
            ) { Text(if (controller.downloading) "Baixando…" else "Baixar e instalar") }
        },
        dismissButton = {
            TextButton(
                enabled = !controller.downloading,
                onClick = { controller.dismiss(settings) }
            ) { Text("Agora não") }
        }
    )
}
