package io.github.mki002.paritea.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.OffsetDateTime

/** The real thing: Unraid's official GraphQL API. */
class UnraidBackend(private val api: GraphQl) : Backend {

    override suspend fun overview(): Overview {
        val d = api.run(
            """{ info { os { hostname uptime kernel } cpu { manufacturer brand threads }
                 baseboard { manufacturer model } versions { core { unraid api kernel } } }
                 vars? { name version } }""",
        )
        val info = d.obj("info")
        val os = info.obj("os")
        val cpu = info.obj("cpu")
        val core = info.obj("versions").obj("core")
        val board = info.obj("baseboard")
        val vars = d.obj("vars")
        return Overview(
            name = vars.str("name") ?: os.str("hostname") ?: "Unraid",
            version = core.str("unraid") ?: vars.str("version") ?: "",
            bootEpochMs = parseTime(os.str("uptime")),
            cpu = listOfNotNull(cpu.str("manufacturer"), cpu.str("brand")).joinToString(" "),
            threads = cpu.int("threads"),
            board = listOfNotNull(board.str("manufacturer"), board.str("model")).joinToString(" "),
            kernel = core.str("kernel") ?: os.str("kernel") ?: "",
            api = core.str("api") ?: "",
        )
    }

    override suspend fun array(): ArrayInfo {
        val disk = """{ id name size status rotational temp numReads numWrites numErrors fsSize fsFree fsUsed
            type fsType transport warning critical isSpinning? }"""
        val a = api.run(
            """{ array { state capacity { kilobytes { used total } }
                 parityCheckStatus? { running paused progress speed status }
                 parities $disk disks $disk caches $disk boot $disk bootDevices? $disk } }""",
        ).obj("array")
        val kb = a.obj("capacity").obj("kilobytes")
        val p = a.obj("parityCheckStatus")
        val status = p.str("status")
        val paused = p.bool("paused") == true || status == "PAUSED"
        val boot = a.list("bootDevices").ifEmpty { listOfNotNull(a.optJSONObject("boot")) }
        return ArrayInfo(
            state = a.str("state") ?: "UNKNOWN",
            usedKb = kb.long("used") ?: 0,
            totalKb = kb.long("total") ?: 0,
            parities = a.list("parities").map(::disk).filter(::present),
            disks = a.list("disks").map(::disk).filter(::present),
            caches = a.list("caches").map(::disk).filter(::present),
            boot = boot.map(::disk),
            parity = ParityState(
                running = p.bool("running") == true || status == "RUNNING" || paused,
                paused = paused,
                percent = p.int("progress") ?: 0,
                speedMb = p.str("speed")?.toDoubleOrNull(),
            ),
        )
    }

    private fun present(d: Disk) = d.status != "DISK_NP" && (d.sizeKb > 0 || d.status != "DISK_OK")

    private fun disk(o: JSONObject): Disk {
        val transport = o.str("transport").orEmpty()
        val type = o.str("type").orEmpty()
        val temp = o.int("temp")?.takeIf { it > 0 }
        return Disk(
            id = o.str("id").orEmpty(),
            name = o.str("name").orEmpty(),
            kind = when {
                transport == "usb" && (type == "FLASH" || type == "BOOT") || type == "FLASH" -> DiskKind.USB
                o.bool("rotational") == true -> DiskKind.HDD
                else -> DiskKind.SSD
            },
            sizeKb = o.long("size") ?: 0,
            usedKb = o.long("fsUsed"),
            freeKb = o.long("fsFree"),
            fsSizeKb = o.long("fsSize"),
            temp = temp,
            // Older versions do not report spinning. Unraid shows no temperature for a sleeping disk.
            awake = o.bool("isSpinning") ?: (temp != null || o.bool("rotational") != true),
            errors = o.long("numErrors") ?: 0,
            reads = o.long("numReads") ?: 0,
            writes = o.long("numWrites") ?: 0,
            status = o.str("status") ?: "",
            fsType = o.str("fsType"),
            warning = o.int("warning"),
            critical = o.int("critical"),
        )
    }

    override suspend fun lastParity(): ParityRun? =
        api.run("{ parityHistory { date duration status errors } }").list("parityHistory")
            .map { ParityRun(parseTime(it.str("date")), it.long("duration"), it.int("errors") ?: 0, it.str("status").orEmpty()) }
            .maxByOrNull { it.epochMs ?: 0 }

    override suspend fun metrics(): Metrics {
        val m = api.run(
            """{ metrics { cpu { percentTotal cpus { percentTotal } } memory { total available percentTotal }
                 network? { name operstate rxSec txSec } } }""",
        ).obj("metrics")
        val cpu = m.obj("cpu")
        val mem = m.obj("memory")
        val total = mem.long("total") ?: 0
        // The bridge or bond carries the server's traffic. Container and VM interfaces only repeat it.
        val nets = m.list("network").filter { n -> REAL_NET.matches(n.str("name").orEmpty()) }
        val net = nets.minWithOrNull(
            compareBy({ n -> NET_ORDER.indexOfFirst { n.str("name")!!.startsWith(it) } }, { it.str("name")!! }),
        )
        return Metrics(
            cpu = cpu.dbl("percentTotal") ?: 0.0,
            cores = cpu.list("cpus").map { it.dbl("percentTotal") ?: 0.0 },
            memUsed = (total - (mem.long("available") ?: total)).coerceAtLeast(0),
            memTotal = total,
            memPercent = mem.dbl("percentTotal") ?: 0.0,
            net = net?.let { Net(it.str("name")!!, it.dbl("rxSec") ?: 0.0, it.dbl("txSec") ?: 0.0) },
        )
    }

    override suspend fun cpuTemp(): Int? {
        val sensors = api.run("{ metrics { id temperature? { sensors { type current { value unit } } } } }")
            .obj("metrics").obj("temperature").list("sensors")
        fun of(type: String) = sensors.filter { it.str("type") == type }.mapNotNull { s ->
            val c = s.obj("current")
            c.dbl("value")?.let { if (c.str("unit") == "FAHRENHEIT") (it - 32) / 1.8 else it }
        }.maxOrNull()
        return (of("CPU_PACKAGE") ?: of("CPU_CORE"))?.toInt()
    }

    override suspend fun containers(): List<Container> =
        api.run(
            """{ docker { containers { id names image state status autoStart autoStartOrder? autoStartWait?
                 isUpdateAvailable? iconUrl? webUiUrl? } } }""",
        ).obj("docker").list("containers").map { c ->
            Container(
                id = c.str("id").orEmpty(),
                name = c.optJSONArray("names")?.optString(0).orEmpty().trimStart('/'),
                image = c.str("image").orEmpty(),
                state = when (c.str("state")) { "RUNNING" -> Run.ON; "PAUSED" -> Run.PAUSED; else -> Run.OFF },
                status = c.str("status").orEmpty(),
                autoStart = c.bool("autoStart") == true,
                autoStartOrder = c.int("autoStartOrder"),
                autoStartWait = c.int("autoStartWait"),
                update = c.bool("isUpdateAvailable"),
                icon = c.str("iconUrl"),
                webUi = c.str("webUiUrl")?.takeIf { it.startsWith("http://") || it.startsWith("https://") },
            )
        }.sortedBy { it.name.lowercase() }

    override suspend fun vms(): List<Vm> =
        api.run("{ vms { domains { id name state } } }").obj("vms").list("domains").map { v ->
            Vm(
                v.str("id").orEmpty(), v.str("name") ?: "VM",
                when (v.str("state")) { "RUNNING", "IDLE" -> Run.ON; "PAUSED", "PMSUSPENDED" -> Run.PAUSED; else -> Run.OFF },
            )
        }.sortedBy { it.name.lowercase() }

    override suspend fun shares(): List<Share> =
        api.run("{ shares { id name comment used free cache include } }").list("shares").map { s ->
            Share(
                s.str("id").orEmpty(), s.str("name").orEmpty(), s.str("comment").orEmpty(),
                s.long("used") ?: 0, s.long("free") ?: 0, s.bool("cache") == true,
                s.optJSONArray("include").strings(),
            )
        }.sortedBy { it.name.lowercase() }

    override suspend fun notes(): Notes {
        val n = api.run(
            """{ notifications { overview { unread { total } }
                 list(filter: { type: UNREAD, offset: 0, limit: 50 }) {
                 id title subject description importance formattedTimestamp timestamp } } }""",
        ).obj("notifications")
        val list = n.list("list").map {
            val lines = listOfNotNull(it.str("subject"), it.str("description")).filter(String::isNotBlank).distinct()
            Note(
                it.str("id").orEmpty(), it.str("title").orEmpty(), lines.joinToString("\n"),
                it.str("importance") ?: "INFO", it.str("formattedTimestamp") ?: it.str("timestamp") ?: "",
            )
        }
        return Notes(n.obj("overview").obj("unread").int("total") ?: list.size, list)
    }

    override suspend fun ups(): List<Ups> =
        api.run("{ upsDevices { name status battery { chargeLevel estimatedRuntime } power { loadPercentage } } }")
            .list("upsDevices").map {
                Ups(
                    it.str("name").orEmpty(), it.str("status").orEmpty(),
                    it.obj("battery").int("chargeLevel") ?: 0, it.obj("battery").int("estimatedRuntime") ?: 0,
                    it.obj("power").int("loadPercentage") ?: 0,
                )
            }

    override suspend fun plugins(): List<String> =
        api.run("{ installedUnraidPlugins }").optJSONArray("installedUnraidPlugins").strings()
            .map { it.removeSuffix(".plg") }.sortedBy { it.lowercase() }

    override suspend fun systemLog(): List<String> =
        api.run("""{ logFile(path: "/var/log/syslog", lines: 300) { content } }""")
            .obj("logFile").str("content").orEmpty().trimEnd().lines()

    override suspend fun containerLog(id: String): List<String> =
        api.run(
            "query(${'$'}id: PrefixedID!) { docker { logs(id: ${'$'}id, tail: 300) { lines { message } } } }",
            JSONObject().put("id", id),
        ).obj("docker").obj("logs").list("lines").map { it.str("message").orEmpty() }

    override suspend fun docker(id: String, action: DockerAction) {
        val field = when (action) {
            DockerAction.START -> "start"
            DockerAction.STOP -> "stop"
            DockerAction.PAUSE -> "pause"
            DockerAction.RESUME -> "unpause"
            DockerAction.RESTART -> "restart"
            DockerAction.UPDATE -> "updateContainer"
        }
        try {
            mutateId("docker", field, id, "{ id }", action == DockerAction.UPDATE)
        } catch (e: UnsupportedException) {
            if (action != DockerAction.RESTART) throw e
            // Before API 4.36 there is no restart: stop, then start.
            mutateId("docker", "stop", id, "{ id }")
            mutateId("docker", "start", id, "{ id }")
        }
    }

    /**
     * Unraid replaces its whole autostart list with what we send, so every container has to be in it,
     * in the saved order and with its saved wait time. The list is read fresh right before.
     */
    override suspend fun setAutoStart(id: String, on: Boolean) {
        val all = containers()
        if (api.lacks("autoStartWait") || api.lacks("autoStartOrder")) throw UnsupportedException("autostart changes")
        if (all.none { it.id == id }) throw ApiException("The container is gone.")
        val entries = JSONArray()
        all.sortedBy { it.autoStartOrder ?: Int.MAX_VALUE }.forEach { c ->
            entries.put(
                JSONObject().put("id", c.id).put("autoStart", if (c.id == id) on else c.autoStart)
                    .put("wait", c.autoStartWait ?: 0),
            )
        }
        api.run(
            "mutation(${'$'}e: [DockerAutostartEntryInput!]!) { docker { updateAutostartConfiguration(entries: ${'$'}e) } }",
            JSONObject().put("e", entries),
        )
    }

    override suspend fun vm(id: String, action: VmAction) = mutateId(
        "vm",
        when (action) {
            VmAction.START -> "start"
            VmAction.STOP -> "stop"
            VmAction.PAUSE -> "pause"
            VmAction.RESUME -> "resume"
            VmAction.RESTART -> "reboot"
            VmAction.FORCE_STOP -> "forceStop"
        },
        id, "", action == VmAction.STOP || action == VmAction.RESTART,
    )

    private suspend fun mutateId(root: String, field: String, id: String, pick: String, long: Boolean = false) {
        api.run(
            "mutation(${'$'}id: PrefixedID!) { $root { $field(id: ${'$'}id) $pick } }",
            JSONObject().put("id", id), long,
        )
    }

    override suspend fun parity(action: ParityAction, correct: Boolean) {
        val field = when (action) {
            ParityAction.START -> "start(correct: $correct)"
            ParityAction.PAUSE -> "pause"
            ParityAction.RESUME -> "resume"
            ParityAction.CANCEL -> "cancel"
        }
        api.run("mutation { parityCheck { $field } }")
    }

    override suspend fun setArray(start: Boolean, passphrase: String?) {
        val input = JSONObject().put("desiredState", if (start) "START" else "STOP")
        if (start && !passphrase.isNullOrEmpty()) input.put("decryptionPassword", passphrase)
        api.run(
            "mutation(${'$'}i: ArrayStateInput!) { array { setState(input: ${'$'}i) { state } } }",
            JSONObject().put("i", input), long = true,
        )
    }

    override suspend fun archiveAll() {
        api.run("mutation { archiveAll { unread { total } } }")
    }

    private companion object {
        val REAL_NET = Regex("(br|bond|eth|en|wlan)\\d.*|en[pos]\\w+")
        val NET_ORDER = listOf("br", "bond", "eth", "en", "wlan")
    }
}

internal fun parseTime(s: String?): Long? {
    if (s.isNullOrBlank()) return null
    return runCatching { Instant.parse(s).toEpochMilli() }
        .recoverCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
}

internal fun JSONObject.obj(name: String): JSONObject = optJSONObject(name) ?: JSONObject()
internal fun JSONObject.list(name: String): List<JSONObject> =
    optJSONArray(name)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } ?: emptyList()
internal fun JSONObject.str(name: String): String? = if (isNull(name)) null else optString(name).takeIf { it.isNotEmpty() }
internal fun JSONObject.bool(name: String): Boolean? = if (isNull(name)) null else optBoolean(name)
internal fun JSONObject.dbl(name: String): Double? = if (isNull(name)) null else optDouble(name).takeIf { !it.isNaN() }
internal fun JSONObject.long(name: String): Long? = dbl(name)?.toLong()
internal fun JSONObject.int(name: String): Int? = dbl(name)?.toInt()
internal fun JSONArray?.strings(): List<String> = this?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
