package com.hyo.memo

import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.hyo.memo.ads.AdsManager
import com.hyo.memo.ui.MemoRoot
import com.hyo.memo.ui.MemoTheme
import com.hyo.memo.ui.MemoViewModel

class MainActivity : FragmentActivity() {
    private val vm: MemoViewModel by viewModels()
    private var stopAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // AdMob com consentimento (UMP) antes de qualquer requisição de anúncio.
        // Offline: o SDK inicializa sem rede e os banners apenas não carregam.
        AdsManager.init(this)
        if (vm.secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        lifecycle.addObserver(LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_STOP -> stopAt = SystemClock.elapsedRealtime()
                Lifecycle.Event.ON_START -> if (stopAt != 0L) vm.onForeground(SystemClock.elapsedRealtime() - stopAt)
                else -> {}
            }
        })
        setContent {
            val sys = isSystemInDarkTheme()
            val dark = when (vm.theme) { "dark" -> true; "light" -> false; else -> sys }
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                )
                onDispose {}
            }
            MemoTheme(dark) { MemoRoot(vm, this@MainActivity) }
        }
    }
}
