package io.github.mki002.paritea.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.http.SslError
import android.net.http.SslCertificate
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import io.github.mki002.paritea.AppState
import io.github.mki002.paritea.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.UUID

private enum class Step { ADDRESS, CERTIFICATE, KEY, SIGN_IN }

/** Add a server: address, then an API key made on Unraid's own approval page. */
@Composable
fun Setup(app: AppState) {
    var step by rememberSaveable { mutableStateOf(Step.ADDRESS) }
    var address by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var print by rememberSaveable { mutableStateOf<String?>(null) }
    var pin by rememberSaveable { mutableStateOf<String?>(null) }
    var key by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var signedIn by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun attempt(run: suspend () -> Unit) {
        if (working) return
        working = true
        problem = null
        scope.launch {
            try { run() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { problem = Connect.explain(e) }
            finally { working = false }
        }
    }

    fun look(trusted: String?) = attempt {
        when (val f = Connect.find(address, trusted)) {
            is Connect.Found.Ok -> { url = f.url; pin = trusted; step = Step.KEY }
            is Connect.Found.Untrusted -> { url = f.url; print = f.fingerprint; step = Step.CERTIFICATE }
        }
    }

    fun finish(k: String) = attempt {
        val clean = k.trim()
        // Ask the server something small first, so a wrong key shows up here and not later.
        val name = UnraidBackend(GraphQl(url, clean, Connect.client(pin))).overview().name
        app.webSession = webSession(url).takeIf { signedIn }
        app.add(name, url, pin, clean)
    }

    val canLeave = app.servers.isNotEmpty()
    BackHandler(step != Step.ADDRESS || canLeave) {
        problem = null
        if (step == Step.ADDRESS) app.adding = false else step = if (step == Step.SIGN_IN) Step.KEY else Step.ADDRESS
    }

    if (step == Step.SIGN_IN) {
        SignIn(url, pin, true, { step = Step.KEY }) { found ->
            step = Step.KEY
            signedIn = true
            if (found == null) problem = "Access was declined." else { key = found; finish(found) }
        }
        return
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
        Arrangement.spacedBy(14.dp),
    ) {
        if (canLeave) Box(Modifier.align(Alignment.End).size(48.dp).tap("Close") { app.adding = false }, Alignment.Center) { Line(Icons.CROSS, 20f, 20.dp, pal.mute) }
        else Spacer(Modifier.height(24.dp))
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)).background(Brand), Alignment.Center) { androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(io.github.mki002.paritea.R.drawable.icon_front), null, Modifier.requiredSize(96.dp)) }
        when (step) {
            Step.ADDRESS -> {
                T("Connect your Unraid server", size = 24.sp, bold = 700)
                T("Type the address you use for the web interface at home, for example tower.local or 192.168.1.10.", color = pal.mute)
                Field(address, "Server address", tag = "address", onDone = { if (address.isNotBlank()) look(null) }) { address = it }
                Problem(problem)
                GradientButton(if (working) "Looking" else "Continue", Modifier.fillMaxWidth(), address.isNotBlank() && !working) { look(null) }
                if (app.servers.none { it.demo }) Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).tap { app.add("Demo server", "demo", null, null, demo = true) }, Alignment.Center) {
                    T("Look around with a demo server", color = pal.mute, bold = 600)
                }
            }
            Step.CERTIFICATE -> {
                T("Is this your server?", size = 24.sp, bold = 700)
                T("${url.substringAfter("://")} uses a certificate it made itself. That is normal for Unraid at home. The app will accept only this one from now on.", color = pal.mute)
                T(print.orEmpty(), size = 12.sp, style = Body.copy(fontFamily = Mono))
                Problem(problem)
                GradientButton(if (working) "Looking" else "Trust it", Modifier.fillMaxWidth(), !working) { address = url; look(print) }
            }
            Step.KEY, Step.SIGN_IN -> {
                T("Allow access", size = 24.sp, bold = 700)
                T("Sign in to ${url.substringAfter("://")} and approve the app. Unraid then makes a key just for it, which you can delete there at any time. This also loads the pictures of your containers and VMs.", color = pal.mute)
                if (url.startsWith("http://") && !Connect.isPrivate(url)) T("This address is not encrypted and looks like it is on the internet. Better use https or a VPN.", color = pal.red, bold = 600)
                GradientButton("Sign in and approve", Modifier.fillMaxWidth(), !working) { problem = null; step = Step.SIGN_IN }
                T("Or paste an API key from Settings, Management Access, API Keys. Pictures can be loaded later under More.", Modifier.padding(top = 10.dp), color = pal.mute)
                Field(key, "API key", secret = true, tag = "key", onDone = { if (key.isNotBlank()) finish(key) }) { key = it }
                Problem(problem)
                GradientButton(if (working) "Connecting" else "Connect", Modifier.fillMaxWidth(), key.isNotBlank() && !working) { finish(key) }
            }
        }
    }
}

@Composable
private fun Problem(text: String?) { if (text != null) T(text, color = pal.red, bold = 600) }

/** Shows the server's own sign-in and approval page. The finished key comes back through the redirect address. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SignIn(url: String, pin: String?, forKey: Boolean, onClose: () -> Unit, onDone: (String?) -> Unit) {
    val state = remember { UUID.randomUUID().toString() }
    val target = remember { if (forKey) Connect.approvalUrl(url, state) else "$url/Main" }
    var title by remember { mutableStateOf("Loading") }
    var problem by remember { mutableStateOf<String?>(null) }
    var dead by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 16.dp, end = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { T("Sign in", size = 18.sp, bold = 700); T(url.substringAfter("://"), size = 13.sp, color = pal.mute, lines = 1) }
            Box(Modifier.size(48.dp).tap("Close", onClick = onClose), Alignment.Center) { Line(Icons.CROSS, 20f, 20.dp, pal.ink) }
        }
        Rule()
        problem?.let { T(it, Modifier.padding(16.dp), color = pal.red, bold = 600) }
        if (dead) T("The page stopped working. Close it and try again.", Modifier.padding(16.dp), color = pal.red, bold = 600)
        else AndroidView(
            factory = { context ->
                WebView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    webViewClient = object : WebViewClient() {
                        var sent = false
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val to = request.url.toString()
                            if (!to.startsWith(Connect.CALLBACK)) return false
                            val u = to.toUri()
                            if (u.getQueryParameter("state") == state) onDone(u.getQueryParameter("api_key"))
                            else problem = "The answer did not match this sign-in. Please try again."
                            return true
                        }
                        override fun onPageStarted(view: WebView, to: String, icon: Bitmap?) { problem = null }
                        override fun onPageFinished(view: WebView, to: String) {
                            title = view.title.orEmpty()
                            val path = to.toUri().path.orEmpty()
                            // After signing in Unraid opens its start page, not the page that was asked for.
                            if (path.startsWith("/login") || path.startsWith("/ApiKeyAuthorize") || !to.startsWith(url)) return
                            if (!forKey) { if (!sent) { sent = true; onDone(null) }; return }
                            if (!sent) { sent = true; view.loadUrl(target) }
                        }
                        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                            if (request.isForMainFrame) problem = "The page did not load (${error.description})."
                        }
                        // Without this answer Android closes the whole app when the page's process dies.
                        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { dead = true; return true }
                        @SuppressLint("WebViewClientOnReceivedSslError")
                        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                            // Only the certificate the person accepted before is let through.
                            if (pin != null && fingerprintOf(error.certificate) == pin) handler.proceed()
                            else { handler.cancel(); problem = "The certificate of the server is not trusted." }
                        }
                    }
                    loadUrl(target)
                }
            },
            modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds(),
            onRelease = { it.stopLoading(); it.destroy() },
        )
    }
}

/** The same sign-in without making a key, only to load pictures. */
@Composable
fun PictureSignIn(app: AppState) {
    val s = app.server
    BackHandler { app.signingIn = false }
    if (s != null) SignIn(s.url, s.certPin, false, { app.signingIn = false }) {
        app.webSession = webSession(s.url)
        app.signingIn = false
    }
}

private fun webSession(url: String): String? = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()

/** The app keeps no web session: from here on it only uses its own key. */
fun endWebSession() { try { CookieManager.getInstance().removeAllCookies(null) } catch (_: RuntimeException) { } }

private fun fingerprintOf(c: SslCertificate): String? = runCatching {
    val raw = SslCertificate.saveState(c).getByteArray("x509-certificate")!!
    Connect.fingerprint(CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(raw)) as X509Certificate)
}.getOrNull()
