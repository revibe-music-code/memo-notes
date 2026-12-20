package com.hyo.memo.ads

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.hyo.memo.config.AppConfig

/**
 * Mini banner adaptativo discreto, identificado como "Publicidade".
 *
 * Regras embutidas: só monta após o SDK inicializar; sem preenchimento/offline
 * o componente colapsa (altura zero, nenhuma caixa vazia); cada tela usa um
 * [slot] próprio, evitando banners duplicados na mesma tela.
 */
@Composable
fun BannerAd(slot: String, modifier: Modifier = Modifier) {
    // Cada página usa a sua chave: Notas/Diário = banner 1; Lembretes/Ajustes = banner 2.
    val unitId = AppConfig.bannerAdUnitIdFor(slot)
    if (unitId.isBlank()) return

    val initialized by AdsManager.initialized.collectAsState()
    if (!initialized) return

    val context = LocalContext.current
    val widthDp = LocalConfiguration.current.screenWidthDp - 32
    var loaded by remember(slot) { mutableStateOf(false) }

    Column(modifier.fillMaxWidth()) {
        if (loaded) {
            Text(
                "Publicidade",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (loaded) 64.dp else 0.dp),
            factory = { ctx ->
                AdView(ctx).apply {
                    setAdUnitId(unitId)
                    setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(ctx, widthDp.coerceAtLeast(320)))
                    setAdListener(object : AdListener() {
                        override fun onAdLoaded() { loaded = true }
                        override fun onAdFailedToLoad(error: LoadAdError) { loaded = false }
                    })
                    loadAd(AdRequest.Builder().build())
                }
            },
            onRelease = { it.destroy() }
        )
    }
}
