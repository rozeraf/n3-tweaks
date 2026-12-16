package io.github.rozeraf.n3tweaks

import android.content.Context
import androidx.core.content.edit

/** One system setting with a battery-saving value; the previous value is kept for the way back. */
data class SettingTweak(
    val title: String,
    val desc: String,
    val table: String,
    val key: String,
    val saving: String,
)

val BATTERY_TWEAKS = listOf(
    SettingTweak(
        "Экран 60 Гц",
        "Самая заметная экономия из этих трёх, но плавность пропадёт везде, и в играх тоже.",
        // the firmware ignores peak_refresh_rate and follows its own mode: 0 auto, 1 high, 2 standard
        "global", "display_refresh_rate_mode", "2",
    ),
    SettingTweak(
        "Без Always-on Display",
        "Часы и уведомления на выключенном экране показываться не будут.",
        "secure", "doze_always_on", "0",
    ),
    SettingTweak(
        "Без отладки по Wi-Fi",
        "Пока она включена, Wi-Fi разбирает лишний трафик и при выключенном экране. Отладка по USB останется.",
        "global", "adb_wifi_enabled", "0",
    ),
)

class Settings(ctx: Context) {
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

    suspend fun set(t: SettingTweak, on: Boolean): Sh.Out {
        if (on) {
            val old = Sh.run("settings get ${t.table} ${t.key}")
            if (!old.ok) return old
            if (!same(old.text, t.saving)) prefs.edit { putString(t.key, old.text.trim()) }
            return Sh.run("settings put ${t.table} ${t.key} ${t.saving}")
        }
        val old = prefs.getString(t.key, null) ?: return Sh.Out(-1, "прежнее значение неизвестно")
        val out = Sh.run(if (old == "null") "settings delete ${t.table} ${t.key}" else "settings put ${t.table} ${t.key} $old")
        if (out.ok) prefs.edit { remove(t.key) }
        return out
    }

    private fun same(a: String?, b: String) = a != null && a.trim().toDoubleOrNull() == b.toDoubleOrNull()
}

data class Junk(val title: String, val desc: String, val pkgs: List<String>)

val JUNK = listOf(
    Junk("YouTube", "Штатный. ReVanced работает отдельно от него.", listOf("com.google.android.youtube")),
    Junk("Google TV", "Магазин фильмов.", listOf("com.google.android.videos")),
    Junk("Google Meet", "Видеозвонки.", listOf("com.google.android.apps.tachyon")),
    Junk("Android Auto", "Нужен только для машины.", listOf("com.google.android.projection.gearhead")),
    Junk(
        "Рекламные сервисы Google",
        "AdServices, OnDevicePersonalization, FederatedCompute.",
        listOf(
            "com.google.android.adservices.api",
            "com.google.android.ondevicepersonalization.services",
            "com.google.android.federatedcompute",
        ),
    ),
    Junk(
        "Игрушки Glyph",
        "Magic 8 Ball и Matrix Leveler на задней матрице.",
        listOf("com.frank.magic8ball", "com.lisra.matrixleveler"),
    ),
)
