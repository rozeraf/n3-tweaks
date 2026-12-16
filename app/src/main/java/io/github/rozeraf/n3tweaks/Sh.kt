package io.github.rozeraf.n3tweaks

import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku

/** Runs shell commands with adb rights through Shizuku. */
object Sh {
    enum class State { NO_SERVICE, NO_PERMISSION, READY }

    data class Out(val code: Int, val text: String) {
        val ok get() = code == 0
    }

    fun state(): State = when {
        !Shizuku.pingBinder() -> State.NO_SERVICE
        Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> State.NO_PERMISSION
        else -> State.READY
    }

    // a background job starts the process first, the Shizuku binder arrives a moment later
    suspend fun awaitReady(): Boolean {
        repeat(50) {
            if (Shizuku.pingBinder()) return state() == State.READY
            delay(100)
        }
        return false
    }

    suspend fun run(cmd: String): Out = withContext(Dispatchers.IO) {
        try {
            // Shizuku's own newProcess() is private; a UserService would cost a whole extra process
            val p = IShizukuService.Stub.asInterface(Shizuku.getBinder())
                .newProcess(arrayOf("sh", "-c", "exec 2>&1\n$cmd"), null, null)
            val text = ParcelFileDescriptor.AutoCloseInputStream(p.inputStream).bufferedReader().use { it.readText() }
            Out(p.waitFor(), text)
        } catch (e: Exception) {
            Out(-1, e.message ?: e.javaClass.simpleName)
        }
    }
}
