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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private fun fmt(v: Double) = String.format(Locale.getDefault(), if (v < 10) "%.1f" else "%.0f", v)
private fun mb(kb: Long) = if (kb >= 1_000_000) "${fmt(kb / 1_048_576.0)} ГБ" else "${kb / 1024} МБ"
private fun time(ms: Long): String {
    val min = ms / 60_000
    return if (min >= 60) "${min / 60} ч ${min % 60} мин" else if (min > 0) "$min мин" else "${ms / 1000} с"
}

private fun appInfo(ctx: Context, pkg: String): ApplicationInfo? =
    runCatching { ctx.packageManager.getApplicationInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS) }.getOrNull()

private fun label(ctx: Context, info: ApplicationInfo) = info.loadLabel(ctx.packageManager).toString()

private val ApplicationInfo.isSystem get() = flags and ApplicationInfo.FLAG_SYSTEM != 0

// the app to show for a uid, and its name; shared system uids get a fixed name
private fun uidName(ctx: Context, uid: Int): Pair<String?, String> {
    val known = when (uid) {
        0 -> "Ядро Linux"
        1000 -> "Система Android"
        1001 -> "Телефон и связь"
        1002 -> "Bluetooth"
        1010 -> "Wi-Fi"
        1013, 1046 -> "Видео и кодеки"
        1036 -> "Системный журнал"
        1041 -> "Звук"
        1047 -> "Камера (служба)"
        1082 -> "Компиляция приложений"
        2000 -> "adb и Shizuku"
        else -> null
    }
    if (known != null) return null to known
    val info = ctx.packageManager.getPackagesForUid(uid)?.firstNotNullOfOrNull { appInfo(ctx, it) }
        ?: return null to "Служба $uid"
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
    var busy by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(refresh) {
        val stats = parseBattery(Sh.run(BATTERY_CMD).text)
        val tweaks = settings.read()
        ui = withContext(Dispatchers.IO) {
            val apps = stats.uids.filter { it.mAh >= 0.5 }.take(20).map {
                val (pkg, name) = uidName(ctx, it.uid)
                PowerRow(pkg, name, it.mAh, it.background)
            }
            val locks = stats.locks.filter { it.ms >= 60_000 }.take(5).map { uidName(ctx, it.uid).second to it }
            BatteryUi(stats, apps, locks, tweaks)
        }
    }
    val u = ui ?: return Busy(pad)
    val s = u.stats
    Page(pad) {
        item {
            BigCard(
                "Потрачено ${fmt(s.screenOnDrain + s.screenOffDrain)} мА·ч",
                "С последней зарядки, из ${fmt(s.capacity)}.\n" +
                    "Экран включён ${time(s.screenOnMs)}: ${fmt(s.screenOnDrain)} мА·ч${rate(s.onPerHour)}\n" +
                    "Экран выключен ${time(s.screenOffMs)}: ${fmt(s.screenOffDrain)} мА·ч${rate(s.offPerHour)}",
            )
        }
        val tips = tips(u)
        if (tips.isNotEmpty()) {
            header("Советы")
            item { Group { tips.forEach { t -> Row(t.title, t.text, onClick = t.pkg?.let { p -> { open = p } }) } } }
        }
        header("Твики", "Прежнее значение запоминается и возвращается при выключении.")
        item {
            Group {
                BATTERY_TWEAKS.forEach { t ->
                    SwitchRow(t.title, t.desc, u.tweaks[t.key] == true, !busy) { on ->
                        scope.launch {
                            busy = true
                            settings.set(t, on)
                            ui = u.copy(tweaks = settings.read())
                            busy = false
                        }
                    }
                }
            }
        }
        header("Кто тратит", "Оценка Android в мА·ч, вместе с работой на зарядке. «Фон» — всё, что потрачено не на экране.")
        item {
            Group {
                if (s.screen > 0) Row("Экран", "подсветка и вывод картинки", fmt(s.screen))
                u.apps.forEach { a ->
                    Row(
                        a.name,
                        if (a.pkg != null) "фон ${fmt(a.background)}" else null,
                        fmt(a.mAh),
                        a.pkg,
                        a.pkg?.let { p -> { open = p } },
                    )
                }
            }
        }
        if (u.locks.isNotEmpty()) {
            header("Кто не давал телефону уснуть", "Само по себе это не всегда много заряда: смотри на расход с выключенным экраном.")
            item { Group { u.locks.forEach { (who, l) -> Row(l.name, who, time(l.ms)) } } }
        }
    }
    open?.let { AppSheet(it) { open = null } }
}

private fun rate(perHour: Double?) = if (perHour == null) "" else ", ${fmt(perHour)}% в час"

private data class Tip(val title: String, val text: String, val pkg: String? = null)

private fun tips(u: BatteryUi): List<Tip> = buildList {
    val s = u.stats
    val off = s.offPerHour
    if (off != null && off > 1.5) {
        add(Tip("Телефон плохо спит", "С выключенным экраном уходит ${fmt(off)}% в час. Смотри список ниже: кто не давал уснуть."))
    }
    u.apps.filter { it.pkg != null && it.background > s.capacity * 0.005 }.take(3).forEach {
        add(Tip("${it.name}: много фона", "${fmt(it.background)} мА·ч не на экране. Нажми, чтобы ограничить фон.", it.pkg))
    }
    if (u.tweaks["adb_wifi_enabled"] == false) {
        add(Tip("Включена отладка по Wi-Fi", "Если не пользуешься ей сейчас, выключи твиком ниже."))
    }
    if (isEmpty() && off != null) add(Tip("Всё в порядке", "Явных пожирателей заряда нет."))
}

private data class MemApp(val pkg: String?, val name: String, val kb: Long, val state: ProcState, val count: Int)

private data class MemoryUi(val mem: Memory, val apps: List<MemApp>)

@Composable
fun MemoryScreen(pad: PaddingValues, refresh: Int) {
    val ctx = LocalContext.current
    var ui by remember { mutableStateOf<MemoryUi?>(null) }
    var open by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(refresh, reload) {
        val mem = parseMemory(Sh.run(MEMORY_CMD).text)
        ui = withContext(Dispatchers.IO) {
            val apps = mem.procs.groupBy { it.name.substringBefore(':') }.map { (name, procs) ->
                val info = appInfo(ctx, name)
                // an app is as important as its most important process
                MemApp(info?.packageName, info?.let { label(ctx, it) } ?: name, procs.sumOf { it.kb }, procs.minOf { it.state }, procs.size)
            }
            MemoryUi(mem, apps.sortedByDescending { it.kb })
        }
    }
    val u = ui ?: return Busy(pad)
    val used = u.mem.totalKb - u.mem.availableKb
    Page(pad) {
        item {
            BigCard(
                "Доступно ${mb(u.mem.availableKb)} из ${mb(u.mem.totalKb)}",
                "Занято ${mb(used)}, сжато в zram ${mb(u.mem.zramKb)}.\n" +
                    if (u.mem.availableKb > u.mem.totalKb / 4) "Памяти хватает, закрывать ничего не нужно."
                    else "Памяти мало: посмотри, что работает в фоне.",
                used.toFloat() / u.mem.totalKb.coerceAtLeast(1),
            )
        }
        ProcState.entries.forEach { state ->
            val list = u.apps.filter { it.state == state }
            if (list.isEmpty()) return@forEach
            val note = when (state) {
                ProcState.VISIBLE -> "На экране или обслуживает то, что на экране."
                ProcState.BACKGROUND -> "Здесь и стоит искать лишнее."
                ProcState.CACHED -> "Заморожено для быстрого открытия. Система освободит сама, закрывать нет смысла."
                ProcState.SYSTEM -> "Службы Android и прошивки, трогать нельзя."
            }
            header("${state.title}: ${mb(list.sumOf { it.kb })}", note)
            item {
                Group {
                    val shown = list.filter { it.kb >= 10_240 }
                    shown.forEach { a ->
                        Row(
                            a.name,
                            if (a.count > 1) "процессов: ${a.count}" else null,
                            mb(a.kb),
                            a.pkg,
                            a.pkg?.let { p -> { open = p } },
                        )
                    }
                    val rest = list - shown.toSet()
                    if (rest.isNotEmpty()) Row("Остальные: ${rest.size}", "каждое меньше 10 МБ", mb(rest.sumOf { it.kb }))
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
    var limited by remember(pkg) { mutableStateOf<Boolean?>(null) }
    val op = "RUN_ANY_IN_BACKGROUND"
    suspend fun read() = Sh.run("cmd appops get $pkg $op").text.contains("ignore")
    LaunchedEffect(pkg) { limited = read() }
    ModalBottomSheet(onDismissRequest = { onClose(false) }) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(label(ctx, info), style = MaterialTheme.typography.headlineSmall)
            Text(pkg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (info.isSystem || pkg == ctx.packageName || pkg == SHIZUKU) {
                Text("Это часть системы или нужно самому N3 Tweaks, поэтому останавливать его отсюда нельзя.")
            } else {
                SwitchRow(
                    "Ограничить фон",
                    "Не сможет работать, когда закрыто. Уведомления мессенджеров могут опаздывать.",
                    limited == true, limited != null,
                ) { on ->
                    scope.launch {
                        limited = null
                        Sh.run("cmd appops set $pkg $op ${if (on) "ignore" else "allow"}")
                        limited = read()
                    }
                }
                Button(onClick = { scope.launch { Sh.run("am force-stop $pkg"); onClose(true) } }) { Text("Остановить сейчас") }
                Text(
                    "Несохранённое в приложении пропадёт. До следующего открытия оно не будет присылать уведомления, а VPN отключится.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            OutlinedButton(onClick = {
                ctx.startActivity(Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null)))
            }) { Text("Открыть в настройках") }
        }
    }
}

private const val SHIZUKU = "moe.shizuku.privileged.api"

private data class GameRow(val pkg: String, val name: String, val want: Boolean, val applied: Boolean)

@Composable
fun GamesScreen(pad: PaddingValues, refresh: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val games = remember { Games(ctx) }
    var all by remember { mutableStateOf(games.all) }
    var rows by remember { mutableStateOf<List<GameRow>?>(null) }
    var busy by remember { mutableStateOf(true) }
    var script by remember { mutableStateOf(false) }

    suspend fun apply() {
        busy = true
        games.sync()
        rows = withContext(Dispatchers.IO) {
            games.installed().map { GameRow(it.packageName, label(ctx, it), games.isWanted(it.packageName), games.isApplied(it.packageName)) }
                .sortedBy { it.name.lowercase() }
        }
        busy = false
    }
    LaunchedEffect(refresh) {
        apply()
        // the bracket keeps pgrep from finding the shell that runs it
        script = Sh.run("pgrep -f 'fps120[.]sh'").ok
    }
    val list = rows ?: return Busy(pad)
    Page(pad) {
        item {
            Group {
                SwitchRow("120 FPS во всех играх", "Новые игры подхватываются сами: проверка раз в 15 минут, без постоянного процесса.", all, !busy) { on ->
                    all = on
                    games.all = on
                    games.schedule()
                    scope.launch { apply() }
                }
            }
        }
        if (script) {
            item { Group { Row("Ещё работает fps120.sh", "Он снова включит 120 FPS при установке любого приложения. Убери его из автозапуска Termux.") } }
        }
        header("Игры: ${list.size}", "Снимает лимит прошивки в 60 FPS. Если игра сама держит 60, твик это не изменит.")
        item {
            Group {
                list.forEach { g ->
                    val note = when {
                        g.want && !g.applied -> "не применилось"
                        g.applied -> "лимит снят"
                        else -> "стандартный режим"
                    }
                    SwitchRow(g.name, note, g.want, all && !busy, g.pkg) { on ->
                        games.setWanted(g.pkg, on)
                        scope.launch { apply() }
                    }
                }
            }
        }
    }
}

private data class DexRow(val pkg: String, val name: String, val filter: String)

private data class SystemUi(val apps: List<DexRow>, val disabled: Map<String, Boolean>)

@Composable
fun SystemScreen(pad: PaddingValues, refresh: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ui by remember { mutableStateOf<SystemUi?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }

    suspend fun load() {
        val dex = parseDexopt(Sh.run("dumpsys package dexopt").text)
        ui = withContext(Dispatchers.IO) {
            val apps = ctx.packageManager.getInstalledApplications(0).filter { !it.isSystem && it.packageName in dex }
                .map { DexRow(it.packageName, label(ctx, it), dex.getValue(it.packageName)) }
                .sortedWith(compareBy({ it.filter != "verify" }, { it.name.lowercase() }))
            val disabled = JUNK.flatMap { it.pkgs }.mapNotNull { p -> appInfo(ctx, p)?.let { p to !it.enabled } }.toMap()
            SystemUi(apps, disabled)
        }
    }

    fun act(title: String, vararg cmds: String) {
        scope.launch {
            busy = title
            cmds.forEach { Sh.run(it) }
            load()
            busy = null
        }
    }
    LaunchedEffect(refresh) { load() }
    val u = ui ?: return Busy(pad)
    val slow = u.apps.filter { it.filter == "verify" }
    Page(pad) {
        busy?.let { item { BigCard(it, "Не закрывай приложение.") } }
        header("Лишние приложения", "Отключаются, но не удаляются: вернуть можно тем же переключателем.")
        item {
            Group {
                JUNK.forEach { j ->
                    val here = j.pkgs.filter { it in u.disabled }
                    if (here.isEmpty()) return@forEach
                    SwitchRow(j.title, j.desc, here.any { u.disabled[it] == false }, busy == null) { on ->
                        val verb = if (on) "enable" else "disable-user"
                        act(j.title, *here.map { "pm $verb --user 0 $it" }.toTypedArray())
                    }
                }
            }
        }
        header("Компиляция", "Без неё код при запуске разбирается на ходу. После обновления приложения её нужно повторить.")
        if (slow.isNotEmpty()) {
            item {
                Button(
                    enabled = busy == null,
                    onClick = {
                        scope.launch {
                            slow.forEachIndexed { i, a ->
                                busy = "Компиляция ${i + 1} из ${slow.size}: ${a.name}"
                                Sh.run("cmd package compile -m speed -f ${a.pkg}")
                            }
                            load()
                            busy = null
                        }
                    },
                ) { Text("Скомпилировать все: ${slow.size}") }
            }
        }
        item {
            Group {
                u.apps.forEach { a ->
                    val note = when (a.filter) {
                        "verify" -> "не скомпилировано"
                        "speed-profile" -> "по профилю использования"
                        "speed" -> "полностью"
                        else -> a.filter
                    }
                    Row(a.name, note, icon = a.pkg, trailing = {
                        val target = if (a.filter == "speed") "verify" else "speed"
                        TextButton(
                            enabled = busy == null,
                            onClick = { act(a.name, "cmd package compile -m $target -f ${a.pkg}") },
                        ) { Text(if (target == "speed") "Ускорить" else "Сбросить") }
                    })
                }
            }
        }
    }
}
