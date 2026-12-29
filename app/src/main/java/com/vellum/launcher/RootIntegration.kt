package com.vellum.launcher

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Optional root bridge. Root is NEVER required by Vellum. Detection is only performed when the
 * user explicitly opens the root screen or presses refresh. The only privileged operations offered
 * are granting Vellum's own app-ops (WRITE_SETTINGS / SYSTEM_ALERT_WINDOW) and reading a few
 * diagnostic properties. We never remount /system, modify boot, or weaken the secure keyguard.
 */
object RootIntegration {
    data class Status(val available: Boolean, val detail: String)

    @Volatile private var cached: Status? = null

    private fun suBinaryPresent(): Boolean {
        val paths = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su", "/system/sbin/su", "/vendor/bin/su", "/debug_ramdisk/su")
        if (paths.any { File(it).exists() }) return true
        return try {
            val p = ProcessBuilder("sh", "-c", "command -v su").redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText().trim()
            p.waitFor(800, TimeUnit.MILLISECONDS)
            out.isNotEmpty() && p.exitValue() == 0
        } catch (_: Throwable) { false }
    }

    fun runShell(command: String, timeoutMs: Long = 4000L): Pair<Int, String> {
        return try {
            val p = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
            val done = p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!done) { p.destroy(); return Pair(-1, "timed out") }
            Pair(p.exitValue(), p.inputStream.bufferedReader().readText().trim())
        } catch (t: Throwable) {
            Pair(-1, t.message ?: "unavailable")
        }
    }

    fun detect(context: Context, force: Boolean = false): Status {
        if (!force) cached?.let { return it }
        if (!suBinaryPresent()) {
            return Status(false, "No su binary on this device. This is normal on production Android; Vellum runs fully without root.").also { cached = it }
        }
        val (code, out) = runShell("id", 2500L)
        val s = if (code == 0 && out.contains("uid=0")) {
            val props = runShell("getprop ro.build.version.release; getprop ro.build.display.id; getprop ro.product.model", 2000L).second
            Status(true, "Root shell available (uid=0).\n$props")
        } else {
            Status(false, "su exists but root access was not granted (${out.take(120)}). Vellum still works without root.")
        }
        cached = s
        return s
    }

    fun grantAppOp(context: Context, op: String): String {
        val (code, out) = runShell("appops set ${context.packageName} $op allow", 3000L)
        return if (code == 0) "Granted $op to ${context.packageName}." else "Could not grant $op: ${out.take(120)}"
    }

    fun clearCache() { cached = null }
}
