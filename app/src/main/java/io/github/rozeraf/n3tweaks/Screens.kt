package io.github.rozeraf.n3tweaks

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private fun fmt(v: Double) = String.format(Locale.getDefault(), if (v < 10) "%.1f" else "%.0f", v)

// share of a full battery; the raw number when the capacity is unknown
private fun Context.pct(mAh: Double, capacity: Double) =
    if (capacity > 0) "${fmt(mAh / capacity * 100)}%" else getString(R.string.u_mah, fmt(mAh))

private fun Context.mb(kb: Long) =
    if (kb >= 1_000_000) getString(R.string.u_gb, fmt(kb / 1_048_576.0)) else getString(R.string.u_mb, kb / 1024)

private fun Context.time(ms: Long): String {
    val min = ms / 60_000
    return when {
        min >= 60 -> getString(R.string.u_h_min, min / 60, min % 60)
        min > 0 -> getString(R.string.u_min, min)
        else -> getString(R.string.u_s, ms / 1000)
    }
}

fun appInfo(ctx: Context, pkg: String): ApplicationInfo? =
    runCatching { ctx.packageManager.getApplicationInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS) }.getOrNull()

private fun label(ctx: Context, info: ApplicationInfo) = info.loadLabel(ctx.packageManager).toString()

private val ApplicationInfo.isSystem get() = flags and ApplicationInfo.FLAG_SYSTEM != 0

// the app to show for a uid, and its name; shared system uids get a fixed name
private fun uidName(ctx: Context, uid: Int): Pair<String?, String> {
    val known = when (uid) {
        0 -> R.string.uid_kernel
        1000 -> R.string.uid_system
        1001 -> R.string.uid_phone
        1002 -> return null to "Bluetooth"
        1010 -> return null to "Wi-Fi"
        1013, 1046 -> R.string.uid_media
        1036 -> R.string.uid_log
        1041 -> R.string.uid_audio
        1047 -> R.string.uid_camera
        1082 -> R.string.uid_dex
        2000 -> R.string.uid_shell
        else -> null
    }
    if (known != null) return null to ctx.getString(known)
    val info = ctx.packageManager.getPackagesForUid(uid)?.firstNotNullOfOrNull { appInfo(ctx, it) }
        ?: return null to ctx.getString(R.string.uid_other, uid)
    return info.packageName to label(ctx, info)
}

private data class PowerRow(val pkg: String?, val name: String, val mAh: Double, val background: Double)

private data class BatteryUi(
    val stats: BatteryStats,
    val apps: List<PowerRow>,
    val locks: List<Pair<String, WakeLock>>,
    val tweaks: Map<String, Boolean>,
)

@Composable
fun BatteryScreen(pad: PaddingValues, refresh: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = remember { Settings(ctx) }
    var ui by remember { mutableStateOf<BatteryUi?>(null) }
    var failed by remember { mutableStateOf<Sh.Out?>(null) }
    var busy by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<String?>(null) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    LaunchedEffect(refresh) {
        val out = Sh.read(BATTERY_CMD)
        val stats = parseBattery(out.text)
        failed = out.takeIf { !it.ok || stats.capacity <= 0 }
        if (failed != null) return@LaunchedEffect
        val tweaks = settings.read()
        ui = withContext(Dispatchers.IO) {
            val apps = stats.uids.filter { it.mAh >= stats.capacity * 0.0005 }.take(20).map {
                val (pkg, name) = uidName(ctx, it.uid)
                PowerRow(pkg, name, it.mAh, it.background)
            }
            val locks = stats.locks.filter { it.ms >= 60_000 }.take(5).map { uidName(ctx, it.uid).second to it }
            BatteryUi(stats, apps, locks, tweaks)
        }
    }

    fun apply(t: SettingTweak, on: Boolean) {
        scope.launch {
            busy = true
            settings.set(t, on).let { if (!it.ok) toastFailed(ctx, ctx.getString(t.title), it) }
            ui = ui?.copy(tweaks = settings.read())
            busy = false
        }
    }

    failed?.let { return Failed(pad, it) }
    val u = ui ?: return Busy(pad)
    val s = u.stats
    val drained = s.screenOnDrain + s.screenOffDrain
    Page(pad) {
        if (!IS_PHONE3) {
            item { Notice(stringResource(R.string.other_phone), stringResource(R.string.other_phone_text)) }
        }
        item {
            fun line(id: Int, ms: Long, mAh: Double, perHour: Double?): String {
                val used = ctx.pct(mAh, s.capacity)
                return ctx.getString(id, ctx.time(ms), if (perHour == null) used else ctx.getString(R.string.per_hour, used, fmt(perHour)))
            }
            Hero(
                stringResource(R.string.bat_used),
                ctx.pct(drained, s.capacity),
                (drained / s.capacity).toFloat(),
                line(R.string.bat_on, s.screenOnMs, s.screenOnDrain, s.onPerHour) + "\n" +
                    line(R.string.bat_off, s.screenOffMs, s.screenOffDrain, s.offPerHour) + "\n" +
                    stringResource(R.string.capacity, stringResource(R.string.u_mah, fmt(s.capacity))),
            )
        }
        val tips = tips(ctx, u)
        if (tips.isNotEmpty()) {
            header(ctx.getString(R.string.tips))
            item { Group { tips.forEach { t -> Row(t.title, t.text, onClick = t.pkg?.let { p -> { open = p } }) } } }
        }
        header(ctx.getString(R.string.tweaks), ctx.getString(R.string.tweaks_note))
        item {
            Group {
                BATTERY_TWEAKS.forEach { t ->
                    val on = u.tweaks[t.key]
                    val fixed = on == true && !settings.canUndo(t)
                    val note = when {
                        on == null -> R.string.tweak_unread
                        fixed -> R.string.tweak_fixed
                        else -> t.desc
                    }
                    SwitchRow(stringResource(t.title), stringResource(note), on == true, !busy && on != null && !fixed) { want ->
                        scope.launch {
                            // without USB debugging nothing may be left to keep Shizuku alive
                            if (want && t.key == ADB_WIFI && Sh.run("settings get global adb_enabled").text.trim() != "1") {
                                ask = Ask(ctx.getString(R.string.adb_wifi_ask), ctx.getString(R.string.adb_wifi_ask_text), R.string.turn_off) {
                                    apply(t, true)
                                }
                            } else {
                                apply(t, want)
                            }
                        }
                    }
                }
            }
        }
        header(ctx.getString(R.string.who_uses), ctx.getString(R.string.who_uses_note))
        rows(listOf(PowerRow(null, ctx.getString(R.string.screen), s.screen, 0.0)).filter { it.mAh > 0 } + u.apps) { a ->
            Row(
                a.name,
                if (a.pkg != null) stringResource(R.string.background, ctx.pct(a.background, s.capacity)) else null,
                ctx.pct(a.mAh, s.capacity),
                a.pkg,
                onClick = a.pkg?.let { p -> { open = p } },
            )
        }
        if (u.locks.isNotEmpty()) {
            header(ctx.getString(R.string.locks), ctx.getString(R.string.locks_note))
            item { Group { u.locks.forEach { (who, l) -> Row(who, l.name, ctx.time(l.ms)) } } }
        }
    }
    open?.let { AppSheet(it) { open = null } }
    ask?.let { AskDialog(it) { ask = null } }
}

private data class Tip(val title: String, val text: String, val pkg: String? = null)

private fun tips(ctx: Context, u: BatteryUi): List<Tip> = buildList {
    val s = u.stats
    // short breaks always look bad: the phone needs time to fall asleep
    val off = s.offPerHour.takeIf { s.screenOffMs >= 3_600_000 }
    if (off != null && off > 1.5) {
        add(Tip(ctx.getString(R.string.tip_sleep), ctx.getString(R.string.tip_sleep_text, fmt(off))))
    }
    val heavy = u.apps.filter { it.pkg != null && it.background > s.capacity * 0.005 }
    // system apps cannot be limited from here, so there is nothing to advise
    heavy.filter { appInfo(ctx, it.pkg!!)?.isSystem == false }.take(3).forEach {
        add(Tip(ctx.getString(R.string.tip_bg, it.name), ctx.getString(R.string.tip_bg_text, ctx.pct(it.background, s.capacity)), it.pkg))
    }
    if (u.tweaks[ADB_WIFI] == false) add(Tip(ctx.getString(R.string.tip_adb), ctx.getString(R.string.tip_adb_text)))
    if (isEmpty() && heavy.isEmpty() && off != null) add(Tip(ctx.getString(R.string.tip_ok), ctx.getString(R.string.tip_ok_text)))
}

private data class MemApp(val pkg: String?, val name: String, val kb: Long, val state: ProcState, val count: Int)

private data class MemoryUi(val mem: Memory, val apps: List<MemApp>)

@Composable
fun MemoryScreen(pad: PaddingValues, refresh: Int) {
    val ctx = LocalContext.current
    var ui by remember { mutableStateOf<MemoryUi?>(null) }
    var failed by remember { mutableStateOf<Sh.Out?>(null) }
    var open by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(refresh, reload) {
        val out = Sh.read(MEMORY_CMD)
        val mem = parseMemory(out.text)
        failed = out.takeIf { !it.ok || mem.totalKb == 0L || mem.procs.isEmpty() }
        if (failed != null) return@LaunchedEffect
        ui = withContext(Dispatchers.IO) {
            val apps = mem.procs.groupBy { it.name.substringBefore(':') }.map { (name, procs) ->
                val info = appInfo(ctx, name)
                // an app is as important as its most important process
                MemApp(info?.packageName, info?.let { label(ctx, it) } ?: name, procs.sumOf { it.kb }, procs.minOf { it.state }, procs.size)
            }
            MemoryUi(mem, apps.sortedByDescending { it.kb })
        }
    }
    failed?.let { return Failed(pad, it) }
    val u = ui ?: return Busy(pad)
    val used = u.mem.totalKb - u.mem.availableKb
    Page(pad) {
        item {
            Hero(
                stringResource(R.string.mem_free, ctx.mb(u.mem.totalKb)),
                ctx.mb(u.mem.availableKb),
                used.toFloat() / u.mem.totalKb,
                stringResource(R.string.mem_used, ctx.mb(used), ctx.mb(u.mem.zramKb)) + "\n" +
                    stringResource(if (u.mem.availableKb > u.mem.totalKb / 4) R.string.mem_ok else R.string.mem_low),
            )
        }
        ProcState.entries.forEach { state ->
            val list = u.apps.filter { it.state == state }
            if (list.isEmpty()) return@forEach
            val (title, note) = when (state) {
                ProcState.VISIBLE -> R.string.st_visible to R.string.st_visible_note
                ProcState.BACKGROUND -> R.string.st_background to R.string.st_background_note
                ProcState.CACHED -> R.string.st_cached to R.string.st_cached_note
                ProcState.SYSTEM -> R.string.st_system to R.string.st_system_note
            }
            header(ctx.getString(R.string.mem_group, ctx.getString(title), ctx.mb(list.sumOf { it.kb })), ctx.getString(note))
            val (shown, rest) = list.partition { it.kb >= 10_240 }
            // null is the last row, the sum of the small ones
            rows(if (rest.isEmpty()) shown else shown + null) { a ->
                if (a == null) {
                    Row(stringResource(R.string.mem_rest, rest.size), stringResource(R.string.mem_rest_note), ctx.mb(rest.sumOf { it.kb }))
                } else {
                    Row(
                        a.name,
                        if (a.count > 1) stringResource(R.string.processes, a.count) else null,
                        ctx.mb(a.kb),
                        a.pkg,
                        onClick = a.pkg?.let { p -> { open = p } },
                    )
                }
            }
        }
    }
    open?.let { AppSheet(it) { changed -> open = null; if (changed) reload++ } }
}

/** Actions for one app; system apps can only be opened in the system settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppSheet(pkg: String, onClose: (changed: Boolean) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val info = remember(pkg) { appInfo(ctx, pkg) } ?: return
    val name = remember(pkg) { label(ctx, info) }
    var limited by remember(pkg) { mutableStateOf<Boolean?>(null) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    suspend fun read() = Sh.run("cmd appops get $pkg RUN_ANY_IN_BACKGROUND").let { if (it.ok) "ignore" in it.text else null }
    LaunchedEffect(pkg) { limited = read() }
    ModalBottomSheet(onDismissRequest = { onClose(false) }) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(name, style = MaterialTheme.typography.headlineSmall)
            Text(pkg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (info.isSystem || pkg == ctx.packageName || pkg == SHIZUKU) {
                Text(stringResource(R.string.sheet_protected))
            } else {
                SwitchRow(stringResource(R.string.limit), stringResource(R.string.limit_desc), limited == true, limited != null) { on ->
                    scope.launch {
                        limited = null
                        // noted before the command: the sheet may be closed before it ends
                        if (on) Changes(ctx).markLimited(pkg, true)
                        val out = Sh.run(limitCmd(pkg, on))
                        if (out.ok) Changes(ctx).markLimited(pkg, on) else toastFailed(ctx, ctx.getString(R.string.limit), out)
                        limited = read()
                    }
                }
                Button(onClick = {
                    ask = Ask(ctx.getString(R.string.stop_ask, name), ctx.getString(R.string.stop_ask_text), R.string.stop_do) {
                        scope.launch {
                            val out = Sh.run("am force-stop $pkg")
                            if (out.ok) onClose(true) else toastFailed(ctx, name, out)
                        }
                    }
                }) { Text(stringResource(R.string.stop)) }
            }
            OutlinedButton(onClick = {
                ctx.startActivity(Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null)))
            }) { Text(stringResource(R.string.open_settings)) }
        }
    }
    ask?.let { AskDialog(it) { ask = null } }
}

private data class GameRow(val pkg: String, val name: String, val want: Boolean, val applied: Boolean)

@Composable
fun GamesScreen(pad: PaddingValues, refresh: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val games = remember { Games(ctx) }
    var all by remember { mutableStateOf(games.all) }
    var rows by remember { mutableStateOf<List<GameRow>?>(null) }
    var busy by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }

    suspend fun apply(verify: Boolean = false) {
        busy = true
        failed = !games.sync(verify)
        games.schedule()
        rows = withContext(Dispatchers.IO) {
            games.installed().map { GameRow(it.packageName, label(ctx, it), games.isWanted(it.packageName), games.isApplied(it)) }
                .sortedBy { it.name.lowercase() }
        }
        busy = false
    }
    LaunchedEffect(refresh) { apply(verify = true) }
    val list = rows ?: return Busy(pad)
    Page(pad) {
        item {
            Group {
                SwitchRow(stringResource(R.string.games_all), stringResource(R.string.games_all_desc), all, !busy) { on ->
                    all = on
                    games.all = on
                    scope.launch { apply() }
                }
            }
        }
        if (failed) {
            item { Notice(stringResource(R.string.games_failed), stringResource(R.string.games_failed_text), error = true) }
        }
        header(ctx.getString(R.string.games_count, list.size), ctx.getString(if (list.isEmpty()) R.string.games_none else R.string.games_note))
        rows(list) { g ->
            val note = when {
                g.want && !g.applied -> R.string.game_waiting
                g.applied -> R.string.game_on
                else -> R.string.game_off
            }
            SwitchRow(g.name, stringResource(note), g.want, !busy, g.pkg) { on ->
                games.setWanted(g.pkg, on)
                scope.launch { apply() }
            }
        }
    }
}

private data class DexRow(val pkg: String, val name: String, val filter: String)

private data class SystemUi(val apps: List<DexRow>, val disabled: Map<String, Boolean>, val changes: List<Int>)

@Composable
fun SystemScreen(pad: PaddingValues, refresh: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val changes = remember { Changes(ctx) }
    var ui by remember { mutableStateOf<SystemUi?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf<Sh.Out?>(null) }
    var ask by remember { mutableStateOf<Ask?>(null) }

    suspend fun load() {
        val out = Sh.read("dumpsys package dexopt")
        val dex = parseDexopt(out.text)
        failed = out.takeIf { !it.ok || dex.isEmpty() }
        if (failed != null) return
        val tweaks = Settings(ctx).let { s -> s.read().filter { (key, on) -> on && s.canUndo(BATTERY_TWEAKS.first { it.key == key }) }.size }
        ui = withContext(Dispatchers.IO) {
            val apps = ctx.packageManager.getInstalledApplications(0).filter { !it.isSystem && it.packageName in dex }
                .map { DexRow(it.packageName, label(ctx, it), dex.getValue(it.packageName)) }
                .sortedWith(compareBy({ it.filter == "speed-profile" }, { it.name.lowercase() }))
            val disabled = JUNK.flatMap { it.pkgs }.mapNotNull { p -> appInfo(ctx, p)?.let { p to !it.enabled } }.toMap()
            SystemUi(apps, disabled, listOf(tweaks, changes.disabled.size, changes.limited.size, Games(ctx).appliedCount))
        }
    }

    // one command per action: it runs to the end even if the tab is closed
    fun act(title: String, cmd: String, after: () -> Unit = {}) {
        scope.launch {
            busy = title
            val out = Sh.run(cmd, timeoutMs = 600_000)
            val ok = out.ok && "Failure" !in out.text
            load()
            busy = null
            if (ok) after() else toastFailed(ctx, title, out)
        }
    }

    fun toggle(title: String, pkgs: List<String>, on: Boolean) {
        // noted before the command: the tab may be closed before it ends
        if (!on) changes.markDisabled(pkgs, true)
        act(title, pkgs.joinToString(" && ") { enableCmd(it, on) }) { if (on) changes.markDisabled(pkgs, false) }
    }
    LaunchedEffect(refresh) { load() }
    failed?.let { return Failed(pad, it) }
    val u = ui ?: return Busy(pad)
    val junk = JUNK.map { j -> j to j.pkgs.filter { it in u.disabled } }.filter { it.second.isNotEmpty() }
    Page(pad) {
        busy?.let { item { Notice(it, stringResource(R.string.working)) } }
        if (junk.isNotEmpty()) {
            header(ctx.getString(R.string.junk), ctx.getString(R.string.junk_note))
            item {
                Group {
                    junk.forEach { (j, here) ->
                        val title = stringResource(j.title)
                        SwitchRow(title, stringResource(j.desc), here.any { u.disabled[it] == false }, busy == null) { on ->
                            if (on) {
                                toggle(title, here, true)
                            } else {
                                ask = Ask(ctx.getString(R.string.junk_ask, title), ctx.getString(R.string.junk_ask_text), R.string.turn_off) {
                                    toggle(title, here.filter { u.disabled[it] == false }, false)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (u.changes.any { it > 0 }) {
            header(ctx.getString(R.string.restore), ctx.getString(R.string.restore_note, *u.changes.toTypedArray()))
            item {
                OutlinedButton(
                    modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
                    enabled = busy == null,
                    onClick = {
                        ask = Ask(ctx.getString(R.string.restore_ask), ctx.getString(R.string.restore_ask_text), R.string.restore_do) {
                            scope.launch {
                                busy = ctx.getString(R.string.restore)
                                val ok = changes.restoreAll()
                                load()
                                busy = null
                                toast(ctx, ctx.getString(if (ok) R.string.restore_done else R.string.restore_failed))
                            }
                        }
                    },
                ) { Text(stringResource(R.string.restore_do)) }
            }
        }
        header(ctx.getString(R.string.compile), ctx.getString(R.string.compile_note))
        rows(u.apps) { a ->
            val note = when (a.filter) {
                "verify" -> stringResource(R.string.dex_verify)
                "speed-profile" -> stringResource(R.string.dex_profile)
                "speed" -> stringResource(R.string.dex_speed)
                else -> a.filter
            }
            Row(a.name, note, icon = a.pkg, trailing = if (a.filter == "speed-profile") null else {
                {
                    TextButton(
                        enabled = busy == null,
                        onClick = {
                            act(a.name, "cmd package compile -m speed-profile -f ${a.pkg}") {
                                if (ui?.apps?.any { it.pkg == a.pkg && it.filter == "verify" } == true) {
                                    toast(ctx, ctx.getString(R.string.dex_no_profile, a.name))
                                }
                            }
                        },
                    ) { Text(stringResource(if (a.filter == "speed") R.string.dex_redo else R.string.dex_do)) }
                }
            })
        }
    }
    ask?.let { AskDialog(it) { ask = null } }
}
