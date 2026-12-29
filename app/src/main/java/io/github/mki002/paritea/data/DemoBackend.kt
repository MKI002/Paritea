package io.github.mki002.paritea.data

import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.sin

/** A made-up server, so the app can be tried without one. Nothing here touches the network. */
class DemoBackend(private val now: () -> Long = System::currentTimeMillis, private val lag: Long = 450) : Backend {
    private val born = now()
    private var started = true
    private var checkFrom: Long? = null
    private var pausedAt: Int? = null
    private var notes = listOf(
        Note("n1", "Docker updates available", "mealie and uptime-kuma", "INFO", "Today, 04:12"),
        Note("n2", "Parity check finished", "0 errors", "INFO", "Yesterday, 18:40"),
    )

    private fun tb(v: Double) = (v * 1e9).toLong()
    private fun hdd(n: String, size: Double, percent: Int?, temp: Int?) = Disk(
        n, n, DiskKind.HDD, tb(size), percent?.let { tb(size * it / 100) }, percent?.let { tb(size * (100 - it) / 100) },
        percent?.let { tb(size) }, temp, temp != null, 0, 184_220, 20_131, "DISK_OK", percent?.let { "xfs" }, 85, 95,
    )

    private val parities = listOf(hdd("parity", 16.0, null, null))
    private val disks = listOf(hdd("disk1", 16.0, 92, 36), hdd("disk2", 16.0, 86, null), hdd("disk3", 14.0, 63, 38), hdd("disk4", 10.0, 41, null))
    private val caches = listOf(
        hdd("cache", 2.0, 57, 44).copy(kind = DiskKind.SSD, fsType = "zfs"),
        hdd("cache2", 2.0, null, 43).copy(kind = DiskKind.SSD),
        hdd("vms", 1.0, 48, 41).copy(kind = DiskKind.SSD, fsType = "btrfs"),
    )
    private val boot = listOf(hdd("flash", 0.032, 6, null).copy(kind = DiskKind.USB, awake = true, fsType = "vfat"))

    private var cts = listOf(
        "adguard-home" to 0, "bookstack" to 0, "dozzle" to 2, "home-assistant" to 0, "immich" to 0, "mariadb" to 0,
        "mealie" to 1, "nextcloud" to 0, "paperless-ngx" to 0, "redis" to 0, "stirling-pdf" to 2, "syncthing" to 0,
        "uptime-kuma" to 1, "vaultwarden" to 0,
    ).mapIndexed { i, (n, s) ->
        Container(
            n, n, "example/$n:latest", if (s == 2) Run.OFF else Run.ON, if (s == 2) "Exited (0) 3 days ago" else "Up 19 days",
            s != 2, i, 0, s == 1, null, if (n == "mariadb" || n == "redis") null else "http://localhost/$n",
        )
    }
    private var vms = listOf(Vm("win", "Windows 11", Run.ON), Vm("ubu", "Ubuntu", Run.OFF))

    override suspend fun overview() = Overview(
        "Demo server", "7.3.3", born - 19 * 86_400_000L, "Intel Core i5-12400", 12, "Example board", "6.12.24", "4.37.0",
    )

    private fun percent(): Int? = pausedAt ?: checkFrom?.let { ((now() - it) / 4000).toInt().coerceAtMost(100) }

    override suspend fun array(): ArrayInfo {
        val p = percent()
        if (p == 100) checkFrom = null
        fun rest(l: List<Disk>) = if (started) l else l.map { it.copy(usedKb = null, freeKb = null, fsSizeKb = null) }
        return ArrayInfo(
            if (started) "STARTED" else "STOPPED",
            if (started) disks.sumOf { it.usedKb ?: 0 } else 0, if (started) disks.sumOf { it.fsSizeKb ?: 0 } else 0,
            parities, rest(disks), rest(caches), boot,
            ParityState(p != null && p < 100, pausedAt != null, p ?: 0, if (pausedAt == null) 212.0 else 0.0),
        )
    }

    override suspend fun lastParity() = ParityRun(born - 26 * 86_400_000L, 92_460, 0, "COMPLETED")

    private fun wave(seed: Int) = abs(sin(now() / 3100.0 + seed * 1.7) * sin(now() / 7300.0 + seed))

    override suspend fun metrics(): Metrics {
        val cores = List(12) { 3 + 55 * wave(it) }
        val used = (13.4 + wave(3)) * 1073741824
        val total = 32.0 * 1073741824
        return Metrics(cores.average(), cores, used.toLong(), total.toLong(), used / total * 100, Net("br0", 4.1e7 * wave(1), 5.2e6 * wave(2)))
    }

    override suspend fun cpuTemp() = 44 + (wave(5) * 6).toInt()
    override suspend fun containers() = cts
    override suspend fun vms() = vms
    override suspend fun shares() = listOf(
        Share("appdata", "appdata", "Application data", tb(0.31), tb(0.86), true, emptyList()),
        Share("backups", "backups", "Backups of PCs and phones", tb(1.7), tb(19.4), true, emptyList()),
        Share("documents", "documents", "Scans and papers", tb(0.046), tb(19.4), true, emptyList()),
        Share("isos", "isos", "ISO images", tb(0.018), tb(19.4), false, listOf("disk1")),
        Share("media", "media", "Films, series, music", tb(36.2), tb(19.4), false, emptyList()),
        Share("system", "system", "", tb(0.064), tb(0.86), true, emptyList()),
    )

    override suspend fun notes() = Notes(notes.size, notes)
    override suspend fun ups() = listOf(Ups("ups", "ONLINE", 100, 2520, 11))
    override suspend fun plugins() = listOf("community.applications", "fix.common.problems", "unassigned.devices", "user.scripts")
    override suspend fun systemLog() = List(40) { "Dec 29 09:%02d:07 demo kernel: made-up line %d of the demo server".format(it, it + 1) }
    override suspend fun containerLog(id: String) = List(30) { "[info] $id: made-up log line ${it + 1}" }

    override suspend fun docker(id: String, action: DockerAction) {
        delay(if (action == DockerAction.UPDATE) lag * 4 else lag)
        cts = cts.map {
            if (it.id != id) it else when (action) {
                DockerAction.START, DockerAction.RESTART, DockerAction.RESUME -> it.copy(state = Run.ON, status = "Up 1 second")
                DockerAction.STOP -> it.copy(state = Run.OFF, status = "Exited (0) 1 second ago")
                DockerAction.PAUSE -> it.copy(state = Run.PAUSED, status = "Up 19 days (Paused)")
                DockerAction.UPDATE -> it.copy(update = false)
            }
        }
    }

    override suspend fun setAutoStart(id: String, on: Boolean) {
        delay(lag)
        cts = cts.map { if (it.id == id) it.copy(autoStart = on) else it }
    }

    override suspend fun vm(id: String, action: VmAction) {
        delay(lag)
        val to = when (action) {
            VmAction.START, VmAction.RESUME, VmAction.RESTART -> Run.ON
            VmAction.PAUSE -> Run.PAUSED
            VmAction.STOP, VmAction.FORCE_STOP -> Run.OFF
        }
        vms = vms.map { if (it.id == id) it.copy(state = to) else it }
    }

    override suspend fun parity(action: ParityAction, correct: Boolean) {
        delay(lag)
        when (action) {
            ParityAction.START -> { checkFrom = now(); pausedAt = null }
            ParityAction.PAUSE -> pausedAt = percent()
            ParityAction.RESUME -> { checkFrom = now() - (pausedAt ?: 0) * 4000L; pausedAt = null }
            ParityAction.CANCEL -> { checkFrom = null; pausedAt = null }
        }
    }

    override suspend fun setArray(start: Boolean, passphrase: String?) {
        delay(lag * 2)
        started = start
        checkFrom = null
        pausedAt = null
    }

    override suspend fun archiveAll() {
        delay(lag)
        notes = emptyList()
    }
}
