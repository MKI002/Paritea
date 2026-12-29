package io.github.mki002.paritea.data

/** One saved server. The API key is kept apart, encrypted (see ServerStore). */
data class Server(
    val id: String,
    val name: String,
    val url: String,
    /** SHA-256 of a self-signed certificate the person accepted, or null. */
    val certPin: String? = null,
    val demo: Boolean = false,
)

data class Overview(
    val name: String,
    val version: String,
    val bootEpochMs: Long?,
    val cpu: String,
    val threads: Int?,
    val board: String,
    val kernel: String,
    val api: String,
)

enum class DiskKind { HDD, SSD, USB }

data class Disk(
    val id: String,
    val name: String,
    val kind: DiskKind,
    val sizeKb: Long,
    val usedKb: Long?,
    val freeKb: Long?,
    val fsSizeKb: Long?,
    val temp: Int?,
    val awake: Boolean,
    val errors: Long,
    val reads: Long,
    val writes: Long,
    val status: String,
    val fsType: String?,
    val warning: Int?,
    val critical: Int?,
) {
    val usedPercent: Int?
        get() = if (fsSizeKb != null && fsSizeKb > 0 && usedKb != null) (usedKb * 100 / fsSizeKb).toInt() else null
    val encrypted: Boolean get() = fsType?.startsWith("luks", ignoreCase = true) == true
}

data class Pool(val title: String, val disks: List<Disk>)

data class ParityState(val running: Boolean, val paused: Boolean, val percent: Int, val speedMb: Double?)

data class ArrayInfo(
    val state: String,
    val usedKb: Long,
    val totalKb: Long,
    val parities: List<Disk>,
    val disks: List<Disk>,
    val caches: List<Disk>,
    val boot: List<Disk>,
    val parity: ParityState,
) {
    val started: Boolean get() = state == "STARTED"
    val encrypted: Boolean get() = (disks + caches).any { it.encrypted }

    /** Array devices, then every pool this server really has, then the boot device. */
    val groups: List<Pool>
        get() = buildList {
            if (parities.isNotEmpty() || disks.isNotEmpty()) add(Pool("Array Devices", parities + disks))
            poolsOf(caches).forEach { (n, d) -> add(Pool("Pool: $n", d)) }
            if (boot.isNotEmpty()) add(Pool("Boot Device", boot))
        }
}

/** Unraid names the devices of the pool "cache" cache, cache2, cache3 and so on. */
fun poolsOf(devices: List<Disk>): List<Pair<String, List<Disk>>> {
    val names = devices.map { it.name }.toSet()
    return devices.groupBy { d ->
        val base = d.name.trimEnd { it.isDigit() }
        if (base.isNotEmpty() && base != d.name && base in names) base else d.name
    }.toList()
}

data class ParityRun(val epochMs: Long?, val seconds: Long?, val errors: Int, val status: String)

data class Metrics(
    val cpu: Double,
    val cores: List<Double>,
    val memUsed: Long,
    val memTotal: Long,
    val memPercent: Double,
    /** Null when this Unraid version does not report network speed. */
    val net: Net?,
)

data class Net(val name: String, val inBytes: Double, val outBytes: Double)

enum class Run { ON, PAUSED, OFF }

data class Container(
    val id: String,
    val name: String,
    val image: String,
    val state: Run,
    val status: String,
    val autoStart: Boolean,
    val autoStartOrder: Int?,
    val autoStartWait: Int?,
    /** Null when Unraid does not know. */
    val update: Boolean?,
    val icon: String?,
    val webUi: String?,
) {
    val key: String get() = "ct:$name"
}

data class Vm(val id: String, val name: String, val state: Run)

data class Share(
    val id: String,
    val name: String,
    val comment: String,
    val usedKb: Long,
    val freeKb: Long,
    val cached: Boolean,
    val include: List<String>,
)

data class Note(val id: String, val title: String, val text: String, val importance: String, val time: String)

data class Notes(val unread: Int, val list: List<Note>)

data class Ups(val name: String, val status: String, val charge: Int, val runtimeSec: Int, val load: Int)

enum class DockerAction { START, STOP, PAUSE, RESUME, RESTART, UPDATE }
enum class VmAction { START, STOP, PAUSE, RESUME, RESTART, FORCE_STOP }
enum class ParityAction { START, PAUSE, RESUME, CANCEL }

/** Everything the screens need from a server. Implemented by the real API and by the demo. */
interface Backend {
    suspend fun overview(): Overview
    suspend fun array(): ArrayInfo
    suspend fun lastParity(): ParityRun?
    suspend fun metrics(): Metrics
    suspend fun cpuTemp(): Int?
    suspend fun containers(): List<Container>
    suspend fun vms(): List<Vm>
    suspend fun shares(): List<Share>
    suspend fun notes(): Notes
    suspend fun ups(): List<Ups>
    suspend fun plugins(): List<String>
    suspend fun systemLog(): List<String>
    suspend fun containerLog(id: String): List<String>

    suspend fun docker(id: String, action: DockerAction)
    suspend fun setAutoStart(id: String, on: Boolean)
    suspend fun vm(id: String, action: VmAction)
    suspend fun parity(action: ParityAction, correct: Boolean)
    suspend fun setArray(start: Boolean, passphrase: String?)
    suspend fun archiveAll()
}

/** An error whose message can be shown to the person as it is. */
open class ApiException(message: String) : Exception(message)
class AuthException : ApiException("The server refused the API key.")
class UnsupportedException(what: String) : ApiException("This Unraid version does not offer $what yet.")
class ForbiddenException : ApiException("The API key is not allowed to do this.")
