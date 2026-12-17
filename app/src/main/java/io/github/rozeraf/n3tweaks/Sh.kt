package io.github.rozeraf.n3tweaks

import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku

const val SHIZUKU = "moe.shizuku.privileged.api"

/** Runs shell commands with adb rights through Shizuku. */
object Sh {
    enum class State { NO_SERVICE, NO_PERMISSION, READY }

    data class Out(val code: Int, val text: String) {
        val ok get() = code == 0
    }

    // commands outlive the screen that started them: an action must not stop halfway
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val reads = Mutex()

    fun state(): State = try {
        when {
            !Shizuku.pingBinder() -> State.NO_SERVICE
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> State.NO_PERMISSION
            else -> State.READY
        }
    } catch (_: RuntimeException) { // Shizuku died between the two calls
        State.NO_SERVICE
    }

    // a background job starts the process first, the Shizuku binder arrives a moment later
    suspend fun awaitReady(): Boolean {
        repeat(50) {
            if (Shizuku.pingBinder()) return state() == State.READY
            delay(100)
        }
        return false
    }

    suspend fun run(cmd: String, timeoutMs: Long = 60_000): Out {
        var process: AutoCloseable? = null
        val job = scope.async {
            try {
                // Shizuku's own newProcess() is private; a UserService would cost a whole extra process
                val p = IShizukuService.Stub.asInterface(Shizuku.getBinder())
                    .newProcess(arrayOf("sh", "-c", "exec 2>&1\n$cmd"), null, null)
                process = AutoCloseable { runCatching { p.destroy() } }
                val text = ParcelFileDescriptor.AutoCloseInputStream(p.inputStream).bufferedReader().use { it.readText() }
                Out(p.waitFor(), text)
            } catch (e: Exception) {
                Out(-1, e.message ?: e.javaClass.simpleName)
            } finally {
                process?.close()
            }
        }
        return withTimeoutOrNull(timeoutMs) { job.await() } ?: Out(-1, "timeout").also { process?.close() }
    }

    /** For the heavy dumps: one at a time, and a request nobody waits for any more is dropped from the queue. */
    suspend fun read(cmd: String): Out {
        val job = scope.async { reads.withLock { withContext(NonCancellable) { run(cmd, 30_000) } } }
        try {
            return job.await()
        } catch (e: CancellationException) {
            job.cancel()
            throw e
        }
    }
}
