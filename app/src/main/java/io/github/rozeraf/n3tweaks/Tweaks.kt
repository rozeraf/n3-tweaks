package io.github.rozeraf.n3tweaks

import android.content.Context
import android.os.Build
import androidx.annotation.StringRes
import androidx.core.content.edit

/** The refresh rate tweak and the junk list were only checked on this phone's firmware. */
val IS_PHONE3 = Build.DEVICE.equals("Metroid", ignoreCase = true)

/** One system setting with a battery-saving value; the previous value is kept for the way back. */
data class SettingTweak(
    @StringRes val title: Int,
    @StringRes val desc: Int,
    val table: String,
    val key: String,
    val saving: String,
)

const val ADB_WIFI = "adb_wifi_enabled"

val BATTERY_TWEAKS = listOfNotNull(
    SettingTweak(
        R.string.tweak_60hz, R.string.tweak_60hz_desc,
        // the firmware ignores peak_refresh_rate and follows its own mode: 0 auto, 1 high, 2 standard
        "global", "display_refresh_rate_mode", "2",
    ).takeIf { IS_PHONE3 },
    SettingTweak(R.string.tweak_aod, R.string.tweak_aod_desc, "secure", "doze_always_on", "0"),
    SettingTweak(R.string.tweak_adb_wifi, R.string.tweak_adb_wifi_desc, "global", ADB_WIFI, "0"),
)

private val VALUE = Regex("null|-?\\d+(\\.\\d+)?")

class Settings(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Empty when the settings could not be read. */
    suspend fun read(): Map<String, Boolean> {
        val out = Sh.run(BATTERY_TWEAKS.joinToString("\n") { "settings get ${it.table} ${it.key}" })
        val values = out.text.trim().lines()
        if (!out.ok || values.size != BATTERY_TWEAKS.size) return emptyMap()
        return BATTERY_TWEAKS.mapIndexed { i, t -> t.key to same(values.getOrNull(i), t.saving) }.toMap()
    }

    /** False when the saving value was there before the app: there is nothing to go back to. */
    fun canUndo(t: SettingTweak) = prefs.contains(t.key)

    fun forget(t: SettingTweak) = prefs.edit { remove(t.key) }

    suspend fun set(t: SettingTweak, on: Boolean): Sh.Out {
        if (on) {
            val out = Sh.run("settings get ${t.table} ${t.key}")
            val old = out.text.trim()
            // the value goes back into a shell command later
            if (!out.ok || !VALUE.matches(old)) return Sh.Out(-1, old)
            if (!same(old, t.saving)) prefs.edit { putString(t.key, old) }
            return Sh.run("settings put ${t.table} ${t.key} ${t.saving}")
        }
        val old = prefs.getString(t.key, null)?.takeIf(VALUE::matches)
            ?: return Sh.Out(-1, ctx.getString(R.string.old_value_unknown))
        val out = Sh.run(if (old == "null") "settings delete ${t.table} ${t.key}" else "settings put ${t.table} ${t.key} $old")
        if (out.ok) forget(t)
        return out
    }

    private fun same(a: String?, b: String) = a != null && a.trim().toDoubleOrNull() == b.toDoubleOrNull()
}

/** Other apps the user changed from here, kept so that everything can be put back at once. */
class Changes(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("changes", Context.MODE_PRIVATE)

    private fun get(key: String) = prefs.getStringSet(key, null)?.toSet() ?: emptySet()
    private fun mark(key: String, pkgs: Collection<String>, on: Boolean) =
        prefs.edit { putStringSet(key, if (on) get(key) + pkgs else get(key) - pkgs.toSet()) }

    // uninstalling an app undoes its changes too
    val disabled get() = get("disabled").filter { appInfo(ctx, it) != null }
    val limited get() = get("limited").filter { appInfo(ctx, it) != null }
    fun markDisabled(pkgs: Collection<String>, on: Boolean) = mark("disabled", pkgs, on)
    fun markLimited(pkg: String, on: Boolean) = mark("limited", listOf(pkg), on)

    /** Undoes everything the app did. False when something did not work; what is left can be tried again. */
    suspend fun restoreAll(): Boolean {
        var ok = true
        val settings = Settings(ctx)
        val now = settings.read()
        if (now.isEmpty()) return false
        for (t in BATTERY_TWEAKS.filter(settings::canUndo)) {
            // switched back by hand since then: leave the user's choice alone
            if (now[t.key] == true) ok = settings.set(t, false).ok && ok else settings.forget(t)
        }
        for (pkg in disabled) {
            if (Sh.run(enableCmd(pkg, true)).ok) markDisabled(listOf(pkg), false) else ok = false
        }
        for (pkg in limited) {
            if (Sh.run(limitCmd(pkg, false)).ok) markLimited(pkg, false) else ok = false
        }
        val games = Games(ctx)
        games.clear()
        games.schedule()
        return games.sync() && ok
    }
}

fun enableCmd(pkg: String, on: Boolean) = "pm ${if (on) "enable" else "disable-user"} --user 0 $pkg"
fun limitCmd(pkg: String, on: Boolean) = "cmd appops set $pkg RUN_ANY_IN_BACKGROUND ${if (on) "ignore" else "default"}"

data class Junk(@StringRes val title: Int, @StringRes val desc: Int, val pkgs: List<String>)

val JUNK = if (!IS_PHONE3) emptyList() else listOf(
    Junk(R.string.junk_youtube, R.string.junk_youtube_desc, listOf("com.google.android.youtube")),
    Junk(R.string.junk_tv, R.string.junk_tv_desc, listOf("com.google.android.videos")),
    Junk(R.string.junk_meet, R.string.junk_meet_desc, listOf("com.google.android.apps.tachyon")),
    Junk(R.string.junk_auto, R.string.junk_auto_desc, listOf("com.google.android.projection.gearhead")),
    Junk(
        R.string.junk_ads, R.string.junk_ads_desc,
        listOf(
            "com.google.android.adservices.api",
            "com.google.android.ondevicepersonalization.services",
            "com.google.android.federatedcompute",
        ),
    ),
    Junk(R.string.junk_glyph, R.string.junk_glyph_desc, listOf("com.frank.magic8ball", "com.lisra.matrixleveler")),
)
