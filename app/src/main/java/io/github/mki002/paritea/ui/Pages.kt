package io.github.mki002.paritea.ui

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import io.github.mki002.paritea.AppState
import io.github.mki002.paritea.Sheet
import io.github.mki002.paritea.Tab
import io.github.mki002.paritea.data.*

private val Gap = 10.dp

@Composable
private fun Page(scroll: ScrollState, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(12.dp), Arrangement.spacedBy(Gap), content = content)

@Composable
private fun Split(left: String, right: String, rightColor: Color = pal.mute, rightBold: Int = 400) =
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        T(left, Modifier.alignByBaseline(), 16.sp, bold = 700)
        T(right, Modifier.alignByBaseline().padding(start = 10.dp).weight(1f), 14.sp, rightColor, rightBold, androidx.compose.ui.text.style.TextAlign.End, lines = 1)
    }

// ---------- Dashboard ----------

@Composable
fun DashboardPage(app: AppState, scroll: ScrollState = rememberScrollState()) = Page(scroll) {
    val live = app.live
    val a = live.array
    Tile(Modifier.tap { app.tab = Tab.MAIN }) {
        val color = when { a == null -> pal.mute; a.started -> pal.green; else -> pal.red }
        Split("Array", app.busy[AppState.ARRAY] ?: a?.let { arrayWord(it.state) } ?: "loading", color, 600)
        val percent = if (a != null && a.totalKb > 0) (a.usedKb * 100 / a.totalKb).toInt() else 0
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            T(if (a == null || !a.started) "Not mounted".takeIf { a != null } ?: " " else "${size(a.usedKb)} used", Modifier.alignByBaseline(), 26.sp, bold = 700)
            if (a != null && a.started) T("of ${size(a.totalKb)}", Modifier.alignByBaseline(), color = pal.mute)
        }
        Bar(percent / 100f, usage(percent))
        T(parityLine(a, live.lastParity), size = 14.sp, color = pal.mute)
        val sick = a?.let { it.parities + it.disks + it.caches }.orEmpty().filter { it.errors > 0 || bad(it.status) }
        if (sick.isNotEmpty()) T("Look at ${sick.joinToString { nice(it.name) }}: errors reported", size = 14.sp, color = pal.red, bold = 600)
    }
    val m = live.metrics
    Tile(gap = 12.dp) {
        Split("Processor", listOfNotNull(live.overview?.cpu?.let(::shortCpu)?.takeIf { it.isNotBlank() }, live.cpuTemp?.let { "$it °C" }).joinToString(", "))
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            T(m?.let { "%.0f %%".format(it.cpu) } ?: "–", Modifier.widthIn(min = 66.dp), 26.sp, bold = 700)
            Cores(m?.cores, live.overview?.threads ?: 8, Modifier.weight(1f))
        }
    }
    Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(Gap)) {
        Tile(Modifier.weight(1f).fillMaxHeight(), 8.dp) {
            T("Memory", size = 16.sp, bold = 700)
            T(m?.let { "%.0f %%".format(it.memPercent) } ?: "–", size = 22.sp, bold = 700)
            Bar((m?.memPercent ?: 0.0).toFloat() / 100f, usage(m?.memPercent?.toInt() ?: 0))
            T(m?.let { "${gib(it.memUsed)} of ${gib(it.memTotal)} GB" } ?: " ", size = 13.sp, color = pal.mute)
        }
        if (m == null || m.net != null) Tile(Modifier.weight(1f).fillMaxHeight(), 8.dp) {
            T("Network", size = 16.sp, bold = 700)
            NetLine("Inbound", m?.net?.inBytes)
            NetLine("Outbound", m?.net?.outBytes)
            T(m?.net?.let { "Mbit/s, ${it.name}" } ?: " ", size = 13.sp, color = pal.mute)
        }
    }
    val cts = live.containers
    if (a?.started != false && Tab.DOCKER in app.tabs && !cts.isNullOrEmpty()) Tile {
        Split("Docker Containers", dockerSum(cts))
        val server = app.server
        cts.chunked(6).forEach { row ->
            Row {
                row.forEach { c ->
                    Box(
                        Modifier.weight(1f).height(48.dp).tap { app.sheet = Sheet.Docker(c.name) }
                            .semantics { contentDescription = "${c.name}, ${stateWord(c.state)}" + if (c.update == true) ", update ready" else "" },
                        Alignment.Center,
                    ) { if (server != null) ContainerIcon(server, c, 38.dp, dot = c.update == true, busy = c.key in app.busy) }
                }
                repeat(6 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    val vms = live.vms
    if (Tab.VMS in app.tabs && !vms.isNullOrEmpty()) Tile(Modifier.tap { app.tab = Tab.VMS }) {
        Split("Virtual Machines", "${vms.count { it.state != Run.OFF }} started, ${vms.count { it.state == Run.OFF }} stopped")
    }
    live.ups.orEmpty().forEach { u ->
        Tile {
            val fine = u.status.contains("ONLINE", true)
            Split("UPS", u.status.lowercase().replaceFirstChar(Char::uppercase), if (fine) pal.green else pal.red, 600)
            T("Battery ${u.charge} %, ${u.runtimeSec / 60} minutes left, load ${u.load} %", size = 14.sp, color = pal.mute)
        }
    }
}

@Composable
private fun NetLine(name: String, bytes: Double?) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
    T(name, Modifier.alignByBaseline(), 13.sp, pal.mute)
    T(bytes?.let(::mbit) ?: "–", Modifier.alignByBaseline(), bold = 700)
}

@Composable
private fun Cores(cores: List<Double>?, guess: Int, modifier: Modifier) {
    // Big processors: pair neighbours up until the bars are wide enough to read.
    var bars = cores ?: List(guess) { 0.0 }
    while (bars.size > 16) bars = bars.chunked(2) { it.average() }
    Row(modifier.height(48.dp), Arrangement.spacedBy(if (bars.size > 8) 3.dp else 5.dp)) {
        bars.forEach { v ->
            val h by androidx.compose.animation.core.animateFloatAsState(
                (v / 100).toFloat().coerceIn(.03f, 1f),
                androidx.compose.animation.core.spring(.62f, 60f), label = "core",
            )
            Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(pal.track), Alignment.BottomCenter) {
                Box(Modifier.fillMaxWidth().fillMaxHeight(h.coerceIn(0f, 1f)).background(usage(v.toInt())))
            }
        }
    }
}

private fun shortCpu(s: String) = s.replace("(R)", "").replace("(TM)", "").replace(Regex("(?i)\\bintel\\b|\\bamd\\b|\\bcore\\b|\\bcpu\\b|\\bprocessor\\b|\\d+th gen|\\w+-core|®|™"), "")
    .replace(Regex("@.*"), "").replace(Regex("\\s+"), " ").trim()

private fun arrayWord(s: String) = when (s) {
    "STARTED" -> "Started"
    "STOPPED" -> "Stopped"
    else -> s.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase)
}

private fun parityLine(a: ArrayInfo?, last: ParityRun?): String = when {
    a == null -> " "
    a.parity.running -> (if (a.parity.paused) "Parity check paused" else "Parity check running") + ", ${a.parity.percent} %"
    a.parities.isEmpty() -> "No parity disk"
    last?.epochMs != null -> lastCheck(last)
    else -> "No parity check yet"
}

private fun lastCheck(r: ParityRun): String {
    val end = when (r.status) { "CANCELLED" -> "cancelled"; "FAILED" -> "failed"; else -> if (r.errors == 1) "1 error" else "${count(r.errors.toLong())} errors" }
    return "Last check ${date(r.epochMs!!)}, $end"
}

fun dockerSum(l: List<Container>) = "${l.count { it.state != Run.OFF }} started, ${l.count { it.state == Run.OFF }} stopped"
fun stateWord(r: Run) = when (r) { Run.ON -> "started"; Run.PAUSED -> "paused"; Run.OFF -> "stopped" }

// ---------- Main ----------

fun nice(name: String): String = name.replace(Regex("(\\D)(\\d+)$"), "$1 $2").replaceFirstChar(Char::uppercase)
fun bad(status: String) = status in setOf("DISK_NP_MISSING", "DISK_INVALID", "DISK_WRONG", "DISK_DSBL", "DISK_NP_DSBL", "DISK_DSBL_NEW")
private fun health(s: String) = when (s) {
    "DISK_OK" -> "OK"
    "DISK_NEW" -> "New"
    "DISK_NP_MISSING" -> "Missing"
    "DISK_INVALID" -> "Invalid"
    "DISK_WRONG" -> "Wrong disk"
    "DISK_DSBL", "DISK_NP_DSBL", "DISK_DSBL_NEW" -> "Disabled"
    else -> "Not present"
}

@Composable
fun MainPage(app: AppState, scroll: ScrollState = rememberScrollState()) = Page(scroll) {
    val a = app.live.array
    if (a == null) { Quiet("Loading"); return@Page }
    var open by rememberSaveable(app.server?.id) { mutableStateOf<String?>(null) }
    a.groups.forEach { g ->
        Heading(g.title)
        Column(Modifier.fillMaxWidth().card()) {
            g.disks.forEachIndexed { i, d ->
                if (i > 0) Rule()
                DiskRow(d, open == d.id) { open = if (open == d.id) null else d.id }
            }
        }
    }
    Heading("Array Operation")
    Tile(gap = 12.dp) {
        val working = app.busy[AppState.ARRAY]
        if (a.started && a.parities.isNotEmpty()) ParityBox(app, a)
        val text = working ?: if (a.started) "Hold to stop array" else "Hold to start array"
        HoldButton(text, working == null) {
            when {
                a.started -> app.setArray(false)
                a.encrypted -> app.sheet = Sheet.Passphrase
                else -> app.setArray(true)
            }
        }
    }
}

@Composable
fun Rule() = Box(Modifier.fillMaxWidth().height(1.dp).background(pal.line))

@Composable
private fun DiskRow(d: Disk, open: Boolean, onTap: () -> Unit) = Column {
    Row(
        Modifier.fillMaxWidth().tap(squish = false, onClick = onTap).heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        val color = if (bad(d.status) || d.errors > 0) pal.red else if (d.awake) pal.green else pal.idle
        val angle = spin(d.kind == DiskKind.HDD && d.awake)
        Line(
            when (d.kind) { DiskKind.HDD -> Icons.HDD; DiskKind.SSD -> Icons.SSD; DiskKind.USB -> Icons.USB },
            24f, 24.dp, color, Modifier.graphicsLayer { rotationZ = angle },
        )
        Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                T(nice(d.name), Modifier.weight(1f), bold = 600, lines = 1)
                val hot = (d.temp ?: 0) >= if (d.kind == DiskKind.HDD) 45 else 60
                T(if (bad(d.status)) health(d.status) else if (d.temp != null) "${d.temp} °C" else if (d.kind == DiskKind.USB) "" else if (d.awake) "" else "standby",
                    color = if (hot || bad(d.status)) pal.red else pal.mute)
            }
            val p = d.usedPercent
            if (p != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Bar(p / 100f, usage(p, d.warning ?: 85, d.critical ?: 90), Modifier.weight(1f), 8.dp)
                T("${size(d.freeKb ?: 0)} free", size = 13.sp, color = pal.mute)
            } else T(size(d.sizeKb), size = 13.sp, color = pal.mute)
        }
    }
    AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Facts(
            listOf(
                "Size" to size(d.sizeKb), "Used" to (d.usedPercent?.let { "$it %" } ?: "–"), "Errors" to count(d.errors),
                "Reads" to count(d.reads), "Writes" to count(d.writes), "Status" to health(d.status),
            ), 3, Modifier.padding(start = 50.dp, end = 14.dp, top = 2.dp, bottom = 14.dp),
        )
    }
}

@Composable
private fun ParityBox(app: AppState, a: ArrayInfo) {
    val busy = AppState.PARITY in app.busy
    val p = a.parity
    if (p.running) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                T(if (p.paused) "Parity check paused" else "Parity check", bold = 600)
                T("${p.percent} %")
            }
            Bar(maxOf(p.percent / 100f, .015f), Brand)
            val speed = p.speedMb?.takeIf { it > 0 && !p.paused }
            if (speed != null) {
                val kb = a.parities.maxOf { it.sizeKb } * (100 - p.percent) / 100
                T("%.0f MB/s, ".format(speed) + left((kb / 1000 / speed).toLong()), size = 14.sp, color = pal.mute)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GradientButton(if (p.paused) "Resume" else "Pause", Modifier.weight(1f), !busy) { app.parity(if (p.paused) ParityAction.RESUME else ParityAction.PAUSE) }
            GradientButton("Cancel", Modifier.weight(1f), !busy) { app.parity(ParityAction.CANCEL) }
        }
    } else {
        var correct by rememberSaveable { mutableStateOf(true) }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                T("Parity check", bold = 600)
                T(app.live.lastParity?.takeIf { it.epochMs != null }?.let(::lastCheck) ?: "No check yet", size = 14.sp, color = pal.mute)
            }
            GradientButton("Check", Modifier.widthIn(min = 96.dp), !busy) { app.parity(ParityAction.START, correct) }
        }
        CheckRow("Write corrections to parity", correct) { correct = it }
    }
}

// ---------- Shares ----------

@Composable
fun SharesPage(app: AppState, scroll: ScrollState = rememberScrollState()) = Page(scroll) {
    val list = app.live.shares
    if (app.live.array?.started == false) { Quiet("Shares are available once the array is started."); return@Page }
    if (list == null) { Quiet(app.live.problems["shares"] ?: "Loading"); return@Page }
    if (list.isEmpty()) { Quiet("No shares yet."); return@Page }
    var open by rememberSaveable(app.server?.id) { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().card()) {
        list.forEachIndexed { i, s ->
            if (i > 0) Rule()
            Row(
                Modifier.fillMaxWidth().tap(squish = false) { open = if (open == s.id) null else s.id }.heightIn(min = 60.dp)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Line(Icons.FOLDER, 24f, 24.dp, pal.orange)
                Column(Modifier.weight(1f)) {
                    T(s.name, bold = 600, lines = 1)
                    if (s.comment.isNotBlank()) T(s.comment, size = 14.sp, color = pal.mute, lines = 1)
                }
                T(size(s.usedKb), bold = 600)
            }
            AnimatedVisibility(open == s.id, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Facts(
                    // Unraid's API only tells this much about where a share lives.
                    listOfNotNull(
                        "Free" to size(s.freeKb),
                        if (s.cached) "New files" to "Pool, then array" else null,
                        if (s.include.isNotEmpty()) "Disks" to s.include.joinToString { nice(it) } else null,
                    ),
                    2, Modifier.padding(start = 50.dp, end = 14.dp, top = 2.dp, bottom = 14.dp),
                )
            }
        }
    }
}

// ---------- Docker ----------

@Composable
fun DockerPage(app: AppState, state: LazyListState) {
    val all = app.live.containers
    if (all == null) { Quiet(app.live.problems["docker"] ?: "Loading"); return }
    var query by rememberSaveable(app.server?.id) { mutableStateOf("") }
    val found = all.filter { it.name.contains(query.trim(), ignoreCase = true) }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(
            Modifier.padding(top = 12.dp).fillMaxWidth().height(46.dp).card().padding(horizontal = 14.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            Line(Icons.SEARCH, 18f, 17.dp, pal.ink)
            Box(Modifier.weight(1f), Alignment.CenterStart) {
                if (query.isEmpty()) T("Search containers", color = pal.mute)
                BasicTextField(
                    query, { query = it }, Modifier.fillMaxWidth().testTag("search"), singleLine = true,
                    textStyle = Body.copy(color = pal.ink), cursorBrush = SolidColor(pal.orange),
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, false, imeAction = ImeAction.Search),
                )
            }
            if (query.isNotEmpty()) Box(Modifier.size(40.dp).offset(10.dp).tap("Clear search") { query = "" }, Alignment.Center) { Line(Icons.CROSS, 20f, 16.dp, pal.mute) }
        }
        val updates = all.count { it.update == true }
        Row(Modifier.fillMaxWidth().padding(start = 4.dp).heightIn(min = 60.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            T(dockerSum(all), Modifier.weight(1f), color = pal.mute)
            if (updates > 0) GradientButton("Update all ($updates)", enabled = all.none { it.update == true && it.key in app.busy }) { app.updateAll() }
        }
        if (found.isEmpty()) T("No container with that name.", Modifier.fillMaxWidth().padding(20.dp), color = pal.mute, align = androidx.compose.ui.text.style.TextAlign.Center)
        else LazyColumn(Modifier.weight(1f, false).padding(bottom = 12.dp).card(), state) {
            itemsIndexed(found, key = { _, c -> c.name }) { i, c ->
                Column(Modifier.animateItem()) {
                    if (i > 0) Rule()
                    ContainerRow(app, c)
                }
            }
        }
    }
}

@Composable
private fun ContainerRow(app: AppState, c: Container) = Row(
    Modifier.fillMaxWidth().tap(squish = false) { app.sheet = Sheet.Docker(c.name) }.heightIn(min = 58.dp).padding(horizontal = 14.dp, vertical = 8.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    val busy = app.busy[c.key]
    app.server?.let { ContainerIcon(it, c, 36.dp, busy = busy != null) }
    Column(Modifier.weight(1f)) {
        T(c.name, bold = 600, lines = 1)
        StateLine(c.state, busy ?: stateWord(c.state))
    }
    if (c.update != null) T(if (c.update) "update ready" else "up-to-date", size = 13.sp, color = if (c.update) pal.orange else pal.mute, bold = if (c.update) 600 else 400)
}

@Composable
private fun StateLine(r: Run, text: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    val (mark, color) = when (r) { Run.ON -> Icons.ON_MARK to pal.green; Run.PAUSED -> Icons.PAUSE_MARK to pal.orange; Run.OFF -> Icons.OFF_MARK to pal.red }
    Line(mark, 10f, 10.dp, color, fill = true)
    T(text, size = 14.sp, color = pal.mute, lines = 1)
}

// ---------- VMs ----------

@Composable
fun VmsPage(app: AppState, scroll: ScrollState = rememberScrollState()) = Page(scroll) {
    val list = app.live.vms.orEmpty()
    Column(Modifier.fillMaxWidth().card()) {
        list.forEachIndexed { i, v ->
            if (i > 0) Rule()
            Row(
                Modifier.fillMaxWidth().tap(squish = false) { app.sheet = Sheet.Vm(v.id) }.heightIn(min = 62.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                app.server?.let { VmIcon(it, v, 36.dp, v.id in app.busy) }
                Column(Modifier.weight(1f)) { T(v.name, bold = 600, lines = 1); StateLine(v.state, app.busy[v.id] ?: stateWord(v.state)) }
                Line(Icons.NEXT, 13f, 13.dp, pal.mute)
            }
        }
    }
}

// ---------- More ----------

@Composable
fun MorePage(app: AppState, scroll: ScrollState = rememberScrollState()) = Page(scroll) {
    val context = LocalContext.current
    val live = app.live
    val missing by produceState(0, live.containers, live.vms, IconLoader.version) {
        val s = app.server ?: return@produceState
        value = live.containers.orEmpty().count { IconLoader.lacks(context.applicationContext, s, IconLoader.keyOf(s, it), it.icon) } +
            live.vms.orEmpty().count { IconLoader.lacks(context.applicationContext, s, IconLoader.keyOf(s, it), null) }
    }
    val rows = listOf<Triple<String, String, () -> Unit>>(
        Triple("Plugins", live.plugins?.let { "${it.size} installed" } ?: live.problems["plugins"] ?: "Loading") { app.sheet = Sheet.Plugins },
        Triple("System log", "Latest lines") { app.sheet = Sheet.Log(null, "System log") },
        Triple("System information", live.overview?.let { "Unraid ${it.version}, API ${it.api}" } ?: "Loading") { app.sheet = Sheet.System },
        Triple("Pictures", when { app.webSession != null -> "Loading"; missing == 0 -> "All containers and VMs have one"; else -> "$missing missing. Sign in once to load them" }) {
            if (app.server?.demo == true) app.say("The demo server has no pictures") else app.signingIn = true
        },
        Triple("Appearance", when (app.theme) { "black" -> "Black"; "white" -> "White"; else -> "Follows the phone" }) {
            app.setAppTheme(when (app.theme) { "auto" -> "black"; "black" -> "white"; else -> "auto" })
        },
        Triple("Open web interface", "For everything else") {
            val s = app.server
            if (s == null || s.demo) app.say("The demo server has no web interface") else context.open(s.url) { app.say("No browser found") }
        },
    )
    Column(Modifier.fillMaxWidth().card()) {
        rows.forEachIndexed { i, (title, sub, go) ->
            if (i > 0) Rule()
            Row(
                Modifier.fillMaxWidth().tap(squish = false, onClick = go).heightIn(min = 62.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) { T(title, bold = 600); T(sub, size = 14.sp, color = pal.mute, lines = 2) }
                Line(Icons.NEXT, 13f, 13.dp, pal.mute)
            }
        }
    }
}

fun android.content.Context.open(url: String, failed: () -> Unit) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: android.content.ActivityNotFoundException) {
        failed()
    }
}
