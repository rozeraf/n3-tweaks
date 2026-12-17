package io.github.rozeraf.n3tweaks

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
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

/** The app whose sheet is open, and the figure it was opened for. */
private data class OpenApp(val pkg: String, val usage: String)

private fun Context.openBattery(a: PowerRow, capacity: Double) = a.pkg?.let {
    OpenApp(it, getString(R.string.use_battery, pct(a.mAh, capacity), pct(a.background, capacity)))
}

private fun Context.lockName(name: String) = when {
    name.startsWith("*job*") -> getString(R.string.lock_job)
    name.startsWith("*alarm*") || name.startsWith("*walarm*") -> getString(R.string.lock_alarm)
    name.startsWith("*sync*") -> getString(R.string.lock_sync)
    else -> name.take(40)
}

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
    var loading by remember { mutableStateOf(true) }
    var open by remember { mutableStateOf<OpenApp?>(null) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    LaunchedEffect(refresh) {
        loading = true
        failed = null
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
        loading = false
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
    val unassigned = drained - s.screen - s.uids.sumOf { it.mAh }
    val top = u.apps.filter { it.pkg != null && it.background > s.capacity * 0.001 }.maxByOrNull { it.background }
    Page(pad, loading || busy) {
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
                listOfNotNull(
                    top?.let { ctx.getString(R.string.bat_top, it.name, ctx.pct(it.background, s.capacity)) },
                    line(R.string.bat_on, s.screenOnMs, s.screenOnDrain, s.onPerHour),
                    line(R.string.bat_off, s.screenOffMs, s.screenOffDrain, s.offPerHour),
                    ctx.getString(R.string.capacity, ctx.getString(R.string.u_mah, fmt(s.capacity))),
                ).joinToString("\n"),
            )
        }
        val tips = tips(ctx, u)
        if (tips.isNotEmpty()) {
            header(ctx.getString(R.string.tips))
            item { Group { tips.forEach { t -> Row(t.title, t.text, onClick = t.app?.let { a -> { open = a } }) } } }
        }
        header(ctx.getString(R.string.tweaks), ctx.getString(R.string.tweaks_note))
        item {
            Group {
                BATTERY_TWEAKS.forEach { t ->
                    val on = u.tweaks[t.key]
                    if (on == true && !settings.canUndo(t)) {
                        val note = if (t.key == ADB_WIFI) R.string.tweak_fixed_adb else R.string.tweak_fixed
                        Row(stringResource(t.title), stringResource(note), stringResource(R.string.tweak_done))
                        return@forEach
                    }
                    val note = if (on == null) R.string.tweak_unread else t.desc
                    SwitchRow(stringResource(t.title), stringResource(note), on == true, !busy && on != null) { want ->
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
        val screen = PowerRow(null, ctx.getString(R.string.screen), s.screen, 0.0).takeIf { it.mAh > 0 }
        // null is the last row: what Android could not assign to anything
        rows(listOfNotNull(screen) + u.apps + if (unassigned > s.capacity * 0.0005) listOf(null) else emptyList()) { a ->
            if (a == null) {
                Row(stringResource(R.string.unassigned), stringResource(R.string.unassigned_note), ctx.pct(unassigned, s.capacity))
            } else {
                Row(
                    a.name,
                    if (a.pkg != null) stringResource(R.string.background, ctx.pct(a.background, s.capacity)) else null,
                    ctx.pct(a.mAh, s.capacity),
                    a.pkg,
                    onClick = ctx.openBattery(a, s.capacity)?.let { app -> { open = app } },
                )
            }
        }
        if (u.locks.isNotEmpty()) {
            header(ctx.getString(R.string.locks), ctx.getString(R.string.locks_note))
            item { Group { u.locks.forEach { (who, l) -> Row(who, ctx.lockName(l.name), ctx.time(l.ms)) } } }
        }
    }
    open?.let { AppSheet(it) { open = null } }
    ask?.let { AskDialog(it) { ask = null } }
}

private data class Tip(val title: String, val text: String, val app: OpenApp? = null)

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
        add(Tip(ctx.getString(R.string.tip_bg, it.name), ctx.getString(R.string.tip_bg_text, ctx.pct(it.background, s.capacity)), ctx.openBattery(it, s.capacity)))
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
    var open by remember { mutableStateOf<OpenApp?>(null) }
    var reload by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var showSystem by remember { mutableStateOf(false) }
    LaunchedEffect(refresh, reload) {
        loading = true
        failed = null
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
        loading = false
    }
    failed?.let { return Failed(pad, it) }
    val u = ui ?: return Busy(pad)
    val used = u.mem.totalKb - u.mem.availableKb
    Page(pad, loading) {
        item {
            Hero(
                stringResource(R.string.mem_free, ctx.mb(u.mem.totalKb)),
                ctx.mb(u.mem.availableKb),
                u.mem.availableKb.toFloat() / u.mem.totalKb,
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
            if (state == ProcState.SYSTEM) {
                item {
                    Group {
                        Row(
                            if (showSystem) stringResource(R.string.sys_hide) else stringResource(R.string.sys_show, list.sumOf { it.count }),
                            null,
                            onClick = { showSystem = !showSystem },
                        )
                    }
                }
                if (!showSystem) return@forEach
            }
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
                        onClick = a.pkg?.let { p ->
                            { open = OpenApp(p, ctx.getString(R.string.use_memory, ctx.mb(a.kb), a.count)) }
                        },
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
private fun AppSheet(app: OpenApp, onClose: (changed: Boolean) -> Unit) {
    val ctx = LocalContext.current
    val pkg = app.pkg
    val scope = rememberCoroutineScope()
    val info = remember(pkg) { appInfo(ctx, pkg) } ?: return
    val name = remember(pkg) { label(ctx, info) }
    val vpn = remember(pkg) {
        ctx.packageManager.queryIntentServices(Intent(VpnService.SERVICE_INTERFACE).setPackage(pkg), 0).isNotEmpty()
    }
    fun withVpn(text: Int, vpnText: Int) = if (vpn) "${ctx.getString(text)} ${ctx.getString(vpnText)}" else ctx.getString(text)
    var limited by remember(pkg) { mutableStateOf<Boolean?>(null) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    suspend fun read() = Sh.run("cmd appops get $pkg RUN_ANY_IN_BACKGROUND").let { if (it.ok) "ignore" in it.text else null }
    LaunchedEffect(pkg) { limited = read() }
    ModalBottomSheet(onDismissRequest = { onClose(false) }) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp).navigationBarsPadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // in line with the text of the switch row
            val inset = Modifier.padding(horizontal = 16.dp)
            Text(name, inset, style = MaterialTheme.typography.headlineSmall)
            Text(app.usage, inset, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            if (info.isSystem || pkg == ctx.packageName || pkg == SHIZUKU) {
                Text(stringResource(R.string.sheet_protected), inset)
            } else {
                SwitchRow(stringResource(R.string.limit), withVpn(R.string.limit_desc, R.string.limit_vpn), limited == true, limited != null) { on ->
                    scope.launch {
                        limited = null
                        // noted before the command: the sheet may be closed before it ends
                        if (on) Changes(ctx).markLimited(pkg, true)
                        val out = Sh.run(limitCmd(pkg, on))
                        if (out.ok) Changes(ctx).markLimited(pkg, on) else toastFailed(ctx, ctx.getString(R.string.limit), out)
                        limited = read()
                    }
                }
                OutlinedButton(modifier = inset, onClick = {
                    ask = Ask(ctx.getString(R.string.stop_ask, name), withVpn(R.string.stop_ask_text, R.string.stop_vpn), R.string.stop_do) {
                        scope.launch {
                            val out = Sh.run("am force-stop $pkg")
                            if (out.ok) onClose(true) else toastFailed(ctx, name, out)
                        }
                    }
                }) { Text(stringResource(R.string.stop)) }
            }
            OutlinedButton(modifier = inset, onClick = {
                ctx.startActivity(Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null)))
            }) { Text(stringResource(R.string.open_settings)) }
            Text(pkg, inset, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    Page(pad, busy) {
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
        if (list.isEmpty()) {
            header(ctx.getString(R.string.tab_games), ctx.getString(R.string.games_none))
        } else {
            header(ctx.getString(R.string.games_count, list.count { it.applied }, list.size), ctx.getString(R.string.games_note))
        }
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

private data class SystemUi(val apps: List<DexRow>, val disabled: Map<String, Boolean>, val changes: String)

@Composable
fun SystemScreen(pad: PaddingValues, refresh: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val changes = remember { Changes(ctx) }
    var ui by remember { mutableStateOf<SystemUi?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf<Sh.Out?>(null) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    var loading by remember { mutableStateOf(true) }

    suspend fun load() {
        loading = true
        failed = null
        val out = Sh.read("dumpsys package dexopt")
        val dex = parseDexopt(out.text)
        failed = out.takeIf { !it.ok || dex.isEmpty() }
        if (failed != null) return
        val tweaks = Settings(ctx).let { s -> s.read().filter { (key, on) -> on && s.canUndo(BATTERY_TWEAKS.first { it.key == key }) }.size }
        ui = withContext(Dispatchers.IO) {
            val apps = ctx.packageManager.getInstalledApplications(0).filter { !it.isSystem && it.packageName in dex }
                .map { DexRow(it.packageName, label(ctx, it), dex.getValue(it.packageName)) }
                .sortedBy { it.name.lowercase() }
            val disabled = JUNK.flatMap { it.pkgs }.mapNotNull { p -> appInfo(ctx, p)?.let { p to !it.enabled } }.toMap()
            val changed = listOf(
                R.string.ch_tweaks to tweaks,
                R.string.ch_disabled to changes.disabled.size,
                R.string.ch_limited to changes.limited.size,
                R.string.ch_games to Games(ctx).appliedCount,
            ).filter { it.second > 0 }.joinToString { (id, n) -> ctx.getString(id, n) }
            SystemUi(apps, disabled, changed)
        }
        loading = false
    }

    // one command per action: it runs to the end even if the tab is closed
    fun act(title: String, cmd: String, done: () -> Unit = {}, after: () -> Unit = {}) {
        scope.launch {
            busy = title
            val out = Sh.run(cmd, timeoutMs = 600_000)
            val ok = out.ok && "Failure" !in out.text
            if (ok) done()
            load()
            busy = null
            if (ok) after() else toastFailed(ctx, title, out)
        }
    }

    fun toggle(title: String, pkgs: List<String>, on: Boolean) {
        // noted before the command: the tab may be closed before it ends
        if (!on) changes.markDisabled(pkgs, true)
        act(title, pkgs.joinToString(" && ") { enableCmd(it, on) }, done = { if (on) changes.markDisabled(pkgs, false) })
    }
    LaunchedEffect(refresh) { load() }
    failed?.let { return Failed(pad, it) }
    val u = ui ?: return Busy(pad)
    val junk = JUNK.map { j -> j to j.pkgs.filter { it in u.disabled } }.filter { it.second.isNotEmpty() }
    Page(pad, loading || busy != null) {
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
        header(ctx.getString(R.string.compile), ctx.getString(R.string.compile_note))
        val (ready, waiting) = u.apps.partition { it.filter == "speed-profile" }
        // null is the last row: the apps with nothing left to do
        rows(if (ready.isEmpty()) waiting else waiting + null) { a ->
            if (a == null) {
                Row(stringResource(R.string.dex_ready, ready.size), null)
            } else {
                val full = a.filter == "speed"
                Row(a.name, stringResource(if (full) R.string.dex_speed else R.string.dex_verify), icon = a.pkg, trailing = {
                    TextButton(
                        enabled = busy == null,
                        onClick = {
                            act(a.name, "cmd package compile -m speed-profile -f ${a.pkg}") {
                                if (ui?.apps?.any { it.pkg == a.pkg && it.filter == "verify" } == true) {
                                    toast(ctx, ctx.getString(R.string.dex_no_profile, a.name))
                                }
                            }
                        },
                    ) { Text(stringResource(if (full) R.string.dex_redo else R.string.dex_do)) }
                })
            }
        }
        if (u.changes.isNotEmpty()) {
            header(ctx.getString(R.string.restore), ctx.getString(R.string.restore_note, u.changes))
            item {
                OutlinedButton(
                    modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
                    enabled = busy == null,
                    onClick = {
                        ask = Ask(ctx.getString(R.string.restore_ask), ctx.getString(R.string.restore_ask_text, u.changes), R.string.restore_do) {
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
    }
    ask?.let { AskDialog(it) { ask = null } }
}
