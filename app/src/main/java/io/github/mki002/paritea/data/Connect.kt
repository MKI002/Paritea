package io.github.mki002.paritea.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.X509TrustManager

/** Builds HTTP clients and finds out how a typed address is really reached. */
object Connect {
    fun client(certPin: String?): OkHttpClient {
        val b = OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            // Never carry the API key along to another address.
            .followRedirects(false).followSslRedirects(false)
        if (certPin != null) {
            val trust = PinnedTrust(certPin)
            val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
            // Only this exact certificate is accepted, so the name written inside it does not matter.
            b.sslSocketFactory(ssl.socketFactory, trust).hostnameVerifier { _, _ -> true }
        }
        return b.build()
    }

    fun fingerprint(cert: X509Certificate): String =
        MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString(":") { "%02X".format(it) }

    sealed interface Found {
        data class Ok(val url: String) : Found
        /** The server's certificate is self-signed or does not match. The person decides. */
        data class Untrusted(val url: String, val fingerprint: String) : Found
    }

    /** Tries the address as typed. Follows Unraid's own redirect, for example to its myunraid.net name. */
    suspend fun find(typed: String, pin: String?): Found = withContext(Dispatchers.IO) {
        val candidates = candidates(typed)
        if (candidates.isEmpty()) throw ApiException("That is not a valid address.")
        var firstError: Exception? = null
        for (start in candidates) {
            try {
                return@withContext follow(start, pin)
            } catch (e: IOException) {
                if (firstError == null) firstError = e
            }
        }
        throw ApiException(explain(firstError!!))
    }

    internal fun candidates(typed: String): List<HttpUrl> {
        val t = typed.trim().trimEnd('/')
        if (t.isEmpty() || t.any { it.isWhitespace() }) return emptyList()
        val list = if (t.startsWith("http://", true) || t.startsWith("https://", true)) listOf(t) else listOf("https://$t", "http://$t")
        return list.mapNotNull { it.toHttpUrlOrNull() }.map { root(it) }
    }

    private fun root(u: HttpUrl) = u.newBuilder().encodedPath("/").query(null).fragment(null).username("").password("").build()

    private suspend fun follow(start: HttpUrl, pin: String?): Found {
        val http = client(pin)
        var at = start
        repeat(6) {
            val request = Request.Builder().url(at.newBuilder().encodedPath("/login").build()).build()
            try {
                http.newCall(request).await().use { r ->
                    val next = r.header("Location")?.let { r.request.url.resolve(it) }?.let(::root)
                    if (!r.isRedirect || next == null || next == at) return Found.Ok(at.toString().trimEnd('/'))
                    at = next
                }
            } catch (e: SSLException) {
                if (pin != null) throw IOException("The certificate of the server changed.")
                val seen = readCertificate(at) ?: throw e
                return Found.Untrusted(at.toString().trimEnd('/'), fingerprint(seen))
            }
        }
        throw IOException("The server redirects in a circle.")
    }

    /** Opens one connection only to look at the certificate. Nothing is sent over it. */
    private suspend fun readCertificate(url: HttpUrl): X509Certificate? {
        val look = object : X509TrustManager {
            var seen: X509Certificate? = null
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = throw CertificateException()
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                seen = chain.firstOrNull()
                throw CertificateException("only looking")
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(look), null) }
        val http = OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS).followRedirects(false)
            .sslSocketFactory(ssl.socketFactory, look).build()
        try {
            http.newCall(Request.Builder().url(url).build()).await().close()
        } catch (_: IOException) {
            // Expected: the check above always refuses.
        }
        return look.seen
    }

    fun explain(e: Throwable): String = when (e) {
        is ApiException -> e.message!!
        is UnknownHostException -> "No server with this name was found. Try its IP address."
        is SocketTimeoutException -> "The server does not answer. Are you in the same network?"
        is ConnectException -> "Can't reach the server. Are you in the same network?"
        is SSLException -> "The secure connection failed. Add the server again to check its certificate."
        else -> e.message?.take(200) ?: "Can't reach the server."
    }

    /** True for addresses that stay in the home network or a VPN. Used to warn about plain http elsewhere. */
    fun isPrivate(url: String): Boolean {
        val host = url.toHttpUrlOrNull()?.host ?: return false
        if (!host.contains('.') && !host.contains(':')) return true
        if (PRIVATE_NAMES.any { host.endsWith(it) }) return true
        val p = host.split('.').map { it.toIntOrNull() ?: return host.startsWith("fd") || host.startsWith("fe80") }
        if (p.size != 4) return false
        return p[0] == 10 || p[0] == 127 || p[0] == 192 && p[1] == 168 || p[0] == 172 && p[1] in 16..31 ||
            p[0] == 100 && p[1] in 64..127 || p[0] == 169 && p[1] == 254
    }

    private val PRIVATE_NAMES = listOf(".local", ".lan", ".home", ".internal", ".fritz.box", ".home.arpa", ".localdomain", ".ts.net")

    private class PinnedTrust(private val pin: String) : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = throw CertificateException()
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            if (chain.isEmpty() || fingerprint(chain[0]) != pin) throw CertificateException("The certificate of the server changed.")
        }
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    /** What the app asks for on Unraid's own approval page. */
    const val SCOPES = "array+docker+vms+notifications:read_any+update_any,info+share+vars+logs+config:read_any"

    fun approvalUrl(server: String, state: String): String = "$server/ApiKeyAuthorize".toHttpUrlOrNull()!!.newBuilder()
        .addQueryParameter("name", "Paritea")
        .addQueryParameter("description", "Paritea for Unraid, an Android app")
        .addQueryParameter("scopes", SCOPES)
        .addQueryParameter("redirect_uri", CALLBACK)
        .addQueryParameter("state", state)
        .build().toString()

    /** Never really opened: the sign-in screen catches it and takes the key out. */
    const val CALLBACK = "http://localhost/paritea"
}
