package io.github.rozeraf.n3tweaks

// Parsers of dumpsys output. Samples from a real Nothing Phone (3) are in ParseTest.

data class UidPower(val uid: Int, val mAh: Double, val background: Double)

data class WakeLock(val uid: Int, val name: String, val ms: Long)

data class BatteryStats(
    val capacity: Double,
    val screenOnMs: Long,
    val screenOffMs: Long,
    val screenOnDrain: Double,
    val screenOffDrain: Double,
    val screen: Double,
    val uids: List<UidPower>,
    val locks: List<WakeLock>,
) {
    val onPerHour get() = perHour(screenOnDrain, screenOnMs)
    val offPerHour get() = perHour(screenOffDrain, screenOffMs)

    // percent of the battery per hour; null while there is too little data
    private fun perHour(mAh: Double, ms: Long): Double? =
        if (ms < 10 * 60_000 || capacity <= 0) null else mAh / capacity * 100 / (ms / 3_600_000.0)
}

// what BATTERY_CMD keeps of the (large) batterystats dump
const val BATTERY_CMD = "dumpsys batterystats --charged | grep -E " +
    "'^ +(UID |screen: |Wake lock |Time on battery|Screen (on|off)|Estimated battery capacity)'"

private val DURATION = Regex("(\\d+)(ms|d|h|m|s)")
private val UID_LINE = Regex("^ +UID (\\S+): ([\\d.]+)(.*)$")
private val FOREGROUND = Regex(" fg: ([\\d.]+)")
private val LOCK_LINE = Regex("^  Wake lock (\\S+) (.+?): ((?:\\d+(?:ms|d|h|m|s) ?)+)\\(")

fun parseDuration(s: String): Long = DURATION.findAll(s).sumOf {
    it.groupValues[1].toLong() * when (it.groupValues[2]) {
        "d" -> 86_400_000L
        "h" -> 3_600_000L
        "m" -> 60_000L
        "s" -> 1000L
        else -> 1L
    }
}

fun parseUid(s: String): Int? =
    if (s.startsWith("u0a")) s.drop(3).takeWhile { it.isDigit() }.toIntOrNull()?.plus(10_000) else s.toIntOrNull()

fun parseBattery(text: String): BatteryStats {
    val lines = text.lines()
    fun after(prefix: String) = lines.firstOrNull { it.trim().startsWith(prefix) }?.trim()?.removePrefix(prefix)
    fun duration(prefix: String) = after(prefix)?.let { parseDuration(it.substringBefore('(')) } ?: 0L
    fun number(prefix: String) = after(prefix)?.trim()?.substringBefore(' ')?.toDoubleOrNull() ?: 0.0

    val uids = lines.mapNotNull { line ->
        val m = UID_LINE.find(line) ?: return@mapNotNull null
        val uid = parseUid(m.groupValues[1]) ?: return@mapNotNull null
        val foreground = FOREGROUND.find(m.groupValues[3])?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
        val total = m.groupValues[2].toDoubleOrNull() ?: return@mapNotNull null
        UidPower(uid, total, (total - foreground).coerceAtLeast(0.0))
    }
    val locks = lines.mapNotNull { line ->
        val m = LOCK_LINE.find(line) ?: return@mapNotNull null
        WakeLock(parseUid(m.groupValues[1]) ?: return@mapNotNull null, m.groupValues[2], parseDuration(m.groupValues[3]))
    }
    return BatteryStats(
        capacity = number("Estimated battery capacity:"),
        screenOnMs = duration("Screen on:"),
        screenOffMs = duration("Time on battery screen off:"),
        screenOnDrain = number("Screen on discharge:"),
        screenOffDrain = number("Screen off discharge:"),
        screen = number("screen:"),
        uids = uids.sortedByDescending { it.mAh },
        locks = locks.sortedByDescending { it.ms },
    )
}

enum class ProcState(val title: String) {
    VISIBLE("Открыто и нужно сейчас"),
    BACKGROUND("Работает в фоне"),
    CACHED("В кеше"),
    SYSTEM("Система"),
}

data class Proc(val name: String, val pid: Int, val kb: Long, val state: ProcState)

data class Memory(val totalKb: Long, val availableKb: Long, val zramKb: Long, val procs: List<Proc>)

const val MEMORY_CMD = "cat /proc/meminfo; echo '## lru'; dumpsys activity lru; echo '## pss'; dumpsys meminfo"

private val LRU_LINE = Regex("^ +#\\d+: (\\w+) .*?(\\d+):([^/\\s]+)/")
private val PSS_LINE = Regex("^ +([\\d,]+)K: (.+) \\(pid (\\d+)")
private val ZRAM_LINE = Regex("ZRAM: +([\\d,]+)K")

private fun kb(s: String) = s.replace(",", "").toLongOrNull() ?: 0L

fun parseMemory(text: String): Memory {
    val (info, rest) = text.split("## lru", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
    val (lru, pss) = rest.split("## pss", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
    fun mem(key: String) = Regex("$key: +(\\d+)").find(info)?.groupValues?.get(1)?.toLongOrNull() ?: 0L

    val states = lru.lines().mapNotNull { LRU_LINE.find(it) }.associate { m ->
        m.groupValues[2].toInt() to when (m.groupValues[1]) {
            "fg", "top", "vis", "home" -> ProcState.VISIBLE
            "cch", "prev" -> ProcState.CACHED
            "pers", "psvc", "sys", "ntv" -> ProcState.SYSTEM
            else -> ProcState.BACKGROUND
        }
    }
    val procs = pss.lines()
        .dropWhile { !it.startsWith("Total PSS by process") }.drop(1)
        .takeWhile { it.isNotBlank() }
        .mapNotNull { PSS_LINE.find(it) }
        .map { m ->
            val pid = m.groupValues[3].toInt()
            // native processes are not in the activity manager's list
            Proc(m.groupValues[2], pid, kb(m.groupValues[1]), states[pid] ?: ProcState.SYSTEM)
        }
    return Memory(mem("MemTotal"), mem("MemAvailable"), ZRAM_LINE.find(pss)?.let { kb(it.groupValues[1]) } ?: 0, procs)
}

private val GAME = Regex("Name:([\\w.]+)")

/** Packages that `cmd game list-configs` shows with this frame rate. */
fun parseGames(text: String, fps: Int): Set<String> = text.lines().filter { "Fps:$fps" in it }
    .mapNotNull { GAME.find(it)?.groupValues?.get(1) }.toSet()

// compiled once: a Regex holds native memory, and the dump has thousands of lines
private val DEX_PKG = Regex("^ *\\[([\\w.]+)]$")
private val DEX_STATUS = Regex("\\[status=([\\w-]+)]")

/** Package → compiler filter of its main APK (the first status line of each package). */
fun parseDexopt(text: String): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    var pkg: String? = null
    for (line in text.lines()) {
        DEX_PKG.find(line)?.let { pkg = it.groupValues[1] }
        val status = DEX_STATUS.find(line)?.groupValues?.get(1) ?: continue
        pkg?.let { out.putIfAbsent(it, status) }
    }
    return out
}
