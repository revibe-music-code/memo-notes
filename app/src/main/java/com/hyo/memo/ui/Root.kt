@file:OptIn(ExperimentalMaterial3Api::class)

package com.hyo.memo.ui

import android.view.WindowManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.hyo.memo.data.AttachStore

private data class Tab(val route: String, val label: String, val icon: ImageVector)

fun NavController.goTab(route: String) = navigate(route) {
    popUpTo("home") { saveState = true }
    launchSingleTop = true
    restoreState = true
}

fun biometricAvailable(a: FragmentActivity) =
    BiometricManager.from(a).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

fun promptBiometric(a: FragmentActivity, onOk: () -> Unit) {
    val p = BiometricPrompt(a, ContextCompat.getMainExecutor(a), object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { onOk() }
    })
    p.authenticate(
        BiometricPrompt.PromptInfo.Builder()
            .setTitle("Desbloquear Memo")
            .setNegativeButtonText("Usar PIN")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()
    )
}

@Composable
fun MemoRoot(vm: MemoViewModel, activity: FragmentActivity) {
    LaunchedEffect(vm.locked) {
        if (vm.locked) AttachStore.clearPreviews(activity)
    }
    LaunchedEffect(vm.secure) {
        if (vm.secure) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (vm.locked) LockScreen(vm, activity) else MainNav(vm)
    }
}

@Composable
private fun MainNav(vm: MemoViewModel) {
    val nav = rememberNavController()
    // Verificação automática de atualização (máx. 1x/dia, silenciosa offline/sem repo).
    val updateCtx = LocalContext.current
    val updateScope = rememberCoroutineScope()
    val updateCtrl = rememberUpdateController()
    LaunchedEffect(Unit) { updateCtrl.autoCheck(updateCtx, updateScope, vm.settings) }
    UpdateDialogs(updateCtrl, vm.settings) { vm.external = true }
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val tabs = listOf(
        Tab("home", "Início", Icons.Default.Home),
        Tab("notes", "Notas", Icons.Default.Description),
        Tab("diary", "Diário", Icons.Default.Book),
        Tab("reminders", "Lembretes", Icons.Default.Notifications),
        Tab("settings", "Ajustes", Icons.Default.Settings)
    )
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (route in tabs.map { it.route }) NavigationBar {
                tabs.forEach { t ->
                    NavigationBarItem(
                        selected = route == t.route, onClick = { nav.goTab(t.route) },
                        icon = { Icon(t.icon, t.label) }, label = { Text(t.label) }
                    )
                }
            }
        }
    ) { pad ->
        NavHost(nav, startDestination = "home", modifier = Modifier.padding(pad)) {
            composable("home") { HomeScreen(vm, nav) }
            composable("notes") { NotesScreen(vm, nav) }
            composable("diary") { DiaryScreen(vm, nav) }
            composable("reminders") { RemindersScreen(vm) }
            composable("settings") { SettingsScreen(vm, nav) }
            composable("editor/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                EditorScreen(vm, nav, it.arguments!!.getLong("id"))
            }
            composable("diaryEdit/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                DiaryEditScreen(vm, nav, it.arguments!!.getLong("id"))
            }
            composable("folders") { FoldersScreen(vm, nav) }
            composable("search") { SearchScreen(vm, nav) }
            composable("privacy") { PrivacyScreen(vm, nav) }
            composable("backup") { BackupScreen(vm, nav) }
            composable(
                "ai?noteId={noteId}",
                listOf(navArgument("noteId") { type = NavType.LongType; defaultValue = -1L })
            ) { AiScreen(vm, nav, it.arguments!!.getLong("noteId")) }
        }
    }
}

@Composable
private fun LockScreen(vm: MemoViewModel, activity: FragmentActivity) {
    val cs = MaterialTheme.colorScheme
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val len = vm.settings.pinLength
    val bioOk = vm.biometric && biometricAvailable(activity)

    LaunchedEffect(Unit) { if (bioOk) promptBiometric(activity) { vm.locked = false } }

    fun press(d: String) {
        if (pin.length >= len) return
        pin += d
        if (pin.length == len) {
            val r = vm.tryUnlock(pin)
            if (r != null) { error = r; pin = "" }
        }
    }

    @Composable
    fun Key(label: String, onClick: () -> Unit) {
        Surface(onClick = onClick, shape = CircleShape, color = cs.surfaceVariant, modifier = Modifier.size(72.dp)) {
            Box(contentAlignment = Alignment.Center) { Text(label, style = MaterialTheme.typography.headlineSmall) }
        }
    }

    @Composable
    fun IconKey(icon: ImageVector, desc: String, onClick: () -> Unit) {
        Surface(onClick = onClick, shape = CircleShape, color = androidx.compose.ui.graphics.Color.Transparent, modifier = Modifier.size(72.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, desc) }
        }
    }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Default.Lock, null, Modifier.size(40.dp), tint = cs.tertiary)
        Text("Memo bloqueado", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 12.dp))
        Row(Modifier.padding(vertical = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(len) { i ->
                Box(Modifier.size(14.dp).background(if (i < pin.length) cs.onBackground else cs.outlineVariant, CircleShape))
            }
        }
        Text(error ?: " ", color = cs.error, modifier = Modifier.padding(bottom = 16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9")).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) { row.forEach { d -> Key(d) { press(d) } } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                if (bioOk) IconKey(Icons.Default.Fingerprint, "Biometria") { promptBiometric(activity) { vm.locked = false } }
                else Spacer(Modifier.size(72.dp))
                Key("0") { press("0") }
                IconKey(Icons.Default.Backspace, "Apagar") { pin = pin.dropLast(1) }
            }
        }
    }
}
