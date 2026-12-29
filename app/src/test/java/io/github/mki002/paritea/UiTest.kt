package io.github.mki002.paritea

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import io.github.mki002.paritea.data.*
import io.github.mki002.paritea.ui.AppUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

private object PlainVault : Vault { override fun seal(plain: String) = plain.reversed(); override fun open(sealed: String) = sealed.reversed() }

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h720dp-xhdpi")
class UiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var app: AppState
    private var prefix = ""

    @Before fun reset() {
        Mock.set("""{"array":"STARTED","check":null,"paused":false,"seen":[],"calls":[],"timeoutUpdates":false,"offline":false}""")
        ApplicationProvider.getApplicationContext<android.content.Context>().getSharedPreferences("servers", 0).edit().clear().commit()
    }
    @After fun stop() = scope.cancel()

    private fun open(theme: String = "black", fill: (ServerStore) -> Unit) {
        val store = ServerStore(ApplicationProvider.getApplicationContext(), PlainVault)
        store.theme = theme
        fill(store)
        app = AppState(store, scope) { s -> if (s.demo) DemoBackend() else UnraidBackend(GraphQl(s.url, store.key(s.id).orEmpty(), Connect.client(s.certPin))) }
        ui.setContent { AppUi(app) }
        app.show(true)
        pump(1500)
    }
    private fun mock(theme: String = "black", url: String = MOCK) = open(theme) { it.save(Server("m", "Tower", url), "good_key") }

    /** Lets network answers arrive and time pass. */
    private fun pump(ms: Long = 600) {
        val steps = ms / 50
        repeat(steps.toInt()) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); ui.mainClock.advanceTimeBy(50); Thread.sleep(12) }
        ui.waitForIdle()
    }
    private fun until(what: String, ms: Long = 15000, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!ok()) { if (System.currentTimeMillis() > end) { shot("FAILED"); fail("never happened: $what") }; pump(100) }
        pump(400)
    }
    private fun sees(text: String) = ui.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun shot(name: String) {
        if (ui.mainClock.autoAdvance) ui.waitForIdle()
        val v = ui.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        ui.runOnUiThread { v.draw(Canvas(b)) }
        File(System.getProperty("shots")!!).apply { mkdirs() }.resolve("$prefix$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun tab(name: String) { ui.onNode(hasText(name) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)).performClick(); pump(900) }
    private fun tap(text: String) { ui.onNode(hasText(text, ignoreCase = true) and hasClickAction()).performClick(); pump() }

    /** The button has a new text by now, so look for that one. */
    private fun letGo() = ui.onNodeWithTag("hold").performTouchInput { up() }

    @Test fun everyScreen() {
        prefix = "dark-"
        mock()
        until("data") { sees("Virtual Machines") && sees("UPS") }
        assertEquals(Tab.entries.toList(), app.tabs)
        shot("1dash")
        ui.onNodeWithText("Virtual Machines").performScrollTo(); shot("1dash-b")
        tab("Main"); ui.onNodeWithText("Disk 2").performClick(); pump(); assertTrue(sees("Writes")); shot("2main")
        ui.onNodeWithText("HOLD TO STOP ARRAY").performScrollTo(); shot("2main-b")
        tab("Shares"); until("shares") { sees("media") }; ui.onNodeWithText("isos").performClick(); pump(); assertTrue(sees("Disk 1, Disk 3")); shot("3shares")
        tab("Docker"); shot("4docker")
        ui.onNodeWithText("mealie").performClick(); pump(); shot("4docker-menu")
        tap("Logs"); until("log") { sees("[info] line") }; shot("4docker-log"); app.sheet = null; pump()
        ui.onNodeWithTag("search").performTextInput("je"); pump(); assertTrue(sees("jellyfin")); assertFalse(sees("redis"))
        tab("VMs"); shot("5vms"); ui.onNodeWithText("Windows 11").performClick(); pump(); shot("5vms-menu"); app.sheet = null; pump()
        tab("More"); until("plugins") { sees("3 installed") }; shot("6more")
        ui.onNodeWithText("Plugins").performClick(); pump(); shot("6plugins"); app.sheet = null; pump()
        ui.onNodeWithText("System log").performClick(); until("syslog") { sees("line 300") }; shot("6syslog"); app.sheet = null; pump()
        ui.onNodeWithText("System information").performClick(); pump(); shot("6system"); app.sheet = null; pump()
        ui.onNodeWithContentDescription("Notifications, 3 unread").performClick(); pump(); shot("7notes")
        tap("Archive all"); until("archived") { sees("No unread notifications") }; app.sheet = null; pump()
        ui.onNodeWithText("Tower").performClick(); pump(); shot("8servers")
        assertEquals("[]", Mock.state().getJSONArray("seen").toString())
    }

    @Test fun commandsFromTheScreens() {
        mock()
        until("data") { sees("Virtual Machines") }
        tab("Docker")
        ui.onNodeWithText("redis").performClick(); pump()
        assertFalse("no address, no WebUI button", sees("WebUI"))
        tap("Stop"); until("stopped") { app.live.containers!!.first { it.name == "redis" }.state == Run.OFF }
        until("start button") { sees("Start") }
        tap("Start"); until("started") { app.live.containers!!.first { it.name == "redis" }.state == Run.ON }
        app.sheet = null; pump()
        // The server in front gives up after a minute on big images. The app keeps waiting for the update.
        Mock.set("""{"timeoutUpdates":true}""")
        tap("Update all (1)")
        until("updated", 30000) { app.live.containers!!.none { it.update == true } && app.busy.isEmpty() }
        assertFalse(sees("Update all"))
        tab("Main")
        ui.onNodeWithText("Write corrections to parity").performScrollTo().performClick()
        tap("Check"); until("running") { app.live.array!!.parity.running }; shot("check")
        assertTrue(Mock.state().getJSONArray("calls").toString().contains("correct: false"))
        tap("Pause"); until("paused") { sees("Parity check paused") }
        tap("Cancel"); until("cancelled") { !app.live.array!!.parity.running }
    }

    @Test fun arrayNeedsALongHoldAndThePassphrase() {
        mock()
        until("data") { sees("Virtual Machines") }
        tab("Main")
        val hold = ui.onNodeWithText("HOLD TO STOP ARRAY")
        hold.performScrollTo()
        // Time has to stand still here, or the test itself would finish the hold.
        ui.mainClock.autoAdvance = false
        hold.performTouchInput { down(center) }; pump(700); hold.performTouchInput { up() }; pump(800)
        ui.mainClock.autoAdvance = true
        assertEquals("a short press does nothing", "[]", Mock.state().getJSONArray("calls").toString())
        hold.performTouchInput { down(center) }; pump(1500); letGo()
        until("array stopped", 30000) { app.live.array?.started == false && app.busy.isEmpty() }
        assertEquals(listOf(Tab.DASH, Tab.MAIN, Tab.SHARES, Tab.MORE), app.tabs)
        shot("stopped"); tab("Shares"); assertTrue(sees("once the array is started")); tab("Dashboard"); shot("stopped-dash"); tab("Main")
        val start = ui.onNodeWithText("HOLD TO START ARRAY"); start.performScrollTo()
        start.performTouchInput { down(center) }; pump(1500); letGo(); pump()
        shot("passphrase")
        ui.onNodeWithTag("pass").performTextInput("open-sesame"); pump(200); tap("Start array")
        until("array started", 30000) { app.live.array?.started == true && app.busy.isEmpty() }
        until("tabs back") { app.tabs.size == 6 }
        tab("Docker"); assertTrue(sees("jellyfin"))
    }

    @Test fun swipingMovesThroughAllTabs() {
        mock()
        until("data") { sees("Virtual Machines") }
        for (t in Tab.entries.drop(1)) { ui.onRoot().performTouchInput { swipeLeft(startX = width * .9f, endX = width * .1f, durationMillis = 180) }; pump(1200); assertEquals(t, app.tab) }
        for (t in Tab.entries.reversed().drop(1)) { ui.onRoot().performTouchInput { swipeRight(startX = width * .1f, endX = width * .9f, durationMillis = 180) }; pump(1200); assertEquals(t, app.tab) }
    }

    @Test @Config(qualifiers = "w412dp-h900dp-xhdpi") fun whiteTheme() {
        prefix = "light-"
        mock("white")
        until("data") { sees("UPS") }; shot("1dash"); tab("Main"); shot("2main"); tab("Docker"); shot("4docker")
        ui.onNodeWithText("mealie").performClick(); pump(); shot("4docker-menu")
    }

    @Test @Config(qualifiers = "w360dp-h545dp-xhdpi") fun bigTextStillFits() {
        prefix = "big-"
        org.robolectric.RuntimeEnvironment.setFontScale(1.3f)
        mock(); until("data") { sees("Array") && app.live.metrics != null }; shot("1dash"); tab("Docker"); shot("4docker"); tab("Main"); shot("2main")
        ui.onNodeWithText("HOLD TO STOP ARRAY").performScrollTo(); shot("2main-b")
    }

    @Test fun oldServer() {
        prefix = "old-"
        mock(url = MOCK_OLD); until("data") { sees("Virtual Machines") }; shot("1dash"); assertFalse(sees("Network"))
        tab("Docker"); shot("4docker")
    }

    @Test fun lostConnectionShowsAndRecovers() {
        mock(); until("data") { sees("Virtual Machines") }
        Mock.set("""{"offline":true}"""); until("notice", 30000) { sees("API is not running") }; shot("offline")
        Mock.set("""{"offline":false}"""); tap("Retry"); until("back") { !sees("API is not running") }
    }

    @Test fun setupWithAPastedKey() {
        prefix = "setup-"
        open { }
        shot("1address")
        ui.onNodeWithTag("address").performTextInput(MOCK.removePrefix("http://")); pump(200); tap("Continue")
        until("key step") { sees("Allow access") }; shot("2key")
        ui.onNodeWithTag("key").performTextInput("nope"); pump(200); tap("Connect"); until("refused") { sees("refused the API key") }
        ui.onNodeWithTag("key").performTextReplacement("good_key"); pump(200); tap("Connect")
        until("home") { sees("Processor") }
        assertEquals(MOCK, app.server!!.url); assertEquals("good_key", app.keyFor(app.server!!)); assertEquals("Tower", app.server!!.name)
    }

    /** The web page itself can't run here, so this plays what it would report back. */
    @Test fun signInOnTheServersPage() {
        prefix = "signin-"
        open { }
        ui.onNodeWithTag("address").performTextInput(MOCK.removePrefix("http://")); pump(200); tap("Continue")
        until("key step") { sees("Allow access") }; tap("Sign in and approve"); pump()
        fun find(v: View): WebView? = v as? WebView ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
        val web = find(ui.activity.window.decorView)!!
        val client = shadowOf(web).webViewClient
        fun asked() = shadowOf(web).lastLoadedUrl
        val first = asked().toUri()
        assertEquals("/ApiKeyAuthorize", first.path); assertEquals(Connect.CALLBACK, first.getQueryParameter("redirect_uri"))
        ui.runOnUiThread { client.onPageFinished(web, "$MOCK/login"); web.loadUrl("$MOCK/Main"); client.onPageFinished(web, "$MOCK/Main") }
        assertEquals("After signing in it goes on to the approval page", first, asked().toUri())
        fun goTo(url: String) = object : WebResourceRequest {
            override fun getUrl() = url.toUri()
            override fun isForMainFrame() = true
            override fun isRedirect() = false
            override fun hasGesture() = true
            override fun getMethod() = "GET"
            override fun getRequestHeaders() = emptyMap<String, String>()
        }.let { r -> var stopped = false; ui.runOnUiThread { stopped = client.shouldOverrideUrlLoading(web, r) }; pump(200); stopped }
        assertFalse(goTo("$MOCK/Main"))
        assertTrue(goTo("${Connect.CALLBACK}?api_key=evil&state=other")); assertTrue(sees("did not match")); assertNull(app.server)
        assertTrue(goTo("${Connect.CALLBACK}?api_key=good_key&state=${first.getQueryParameter("state")}"))
        until("home") { sees("Processor") }
        assertEquals("good_key", app.keyFor(app.server!!))
    }

    /** Pictures for the README. Everything on them is the made-up demo server. */
    @Test @Config(qualifiers = "w384dp-h832dp-xxhdpi") fun readmeShots() {
        for (theme in listOf("black", "white")) {
            prefix = "readme-$theme-"
            if (theme == "black") open(theme) { it.save(Server("d", "Demo server", "demo", demo = true), null) } else app.setAppTheme(theme)
            until("demo") { sees("Virtual Machines") }; pump(1500); shot("dash")
            tab("Main"); ui.onNodeWithText("Disk 1").performClick(); pump(); shot("main")
            tab("Shares"); until("shares") { sees("media") }; shot("shares")
            tab("Docker"); shot("docker"); ui.onNodeWithText("mealie").performClick(); pump(); shot("menu"); app.sheet = null; pump()
            tab("VMs"); ui.onNodeWithText("Windows 11").performClick(); pump(); shot("vms"); app.sheet = null; pump()
            tab("More"); pump(); shot("more")
            tab("Main"); ui.onNodeWithText("Disk 1").performClick(); pump(300); tab("Dashboard")
        }
    }

    /** Frames of a short walk through the demo, for the animation in the README. */
    @Test @Config(qualifiers = "w384dp-h832dp-xhdpi") fun readmeTour() {
        org.junit.Assume.assumeTrue(System.getProperty("tour") == "yes")
        prefix = "tour-"
        open("black") { it.save(Server("d", "Demo server", "demo", demo = true), null) }
        until("demo") { sees("Virtual Machines") }; pump(1500)
        ui.mainClock.autoAdvance = false
        var n = 0
        fun roll(ms: Int) = repeat(ms / 66) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(66)); ui.mainClock.advanceTimeBy(66); Thread.sleep(4); shot("%03d".format(n++)) }
        fun go(name: String) = ui.onNode(hasText(name) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)).performClick()
        roll(1600); go("Main"); roll(900); ui.onNodeWithText("Disk 1").performClick(); roll(1500)
        go("Shares"); roll(1200); go("Docker"); roll(1100); ui.onNodeWithText("mealie").performClick(); roll(1000)
        ui.onNode(hasText("Restart") and hasClickAction()).performClick(); roll(1900); app.sheet = null; roll(500)
        go("VMs"); roll(1000); ui.onNodeWithText("Ubuntu").performClick(); roll(800); ui.onNode(hasText("Start") and hasClickAction()).performClick(); roll(1500); app.sheet = null; roll(500)
        go("Dashboard"); roll(1300)
    }

    @Test fun demoServer() {
        prefix = "demo-"
        open { }
        tap("Look around with a demo server"); until("demo") { sees("Virtual Machines") }; shot("1dash")
        tab("Main"); shot("2main"); tab("Docker"); shot("4docker")
        ui.onNodeWithText("Demo server").performClick(); pump(); ui.onNodeWithContentDescription("Remove Demo server").performClick(); pump(); tap("Remove")
        until("setup again") { sees("Connect your Unraid server") }
    }
}
