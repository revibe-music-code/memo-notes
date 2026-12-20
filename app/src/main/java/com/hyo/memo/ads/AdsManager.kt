package com.hyo.memo.ads

import android.app.Activity
import android.content.Context
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.OnUserEarnedRewardListener
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.ump.ConsentForm
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.hyo.memo.config.AppConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Inicialização do AdMob com consentimento (UMP) e rewarded ads pré-carregados.
 *
 * Privacidade: nenhum conteúdo de notas/diário/anexos é enviado à rede de anúncios —
 * não configuramos keywords, contentUrl ou qualquer dado pessoal nas requisições.
 * Sem rede, os banners simplesmente não carregam e o app continua 100% offline.
 */
object AdsManager {

    private val _initialized = MutableStateFlow(false)

    /** `true` quando o SDK foi inicializado (consentimento concluído ou indisponível offline). */
    val initialized: StateFlow<Boolean> = _initialized.asStateFlow()

    @Volatile private var initStarted = false

    @Volatile private var rewardedAd: RewardedAd? = null
    @Volatile private var rewardedLoading = false

    /**
     * Fluxo oficial: pedir informações de consentimento, exibir o formulário quando
     * exigido (EEE) e só então inicializar o SDK. Falha de rede (offline) também
     * inicializa — os anúncios apenas não serão preenchidos até haver conexão.
     */
    fun init(activity: Activity) {
        if (initStarted) return
        initStarted = true
        val consentInfo = UserMessagingPlatform.getConsentInformation(activity)
        val params = ConsentRequestParameters.Builder().build()
        consentInfo.requestConsentInfoUpdate(
            activity, params,
            {
                if (activity.isFinishing || activity.isDestroyed) { initialize(activity); return@requestConsentInfoUpdate }
                if (consentInfo.isConsentFormAvailable) {
                    UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { initialize(activity) }
                } else {
                    initialize(activity)
                }
            },
            { initialize(activity) } // offline/erro: inicializa; sem rede não há preenchimento
        )
    }

    private fun initialize(context: Context) {
        if (_initialized.value) return
        MobileAds.initialize(context.applicationContext) {
            _initialized.value = true
            preloadRewarded(context.applicationContext)
        }
        _initialized.value = true // loadAd pode ser chamado; o SDK enfileira até inicializar
        preloadRewarded(context.applicationContext)
    }

    /** Pré-carrega um rewarded (mantém no máximo um em memória). Seguro chamar repetidamente. */
    fun preloadRewarded(context: Context) {
        if (rewardedAd != null || rewardedLoading) return
        val unitId = AppConfig.rewardedAdUnitId
        if (unitId.isBlank()) return
        rewardedLoading = true
        RewardedAd.load(
            context.applicationContext, unitId,
            com.google.android.gms.ads.AdRequest.Builder().build(),
            object : RewardedAdLoadCallback() {
                override fun onAdLoaded(ad: RewardedAd) {
                    rewardedAd = ad
                    rewardedLoading = false
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    rewardedAd = null
                    rewardedLoading = false
                }
            }
        )
    }

    /**
     * Exibe um rewarded já carregado (ou carrega e exibe). A recompensa só é
     * confirmada via [OnUserEarnedRewardListener] do SDK e só é entregue ao
     * chamador no fechamento do anúncio com recompensa válida.
     *
     * @param onRewarded recompensa confirmada pelo SDK (anúncio encerrado)
     * @param onUnavailable anúncio indisponível (sem rede/inventário/erro) — chamador decide o fallback
     * @param onClosedWithoutReward usuário fechou antes de ganhar a recompensa
     */
    fun showRewarded(
        activity: Activity,
        onRewarded: () -> Unit,
        onUnavailable: (String) -> Unit,
        onClosedWithoutReward: () -> Unit
    ) {
        val ad = rewardedAd
        if (ad == null) {
            // Tenta carregar agora; se não preencher, avisa (chamador libera sem bloquear o backup).
            rewardedLoading = true
            RewardedAd.load(
                activity.applicationContext, AppConfig.rewardedAdUnitId,
                com.google.android.gms.ads.AdRequest.Builder().build(),
                object : RewardedAdLoadCallback() {
                    override fun onAdLoaded(loaded: RewardedAd) {
                        rewardedLoading = false
                        rewardedAd = loaded
                        showLoaded(activity, loaded, onRewarded, onUnavailable, onClosedWithoutReward)
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        rewardedLoading = false
                        rewardedAd = null
                        activity.runOnUiThread { onUnavailable(error.message) }
                    }
                }
            )
            return
        }
        showLoaded(activity, ad, onRewarded, onUnavailable, onClosedWithoutReward)
    }

    private fun showLoaded(
        activity: Activity,
        ad: RewardedAd,
        onRewarded: () -> Unit,
        onUnavailable: (String) -> Unit,
        onClosedWithoutReward: () -> Unit
    ) {
        var earned = false
        var settled = false
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                rewardedAd = null
                preloadRewarded(activity.applicationContext) // já prepara o próximo (ex.: 2º anúncio)
                if (!settled) {
                    settled = true
                    activity.runOnUiThread { if (earned) onRewarded() else onClosedWithoutReward() }
                }
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                rewardedAd = null
                preloadRewarded(activity.applicationContext)
                if (!settled) {
                    settled = true
                    activity.runOnUiThread { onUnavailable(adError.message) }
                }
            }
        }
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) {
                if (!settled) { settled = true; onUnavailable("Tela indisponível no momento.") }
                return@runOnUiThread
            }
            // API atual do SDK: o listener de recompensa vai direto no show().
            ad.show(activity, OnUserEarnedRewardListener { earned = true })
        }
    }
}
