package io.github.mki002.paritea

import io.github.mki002.paritea.data.*
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.URLEncoder

val MOCK: String = System.getProperty("mock")!!
val MOCK_OLD: String = System.getProperty("mockOld")!!

object Mock {
    fun get(base: String, path: String) = OkHttpClient().newCall(Request.Builder().url(base + path).build()).execute().use { it.body.string() }
    fun state(base: String = MOCK) = JSONObject(get(base, "/_state"))
    fun set(json: String, base: String = MOCK) { get(base, "/_set?v=" + URLEncoder.encode(json, "UTF-8")) }
    fun backend(base: String = MOCK, key: String = "good_key") = UnraidBackend(GraphQl(base, key, Connect.client(null)))
}

@RunWith(RobolectricTestRunner::class)
class ApiTest {
    @Before fun reset() = Mock.set("""{"array":"STARTED","check":null,"paused":false,"seen":[],"calls":[],"timeoutUpdates":false,"offline":false}""")

    @Test fun readsEverything() = runBlocking {
        val b = Mock.backend()
        val o = b.overview()
        assertEquals("Tower", o.name); assertEquals("7.3.3", o.version); assertEquals("4.37.19", o.api); assertNotNull(o.bootEpochMs)
        val a = b.array()
        assertTrue(a.started); assertTrue(a.encrypted)
        assertEquals(listOf("Array Devices", "Pool: cache", "Pool: fast_vms", "Boot Device"), a.groups.map { it.title })
        assertEquals(listOf(4, 2, 1, 1), a.groups.map { it.disks.size })
        assertEquals(DiskKind.USB, a.boot[0].kind); assertEquals(DiskKind.SSD, a.caches[0].kind); assertFalse(a.disks[1].awake)
        assertEquals(3L, a.disks[1].errors); assertEquals(92, a.disks[0].usedPercent)
        val m = b.metrics()
        assertEquals("br0", m.net!!.name); assertEquals(8, m.cores.size)
        assertEquals(47, b.cpuTemp())
        assertEquals("COMPLETED", b.lastParity()!!.status)
        assertEquals(7, b.containers().size); assertEquals(Run.PAUSED, b.containers().first { it.name == "paperless-ngx" }.state)
        assertEquals(2, b.vms().size); assertEquals(3, b.shares().size); assertEquals(3, b.notes().unread)
        assertEquals(1, b.ups().size); assertEquals("ca.mover.tuning", b.plugins()[0])
        assertEquals(300, b.systemLog().size); assertTrue(b.containerLog(b.containers()[0].id).size > 50)
        assertEquals("[]", Mock.state().getJSONArray("seen").toString())
    }

    @Test fun olderServerStillWorks() = runBlocking {
        val b = Mock.backend(MOCK_OLD)
        assertNull(b.metrics().net); assertNull(b.cpuTemp())
        val a = b.array()
        assertFalse(a.disks[1].awake); assertTrue(a.disks[0].awake); assertEquals("flash", a.boot[0].name)
        val c = b.containers().first { it.name == "immich" }
        assertNull(c.update); assertNull(c.webUi)
        Mock.set("""{"calls":[]}""", MOCK_OLD)
        b.docker(c.id, DockerAction.RESTART)
        val calls = Mock.state(MOCK_OLD).getJSONArray("calls")
        assertTrue(calls.getString(0).contains("stop(")); assertTrue(calls.getString(1).contains("start("))
        try { b.setAutoStart(c.id, false); fail() } catch (e: UnsupportedException) { }
        assertEquals("nothing sent", 2, Mock.state(MOCK_OLD).getJSONArray("calls").length())
        try { b.containerLog(c.id); fail() } catch (e: UnsupportedException) { }
    }

    @Test fun commandsReachTheServer() = runBlocking {
        val b = Mock.backend()
        val c = b.containers().first { it.name == "adguard-home" }
        for ((a, s) in listOf(DockerAction.STOP to Run.OFF, DockerAction.START to Run.ON, DockerAction.PAUSE to Run.PAUSED, DockerAction.RESUME to Run.ON, DockerAction.RESTART to Run.ON)) {
            b.docker(c.id, a); assertEquals(a.name, s, b.containers().first { it.name == c.name }.state)
        }
        val v = b.vms().first { it.name == "Ubuntu" }
        for ((a, s) in listOf(VmAction.START to Run.ON, VmAction.PAUSE to Run.PAUSED, VmAction.RESUME to Run.ON, VmAction.RESTART to Run.ON, VmAction.STOP to Run.OFF, VmAction.START to Run.ON, VmAction.FORCE_STOP to Run.OFF)) {
            b.vm(v.id, a); assertEquals(a.name, s, b.vms().first { it.id == v.id }.state)
        }
        b.parity(ParityAction.START, false); assertTrue(b.array().parity.running); assertFalse(Mock.state().getBoolean("correct"))
        b.parity(ParityAction.PAUSE, false); assertTrue(b.array().parity.paused)
        b.parity(ParityAction.RESUME, false); assertFalse(b.array().parity.paused)
        b.parity(ParityAction.CANCEL, false); assertFalse(b.array().parity.running)
    }

    /** Unraid overwrites its whole autostart file, so nothing may get lost or reordered. */
    @Test fun autostartKeepsTheOthers() = runBlocking {
        val b = Mock.backend()
        val before = b.containers().filter { it.autoStart }.sortedBy { it.autoStartOrder }.map { it.name to it.autoStartWait }
        val dozzle = b.containers().first { it.name == "dozzle" }
        b.setAutoStart(dozzle.id, true)
        fun now(l: List<Container>) = l.filter { it.autoStart }.sortedBy { it.autoStartOrder }.map { it.name to it.autoStartWait }
        assertEquals(before + ("dozzle" to 0), now(b.containers()))
        b.setAutoStart(dozzle.id, false)
        assertEquals(before, now(b.containers()))
        assertTrue(before.any { it.second == 30 })
    }

    @Test fun errorsReadWell() = runBlocking {
        suspend fun message(run: suspend () -> Unit) = try { run(); "nothing" } catch (e: Exception) { Connect.explain(e) }
        assertEquals("The server refused the API key.", message { Mock.backend(key = "wrong").overview() })
        Mock.set("""{"offline":true}""")
        assertEquals("The Unraid API is not running on the server.", message { Mock.backend().overview() })
        Mock.set("""{"offline":false}""")
        assertEquals("Can't reach the server. Are you in the same network?", message { Mock.backend("http://127.0.0.1:9").overview() })
    }

    @Test fun stripsUnknownFields() {
        val q = "{ a { b? { c d { e } } f? g(x: 1)? h } b { c } }"
        assertEquals("{a{g(x:1)h}b{c}}", GraphQl.strip(q.replace("g(x: 1)?", "g(x: 1)"), setOf("b", "f")).replace(" ", ""))
    }

    @Test fun addressesAreUnderstood() {
        assertEquals(listOf("https://tower/", "http://tower/"), Connect.candidates(" tower ").map { it.toString() })
        assertEquals(listOf("http://192.168.1.5:8080/"), Connect.candidates("http://192.168.1.5:8080/Main").map { it.toString() })
        assertTrue(Connect.candidates("not an address").isEmpty())
        for (p in listOf("http://tower", "http://192.168.1.2", "http://10.0.0.1", "http://100.70.1.1", "http://tower.local")) assertTrue(p, Connect.isPrivate(p))
        for (p in listOf("http://example.com", "http://8.8.8.8", "http://172.40.0.1")) assertFalse(p, Connect.isPrivate(p))
    }

    @Test fun selfSignedCertificateMustBeAcceptedAndIsPinned() = runBlocking {
        fun server(): Pair<MockWebServer, HeldCertificate> {
            val cert = HeldCertificate.Builder().commonName("Tower").build()
            val s = MockWebServer()
            s.useHttps(HandshakeCertificates.Builder().heldCertificate(cert).build().sslSocketFactory())
            repeat(4) { s.enqueue(MockResponse(body = """{"data":{"vms":{"domains":[]}}}""")) }
            s.start()
            return s to cert
        }
        val (one, cert) = server()
        val url = "https://127.0.0.1:${one.port}"
        val found = Connect.find(url, null) as Connect.Found.Untrusted
        assertEquals(Connect.fingerprint(cert.certificate), found.fingerprint)
        assertEquals("nothing was sent before trust", 0, one.requestCount)
        assertEquals(url, (Connect.find(url, found.fingerprint) as Connect.Found.Ok).url)
        assertEquals(0, UnraidBackend(GraphQl(url, "k", Connect.client(found.fingerprint))).vms().size)
        val (two, _) = server()
        try { UnraidBackend(GraphQl("https://127.0.0.1:${two.port}", "k", Connect.client(found.fingerprint))).vms(); fail() } catch (_: java.io.IOException) { }
        assertEquals("the key never went to the wrong server", 0, two.requestCount)
        one.close(); two.close()
    }

    @Test fun redirectIsFollowedToFindTheRealAddress() = runBlocking {
        val real = MockWebServer().apply { repeat(3) { enqueue(MockResponse(body = "login")) }; start() }
        val first = MockWebServer().apply { enqueue(MockResponse.Builder().code(302).addHeader("Location", "http://localhost:${real.port}/login").build()); start() }
        assertEquals("http://localhost:${real.port}", (Connect.find("http://127.0.0.1:${first.port}", null) as Connect.Found.Ok).url)
        real.close(); first.close()
    }

    @Test fun picturesComeFromTheSignedInWebInterface() = runBlocking {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val s = Server("pics", "Tower", MOCK)
        val b = Mock.backend(); val cts = b.containers(); val vms = b.vms()
        val load = io.github.mki002.paritea.ui.IconLoader
        val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).async { load.fetchSignedIn(app, s, "unraid=1", cts, vms) }
        while (!job.isCompleted) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(5) }
        assertEquals("3 containers and 2 VMs have a picture", 5, job.await())
        assertNotNull(load.cached(load.keyOf(s, vms[0]))); assertNotNull(load.cached(load.keyOf(s, cts.first { it.name == "jellyfin" })))
        assertNull(load.cached(load.keyOf(s, cts.first { it.name == "redis" })))
    }
}
