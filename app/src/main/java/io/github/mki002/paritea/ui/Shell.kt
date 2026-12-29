package io.github.mki002.paritea.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mki002.paritea.AppState
import io.github.mki002.paritea.Sheet
import io.github.mki002.paritea.Tab
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

@Composable
fun AppUi(app: AppState) = Themed(app.theme) {
    Box(Modifier.fillMaxSize().background(pal.bg)) {
        if (app.adding) Setup(app) else if (app.signingIn) PictureSignIn(app) else Home(app)
        Toast(app)
    }
}

@Composable
private fun Home(app: AppState) {
    val tabs = app.tabs
    val pager = rememberPagerState(tabs.indexOf(app.tab).coerceAtLeast(0)) { app.tabs.size }
    val scope = rememberCoroutineScope()
    val scrolls = List(Tab.entries.size) { rememberScrollState() }
    val dockerList = rememberLazyListState()

    // A tab can disappear while it is open, for example Docker when the array stops.
    LaunchedEffect(tabs) {
        if (app.tab !in tabs) app.tab = Tab.MAIN
        pager.scrollToPage(tabs.indexOf(app.tab))
    }
    LaunchedEffect(app.tab) {
        val i = tabs.indexOf(app.tab)
        if (i >= 0 && i != pager.targetPage) pager.animateScrollToPage(i, animationSpec = spring(.9f, 380f))
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { i -> app.tabs.getOrNull(i)?.let { app.tab = it } }
    }
    // Right after a web sign-in: fetch the pictures only the web interface has, then forget the session.
    val session = app.webSession
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val known = app.live.containers != null && (app.live.vms != null || "vms" in app.live.problems)
    LaunchedEffect(session, app.server?.id, known) {
        val s = app.server
        if (session == null || s == null || !known) return@LaunchedEffect
        val n = IconLoader.fetchSignedIn(context, s, session, app.live.containers.orEmpty(), app.live.vms.orEmpty())
        endWebSession()
        app.webSession = null
        if (n > 0) app.say("$n pictures loaded")
    }
    BackHandler(app.tab != Tab.DASH && app.sheet == null) { app.tab = Tab.DASH }

    Column(Modifier.fillMaxSize()) {
        Header(app)
        app.live.offline?.let { Offline(it, app::retry) }
        HorizontalPager(pager, Modifier.weight(1f).consumeWindowInsets(WindowInsets.navigationBars).imePadding(), beyondViewportPageCount = 1, key = { tabs.getOrNull(it)?.name ?: it }) { i ->
            when (tabs.getOrNull(i)) {
                Tab.DASH -> DashboardPage(app, scrolls[0])
                Tab.MAIN -> MainPage(app, scrolls[1])
                Tab.SHARES -> SharesPage(app, scrolls[2])
                Tab.DOCKER -> DockerPage(app, dockerList)
                Tab.VMS -> VmsPage(app, scrolls[4])
                Tab.MORE -> MorePage(app, scrolls[5])
                null -> Unit
            }
        }
        TabBar(tabs, app.tab, { pager.currentPage + pager.currentPageOffsetFraction }) { t ->
            if (t == app.tab) scope.launch { if (t == Tab.DOCKER) dockerList.animateScrollToItem(0) else scrolls[t.ordinal].animateScrollTo(0) }
            else app.tab = t
        }
    }
    Sheets(app)
}

@Composable
private fun Header(app: AppState) = Column {
    val live = app.live
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(start = 16.dp, end = 6.dp),
        Arrangement.SpaceBetween, Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f, false).tap("Switch server") { app.sheet = Sheet.Servers }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                T(app.server?.name ?: "Paritea", Modifier.weight(1f, false), 18.sp, bold = 700, lines = 1)
                Line(Icons.DOWN, 11f, 11.dp, pal.ink, Modifier.offset(y = 3.dp))
            }
            val o = live.overview
            val sub = when {
                o != null -> listOfNotNull("Unraid ${o.version}", uptime(o.bootEpochMs, System.currentTimeMillis())).joinToString(", ")
                live.offline != null -> "Not connected"
                else -> "Connecting"
            }
            T(sub, size = 13.sp, color = pal.mute, lines = 1)
        }
        val n = live.notes?.unread ?: 0
        Box(Modifier.size(48.dp).tap { app.sheet = Sheet.Notes }.semantics { contentDescription = if (n == 0) "Notifications" else "Notifications, $n unread" }, Alignment.Center) {
            Line(Icons.BELL, 24f, 23.dp, pal.ink, stroke = 1.9f)
            androidx.compose.animation.AnimatedVisibility(n > 0, Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 4.dp), enter = scaleIn(spring(.45f, 500f)), exit = scaleOut()) {
                Box(Modifier.heightIn(min = 18.dp).widthIn(min = 18.dp).clip(CircleShape).background(Color(0xFFC94A00)).padding(horizontal = 4.dp), Alignment.Center) {
                    T(if (n > 99) "99+" else "$n", size = 11.sp, color = Color.White, bold = 700, align = TextAlign.Center)
                }
            }
        }
    }
    Rule()
}

@Composable
private fun Offline(text: String, retry: () -> Unit) = Row(
    Modifier.fillMaxWidth().background(pal.card).padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    T(text, Modifier.weight(1f), 14.sp, pal.red, 600)
    GradientButton("Retry", onClick = retry)
}

@Composable
private fun TabBar(tabs: List<Tab>, current: Tab, position: () -> Float, onPick: (Tab) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(BarBrush).navigationBarsPadding().height(62.dp).padding(horizontal = 4.dp)
            .drawBehind {
                val w = size.width / tabs.size
                val m = 1.5f.dp.toPx()
                drawRoundRect(Color(0x42000000), Offset(position() * w + m, 5.dp.toPx()), Size(w - 2 * m, size.height - 10.dp.toPx()), CornerRadius(10.dp.toPx()))
            },
    ) {
        tabs.forEach { t ->
            key(t) {
                val on = t == current
                val y = hop(on)
                Column(
                    Modifier.weight(1f).fillMaxHeight().tap(squish = false) { onPick(t) }.semantics { selected = on },
                    Arrangement.spacedBy(2.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
                ) {
                    val icon = when (t) {
                        Tab.DASH -> Icons.DASH; Tab.MAIN -> Icons.MAIN; Tab.SHARES -> Icons.SHARES
                        Tab.DOCKER -> Icons.DOCKER; Tab.VMS -> Icons.VMS; Tab.MORE -> Icons.MORE
                    }
                    Line(icon, 22f, 22.dp, Color.White, Modifier.graphicsLayer { translationY = if (on) y * density else 0f }, 1.9f)
                    // Six labels have to fit side by side, so they do not grow with the phone's text size.
                    val fixed = with(androidx.compose.ui.platform.LocalDensity.current) { (if (tabs.size > 5) 10.5f else 11.5f).dp.toSp() }
                    T(t.label, size = fixed, color = Color.White, bold = 600, lines = 1)
                }
            }
        }
    }
}

@Composable
private fun BoxScope.Toast(app: AppState) {
    val text = app.toast
    var last by remember { mutableStateOf("") }
    if (text != null) last = text
    // With a sheet open the message sits at the top, so it never covers the buttons.
    val top = app.sheet != null || app.adding
    AnimatedVisibility(
        text != null,
        Modifier.align(if (top) Alignment.TopCenter else Alignment.BottomCenter).then(if (top) Modifier.statusBarsPadding().padding(12.dp) else Modifier.navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 74.dp)),
        enter = fadeIn(tween(180)) + slideInVertically(spring(.6f, 500f)) { if (top) -it / 2 else it / 2 }, exit = fadeOut(tween(180)),
    ) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(pal.ink).padding(horizontal = 16.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
            T(last, color = pal.bg, bold = 600)
        }
    }
}
