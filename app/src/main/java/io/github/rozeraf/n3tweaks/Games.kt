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

    fun isApplied(pkg: String) = pkg in stored("done")

    fun installed(): List<ApplicationInfo> = ctx.packageManager.getInstalledApplications(0)
        .filter { it.category == ApplicationInfo.CATEGORY_GAME }

    /** Brings the phone to the wanted state. Does not touch Shizuku when there is nothing to do. */
    suspend fun sync(): Boolean = lock.withLock {
        val games = installed().map { it.packageName }.toSet()
        val want = games.filter { isWanted(it) }.toSet()
        val done = stored("done") intersect games
        val add = want - done
        val remove = done - want
        if (add.isNotEmpty() || remove.isNotEmpty()) {
            if (!Sh.awaitReady()) return false
            val out = Sh.run(
                (add.map { "cmd game set --fps $FPS $it >/dev/null" } +
                    remove.map { "cmd game reset $it >/dev/null" } +
                    (add + remove).map { "cmd game list-configs $it" }).joinToString("\n"),
            )
            val live = out.text.lines().filter { "Fps:$FPS" in it }
                .mapNotNull { Regex("Name:([\\w.]+)").find(it)?.groupValues?.get(1) }.toSet()
            prefs.edit { putStringSet("done", (done - add - remove) + live) }
            return (live intersect add) == add && (live intersect remove).isEmpty()
        }
        prefs.edit { putStringSet("done", done) }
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
