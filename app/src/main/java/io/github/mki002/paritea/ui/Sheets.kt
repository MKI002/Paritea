package io.github.mki002.paritea.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mki002.paritea.AppState
import io.github.mki002.paritea.Sheet
import io.github.mki002.paritea.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun Sheets(app: AppState) {
    val wanted = app.sheet
    var shown by remember { mutableStateOf<Sheet?>(null) }
    // 0 is open, 1 is hidden below the edge.
    val slide = remember { Animatable(1f) }
    LaunchedEffect(wanted) {
        if (wanted != null) { shown = wanted; slide.animateTo(0f, spring(.85f, 420f)) }
        else { slide.animateTo(1f, tween(180)); shown = null }
    }
    val sheet = shown ?: return
    var height by remember { mutableIntStateOf(1) }
    val scope = rememberCoroutineScope()
    fun close() { app.sheet = null }
    BackHandler(wanted != null) { close() }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - slide.value.coerceIn(0f, 1f) }.background(Color(0x99000000)).tap("Close", squish = false) { close() })
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().statusBarsPadding().padding(top = 40.dp)
                .onSizeChanged { height = it.height.coerceAtLeast(1) }
                .graphicsLayer { translationY = slide.value.coerceAtLeast(0f) * height }
                .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)).background(pal.card)
                .tap(squish = false) { }
                .draggable(
                    rememberDraggableState { dy -> scope.launch { slide.snapTo((slide.value + dy / height).coerceAtLeast(0f)) } }, Orientation.Vertical,
                    onDragStopped = { v -> if (slide.value > .3f || v > 1800) close() else slide.animateTo(0f, spring(.7f, 420f)) },
                )
                .semantics { paneTitle = "Menu" }
                .navigationBarsPadding().imePadding(),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp).size(36.dp, 4.dp).clip(CircleShape).background(pal.line))
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 20.dp), Arrangement.spacedBy(12.dp)) {
                when (sheet) {
                    is Sheet.Docker -> DockerSheet(app, sheet.name)
                    is Sheet.Vm -> VmSheet(app, sheet.id)
                    is Sheet.Log -> LogSheet(app, sheet)
                    Sheet.Notes -> NotesSheet(app)
                    Sheet.Plugins -> ListSheet("Plugins", app.live.plugins?.map { it.replace('.', ' ').replace('-', ' ').split(' ').joinToString(" ") { w -> w.replaceFirstChar(Char::uppercase) } to it })
                    Sheet.System -> SystemSheet(app)
                    Sheet.Servers -> ServersSheet(app)
                    Sheet.Passphrase -> PassphraseSheet(app)
                }
            }
        }
    }
}

@Composable
private fun Title(text: String) = T(text, size = 20.sp, bold = 700)

private class Act(val name: String, val icon: String, val go: () -> Unit)

@Composable
private fun Actions(list: List<Act>, columns: Int, enabled: Boolean) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    list.chunked(columns).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { a ->
                Column(
                    Modifier.weight(1f).graphicsLayer { alpha = if (enabled) 1f else .45f }.tap(enabled = enabled, onClick = a.go).height(68.dp).clip(RoundedCornerShape(8.dp)).background(pal.bg),
                    Arrangement.spacedBy(5.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
                ) { Line(a.icon, 20f, 20.dp, pal.orange); T(a.name, size = 14.sp, bold = 600, lines = 1) }
            }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun DockerSheet(app: AppState, name: String) {
    val c = app.live.containers?.find { it.name == name }
    if (c == null) { Quiet("This container is gone."); return }
    val context = LocalContext.current
    val busy = app.busy[c.key]
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        app.server?.let { ContainerIcon(it, c, 46.dp, busy = busy != null) }
        Column(Modifier.weight(1f)) {
            T(c.name, size = 20.sp, bold = 700, lines = 1)
            T(busy ?: c.status.ifBlank { stateWord(c.state) }, size = 14.sp, color = pal.mute, lines = 1)
        }
    }
    val web = c.webUi
    Actions(
        buildList {
            if (c.state == Run.OFF) add(Act("Start", Icons.PLAY) { app.docker(c, DockerAction.START) })
            else {
                if (web != null) add(Act("WebUI", Icons.WEB) {
                    if (app.server?.demo == true) app.say("Opens ${c.name} on a real server") else context.open(web) { app.say("No browser found") }
                })
                add(Act("Stop", Icons.STOP) { app.docker(c, DockerAction.STOP) })
                add(if (c.state == Run.PAUSED) Act("Resume", Icons.PLAY) { app.docker(c, DockerAction.RESUME) } else Act("Pause", Icons.PAUSE) { app.docker(c, DockerAction.PAUSE) })
                add(Act("Restart", Icons.RESTART) { app.docker(c, DockerAction.RESTART) })
            }
            add(Act("Logs", Icons.LOGS) { app.sheet = Sheet.Log(c.id, "Log of ${c.name}") })
            if (c.update == true) add(Act("Update", Icons.UPDATE) { app.docker(c, DockerAction.UPDATE) })
        },
        3, busy == null,
    )
    CheckRow("Autostart", c.autoStart, enabled = busy == null, boxFirst = false) { app.autoStart(c, it) }
}

@Composable
private fun VmSheet(app: AppState, id: String) {
    val v = app.live.vms?.find { it.id == id }
    if (v == null) { Quiet("This VM is gone."); return }
    val busy = app.busy[v.id]
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        app.server?.let { VmIcon(it, v, 46.dp, busy != null) }
        Column(Modifier.weight(1f)) { T(v.name, size = 20.sp, bold = 700, lines = 1); T(busy ?: stateWord(v.state), size = 14.sp, color = pal.mute) }
    }
    Actions(
        if (v.state == Run.OFF) listOf(Act("Start", Icons.PLAY) { app.vm(v, VmAction.START) })
        else listOf(
            Act("Stop", Icons.STOP) { app.vm(v, VmAction.STOP) },
            if (v.state == Run.PAUSED) Act("Resume", Icons.PLAY) { app.vm(v, VmAction.RESUME) } else Act("Pause", Icons.PAUSE) { app.vm(v, VmAction.PAUSE) },
            Act("Restart", Icons.RESTART) { app.vm(v, VmAction.RESTART) },
            Act("Force stop", Icons.CROSS) { app.vm(v, VmAction.FORCE_STOP) },
        ),
        2, busy == null,
    )
}

@Composable
private fun LogSheet(app: AppState, sheet: Sheet.Log) {
    var lines by remember(sheet) { mutableStateOf<List<String>?>(null) }
    var problem by remember(sheet) { mutableStateOf<String?>(null) }
    LaunchedEffect(sheet) {
        while (true) {
            try { lines = app.log(sheet.container); problem = null }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { problem = Connect.explain(e) }
            delay(3_000)
        }
    }
    val list = rememberLazyListState()
    val all = lines.orEmpty()
    // Follow new lines only while the end is in view, so reading older lines is not interrupted.
    val atEnd by remember { derivedStateOf { !list.canScrollForward } }
    var placed by remember(sheet) { mutableStateOf(false) }
    LaunchedEffect(all.size, all.lastOrNull()) { if (all.isNotEmpty() && (atEnd || !placed)) { list.scrollToItem(all.lastIndex); placed = true } }
    Title(sheet.title)
    Box(Modifier.fillMaxWidth().heightIn(min = 250.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF151414))) {
        val shownText = problem?.takeIf { lines == null } ?: if (lines == null) "Loading" else if (all.all(String::isBlank)) "The log is empty." else null
        if (shownText != null) T(shownText, Modifier.padding(12.dp), 12.sp, Color(0xFFDADADA), style = Body.copy(fontFamily = Mono))
        else SelectionContainer {
            LazyColumn(Modifier.fillMaxWidth(), list, contentPadding = PaddingValues(12.dp)) {
                items(all) { T(clean(it), size = 12.sp, color = Color(0xFFDADADA), style = Body.copy(fontFamily = Mono)) }
            }
        }
    }
}

private val ANSI = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]")
fun clean(line: String) = line.replace(ANSI, "").replace("\r", "")

@Composable
private fun NotesSheet(app: AppState) {
    val n = app.live.notes
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Title("Notifications")
        if ((n?.unread ?: 0) > 0) GradientButton("Archive all", enabled = AppState.NOTES !in app.busy) { app.archiveAll() }
    }
    if (n == null || n.list.isEmpty()) { Quiet(if (n == null) app.live.problems["notes"] ?: "Loading" else "No unread notifications."); return }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        n.list.forEach {
            Rule()
            Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 11.dp), Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1f)) {
                    T(it.title, bold = 600, color = when (it.importance) { "ALERT" -> pal.red; "WARNING" -> pal.orange; else -> pal.ink })
                    if (it.text.isNotBlank()) T(it.text, size = 14.sp, color = pal.mute)
                }
                T(it.time, Modifier.widthIn(max = 110.dp), 13.sp, pal.mute, align = androidx.compose.ui.text.style.TextAlign.End)
            }
        }
    }
}


@Composable
private fun ListSheet(title: String, rows: List<Pair<String, String>>?) {
    Title(title)
    if (rows.isNullOrEmpty()) { Quiet(if (rows == null) "Loading" else "Nothing here."); return }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        rows.forEach { (a, b) ->
            Rule()
            Column(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 11.dp)) { T(a, bold = 600); T(b, size = 14.sp, color = pal.mute) }
        }
    }
}

@Composable
private fun SystemSheet(app: AppState) {
    val o = app.live.overview
    ListSheet("System information", o?.let {
        listOf(
            "Processor" to it.cpu + (it.threads?.let { t -> ", $t threads" } ?: ""), "Memory" to (app.live.metrics?.let { m -> "${gib(m.memTotal)} GB" } ?: ""),
            "Mainboard" to it.board, "Unraid" to it.version, "Kernel" to it.kernel, "API" to it.api,
        ).filter { r -> r.second.isNotBlank() }
    })
}

@Composable
private fun ServersSheet(app: AppState) {
    var asking by remember { mutableStateOf<String?>(null) }
    Title("Servers")
    Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
        app.servers.forEach { s ->
            val here = s.id == app.server?.id
            Row(
                Modifier.fillMaxWidth().tap { app.pick(s); app.sheet = null }.heightIn(min = 64.dp).clip(RoundedCornerShape(8.dp)).background(pal.bg)
                    .then(if (here) Modifier.border(2.dp, Brand, RoundedCornerShape(8.dp)) else Modifier).padding(start = 16.dp, end = 6.dp),
                Arrangement.SpaceBetween, Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    T(s.name, size = 16.sp, bold = 700, lines = 1)
                    T(if (s.demo) "Made-up data" else s.url.substringAfter("://"), size = 14.sp, color = pal.mute, lines = 1)
                }
                if (asking == s.id) GradientButton("Remove") { asking = null; app.remove(s) }
                else Box(Modifier.size(48.dp).tap { asking = s.id }.semantics { contentDescription = "Remove ${s.name}" }, Alignment.Center) { Line(Icons.CROSS, 20f, 17.dp, pal.mute) }
            }
        }
        GradientButton("Add server", Modifier.fillMaxWidth()) { app.sheet = null; app.adding = true }
    }
}

@Composable
private fun PassphraseSheet(app: AppState) {
    var pass by remember { mutableStateOf("") }
    fun go() { val p = pass; pass = ""; app.sheet = null; app.setArray(true, p) }
    Title("Start encrypted array")
    T("Enter the passphrase of your disks. It is sent to your server and not saved.", color = pal.mute)
    Field(pass, "Passphrase", secret = true, tag = "pass", onDone = { if (pass.isNotEmpty()) go() }) { pass = it }
    GradientButton("Start array", Modifier.fillMaxWidth(), pass.isNotEmpty()) { go() }
}

@Composable
fun Field(value: String, hint: String, secret: Boolean = false, tag: String, onDone: () -> Unit, onChange: (String) -> Unit) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(CardShape).background(pal.bg).border(1.dp, pal.line, CardShape).padding(horizontal = 14.dp, vertical = 10.dp),
        Alignment.CenterStart,
    ) {
        if (value.isEmpty()) T(hint, color = pal.mute)
        BasicTextField(
            value, onChange, Modifier.fillMaxWidth().testTag(tag), singleLine = true, textStyle = Body.copy(color = pal.ink),
            cursorBrush = SolidColor(pal.orange),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, false, if (secret) KeyboardType.Password else KeyboardType.Uri, ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { onDone() }),
        )
    }
}
