@file:OptIn(ExperimentalMaterial3Api::class)

package com.hyo.memo.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.navigation.NavController
import com.hyo.memo.ads.AdsManager
import com.hyo.memo.ads.BannerAd
import com.hyo.memo.ai.AiClient
import com.hyo.memo.config.AppConfig
import com.hyo.memo.data.*
import com.hyo.memo.security.Crypto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.*
import java.time.format.TextStyle as JTextStyle

// ================= INÍCIO =================

@Composable
private fun RowScope.QuickCard(label: String, icon: ImageVector, color: Color, onClick: () -> Unit) {
    Card(onClick = onClick, colors = CardDefaults.cardColors(containerColor = color), modifier = Modifier.weight(1f)) {
        Column(Modifier.padding(16.dp)) {
            Icon(icon, null)
            Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
        }
    }
}

@Composable
fun HomeScreen(vm: MemoViewModel, nav: NavController) {
    val notes by vm.notes.collectAsState()
    val cs = MaterialTheme.colorScheme
    Screen("Memo", tab = true) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                OutlinedCard(onClick = { nav.navigate("search") }, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Search, null); Spacer(Modifier.width(12.dp))
                        Text("Pesquisar notas e diário", color = cs.onSurfaceVariant)
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuickCard("Nova nota", Icons.Default.Add, cs.primary) { nav.navigate("editor/0") }
                    QuickCard("Nova entrada", Icons.Default.Book, cs.secondary) { nav.navigate("diaryEdit/0") }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuickCard("Lembretes", Icons.Default.Notifications, cs.surfaceVariant) { nav.goTab("reminders") }
                    QuickCard("Pastas", Icons.Default.Folder, cs.surfaceVariant) { nav.navigate("folders") }
                }
            }
            item { Text("Recentes", style = MaterialTheme.typography.titleMedium) }
            if (notes.isEmpty()) item {
                Text("Nenhuma nota ainda. Toque em “Nova nota” para começar.", color = cs.onSurfaceVariant)
            }
            items(notes.take(4), key = { it.id }) { n -> NoteCard(n, notes.indexOf(n)) { nav.navigate("editor/${n.id}") } }
            item {
                Row(Modifier.horizontalScrollCompat(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(onClick = { nav.navigate("backup") }, label = { Text("Backup") }, leadingIcon = { Icon(Icons.Default.Backup, null, Modifier.size(18.dp)) })
                    AssistChip(onClick = { nav.navigate("ai") }, label = { Text("Assistente de IA") }, leadingIcon = { Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp)) })
                    AssistChip(onClick = { nav.navigate("privacy") }, label = { Text("Privacidade") }, leadingIcon = { Icon(Icons.Default.Lock, null, Modifier.size(18.dp)) })
                }
            }
        }
    }
}

@Composable
private fun Modifier.horizontalScrollCompat(): Modifier = this.horizontalScroll(rememberScrollState())

// ================= NOTAS =================

@Composable
fun NotesScreen(vm: MemoViewModel, nav: NavController) {
    val notes by vm.notes.collectAsState()
    val folders by vm.folders.collectAsState()
    var q by remember { mutableStateOf("") }
    val f = vm.filter
    val list = notes.filter {
        when (f) { Filter.All -> true; Filter.Fav -> it.favorite; is Filter.InFolder -> it.folderId == f.id } &&
            (q.isBlank() || it.title.contains(q, true) || it.content.contains(q, true))
    }.sortedWith(compareByDescending<Note> { it.favorite }.thenByDescending { it.updatedAt })

    Screen("Notas", tab = true,
        actions = { IconButton(onClick = { nav.navigate("folders") }) { Icon(Icons.Default.Folder, "Pastas") } },
        fab = { FloatingActionButton(onClick = { nav.navigate("editor/0") }, containerColor = MaterialTheme.colorScheme.primary) { Icon(Icons.Default.Add, "Nova nota") } }
    ) { pad ->
        Column(Modifier.padding(pad)) {
            OutlinedTextField(
                q, { q = it }, singleLine = true, placeholder = { Text("Buscar nas notas") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            )
            LazyRow(contentPadding = PaddingValues(16.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(f == Filter.All, { vm.filter = Filter.All }, { Text("Todas") }) }
                item { FilterChip(f == Filter.Fav, { vm.filter = Filter.Fav }, { Text("Favoritas") }) }
                items(folders, key = { it.id }) { fo ->
                    FilterChip(f == Filter.InFolder(fo.id), { vm.filter = Filter.InFolder(fo.id) }, { Text(fo.name) })
                }
            }
            if (list.isEmpty()) Text("Nenhuma nota aqui.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 88.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Banner discreto no topo da lista (nunca sobre o teclado, o FAB ou os cartões).
                item(key = "ad-notes") { BannerAd("notes") }
                items(list, key = { it.id }) { n -> NoteCard(n, list.indexOf(n)) { nav.navigate("editor/${n.id}") } }
            }
        }
    }
}

// ================= PASTAS =================

@Composable
fun FoldersScreen(vm: MemoViewModel, nav: NavController) {
    val folders by vm.folders.collectAsState()
    val notes by vm.notes.collectAsState()
    var add by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf<Folder?>(null) }
    var del by remember { mutableStateOf<Folder?>(null) }
    var menuFor by remember { mutableStateOf<Long?>(null) }

    Screen("Pastas", onBack = { nav.popBackStack() },
        fab = { FloatingActionButton(onClick = { add = true }, containerColor = MaterialTheme.colorScheme.primary) { Icon(Icons.Default.CreateNewFolder, "Nova pasta") } }
    ) { pad ->
        if (folders.isEmpty()) Text("Crie pastas para organizar suas notas.", Modifier.padding(pad).padding(16.dp))
        LazyVerticalGrid(GridCells.Fixed(2), Modifier.padding(pad), contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(folders, key = { it.id }) { f ->
                val cs = MaterialTheme.colorScheme
                Card(onClick = { vm.filter = Filter.InFolder(f.id); nav.goTab("notes") },
                    colors = CardDefaults.cardColors(containerColor = if (f.id % 2 == 0L) cs.primaryContainer else cs.secondaryContainer)) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Folder, null, Modifier.size(32.dp)); Spacer(Modifier.weight(1f))
                            Box {
                                IconButton(onClick = { menuFor = f.id }) { Icon(Icons.Default.MoreVert, "Opções") }
                                DropdownMenu(menuFor == f.id, { menuFor = null }) {
                                    DropdownMenuItem(text = { Text("Renomear") }, onClick = { rename = f; menuFor = null })
                                    DropdownMenuItem(text = { Text("Excluir") }, onClick = { del = f; menuFor = null })
                                }
                            }
                        }
                        Text(f.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${notes.count { it.folderId == f.id }} notas", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
    if (add) TextInputDialog("Nova pasta", "", "Nome", { vm.addFolder(it); add = false }, { add = false })
    rename?.let { f -> TextInputDialog("Renomear pasta", f.name, "Nome", { vm.renameFolder(f, it); rename = null }, { rename = null }) }
    del?.let { f -> ConfirmDialog("Excluir pasta?", "As notas dentro dela não serão apagadas, apenas ficarão sem pasta.", "Excluir",
        { vm.deleteFolder(f); del = null }, { del = null }) }
}

// ================= PESQUISA =================

@Composable
fun SearchScreen(vm: MemoViewModel, nav: NavController) {
    val notes by vm.notes.collectAsState()
    val diary by vm.diary.collectAsState()
    var q by remember { mutableStateOf("") }
    val rn = if (q.isBlank()) emptyList() else notes.filter { it.title.contains(q, true) || it.content.contains(q, true) }
    val rd = if (q.isBlank()) emptyList() else diary.filter { it.title.contains(q, true) || it.content.contains(q, true) }
    Screen("Pesquisa", onBack = { nav.popBackStack() }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                OutlinedTextField(q, { q = it }, singleLine = true, placeholder = { Text("Buscar em notas e diário") },
                    leadingIcon = { Icon(Icons.Default.Search, null) }, modifier = Modifier.fillMaxWidth())
            }
            if (q.isNotBlank() && rn.isEmpty() && rd.isEmpty()) item { Text("Nada encontrado.") }
            if (rn.isNotEmpty()) item { Text("Notas", style = MaterialTheme.typography.titleMedium) }
            items(rn, key = { "n${it.id}" }) { n -> NoteCard(n, rn.indexOf(n)) { nav.navigate("editor/${n.id}") } }
            if (rd.isNotEmpty()) item { Text("Diário", style = MaterialTheme.typography.titleMedium) }
            items(rd, key = { "d${it.id}" }) { e -> DiaryCard(e) { nav.navigate("diaryEdit/${e.id}") } }
        }
    }
}

// ================= DIÁRIO =================

@Composable
private fun DiaryCard(e: DiaryEntry, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(16.dp)) {
            Text(e.title.ifBlank { fmtDate(e.date) }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val s = snippet(e.content)
            if (s.isNotBlank()) Text(s, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
fun DiaryScreen(vm: MemoViewModel, nav: NavController) {
    val diary by vm.diary.collectAsState()
    var q by remember { mutableStateOf("") }
    val list = diary.filter { q.isBlank() || it.title.contains(q, true) || it.content.contains(q, true) }
    val grouped = list.groupBy { it.date }.toSortedMap(compareByDescending { it })
    Screen("Diário", tab = true,
        fab = { FloatingActionButton(onClick = { nav.navigate("diaryEdit/0") }, containerColor = MaterialTheme.colorScheme.primary) { Icon(Icons.Default.Add, "Nova entrada") } }
    ) { pad ->
        Column(Modifier.padding(pad)) {
            OutlinedTextField(q, { q = it }, singleLine = true, placeholder = { Text("Buscar no diário") },
                leadingIcon = { Icon(Icons.Default.Search, null) }, modifier = Modifier.fillMaxWidth().padding(16.dp, 0.dp))
            if (list.isEmpty()) Text("Nenhuma entrada ainda. Registre como foi o seu dia.", Modifier.padding(16.dp))
            LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 88.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Banner logo abaixo da busca, como primeiro item da lista.
                item(key = "ad-diary") { BannerAd("diary") }
                grouped.forEach { (date, entries) ->
                    item(key = "h$date") { Text(fmtDate(date), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.padding(top = 8.dp)) }
                    items(entries, key = { "e${it.id}" }) { e -> DiaryCard(e) { nav.navigate("diaryEdit/${e.id}") } }
                }
            }
        }
    }
}

// ================= LEMBRETES =================

@Composable
private fun MonthGrid(month: YearMonth, selected: LocalDate?, marked: Set<LocalDate>, onSelect: (LocalDate) -> Unit, onPrev: () -> Unit, onNext: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrev) { Icon(Icons.Default.ChevronLeft, "Mês anterior") }
            Text("${month.month.getDisplayName(JTextStyle.FULL, ptBR).replaceFirstChar { it.uppercase() }} ${month.year}",
                Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = onNext) { Icon(Icons.Default.ChevronRight, "Próximo mês") }
        }
        Row { listOf("D", "S", "T", "Q", "Q", "S", "S").forEach { Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium) } }
        val offset = month.atDay(1).dayOfWeek.value % 7
        val days = month.lengthOfMonth()
        repeat((offset + days + 6) / 7) { r ->
            Row {
                repeat(7) { c ->
                    val d = r * 7 + c - offset + 1
                    Box(Modifier.weight(1f).aspectRatio(1f).padding(2.dp), contentAlignment = Alignment.Center) {
                        if (d in 1..days) {
                            val date = month.atDay(d)
                            val sel = date == selected
                            Box(
                                Modifier.fillMaxSize().clip(CircleShape).background(if (sel) cs.primary else Color.Transparent).clickable { onSelect(date) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("$d", color = if (sel) cs.onPrimary else cs.onBackground)
                                if (date in marked) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).size(5.dp)
                                    .background(if (sel) cs.onPrimary else cs.tertiary, CircleShape))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReminderDialog(initial: Reminder?, defaultDate: LocalDate, onSave: (Reminder) -> Unit, onDismiss: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val init = initial?.let { Instant.ofEpochMilli(it.triggerAt).atZone(zone) }
    var title by remember { mutableStateOf(initial?.title ?: "") }
    var note by remember { mutableStateOf(initial?.note ?: "") }
    var date by remember { mutableStateOf(init?.toLocalDate() ?: defaultDate) }
    var time by remember { mutableStateOf(init?.toLocalTime()?.withSecond(0)?.withNano(0) ?: LocalTime.now().plusHours(1).withMinute(0).withSecond(0).withNano(0)) }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(if (initial == null) "Novo lembrete" else "Editar lembrete") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Título") }, singleLine = true)
                OutlinedTextField(note, { note = it }, label = { Text("Detalhes (opcional)") })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pickDate = true }) { Text("%02d/%02d/%d".format(date.dayOfMonth, date.monthValue, date.year)) }
                    OutlinedButton(onClick = { pickTime = true }) { Text("%02d:%02d".format(time.hour, time.minute)) }
                }
                err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val at = date.atTime(time).atZone(zone).toInstant().toEpochMilli()
                if (at <= System.currentTimeMillis() && initial?.done != true) err = "Escolha um horário no futuro."
                else onSave((initial ?: Reminder(title = "", triggerAt = at)).copy(title = title.ifBlank { "Lembrete" }, note = note, triggerAt = at))
            }) { Text("Salvar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
    if (pickDate) {
        val st = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = { TextButton(onClick = { st.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }; pickDate = false }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancelar") } }
        ) { DatePicker(st) }
    }
    if (pickTime) {
        val st = rememberTimePickerState(time.hour, time.minute, true)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = { TextButton(onClick = { time = LocalTime.of(st.hour, st.minute); pickTime = false }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Cancelar") } },
            text = { TimePicker(state = st) }
        )
    }
}

@Composable
fun RemindersScreen(vm: MemoViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val all by vm.reminders.collectAsState()
    var month by remember { mutableStateOf(YearMonth.now()) }
    var selected by remember { mutableStateOf<LocalDate?>(LocalDate.now()) }
    var showAll by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<Reminder?>(null) }
    var creating by remember { mutableStateOf(false) }
    var del by remember { mutableStateOf<Reminder?>(null) }
    val zone = ZoneId.systemDefault()
    fun dateOf(r: Reminder) = Instant.ofEpochMilli(r.triggerAt).atZone(zone).toLocalDate()
    val marked = all.filter { !it.done }.map { dateOf(it) }.toSet()
    val shown = if (showAll || selected == null) all else all.filter { dateOf(it) == selected }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            vm.external = true
            permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Screen("Lembretes", tab = true,
        fab = { FloatingActionButton(onClick = { creating = true }, containerColor = MaterialTheme.colorScheme.primary) { Icon(Icons.Default.Add, "Novo lembrete") } }
    ) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 88.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { MonthGrid(month, selected, marked, { selected = it; showAll = false }, { month = month.minusMonths(1) }, { month = month.plusMonths(1) }) }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (showAll || selected == null) "Todos os lembretes" else "Dia ${selected!!.dayOfMonth}/${selected!!.monthValue}",
                        style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) "Só o dia" else "Ver todos") }
                }
            }
            if (shown.isEmpty()) item { Text("Nenhum lembrete.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(shown, key = { it.id }) { r ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(r.done, { c -> scope.launch { vm.saveReminder(r.copy(done = c)) } })
                        Column(Modifier.weight(1f)) {
                            Text(r.title, style = MaterialTheme.typography.titleSmall,
                                textDecoration = if (r.done) androidx.compose.ui.text.style.TextDecoration.LineThrough else null)
                            Text(fmtDateTime(r.triggerAt), style = MaterialTheme.typography.labelMedium)
                            if (r.note.isNotBlank()) Text(r.note, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { dialog = r }) { Icon(Icons.Default.Edit, "Editar") }
                        IconButton(onClick = { del = r }) { Icon(Icons.Default.Delete, "Cancelar lembrete") }
                    }
                }
            }
            // Banner no fim da lista (acima do respiro do FAB, sem cobrir botões).
            item(key = "ad-reminders") { BannerAd("reminders") }
        }
    }
    if (creating) ReminderDialog(null, selected ?: LocalDate.now(), { scope.launch { vm.saveReminder(it) }; creating = false }, { creating = false })
    dialog?.let { r -> ReminderDialog(r, dateOf(r), { scope.launch { vm.saveReminder(it) }; dialog = null }, { dialog = null }) }
    del?.let { r -> ConfirmDialog("Cancelar lembrete?", "“${r.title}” será removido.", "Remover", { scope.launch { vm.deleteReminder(r) }; del = null }, { del = null }) }
}

// ================= AJUSTES =================

@Composable
fun SettingsScreen(vm: MemoViewModel, nav: NavController) {
    val ctx = LocalContext.current
    val updateScope = rememberCoroutineScope()
    val updateCtrl = rememberUpdateController()
    var updateMsg by remember { mutableStateOf<String?>(null) }
    @Composable
    fun Item(title: String, sub: String, icon: ImageVector, onClick: () -> Unit) =
        ListItem(headlineContent = { Text(title) }, supportingContent = { Text(sub) }, leadingContent = { Icon(icon, null) },
            modifier = Modifier.clickable(onClick = onClick), colors = ListItemDefaults.colors(containerColor = Color.Transparent))

    Screen("Ajustes", tab = true) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState())) {
            Text("Aparência", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(16.dp, 8.dp), color = MaterialTheme.colorScheme.tertiary)
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("system" to "Sistema", "light" to "Claro", "dark" to "Escuro").forEach { (k, l) ->
                    FilterChip(vm.theme == k, { vm.updateTheme(k) }, { Text(l) })
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Item("Pastas", "Organize suas notas", Icons.Default.Folder) { nav.navigate("folders") }
            Item("Pesquisa", "Notas e diário", Icons.Default.Search) { nav.navigate("search") }
            Item("Privacidade e segurança", "PIN, biometria e bloqueio automático", Icons.Default.Lock) { nav.navigate("privacy") }
            Item("Backup e restauração", "Exportar e importar seus dados", Icons.Default.Backup) { nav.navigate("backup") }
            Item("Assistente de IA", "Opcional, com sua própria chave", Icons.Default.AutoAwesome) { nav.navigate("ai") }
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text("Atualizações", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(16.dp, 8.dp), color = MaterialTheme.colorScheme.tertiary)
            Item(
                if (updateCtrl.checking) "Verificando…" else "Verificar atualizações",
                "Versão ${AppConfig.appVersionName} · busca a versão mais recente no GitHub",
                Icons.Default.SystemUpdate
            ) {
                updateCtrl.manualCheck(ctx, updateScope, vm.settings) { updateMsg = it }
            }
            updateMsg?.let {
                Text(it, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Item("Notificações do Android", "Canal e permissões dos lembretes", Icons.Default.Notifications) {
                vm.external = true
                ctx.startActivity(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, ctx.packageName))
            }
            if (Build.VERSION.SDK_INT >= 31) Item("Alarmes exatos", "Permite avisar no minuto certo", Icons.Default.Alarm) {
                vm.external = true
                runCatching { ctx.startActivity(Intent(AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}"))) }
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text("Memo ${AppConfig.appVersionName} · HYO\nSem conta, sem nuvem: seus dados ficam apenas neste aparelho.",
                Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Banner discreto no fim dos Ajustes (tela auxiliar permitida).
            BannerAd("settings", Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
    }
    UpdateDialogs(updateCtrl, vm.settings) { vm.external = true }
}

// ================= PRIVACIDADE =================

@Composable
fun PrivacyScreen(vm: MemoViewModel, nav: NavController) {
    val ctx = LocalContext.current
    val activity = remember { ctx.findActivity() }
    var setPin by remember { mutableStateOf(false) }
    var changePin by remember { mutableStateOf(false) }
    var verifyPinBeforeChange by remember { mutableStateOf(false) }
    var removePin by remember { mutableStateOf(false) }
    var pinError by remember { mutableStateOf<String?>(null) }
    val bioAvail = remember { biometricAvailable(activity) }

    Screen("Privacidade e segurança", onBack = { nav.popBackStack() }) { pad ->
        Column(Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("O banco e os anexos são cifrados no aparelho. A chave fica protegida pelo Android Keystore; o PIN bloqueia a interface, mas não é a chave de cifra. " +
                "Se o app ou os dados do aparelho forem apagados e você não tiver um backup criptografado, as notas podem ser irrecuperáveis.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Publicidade (AdMob): banners aparecem apenas em algumas listas e nos Ajustes — nunca ao ler ou escrever — e são fornecidos pelo Google usando apenas identificadores do aparelho. O conteúdo das suas notas, do diário e dos arquivos nunca é enviado à rede de anúncios. Sem internet, nenhum anúncio carrega e o Memo continua funcionando normalmente offline.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!vm.pinEnabled) {
                Button(onClick = { setPin = true }) { Text("Ativar bloqueio por PIN") }
            } else {
                Text("Bloqueio por PIN ativo", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { verifyPinBeforeChange = true }) { Text("Alterar PIN") }
                    OutlinedButton(onClick = { removePin = true }) { Text("Remover PIN") }
                }
                pinError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Desbloqueio biométrico")
                        if (!bioAvail) Text("Nenhuma biometria forte cadastrada neste aparelho.", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(vm.biometric, { on -> if (on) promptBiometric(activity) { vm.updateBiometric(true) } else vm.updateBiometric(false) }, enabled = bioAvail)
                }
                Text("Bloqueio automático", style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScrollCompat(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "Imediato", 30 to "30 s", 60 to "1 min", 300 to "5 min").forEach { (s, l) ->
                        FilterChip(vm.lockTimeout == s, { vm.updateLockTimeout(s) }, { Text(l) })
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Bloquear capturas de tela")
                    Text("Também oculta o conteúdo na lista de apps recentes.", style = MaterialTheme.typography.bodySmall)
                }
                Switch(vm.secure, { vm.updateSecure(it) })
            }
        }
    }
    if (setPin) PasswordDialog("Criar PIN de 6 a 8 dígitos", true, 6, true, { vm.setPin(it); setPin = false }, { setPin = false })
    if (verifyPinBeforeChange) PasswordDialog("Digite o PIN atual para continuar", false, vm.settings.pinLength, true, {
        if (vm.tryUnlock(it) == null) { verifyPinBeforeChange = false; pinError = null; changePin = true }
        else { verifyPinBeforeChange = false; pinError = "PIN incorreto" }
    }, { verifyPinBeforeChange = false })
    if (changePin) PasswordDialog("Novo PIN de 6 a 8 dígitos", true, 6, true, { vm.setPin(it); changePin = false }, { changePin = false })
    if (removePin) PasswordDialog("Digite o PIN atual", false, vm.settings.pinLength, true, {
        if (vm.tryUnlock(it) == null) { vm.removePin(); pinError = null } else pinError = "PIN incorreto ou aguarde o bloqueio terminar"
        removePin = false
    }, { removePin = false })
}

// ================= BACKUP =================

@Composable
fun BackupScreen(vm: MemoViewModel, nav: NavController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<ByteArray?>(null) }
    var askExportPw by remember { mutableStateOf(false) }
    var importBytes by remember { mutableStateOf<ByteArray?>(null) }
    var importPw by remember { mutableStateOf<String?>(null) }
    var askImportPw by remember { mutableStateOf(false) }
    var askMode by remember { mutableStateOf(false) }
    var confirmReplace by remember { mutableStateOf(false) }
    // Rewarded: exportação criptografada = 2 anúncios; .json sem senha = 1 anúncio.
    // Importar/restaurar NUNCA exige anúncio.
    val backupActivity = remember(ctx) { runCatching { ctx.findActivity() }.getOrNull() }
    var confirmRewarded by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var rewardedBusy by remember { mutableStateOf(false) }
    var rewardedDone by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { if (AdsManager.initialized.value) AdsManager.preloadRewarded(ctx) }
    val stamp = remember { java.text.SimpleDateFormat("yyyyMMdd-HHmm", ptBR).format(java.util.Date()) }
    val maxBackupBytes = 32 * 1024 * 1024

    val encCreate = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val bytes = pendingExport
        if (uri == null || bytes == null) {
            bytes?.fill(0)
            pendingExport = null
            busy = false
            message = if (uri == null) "Exportação cancelada; os dados temporários foram descartados." else message
        } else scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: error("Não foi possível gravar o arquivo.") }.isSuccess }
            bytes.fill(0)
            message = if (ok) "Backup criptografado salvo." else "Falha ao salvar o arquivo."
            pendingExport = null
            busy = false
        }
    }
    val plainCreate = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val bytes = pendingExport
        if (uri == null || bytes == null) {
            bytes?.fill(0)
            pendingExport = null
            busy = false
            if (uri == null) message = "Exportação cancelada; os dados temporários foram descartados."
        } else scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: error("Não foi possível gravar o arquivo.") }.isSuccess }
            bytes.fill(0)
            message = if (ok) "Backup sem criptografia salvo. Guarde o arquivo com cuidado: ele não tem senha." else "Falha ao salvar o arquivo."
            pendingExport = null
            busy = false
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val bytes = withContext(Dispatchers.IO) { runCatching {
                val input = ctx.contentResolver.openInputStream(uri) ?: error("Não foi possível abrir o arquivo.")
                input.use { stream ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= maxBackupBytes) { "O arquivo excede o limite de 32 MB." }
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
            }.getOrNull() }
            if (bytes == null) { message = "Não foi possível ler o arquivo ou ele excede o limite de 32 MB."; return@launch }
            importBytes = bytes; importPw = null
            if (Crypto.isEncrypted(bytes)) askImportPw = true else askMode = true
        }
    }

    fun doRestore(replace: Boolean) {
        val bytes = importBytes ?: return
        busy = true
        scope.launch {
            val r = vm.restoreBackup(bytes, importPw?.toCharArray(), replace)
            message = r.fold({ "Dados restaurados com sucesso." }, { "Falha: ${it.message}" })
            busy = false; importBytes = null; importPw = null
        }
    }

    /** Recompensa completa: libera UMA exportação do tipo escolhido. */
    fun unlockExport(kind: String) {
        rewardedBusy = false
        if (kind == "encrypted") {
            askExportPw = true
        } else {
            busy = true
            scope.launch {
                runCatching { vm.buildBackup(null) }.onSuccess {
                    pendingExport = it; vm.external = true; plainCreate.launch("memo-backup-$stamp.json")
                }.onFailure { message = it.message ?: "Falha ao criar backup."; busy = false }
            }
        }
    }

    fun showNextRewarded(kind: String, needed: Int) {
        val act = backupActivity
        if (act == null) {
            message = "Anúncio indisponível nesta tela. Para não bloquear seu backup, a exportação foi liberada sem anúncio desta vez."
            unlockExport(kind)
            return
        }
        vm.external = true // o anúncio é tela externa: não religa o bloqueio por PIN ao voltar
        AdsManager.showRewarded(act,
            onRewarded = {
                rewardedDone++
                if (rewardedDone >= needed) unlockExport(kind)
                else {
                    message = "Anúncio $rewardedDone de $needed concluído. Carregando o próximo anúncio…"
                    showNextRewarded(kind, needed)
                }
            },
            onUnavailable = { reason ->
                // Sem rede/sem inventário: o backup do usuário nunca fica bloqueado.
                message = "Anúncio indisponível no momento${if (reason.isNotBlank()) " ($reason)" else ""}. Para não bloquear seu backup, a exportação foi liberada sem anúncio desta vez."
                unlockExport(kind)
            },
            onClosedWithoutReward = {
                rewardedBusy = false
                message = "Exportação não liberada: assista ao anúncio até o fim para exportar."
            })
    }

    fun startRewardedExport(kind: String, needed: Int) {
        confirmRewarded = null
        rewardedDone = 0
        rewardedBusy = true
        vm.external = true
        message = if (needed > 1) "Preparando o 1º de $needed anúncios…" else "Preparando o anúncio…"
        showNextRewarded(kind, needed)
    }

    Screen("Backup e restauração", onBack = { nav.popBackStack() }) { pad ->
        Column(Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Backup criptografado", style = MaterialTheme.typography.titleMedium)
            Text("Protegido por senha (AES-256-GCM). Sem a senha não há como recuperar o arquivo — guarde-a com cuidado. Inclui notas, diário, pastas, lembretes e anexos.", style = MaterialTheme.typography.bodySmall)
            Button(onClick = { confirmRewarded = "encrypted" to 2 }, enabled = !busy && !rewardedBusy) { Text("Criar backup criptografado · 2 anúncios") }
            Text("Sem criptografia: arquivo .json legível por qualquer pessoa que o abra — guarde com cuidado.", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { confirmRewarded = "plain" to 1 }, enabled = !busy && !rewardedBusy) { Text("Exportar sem criptografia (.json) · 1 anúncio") }
            HorizontalDivider()
            Text("Importar", style = MaterialTheme.typography.titleMedium)
            Text("Escolha um backup (.memobak) ou uma exportação (.json). Nada é alterado sem a sua confirmação. Importar é sempre gratuito e nunca exige anúncio.", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(enabled = !busy && !rewardedBusy, onClick = { vm.external = true; open.launch(arrayOf("*/*")) }) { Text("Importar arquivo") }
            if (busy || rewardedBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            message?.let { Text(it, color = MaterialTheme.colorScheme.tertiary) }
        }
    }

    confirmRewarded?.let { (kind, needed) ->
        val encrypted = kind == "encrypted"
        AlertDialog(
            onDismissRequest = { confirmRewarded = null },
            title = { Text(if (encrypted) "Exportar backup criptografado" else "Exportar sem criptografia") },
            text = {
                Text(
                    if (encrypted)
                        "Você assistirá a 2 anúncios curtos e, após concluí-los, poderá criar 1 backup protegido por senha. Se fechar um anúncio antes do fim, nada é exportado. A recompensa só vale com a confirmação do anúncio."
                    else
                        "Você assistirá a 1 anúncio curto e, após concluí-lo, poderá exportar 1 arquivo .json sem senha. ATENÇÃO: sem senha, qualquer pessoa com o arquivo pode ler suas notas. Se fechar antes do fim, nada é exportado."
                )
            },
            confirmButton = {
                TextButton(onClick = { startRewardedExport(kind, needed) }) {
                    Text(if (needed == 1) "Assistir ao anúncio" else "Assistir aos anúncios")
                }
            },
            dismissButton = { TextButton(onClick = { confirmRewarded = null }) { Text("Cancelar") } }
        )
    }

    if (askExportPw) PasswordDialog("Senha do backup", true, 6, false, { pw ->
        askExportPw = false; busy = true
        scope.launch {
            runCatching { vm.buildBackup(pw.toCharArray()) }.onSuccess {
                pendingExport = it; vm.external = true; encCreate.launch("memo-backup-$stamp.memobak")
            }.onFailure { message = it.message ?: "Falha ao criar backup."; busy = false }
        }
    }, { askExportPw = false })

    if (askImportPw) PasswordDialog("Senha do backup", false, 1, false, { pw ->
        askImportPw = false; busy = true
        scope.launch {
            val ok = vm.checkBackupPassword(importBytes!!, pw.toCharArray())
            busy = false
            if (ok) { importPw = pw; askMode = true } else { message = "Senha incorreta ou arquivo corrompido."; importBytes = null }
        }
    }, { askImportPw = false; importBytes = null })

    if (askMode) AlertDialog(
        onDismissRequest = { askMode = false; importBytes = null }, title = { Text("Como importar?") },
        text = { Text("Adicionar mantém seus dados atuais e inclui os do arquivo. Substituir apaga tudo o que existe hoje no Memo.") },
        confirmButton = { TextButton(onClick = { askMode = false; doRestore(false) }) { Text("Adicionar") } },
        dismissButton = {
            Row {
                TextButton(onClick = { askMode = false; confirmReplace = true }) { Text("Substituir tudo") }
                TextButton(onClick = { askMode = false; importBytes = null }) { Text("Cancelar") }
            }
        }
    )
    if (confirmReplace) ConfirmDialog("Substituir todos os dados?", "Todas as notas, entradas, pastas, lembretes e anexos atuais serão apagados e trocados pelos do arquivo. Esta ação não pode ser desfeita.",
        "Substituir", { confirmReplace = false; doRestore(true) }, { confirmReplace = false; importBytes = null })
}

// ================= ASSISTENTE DE IA =================

private data class AiChatMessage(
    val id: Long,
    val role: String,
    val text: String,
    val targetNoteId: Long? = null,
    val hasPhoto: Boolean = false
)

@Composable
fun AiScreen(vm: MemoViewModel, nav: NavController, noteIdArg: Long) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val notes by vm.notes.collectAsState()
    val settings = vm.settings
    var provider by remember { mutableStateOf(settings.aiProvider) }
    var model by remember { mutableStateOf(settings.aiModel(provider)) }
    var keyInput by remember { mutableStateOf("") }
    var hasKey by remember { mutableStateOf(settings.apiKey(provider) != null) }
    var selected by remember { mutableStateOf<Note?>(null) }
    var includeNote by remember { mutableStateOf(false) }
    var pickerOpen by remember { mutableStateOf(false) }
    var pendingProvider by remember { mutableStateOf<String?>(null) }
    var photoUri by remember { mutableStateOf<Uri?>(null) }
    var draft by remember { mutableStateOf("") }
    var chat by remember { mutableStateOf(listOf<AiChatMessage>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var confirmSend by remember { mutableStateOf(false) }
    var applyMessage by remember { mutableStateOf<AiChatMessage?>(null) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val providerName = if (provider == "gemini") "Google Gemini" else "OpenAI"
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { photoUri = it }

    LaunchedEffect(noteIdArg, notes) {
        if (noteIdArg > 0 && selected == null) notes.firstOrNull { it.id == noteIdArg }?.let { selected = it }
    }
    LaunchedEffect(chat.size, loading) {
        val last = chat.size + if (loading) 1 else 0
        if (last > 0) listState.animateScrollToItem(last - 1)
    }

    fun send() {
        val question = draft.trim().ifBlank { if (photoUri != null) "Descreva e analise a imagem anexada." else "" }
        if (question.isBlank() || loading) return
        val contextText = if (includeNote) selected?.content else null
        val target = if (includeNote) selected?.id else null
        val fullText = buildString {
            if (!contextText.isNullOrBlank()) append("Contexto da nota selecionada (não altere a nota; apenas responda ao pedido):\n${contextText.take(30000)}\n\n")
            append("Pedido do usuário:\n").append(question)
        }
        val userMessage = AiChatMessage(System.nanoTime(), "user", question, hasPhoto = photoUri != null)
        val history = (chat.map { AiClient.Turn(it.role, it.text) } + AiClient.Turn("user", fullText)).takeLast(12).toMutableList()
        while (history.size > 1 && history.sumOf { it.text.length } > 50000) history.removeAt(0)
        val uri = photoUri
        val sendProvider = provider
        val sendModel = model
        val sendKey = settings.apiKey(provider)
        val system = "Você é o assistente opcional do Memo. Responda em português, seja claro e conciso. O usuário pode pedir sugestões ou texto para notas. Nunca alegue ter alterado ou salvo uma nota: somente o app pode fazê-lo depois de uma confirmação explícita do usuário. Não invente fatos."
        chat = chat + userMessage
        draft = ""
        loading = true
        error = null
        confirmSend = false
        scope.launch {
            if (sendKey == null) {
                chat = chat.filterNot { it.id == userMessage.id }
                error = "Salve uma chave de API para $sendProvider antes de conversar."
                loading = false
                return@launch
            }
            val image = try {
                uri?.let {
                    withContext(Dispatchers.IO) {
                        val input = ctx.contentResolver.openInputStream(it) ?: error("Não foi possível ler a imagem.")
                        input.use { stream ->
                            val output = java.io.ByteArrayOutputStream()
                            val buffer = ByteArray(8192)
                            var total = 0
                            while (true) {
                                val n = stream.read(buffer)
                                if (n < 0) break
                                total += n
                                require(total <= 5 * 1024 * 1024) { "A imagem deve ter no máximo 5 MB." }
                                output.write(buffer, 0, n)
                            }
                            output.toByteArray()
                        }
                    }
                }
            } catch (e: Exception) {
                chat = chat.filterNot { it.id == userMessage.id }
                error = e.message ?: "Não foi possível ler a imagem."
                loading = false
                return@launch
            }
            val mime = uri?.let { ctx.contentResolver.getType(it) }
            AiClient.ask(sendProvider, sendKey, sendModel, system, history, image, mime)
                .onSuccess { response ->
                    chat = chat + AiChatMessage(System.nanoTime(), "assistant", response, target)
                    photoUri = null
                }
                .onFailure {
                    chat = chat.filterNot { item -> item.id == userMessage.id }
                    error = it.message ?: "Não foi possível consultar a IA."
                }
            loading = false
        }
    }

    Screen("Chat com IA", onBack = { nav.popBackStack() }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Cloud, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("IA externa ao Memo. Mensagens, contexto de nota e fotos escolhidos por você vão pela internet ao provedor selecionado; não são processados localmente pela HYO.", style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(8.dp))
            Card {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(provider == "gemini", { if (provider != "gemini") pendingProvider = "gemini" }, { Text("Gemini") })
                        FilterChip(provider == "openai", { if (provider != "openai") pendingProvider = "openai" }, { Text("OpenAI") })
                    }
                    OutlinedTextField(model, { model = it; settings.setAiModel(provider, it) }, label = { Text("Modelo") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(keyInput, { keyInput = it }, label = { Text(if (hasKey) "Nova chave de $providerName (opcional)" else "Chave de $providerName") },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = keyInput.isNotBlank(), onClick = { settings.setApiKey(provider, keyInput); keyInput = ""; hasKey = true }) { Text("Salvar chave neste aparelho") }
                        if (hasKey) OutlinedButton(onClick = { settings.setApiKey(provider, null); hasKey = false }) { Text("Remover") }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { pickerOpen = true }) { Text(selected?.title?.ifBlank { "Sem título" } ?: "Escolher nota") }
                Checkbox(includeNote, { includeNote = it && selected != null }, enabled = selected != null)
                Text("Incluir conteúdo da nota", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { chat = emptyList(); error = null }) { Text("Limpar") }
            }
            if (includeNote && selected != null) Text("O conteúdo completo de “${selected?.title?.ifBlank { "Sem título" }}” será enviado nesta solicitação. Mensagens do chat podem continuar no histórico enviado até você limpar a conversa.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, contentPadding = PaddingValues(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (chat.isEmpty()) item { Text("Comece uma conversa. Você escolhe o que enviar e confirma cada envio.", modifier = Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(chat, key = { it.id }) { msg ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (msg.role == "user") Arrangement.End else Arrangement.Start) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(0.9f),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
                            color = if (msg.role == "user") MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (msg.role == "assistant") Text("Assistente", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                androidx.compose.foundation.text.selection.SelectionContainer { Text(msg.text) }
                                if (msg.hasPhoto) Text("Foto anexada", style = MaterialTheme.typography.labelSmall)
                                if (msg.role == "assistant" && msg.targetNoteId != null) {
                                    OutlinedButton(onClick = { applyMessage = msg }) { Text("Aplicar à nota selecionada…") }
                                }
                            }
                        }
                    }
                }
                if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (photoUri != null) Row(verticalAlignment = Alignment.CenterVertically) {
                AssistChip(onClick = { photoUri = null }, label = { Text("Foto anexada · toque para remover") }, leadingIcon = { Icon(Icons.Default.Image, null) })
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(onClick = { vm.external = true; photoPicker.launch("image/*") }, enabled = !loading) {
                    Icon(Icons.Default.AddPhotoAlternate, contentDescription = "Anexar foto")
                }
                OutlinedTextField(draft, { draft = it.take(10000) }, modifier = Modifier.weight(1f), label = { Text("Mensagem") }, minLines = 1, maxLines = 4, enabled = !loading)
                Button(onClick = { confirmSend = true }, enabled = !loading && hasKey && (draft.isNotBlank() || photoUri != null)) { Text("Enviar") }
            }
        }
    }

    pendingProvider?.let { next -> AlertDialog(
        onDismissRequest = { pendingProvider = null }, title = { Text("Trocar provedor?") },
        text = { Text("A conversa atual será apagada para que o histórico não seja enviado acidentalmente a outro provedor. As chaves são separadas por serviço.") },
        confirmButton = { TextButton(onClick = {
            provider = next; settings.aiProvider = next; model = settings.aiModel(next)
            hasKey = settings.apiKey(next) != null; keyInput = ""; chat = emptyList(); error = null; pendingProvider = null
        }) { Text("Trocar e limpar conversa") } },
        dismissButton = { TextButton(onClick = { pendingProvider = null }) { Text("Cancelar") } }
    ) }
    if (pickerOpen) AlertDialog(
        onDismissRequest = { pickerOpen = false }, title = { Text("Escolher nota") },
        text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            notes.forEach { note -> TextButton(onClick = { selected = note; pickerOpen = false }) {
                Text(note.title.ifBlank { "Sem título" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } }
            if (notes.isEmpty()) Text("Você ainda não tem notas.")
        } },
        confirmButton = { TextButton(onClick = { selected = null; includeNote = false; pickerOpen = false }) { Text("Nenhuma") } },
        dismissButton = { TextButton(onClick = { pickerOpen = false }) { Text("Cancelar") } }
    )
    if (confirmSend) AlertDialog(
        onDismissRequest = { confirmSend = false }, title = { Text("Enviar para $providerName?") },
        text = { Text(buildString {
            append("A mensagem e até 12 turnos recentes do chat serão enviados pela internet ao provedor $providerName (modelo $model), usando sua chave. ")
            if (includeNote && selected != null) append("O conteúdo da nota “${selected?.title?.ifBlank { "Sem título" }}” também será enviado nesta solicitação. ")
            if (photoUri != null) append("A foto selecionada (máximo 5 MB) será enviada junto. ")
            append("O provedor aplica sua própria política de privacidade. O Memo não executa essa IA localmente nem envia seus dados à HYO.")
        }) },
        confirmButton = { TextButton(onClick = { send() }) { Text("Enviar agora") } },
        dismissButton = { TextButton(onClick = { confirmSend = false }) { Text("Cancelar") } }
    )
    applyMessage?.let { msg ->
        val target = notes.firstOrNull { it.id == msg.targetNoteId }
        ConfirmDialog(
            "Aplicar resposta à nota?",
            if (target == null) "A nota não está mais disponível." else "O conteúdo da nota “${target.title.ifBlank { "Sem título" }}” será substituído pela resposta. O texto atual será salvo no histórico. A IA não altera a nota até você confirmar aqui.",
            "Aplicar e substituir",
            { if (target != null) scope.launch { vm.replaceContent(target.id, msg.text) }; applyMessage = null },
            { applyMessage = null }
        )
    }
}
