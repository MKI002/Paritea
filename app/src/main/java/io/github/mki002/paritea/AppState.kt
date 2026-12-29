package io.github.mki002.paritea

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.mki002.paritea.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

enum class Tab(val label: String) { DASH("Dashboard"), MAIN("Main"), SHARES("Shares"), DOCKER("Docker"), VMS("VMs"), MORE("More") }

sealed interface Sheet {
    data object Servers : Sheet
    data object Notes : Sheet
    data object Plugins : Sheet
    data object System : Sheet
    data object Passphrase : Sheet
    /** By name: an update gives the container a new id. */
    data class Docker(val name: String) : Sheet
    data class Vm(val id: String) : Sheet
    /** [container] is null for the system log. */
    data class Log(val container: String?, val title: String) : Sheet
}

/** What one server looks like right now. Null means not loaded yet. */
class Live {
    var overview by mutableStateOf<Overview?>(null)
    var array by mutableStateOf<ArrayInfo?>(null)
    var lastParity by mutableStateOf<ParityRun?>(null)
    var metrics by mutableStateOf<Metrics?>(null)
    var cpuTemp by mutableStateOf<Int?>(null)
    var containers by mutableStateOf<List<Container>?>(null)
    var vms by mutableStateOf<List<Vm>?>(null)
    var shares by mutableStateOf<List<Share>?>(null)
    var notes by mutableStateOf<Notes?>(null)
    var ups by mutableStateOf<List<Ups>?>(null)
    var plugins by mutableStateOf<List<String>?>(null)
    /** Parts that failed, with a sentence to show. */
    var problems by mutableStateOf<Map<String, String>>(emptyMap())
    var offline by mutableStateOf<String?>(null)
}

class AppState(
    private val store: ServerStore,
    private val scope: CoroutineScope,
    private val connect: (Server) -> Backend,
) {
    var servers by mutableStateOf(store.load())
        private set
    var server by mutableStateOf(servers.find { it.id == store.current } ?: servers.firstOrNull())
        private set
    var live by mutableStateOf(Live())
        private set
    var tab by mutableStateOf(Tab.DASH)
    var sheet by mutableStateOf<Sheet?>(null)
    var adding by mutableStateOf(servers.isEmpty())
    /** Open web sign-in, only to fetch pictures. */
    var signingIn by mutableStateOf(false)
    /** Web session of a sign-in that just happened. Used once for pictures, then thrown away. */
    var webSession by mutableStateOf<String?>(null)
    var theme by mutableStateOf(store.theme)
        private set
    /** Ids with a command under way, and what is happening to them. */
    var busy by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var toast by mutableStateOf<String?>(null)
        private set
    private var toastJob: Job? = null

    private var backend: Backend? = null
    private var polling: Job? = null
    private var visible = false

    val tabs: List<Tab>
        get() {
            val up = live.array?.started != false
            return Tab.entries.filter {
                when (it) {
                    Tab.DOCKER -> up && live.containers?.isEmpty() != true && "docker" !in off
                    Tab.VMS -> up && !live.vms.isNullOrEmpty()
                    else -> true
                }
            }
        }
    /** Services this server has switched off. */
    private val off: Set<String> get() = live.problems.keys.filter { it == "docker" && live.containers == null }.toSet()

    fun say(text: String) {
        toastJob?.cancel()
        toast = text
        toastJob = scope.launch { delay(2600); toast = null }
    }

    fun setAppTheme(value: String) { theme = value; store.theme = value }

    fun show(isVisible: Boolean) {
        visible = isVisible
        if (isVisible) start() else { polling?.cancel(); polling = null }
    }

    fun pick(s: Server) {
        sheet = null
        adding = false
        if (s.id == server?.id && backend != null) return
        store.current = s.id
        server = s
        live = Live()
        busy = emptyMap()
        tab = Tab.DASH
        backend = null
        if (visible) start()
    }

    fun add(name: String, url: String, pin: String?, key: String?, demo: Boolean = false) {
        val known = servers.find { it.url == url }
        val s = Server(known?.id ?: UUID.randomUUID().toString(), name, url, pin, demo)
        store.save(s, key)
        servers = store.load()
        backend = null
        server = null
        pick(s)
    }

    fun remove(s: Server) {
        store.remove(s.id)
        servers = store.load()
        if (server?.id == s.id) {
            polling?.cancel()
            backend = null
            server = null
            live = Live()
            servers.firstOrNull()?.let(::pick)
        }
        if (servers.isEmpty()) { adding = true; sheet = null }
    }

    private class Part(val every: Long, val wanted: () -> Boolean = { true }, val load: suspend (Backend, Live) -> Unit) {
        var due = 0L
        var job: Job? = null
        var failures = 0
    }

    private val parts: Map<String, Part> = mapOf(
        "array" to Part(6_000) { b, l -> l.array = b.array() },
        "overview" to Part(300_000) { b, l ->
            val o = b.overview()
            l.overview = o
            val s = server
            if (s != null && s.name != o.name && o.name.isNotBlank()) {
                store.rename(s.id, o.name)
                servers = store.load()
                server = servers.find { it.id == s.id }
            }
        },
        "metrics" to Part(2_000, { tab == Tab.DASH }) { b, l -> l.metrics = b.metrics() },
        "temp" to Part(10_000, { tab == Tab.DASH }) { b, l -> l.cpuTemp = b.cpuTemp() },
        "docker" to Part(10_000, { live.array?.started != false && (tab == Tab.DASH || tab == Tab.DOCKER || live.containers == null) }) { b, l -> l.containers = b.containers() },
        "vms" to Part(10_000, { live.array?.started != false && (tab == Tab.DASH || tab == Tab.VMS || live.vms == null) }) { b, l -> l.vms = b.vms() },
        "shares" to Part(60_000, { tab == Tab.SHARES && live.array?.started != false }) { b, l -> l.shares = b.shares() },
        "notes" to Part(30_000) { b, l -> l.notes = b.notes() },
        "ups" to Part(15_000, { tab == Tab.DASH }) { b, l -> l.ups = b.ups() },
        "parity" to Part(300_000) { b, l -> l.lastParity = b.lastParity() },
        "plugins" to Part(300_000, { tab == Tab.MORE }) { b, l -> l.plugins = b.plugins() },
    )

    private fun start() {
        val s = server ?: return
        if (polling?.isActive == true && backend != null) return
        polling?.cancel()
        val b = backend ?: connect(s).also { backend = it }
        val target = live
        parts.values.forEach { it.due = 0; it.failures = 0; it.job = null }
        polling = scope.launch {
            while (isActive) {
                val now = android.os.SystemClock.elapsedRealtime()
                for ((name, part) in parts) {
                    if (part.job?.isActive == true || part.due > now || !part.wanted()) continue
                    part.job = launch { load(name, part, b, target) }
                }
                delay(250)
            }
        }
    }

    private suspend fun load(name: String, part: Part, b: Backend, l: Live) {
        try {
            part.load(b, l)
            part.failures = 0
            if (name in l.problems) l.problems -= name
            if (name == "array") l.offline = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            part.failures++
            l.problems += name to Connect.explain(e)
            if (name == "array") l.offline = Connect.explain(e)
        }
        val wait = if (part.failures == 0) part.every else maxOf(part.every, minOf(60_000L, 4_000L * part.failures))
        part.due = android.os.SystemClock.elapsedRealtime() + wait
    }

    private fun refresh(vararg names: String) = names.forEach { parts[it]?.due = 0 }

    fun retry() { live.offline = null; refresh(*parts.keys.toTypedArray()) }

    /** Sends a command, shows progress on [id], then reloads [part]. */
    private fun command(id: String, doing: String, done: String, part: String, run: suspend (Backend) -> Unit) {
        val b = backend ?: return
        if (id in busy) return
        busy = busy + (id to doing)
        val at = live
        scope.launch {
            try {
                run(b)
                // Read the new state before the progress mark goes away, so nothing flickers back.
                parts[part]?.let { runCatching { it.load(b, at) } }
                if (at === live) say(done)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (at === live) say(Connect.explain(e))
                refresh(part)
            } finally {
                if (at === live) busy = busy - id
            }
        }
    }

    fun docker(c: Container, a: DockerAction) {
        val (doing, done) = when (a) {
            DockerAction.START -> "starting" to "started"
            DockerAction.STOP -> "stopping" to "stopped"
            DockerAction.PAUSE -> "pausing" to "paused"
            DockerAction.RESUME -> "resuming" to "resumed"
            DockerAction.RESTART -> "restarting" to "restarted"
            DockerAction.UPDATE -> "updating" to "updated"
        }
        command(c.key, doing, "${c.name} $done", "docker") { b ->
            try {
                b.docker(c.id, a)
            } catch (e: TimeoutException) {
                if (a != DockerAction.UPDATE) throw e
                waitForUpdate(b, c.name)
            }
        }
    }

    /** Big images take longer than the web server in front of the API waits. */
    private suspend fun waitForUpdate(b: Backend, name: String) {
        repeat(120) {
            delay(5_000)
            if (b.containers().any { it.name == name && it.update != true }) return
        }
        throw ApiException("$name is still updating. Check again later.")
    }

    fun updateAll() {
        val list = live.containers.orEmpty().filter { it.update == true && it.key !in busy }
        val b = backend ?: return
        if (list.isEmpty()) return
        val at = live
        busy = busy + list.associate { it.key to "waiting for update" }
        scope.launch {
            var failed = 0
            for (c in list) {
                if (at === live) busy = busy + (c.key to "updating")
                try {
                    try {
                        b.docker(c.id, DockerAction.UPDATE)
                    } catch (_: TimeoutException) {
                        waitForUpdate(b, c.name)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failed++
                }
                runCatching { at.containers = b.containers() }
                if (at === live) busy = busy - c.key
            }
            if (at === live) say(if (failed == 0) "${list.size} updated" else "$failed of ${list.size} updates failed")
        }
    }

    fun autoStart(c: Container, on: Boolean) =
        command(c.key, "saving", "Autostart ${if (on) "on" else "off"} for ${c.name}", "docker") { it.setAutoStart(c.id, on) }

    fun vm(v: Vm, a: VmAction) {
        val (doing, done) = when (a) {
            VmAction.START -> "starting" to "started"
            VmAction.STOP -> "shutting down" to "stopped"
            VmAction.PAUSE -> "pausing" to "paused"
            VmAction.RESUME -> "resuming" to "resumed"
            VmAction.RESTART -> "restarting" to "restarted"
            VmAction.FORCE_STOP -> "stopping" to "forced to stop"
        }
        command(v.id, doing, "${v.name} $done", "vms") { it.vm(v.id, a) }
    }

    fun parity(a: ParityAction, correct: Boolean = false) {
        val done = when (a) {
            ParityAction.START -> "Parity check started"
            ParityAction.PAUSE -> "Parity check paused"
            ParityAction.RESUME -> "Parity check resumed"
            ParityAction.CANCEL -> "Parity check cancelled"
        }
        command(PARITY, "working", done, "array") { it.parity(a, correct) }
    }

    fun setArray(start: Boolean, passphrase: String? = null) {
        command(ARRAY, if (start) "Starting array" else "Stopping array", if (start) "Array started" else "Array stopped", "array") { b ->
            b.setArray(start, passphrase)
            // Unraid answers before mounting or unmounting is finished.
            for (i in 0 until 45) {
                if (b.array().started == start) return@command
                delay(2_000)
            }
            throw ApiException(if (start) "The array did not start. Check the passphrase and the web interface." else "The array is still stopping.")
        }
        refresh("docker", "vms", "shares")
    }

    fun archiveAll() = command(NOTES, "archiving", "Notifications archived", "notes") { it.archiveAll() }

    suspend fun log(container: String?): List<String> {
        val b = backend ?: return emptyList()
        return if (container == null) b.systemLog() else b.containerLog(container)
    }

    fun keyFor(s: Server) = store.key(s.id)

    companion object {
        const val PARITY = "#parity"
        const val ARRAY = "#array"
        const val NOTES = "#notes"
    }
}

class MainModel(app: Application) : AndroidViewModel(app) {
    private val store = ServerStore(app, KeystoreVault())
    val state = AppState(store, viewModelScope) { s ->
        if (s.demo) DemoBackend() else UnraidBackend(GraphQl(s.url, store.key(s.id).orEmpty(), Connect.client(s.certPin)))
    }
}
