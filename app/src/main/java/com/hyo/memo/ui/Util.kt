package com.hyo.memo.ui

import android.content.Context
import android.content.ContextWrapper
import androidx.fragment.app.FragmentActivity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

val ptBR: Locale = Locale("pt", "BR")

fun fmtDateTime(ms: Long): String = SimpleDateFormat("dd/MM/yyyy HH:mm", ptBR).format(Date(ms))
fun fmtDate(ms: Long): String = SimpleDateFormat("EEEE, dd 'de' MMMM 'de' yyyy", ptBR).format(Date(ms))
    .replaceFirstChar { it.uppercase() }

fun startOfDay(ms: Long): Long = Calendar.getInstance().apply {
    timeInMillis = ms
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

fun snippet(s: String): String =
    s.lines().filter { it.isNotBlank() }.take(4).joinToString(" ")
        .replace(Regex("^#+ |\\*\\*|\\*|- \\[[ xX]\\] |\\[(.+?)\\]\\((.+?)\\)"), "$1")

fun Context.findActivity(): FragmentActivity {
    var c: Context = this
    while (c is ContextWrapper) {
        if (c is FragmentActivity) return c
        c = c.baseContext
    }
    error("FragmentActivity não encontrada")
}
