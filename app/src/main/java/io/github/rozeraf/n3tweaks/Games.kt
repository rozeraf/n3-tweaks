package io.github.rozeraf.n3tweaks

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val FPS = 120
private const val JOB_ID = 1

/** Lifts the firmware's 60 fps game cap with a per-game "custom" game mode. */
class Games(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("games", Context.MODE_PRIVATE)

    var all: Boolean
        get() = prefs.getBoolean("all", true)
        set(v) = prefs.edit { putBoolean("all", v) }

    private fun stored(key: String): Set<String> = prefs.getStringSet(key, null)?.toSet() ?: emptySet()

    fun isWanted(pkg: String) = all && pkg !in stored("off")

    fun setWanted(pkg: String, on: Boolean) =
        prefs.edit { putStringSet("off", if (on) stored("off") - pkg else stored("off") + pkg) }

    // keyed by the install path: after a reinstall the mode is gone, and so is the old path
    fun isApplied(app: ApplicationInfo) = app.sourceDir in stored("done")

    fun installed(): List<ApplicationInfo> = ctx.packageManager.getInstalledApplications(0)
        .filter { it.category == ApplicationInfo.CATEGORY_GAME }

    private fun save(games: List<ApplicationInfo>, done: Set<String>) =
        prefs.edit { putStringSet("done", games.filter { it.packageName in done }.map { it.sourceDir }.toSet()) }

    private fun liveIn(text: String) = text.lines().filter { "Fps:$FPS" in it }
        .mapNotNull { Regex("Name:([\\w.]+)").find(it)?.groupValues?.get(1) }.toSet()

    /**
     * Brings the phone to the wanted state. Does not touch Shizuku when there is nothing to do;
     * [verify] first reads the real state, which something else may have changed.
     */
    suspend fun sync(verify: Boolean = false): Boolean = lock.withLock {
        val apps = installed()
        val games = apps.map { it.packageName }.toSet()
        if (verify && games.isNotEmpty()) {
            val out = Sh.run(games.joinToString("\n") { "cmd game list-configs $it" })
            if (out.ok) save(apps, liveIn(out.text))
        }
        val want = games.filter { isWanted(it) }.toSet()
        val done = apps.filter { isApplied(it) }.map { it.packageName }.toSet()
        val add = want - done
        val remove = done - want
        if (add.isNotEmpty() || remove.isNotEmpty()) {
            if (!Sh.awaitReady()) return false
            val out = Sh.run(
                (add.map { "cmd game set --fps $FPS $it >/dev/null" } +
                    remove.map { "cmd game reset $it >/dev/null" } +
                    (add + remove).map { "cmd game list-configs $it" }).joinToString("\n"),
            )
            val live = liveIn(out.text)
            save(apps, (done - add - remove) + live)
            return (live intersect add) == add && (live intersect remove).isEmpty()
        }
        save(apps, done)
        true
    }

    /** A periodic job instead of a resident service: no memory is used between the checks. */
    fun schedule() {
        val js = ctx.getSystemService(JobScheduler::class.java)
        if (!all) return js.cancel(JOB_ID)
        if (js.getPendingJob(JOB_ID) != null) return
        js.schedule(
            JobInfo.Builder(JOB_ID, ComponentName(ctx, GamesJob::class.java))
                .setPeriodic(JobInfo.getMinPeriodMillis())
                .setPersisted(true)
                .build(),
        )
    }

    private companion object {
        val lock = Mutex()
    }
}

class GamesJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            Games(this@GamesJob).sync()
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false

    override fun onDestroy() = scope.cancel()
}
