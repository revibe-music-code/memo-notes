package com.hyo.memo.config

import com.hyo.memo.BuildConfig

/**
 * Configuração central do Memo: IDs de anúncios, repositório do GitHub e versão.
 * Valores vêm de `gradle.properties` (via BuildConfig) — é o único lugar a editar.
 * Nenhuma URL de repositório é inventada: vazia significa "não configurado".
 */
object AppConfig {
    val appVersionName: String get() = BuildConfig.VERSION_NAME
    val appVersionCode: Int get() = BuildConfig.VERSION_CODE

    // ---- AdMob ----
    val admobAppId: String get() = BuildConfig.ADMOB_APP_ID

    /** Banner das páginas Notas + Diário. */
    val bannerAdUnitId1: String get() = BuildConfig.ADMOB_BANNER_ID_1

    /** Banner das páginas Lembretes + Ajustes. */
    val bannerAdUnitId2: String get() = BuildConfig.ADMOB_BANNER_ID_2

    /** Unidade legada (banner 1), mantida para compatibilidade. */
    val bannerAdUnitId: String get() = bannerAdUnitId1

    /** Escolhe a chave de banner da página ([slot] usado nas telas). */
    fun bannerAdUnitIdFor(slot: String): String {
        val useSecond = slot == "reminders" || slot == "settings"
        val primary = if (useSecond) bannerAdUnitId2 else bannerAdUnitId1
        val secondary = if (useSecond) bannerAdUnitId1 else bannerAdUnitId2
        return primary.ifBlank { secondary }
    }

    val rewardedAdUnitId: String get() = BuildConfig.ADMOB_REWARDED_ID

    /** True em debug ou enquanto os IDs de produção não foram fornecidos. */
    val usingTestAds: Boolean
        get() = BuildConfig.DEBUG ||
            bannerAdUnitId1.startsWith("ca-app-pub-3940256099942544") ||
            bannerAdUnitId2.startsWith("ca-app-pub-3940256099942544")

    // ---- Atualizador via GitHub Releases ----
    val githubOwner: String get() = BuildConfig.GITHUB_OWNER.trim()
    val githubRepo: String get() = BuildConfig.GITHUB_REPO.trim()
    val githubConfigured: Boolean get() = githubOwner.isNotBlank() && githubRepo.isNotBlank()

    val githubRepoUrl: String
        get() = if (githubConfigured) "https://github.com/$githubOwner/$githubRepo" else ""

    val latestReleaseApiUrl: String
        get() = "https://api.github.com/repos/$githubOwner/$githubRepo/releases/latest"
}
