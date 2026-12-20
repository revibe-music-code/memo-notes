@file:OptIn(ExperimentalMaterial3Api::class)

package com.hyo.memo.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation.NavController
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.hyo.memo.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

// ---------------- Formatação (Markdown simples, salvo como texto) ----------------

private val boldRx = Regex("\\*\\*(.+?)\\*\\*")
private val italicRx = Regex("(?<!\\*)\\*(?!\\*)(.+?)(?<!\\*)\\*(?!\\*)")
private val linkRx = Regex("\\[(.+?)\\]\\((.+?)\\)")
private val checkRx = Regex("^(\\s*)- \\[( |x|X)\\] (.*)$")
private val inlineRx = Regex("\\*\\*(.+?)\\*\\*|\\*(.+?)\\*|\\[(.+?)\\]\\((.+?)\\)")

private class MdTransformation(val link: Color, val dim: Color) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val t = text.text
        val styled = buildAnnotatedString {
            append(t)
            var pos = 0
            for (line in t.split("\n")) {
                val end = pos + line.length
                when {
                    line.startsWith("## ") -> addStyle(SpanStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold), pos, end)
                    line.startsWith("# ") -> addStyle(SpanStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold), pos, end)
                    Regex("^\\s*- \\[[xX]\\] ").containsMatchIn(line) ->
                        addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = dim), pos, end)
                }
                boldRx.findAll(line).forEach { addStyle(SpanStyle(fontWeight = FontWeight.Bold), pos + it.range.first, pos + it.range.last + 1) }
                italicRx.findAll(line).forEach { addStyle(SpanStyle(fontStyle = FontStyle.Italic), pos + it.range.first, pos + it.range.last + 1) }
                linkRx.findAll(line).forEach {
                    addStyle(SpanStyle(color = link, textDecoration = TextDecoration.Underline), pos + it.range.first, pos + it.range.last + 1)
                }
                pos = end + 1
            }
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }
}

private fun wrap(v: TextFieldValue, m: String): TextFieldValue {
    val s = v.selection.min; val e = v.selection.max; val t = v.text
    return if (s == e) TextFieldValue(t.substring(0, s) + m + m + t.substring(e), TextRange(s + m.length))
    else TextFieldValue(t.substring(0, s) + m + t.substring(s, e) + m + t.substring(e), TextRange(e + 2 * m.length))
}

private fun prefixLine(v: TextFieldValue, p: String): TextFieldValue {
    val s = v.selection.min; val t = v.text
    val ls = t.lastIndexOf('\n', s - 1) + 1
    return if (t.substring(ls).startsWith(p))
        TextFieldValue(t.removeRange(ls, ls + p.length), TextRange((s - p.length).coerceAtLeast(ls)))
    else TextFieldValue(t.substring(0, ls) + p + t.substring(ls), TextRange(s + p.length))
}

@Composable
private fun inlineText(s: String): AnnotatedString {
    val link = MaterialTheme.colorScheme.tertiary
    return buildAnnotatedString {
        var last = 0
        inlineRx.findAll(s).forEach { m ->
            append(s.substring(last, m.range.first))
            when {
                m.groups[1] != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(m.groupValues[1]) }
                m.groups[2] != null -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(m.groupValues[2]) }
                else -> {
                    val u = m.groupValues[4].trim().let { if (it.startsWith("http") || it.startsWith("mailto:")) it else "https://$it" }
                    withLink(LinkAnnotation.Url(u, TextLinkStyles(SpanStyle(color = link, textDecoration = TextDecoration.Underline)))) {
                        append(m.groupValues[3])
                    }
                }
            }
            last = m.range.last + 1
        }
        append(s.substring(last))
    }
}

@Composable
private fun MarkdownPreview(text: String, onChange: (String) -> Unit) {
    val lines = text.split("\n")
    Column(Modifier.fillMaxWidth().heightIn(min = 200.dp)) {
        lines.forEachIndexed { i, l ->
            val chk = checkRx.matchEntire(l)
            when {
                chk != null -> {
                    val done = chk.groupValues[2] != " "
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = done, onCheckedChange = { c ->
                            val nl = l.replaceFirst(Regex("\\[( |x|X)\\]"), if (c) "[x]" else "[ ]")
                            onChange(lines.toMutableList().also { it[i] = nl }.joinToString("\n"))
                        })
                        Text(
                            inlineText(chk.groupValues[3]),
                            textDecoration = if (done) TextDecoration.LineThrough else null,
                            color = if (done) MaterialTheme.colorScheme.outline else Color.Unspecified
                        )
                    }
                }
                l.startsWith("## ") -> Text(inlineText(l.drop(3)), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
                l.startsWith("# ") -> Text(inlineText(l.drop(2)), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 8.dp))
                l.startsWith("- ") -> Text(AnnotatedString("•  ") + inlineText(l.drop(2)))
                l.isBlank() -> Spacer(Modifier.height(10.dp))
                else -> Text(inlineText(l))
            }
        }
    }
}

@Composable
fun RichEditorBody(body: TextFieldValue, onBody: (TextFieldValue) -> Unit, preview: Boolean, placeholder: String) {
    val cs = MaterialTheme.colorScheme
    var linkDialog by remember { mutableStateOf(false) }
    if (!preview) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onBody(prefixLine(body, "# ")) }) { Text("Título") }
            TextButton(onClick = { onBody(prefixLine(body, "## ")) }) { Text("Subtítulo") }
            IconButton(onClick = { onBody(wrap(body, "**")) }) { Icon(Icons.Default.FormatBold, "Negrito") }
            IconButton(onClick = { onBody(wrap(body, "*")) }) { Icon(Icons.Default.FormatItalic, "Itálico") }
            IconButton(onClick = { onBody(prefixLine(body, "- ")) }) { Icon(Icons.Default.FormatListBulleted, "Lista") }
            IconButton(onClick = { onBody(prefixLine(body, "- [ ] ")) }) { Icon(Icons.Default.CheckBox, "Checklist") }
            IconButton(onClick = { linkDialog = true }) { Icon(Icons.Default.Link, "Link") }
        }
        BasicTextField(
            value = body, onValueChange = onBody,
            modifier = Modifier.fillMaxWidth().heightIn(min = 280.dp),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onBackground),
            cursorBrush = SolidColor(cs.onBackground),
            visualTransformation = remember(cs.tertiary, cs.outline) { MdTransformation(cs.tertiary, cs.outline) },
            decorationBox = { inner ->
                Box {
                    if (body.text.isEmpty()) Text(placeholder, color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                    inner()
                }
            }
        )
    } else MarkdownPreview(body.text) { onBody(TextFieldValue(it, TextRange(it.length))) }

    if (linkDialog) {
        val sel = body.text.substring(body.selection.min, body.selection.max)
        var label by remember { mutableStateOf(sel.ifBlank { "texto" }) }
        var url by remember { mutableStateOf("https://") }
        AlertDialog(
            onDismissRequest = { linkDialog = false }, title = { Text("Inserir link") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(label, { label = it }, label = { Text("Texto") }, singleLine = true)
                    OutlinedTextField(url, { url = it }, label = { Text("Endereço") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val md = "[$label]($url)"
                    val s = body.selection.min; val e = body.selection.max
                    onBody(TextFieldValue(body.text.substring(0, s) + md + body.text.substring(e), TextRange(s + md.length)))
                    linkDialog = false
                }) { Text("Inserir") }
            },
            dismissButton = { TextButton(onClick = { linkDialog = false }) { Text("Cancelar") } }
        )
    }
}

// ---------------- Anexos ----------------

@Composable
fun AttachmentsBar(vm: MemoViewModel, type: String, ownerId: Long, ensureId: suspend () -> Long) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val flow = remember(type, ownerId) { if (ownerId == 0L) flowOf(emptyList()) else vm.attachments(type, ownerId) }
    val list by flow.collectAsState(initial = emptyList())
    var toDelete by remember { mutableStateOf<Attachment?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var previewBytes by remember { mutableStateOf<Map<Long, ByteArray>>(emptyMap()) }

    LaunchedEffect(list) {
        previewBytes = withContext(Dispatchers.IO) {
            list.filter { it.mime.startsWith("image/") }.mapNotNull { a ->
                runCatching { a.id to AttachStore.previewBytes(ctx, a) }.getOrNull()
            }.toMap()
        }
    }

    fun add(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            val oid = ensureId()
            if (!vm.addAttachment(type, oid, uri)) error = "Não foi possível anexar o arquivo."
        }
    }
    val imgPick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { add(it) }
    val filePick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { add(it) }

    Column(Modifier.padding(top = 12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.external = true; imgPick.launch("image/*") }) {
                Icon(Icons.Default.AddPhotoAlternate, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Imagem")
            }
            OutlinedButton(onClick = { vm.external = true; filePick.launch(arrayOf("*/*")) }) {
                Icon(Icons.Default.AttachFile, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Anexo")
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (list.isNotEmpty()) Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            list.forEach { a ->
                Card(onClick = {
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { AttachStore.temporaryOpenFile(ctx, a) } }
                            .onSuccess { file ->
                                runCatching {
                                    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
                                    vm.external = true
                                    ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, a.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ file.delete() }, 2 * 60 * 1000L)
                                }.onFailure { file.delete(); error = "Não foi possível abrir o anexo." }
                            }
                            .onFailure { error = "Não foi possível decifrar o anexo." }
                    }
                }) {
                    Column(Modifier.width(112.dp)) {
                        val preview = previewBytes[a.id]
                        if (a.mime.startsWith("image/") && preview != null) AsyncImage(
                            model = ImageRequest.Builder(ctx).data(preview)
                                .memoryCachePolicy(CachePolicy.DISABLED).diskCachePolicy(CachePolicy.DISABLED).build(),
                            contentDescription = a.name, contentScale = ContentScale.Crop, modifier = Modifier.size(112.dp)
                        ) else Box(Modifier.size(112.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.AttachFile, null, Modifier.size(36.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.weight(1f).padding(start = 8.dp))
                            IconButton(onClick = { toDelete = a }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Default.Close, "Remover", Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
    toDelete?.let { a ->
        ConfirmDialog("Remover anexo?", "“${a.name}” será apagado do aparelho.", "Remover",
            { scope.launch { vm.removeAttachment(a) }; toDelete = null }, { toDelete = null })
    }
}

// ---------------- Tela de nota ----------------

@Composable
fun EditorScreen(vm: MemoViewModel, nav: NavController, id: Long) {
    val scope = rememberCoroutineScope()
    val folders by vm.folders.collectAsState()
    var noteId by remember { mutableLongStateOf(id) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf(TextFieldValue("")) }
    var folderId by remember { mutableStateOf<Long?>(null) }
    var fav by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(id == 0L) }
    var status by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf(false) }
    var rev by remember { mutableIntStateOf(0) }
    var deleted by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var folderMenu by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val lock = remember { Mutex() }

    LaunchedEffect(id) {
        if (id != 0L) vm.getNote(id)?.let {
            title = it.title; body = TextFieldValue(it.content); folderId = it.folderId; fav = it.favorite
        }
        loaded = true
    }

    suspend fun persist(force: Boolean = false): Long = lock.withLock {
        if (deleted) return@withLock noteId
        val blank = title.isBlank() && body.text.isBlank()
        if (noteId == 0L && blank && !force) return@withLock 0L
        status = "Salvando…"
        noteId = vm.saveNote(Note(id = noteId, title = title, content = body.text, folderId = folderId, favorite = fav))
        status = "Salvo ✓"
        noteId
    }

    LaunchedEffect(rev) {
        if (rev == 0 || !loaded) return@LaunchedEffect
        delay(600)
        persist()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (rev > 0) scope.launch { persist() } }
    DisposableEffect(Unit) { onDispose { if (rev > 0) vm.launch { persist() } } }

    Screen(
        title = "", onBack = { nav.popBackStack() },
        actions = {
            Text(status, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            IconButton(onClick = { preview = !preview }) {
                Icon(if (preview) Icons.Default.Edit else Icons.Default.Visibility, if (preview) "Editar" else "Visualizar")
            }
            IconButton(onClick = { fav = !fav; rev++ }) {
                Icon(if (fav) Icons.Default.Star else Icons.Default.StarBorder, "Favoritar")
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Mais") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text("Histórico de alterações") }, onClick = {
                        menu = false
                        scope.launch { if (persist() != 0L) history = true }
                    })
                    DropdownMenuItem(text = { Text("Enviar à IA…") }, onClick = {
                        menu = false
                        scope.launch { val nid = persist(force = true); nav.navigate("ai?noteId=$nid") }
                    })
                    DropdownMenuItem(text = { Text("Excluir nota") }, onClick = { menu = false; confirmDelete = true })
                }
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()).imePadding()) {
            BasicTextField(
                value = title, onValueChange = { title = it; rev++ },
                textStyle = MaterialTheme.typography.headlineMedium.copy(color = MaterialTheme.colorScheme.onBackground),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.onBackground),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    Box {
                        if (title.isEmpty()) Text("Título", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.outline)
                        inner()
                    }
                }
            )
            Box(Modifier.padding(vertical = 8.dp)) {
                AssistChip(
                    onClick = { folderMenu = true },
                    label = { Text(folders.firstOrNull { it.id == folderId }?.name ?: "Sem pasta") },
                    leadingIcon = { Icon(Icons.Default.Folder, null, Modifier.size(18.dp)) }
                )
                DropdownMenu(folderMenu, { folderMenu = false }) {
                    DropdownMenuItem(text = { Text("Sem pasta") }, onClick = { folderId = null; rev++; folderMenu = false })
                    folders.forEach { f ->
                        DropdownMenuItem(text = { Text(f.name) }, onClick = { folderId = f.id; rev++; folderMenu = false })
                    }
                }
            }
            RichEditorBody(body, { body = it; rev++ }, preview, "Escreva sua nota…")
            AttachmentsBar(vm, "note", noteId) { persist(force = true) }
            Spacer(Modifier.height(32.dp))
        }
    }

    if (confirmDelete) ConfirmDialog("Excluir nota?", "A nota, o histórico e os anexos serão apagados.", "Excluir", {
        confirmDelete = false
        scope.launch {
            lock.withLock { deleted = true }
            if (noteId != 0L) vm.deleteNote(noteId)
            nav.popBackStack()
        }
    }, { confirmDelete = false })

    if (history) {
        val versions by remember(noteId) { vm.versions(noteId) }.collectAsState(initial = emptyList())
        AlertDialog(
            onDismissRequest = { history = false }, title = { Text("Histórico") },
            text = {
                if (versions.isEmpty()) Text("Ainda não há versões anteriores.")
                else Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    versions.forEach { v ->
                        Column(Modifier.padding(vertical = 6.dp)) {
                            Text(fmtDateTime(v.savedAt), style = MaterialTheme.typography.labelLarge)
                            Text(snippet(v.content), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = {
                                title = v.title; body = TextFieldValue(v.content); rev++; history = false
                            }) { Text("Restaurar esta versão") }
                        }
                        HorizontalDivider()
                    }
                }
            },
            confirmButton = { TextButton(onClick = { history = false }) { Text("Fechar") } }
        )
    }
}

// ---------------- Tela de entrada do diário ----------------

@Composable
fun DiaryEditScreen(vm: MemoViewModel, nav: NavController, id: Long) {
    val scope = rememberCoroutineScope()
    var entryId by remember { mutableLongStateOf(id) }
    var date by remember { mutableLongStateOf(startOfDay(System.currentTimeMillis())) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf(TextFieldValue("")) }
    var loaded by remember { mutableStateOf(id == 0L) }
    var status by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf(false) }
    var rev by remember { mutableIntStateOf(0) }
    var deleted by remember { mutableStateOf(false) }
    var showDate by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val lock = remember { Mutex() }

    LaunchedEffect(id) {
        if (id != 0L) vm.getDiary(id)?.let { date = it.date; title = it.title; body = TextFieldValue(it.content) }
        loaded = true
    }

    suspend fun persist(force: Boolean = false): Long = lock.withLock {
        if (deleted) return@withLock entryId
        val blank = title.isBlank() && body.text.isBlank()
        if (entryId == 0L && blank && !force) return@withLock 0L
        status = "Salvando…"
        entryId = vm.saveDiary(DiaryEntry(id = entryId, date = date, title = title, content = body.text))
        status = "Salvo ✓"
        entryId
    }

    LaunchedEffect(rev) {
        if (rev == 0 || !loaded) return@LaunchedEffect
        delay(600); persist()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (rev > 0) scope.launch { persist() } }
    DisposableEffect(Unit) { onDispose { if (rev > 0) vm.launch { persist() } } }

    Screen(
        title = "Diário", onBack = { nav.popBackStack() },
        actions = {
            Text(status, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            IconButton(onClick = { preview = !preview }) {
                Icon(if (preview) Icons.Default.Edit else Icons.Default.Visibility, "Visualizar")
            }
            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Excluir") }
        }
    ) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()).imePadding()) {
            OutlinedButton(onClick = { showDate = true }) {
                Icon(Icons.Default.CalendarMonth, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(fmtDate(date))
            }
            BasicTextField(
                value = title, onValueChange = { title = it; rev++ },
                textStyle = MaterialTheme.typography.headlineSmall.copy(color = MaterialTheme.colorScheme.onBackground),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.onBackground),
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                decorationBox = { inner ->
                    Box {
                        if (title.isEmpty()) Text("Título (opcional)", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.outline)
                        inner()
                    }
                }
            )
            RichEditorBody(body, { body = it; rev++ }, preview, "Como foi o seu dia?")
            AttachmentsBar(vm, "diary", entryId) { persist(force = true) }
            Spacer(Modifier.height(32.dp))
        }
    }

    if (showDate) {
        val st = rememberDatePickerState(initialSelectedDateMillis = Instant.ofEpochMilli(date).atZone(ZoneId.systemDefault())
            .toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = {
                TextButton(onClick = {
                    st.selectedDateMillis?.let {
                        date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                            .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                        rev++
                    }
                    showDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showDate = false }) { Text("Cancelar") } }
        ) { DatePicker(st) }
    }

    if (confirmDelete) ConfirmDialog("Excluir entrada?", "A entrada e seus anexos serão apagados.", "Excluir", {
        confirmDelete = false
        scope.launch {
            lock.withLock { deleted = true }
            if (entryId != 0L) vm.deleteDiary(entryId)
            nav.popBackStack()
        }
    }, { confirmDelete = false })
}
