package com.vellum.store

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.vellum.design.Ui
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Event sent from [InstallResultReceiver] (or the session callback) to the running manager. */
data class InstallEvent(val packageName: String?, val sessionId: Int, val status: Int, val message: String?)

/** Process-local bridge between the manifest-declared receiver and the live InstallManager. */
object InstallEvents {
    @Volatile var handler: ((InstallEvent) -> Unit)? = null
}

/**
 * Manifest receiver (exported=false) that receives the explicit mutable PendingIntent handed to
 * PackageInstaller.Session.commit(). For STATUS_PENDING_USER_ACTION it launches the system's
 * confirmation activity (EXTRA_INTENT) and forwards every status to [InstallEvents].
 */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val pkg = intent.getStringExtra(InstallManager.EXTRA_PACKAGE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_INTENT)
            }
            if (confirm != null) {
                try {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(confirm)
                } catch (_: Throwable) {
                    // If the confirmation UI cannot be launched, the pending session will be
                    // abandoned by the system and the failure path below resets the UI.
                }
            }
        }
        try { InstallEvents.handler?.invoke(InstallEvent(pkg, sessionId, status, message)) } catch (_: Throwable) {}
    }
}

/**
 * Real download -> SHA-256 verification -> PackageInstaller session install pipeline.
 * All public methods and callbacks run on the main thread.
 */
class InstallManager(private val context: Context, private val listener: Listener) {

    interface Listener {
        fun onInstallStateChanged(pkg: String, state: InstallState)
        /** Terminal event for a package (success true only when the system reported success). */
        fun onInstallFinished(pkg: String, success: Boolean)
    }

    enum class Phase { IDLE, DOWNLOADING, VERIFYING, INSTALLING }

    data class InstallState(
        val phase: Phase = Phase.IDLE,
        val progress: Float = 0f,
        val label: String = "",
        val update: Boolean = false
    ) {
        val isActive: Boolean get() = phase != Phase.IDLE
    }

    private class ChecksumException(message: String) : IOException(message)

    private val handler = Handler(Looper.getMainLooper())
    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "store-install").apply { isDaemon = true } }
    private val states = HashMap<String, InstallState>()
    /** Sessions created by this manager: sessionId -> package, target versionCode. */
    private val sessionPkgs = ConcurrentHashMap<Int, String>()
    private val sessionTargets = ConcurrentHashMap<Int, Long>()
    @Volatile private var destroyed = false

    private val sessionCallback = object : PackageInstaller.SessionCallback() {
        override fun onCreated(sessionId: Int) {}
        override fun onBadgingChanged(sessionId: Int) {}
        override fun onActiveChanged(sessionId: Int, active: Boolean) {}
        override fun onProgressChanged(sessionId: Int, progress: Float) {}

        override fun onFinished(sessionId: Int, success: Boolean) {
            // Fallback in case the commit broadcast never reaches the receiver.
            handler.postDelayed({
                if (destroyed) return@postDelayed
                val pkg = sessionPkgs[sessionId] ?: return@postDelayed
                val st = states[pkg] ?: return@postDelayed
                if (st.phase != Phase.INSTALLING) return@postDelayed
                val target = sessionTargets.remove(sessionId) ?: 0L
                sessionPkgs.remove(sessionId)
                val installed = PackageUtils.installedVersion(context, pkg)
                clearState(pkg)
                if (success && installed != null && installed >= target) {
                    Ui.toast(context, "Installed")
                    listener.onInstallFinished(pkg, true)
                } else {
                    Ui.toast(context, "Installation did not complete")
                    listener.onInstallFinished(pkg, false)
                }
            }, 4500L)
        }
    }

    init {
        InstallEvents.handler = { event -> handleEvent(event) }
        try {
            context.packageManager.packageInstaller.registerSessionCallback(sessionCallback, handler)
        } catch (_: Throwable) {}
    }

    fun stateOf(pkg: String): InstallState = states[pkg] ?: InstallState()

    /**
     * Entry point for Install / Update. Checks the unknown-sources permission first, then
     * downloads and installs on a worker thread. Returns true if a download was started.
     */
    fun install(app: StoreApp, installedVersion: Long?, repoUrl: String): Boolean {
        if (destroyed) return false
        if (states[app.packageName]?.isActive == true) return false
        val pm = context.packageManager
        if (!pm.canRequestPackageInstalls()) {
            Ui.toast(context, "Allow Vellum Store to install unknown apps, then tap Install again")
            try {
                val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(i)
            } catch (_: Throwable) {
                Ui.toast(context, "Open Settings › Apps › Vellum Store › Install unknown apps")
            }
            return false
        }
        if (app.apkName.isBlank() || !isSha256(app.hash)) {
            Ui.toast(context, "This catalog entry has no usable SHA-256 checksum, so it was not downloaded")
            return false
        }
        val isUpdate = installedVersion != null && installedVersion < app.versionCode
        val label = if (isUpdate) "Updating… 0%" else "Installing… 0%"
        setState(app.packageName, InstallState(Phase.DOWNLOADING, 0f, label, isUpdate))
        val repo = repoUrl
        exec.execute { runInstall(app, repo, isUpdate) }
        return true
    }

    private fun isSha256(hash: String): Boolean = hash.length == 64 && hash.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

    private fun setState(pkg: String, state: InstallState) {
        if (destroyed) return
        states[pkg] = state
        listener.onInstallStateChanged(pkg, state)
    }

    private fun clearState(pkg: String) {
        states.remove(pkg)
        if (!destroyed) listener.onInstallStateChanged(pkg, InstallState())
    }

    private fun postProgress(pkg: String, update: Boolean, progress: Float, label: String) {
        handler.post {
            if (destroyed) return@post
            val cur = states[pkg] ?: return@post
            if (cur.phase != Phase.DOWNLOADING) return@post
            val next = cur.copy(progress = progress, label = label)
            states[pkg] = next
            listener.onInstallStateChanged(pkg, next)
        }
    }

    private fun postState(pkg: String, state: InstallState) {
        handler.post { if (!destroyed) setState(pkg, state) }
    }

    private fun postError(pkg: String, message: String) {
        handler.post {
            if (destroyed) return@post
            clearState(pkg)
            Ui.toast(context, message)
            listener.onInstallFinished(pkg, false)
        }
    }

    // ---------------------------------------------------------------------------------------
    // Worker: download, verify, stream into a PackageInstaller session, commit.
    // ---------------------------------------------------------------------------------------

    private fun runInstall(app: StoreApp, repo: String, isUpdate: Boolean) {
        val pkg = app.packageName
        var conn: HttpURLConnection? = null
        var tmp: File? = null
        var apkFile: File? = null
        var createdSession = -1
        var committed = false
        try {
            val dir = File(context.cacheDir, "downloads")
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cannot create the downloads directory.")
            val safeName = File(app.apkName).name.ifBlank { "$pkg.apk" }
            tmp = File(dir, "$safeName.tmp")
            val target = File(dir, safeName)
            apkFile = target
            try { if (tmp.exists()) tmp.delete() } catch (_: Throwable) {}

            val url = URL(RepoUrls.apkUrl(repo, app))
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 30_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "VellumStore/1.0 (Android)")
                setRequestProperty("Accept-Encoding", "identity")
            }
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("Download server returned HTTP $code.")

            val md = MessageDigest.getInstance("SHA-256")
            var total = conn.contentLengthLong
            if (total <= 0L) total = app.size
            var done = 0L
            var lastPct = -1
            var lastEmit = 0L
            BufferedInputStream(conn.inputStream, 64 * 1024).use { input ->
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        md.update(buf, 0, n)
                        done += n
                        if (destroyed) throw InterruptedException("cancelled")
                        val now = System.currentTimeMillis()
                        val pct = if (total > 0L) ((done * 100) / total).toInt().coerceIn(0, 100) else -1
                        if (pct != lastPct && (pct < 0 || pct == 100 || now - lastEmit >= 200)) {
                            lastPct = pct; lastEmit = now
                            val amount = if (pct >= 0) "$pct%" else StoreFormat.size(done)
                            val label = if (isUpdate) "Updating… $amount" else "Installing… $amount"
                            val frac = if (total > 0L) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                            postProgress(pkg, isUpdate, frac, label)
                        }
                    }
                    out.flush()
                    try { out.fd.sync() } catch (_: Throwable) {}
                }
            }
            if (done <= 0L) throw IOException("The download was empty.")
            postState(pkg, InstallState(Phase.VERIFYING, 1f, "Verifying…", isUpdate))
            val actual = md.digest().joinToString("") { String.format("%02x", it.toInt() and 0xFF) }
            if (!actual.equals(app.hash, ignoreCase = true)) {
                throw ChecksumException("Checksum mismatch — the download was discarded and nothing was installed.")
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            tmp = null

            // Create installer session and stream the verified APK into it.
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(pkg)
                setSize(target.length())
            }
            val sessionId = installer.createSession(params)
            createdSession = sessionId
            sessionPkgs[sessionId] = pkg
            sessionTargets[sessionId] = app.versionCode
            try {
                installer.openSession(sessionId).use { session ->
                    session.openWrite("base.apk", 0, target.length()).use { out ->
                        FileInputStream(target).use { input ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                            }
                        }
                        session.fsync(out)
                    }
                    val intent = Intent(context, InstallResultReceiver::class.java).apply {
                        action = ACTION_INSTALL_RESULT
                        putExtra(EXTRA_PACKAGE, pkg)
                    }
                    var flags = PendingIntent.FLAG_UPDATE_CURRENT
                    if (Build.VERSION.SDK_INT >= 31) flags = flags or PendingIntent.FLAG_MUTABLE
                    val pi = PendingIntent.getBroadcast(context, sessionId, intent, flags)
                    session.commit(pi.intentSender)
                    committed = true
                }
            } catch (e: Throwable) {
                sessionPkgs.remove(sessionId)
                sessionTargets.remove(sessionId)
                if (!committed) {
                    try { installer.abandonSession(sessionId) } catch (_: Throwable) {}
                    createdSession = -1 // abandoned: report the error immediately below
                }
                throw e
            }
            handler.post {
                if (destroyed) return@post
                if (createdSession >= 0 && sessionPkgs.containsKey(createdSession)) {
                    val next = InstallState(Phase.INSTALLING, 1f, "Installing…", isUpdate)
                    states[pkg] = next
                    listener.onInstallStateChanged(pkg, next)
                }
            }
        } catch (e: Throwable) {
            try { tmp?.delete() } catch (_: Throwable) {}
            try { if (apkFile != null && apkFile.exists() && apkFile.name.endsWith(".apk")) { /* keep verified cache only on success */ } } catch (_: Throwable) {}
            if (createdSession < 0) {
                val msg = when (e) {
                    is ChecksumException -> e.message ?: "Checksum mismatch — nothing was installed."
                    is InterruptedException -> "Installation cancelled."
                    is IOException -> e.message?.takeIf { it.isNotBlank() } ?: "Download failed."
                    else -> e.message?.takeIf { it.isNotBlank() } ?: "Install failed (${e.javaClass.simpleName})."
                }
                postError(pkg, msg)
            } else {
                // Commit itself may have failed; the session fallback or this error handler resets the UI.
                handler.postDelayed({
                    if (destroyed) return@postDelayed
                    if (sessionPkgs.containsKey(createdSession)) {
                        sessionPkgs.remove(createdSession)
                        sessionTargets.remove(createdSession)
                        postError(pkg, e.message?.takeIf { it.isNotBlank() } ?: "Install failed.")
                    }
                }, 2500L)
            }
        } finally {
            try { conn?.disconnect() } catch (_: Throwable) {}
        }
    }

    // ---------------------------------------------------------------------------------------
    // Main thread: install results
    // ---------------------------------------------------------------------------------------

    private fun handleEvent(e: InstallEvent) {
        if (destroyed) return
        val pkg = e.packageName ?: sessionPkgs[e.sessionId] ?: return
        // Only accept results for a session this manager created (and has not resolved yet).
        if (sessionPkgs[e.sessionId] != pkg) return
        val cur = states[pkg] ?: return
        when (e.status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                if (cur.phase == Phase.INSTALLING) {
                    val next = cur.copy(label = "Confirm installation…")
                    states[pkg] = next
                    listener.onInstallStateChanged(pkg, next)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                sessionPkgs.remove(e.sessionId)
                sessionTargets.remove(e.sessionId)
                clearState(pkg)
                Ui.toast(context, "Installed")
                listener.onInstallFinished(pkg, true)
            }
            else -> {
                sessionPkgs.remove(e.sessionId)
                sessionTargets.remove(e.sessionId)
                clearState(pkg)
                if (e.status == PackageInstaller.STATUS_FAILURE_ABORTED) {
                    Ui.toast(context, "Installation cancelled")
                } else {
                    Ui.toast(context, "Install failed: ${describeFailure(e.status, e.message)}")
                }
                listener.onInstallFinished(pkg, false)
            }
        }
    }

    private fun describeFailure(status: Int, message: String?): String {
        val base = when (status) {
            PackageInstaller.STATUS_FAILURE_BLOCKED -> "blocked by the system"
            PackageInstaller.STATUS_FAILURE_ABORTED -> "cancelled"
            PackageInstaller.STATUS_FAILURE_INVALID -> "the package is invalid"
            PackageInstaller.STATUS_FAILURE_CONFLICT -> "it conflicts with the installed app (signature mismatch)"
            PackageInstaller.STATUS_FAILURE_STORAGE -> "not enough storage"
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "incompatible with this device"
            PackageInstaller.STATUS_FAILURE_TIMEOUT -> "the installer timed out"
            else -> "installer error $status"
        }
        val detail = message?.trim()?.takeIf { it.isNotEmpty() }?.take(140)
        return if (detail != null) "$base ($detail)" else base
    }

    fun destroy() {
        destroyed = true
        InstallEvents.handler = null
        try {
            context.packageManager.packageInstaller.unregisterSessionCallback(sessionCallback)
        } catch (_: Throwable) {}
        exec.shutdownNow()
        handler.removeCallbacksAndMessages(null)
    }

    companion object {
        const val ACTION_INSTALL_RESULT = "com.vellum.store.action.INSTALL_RESULT"
        const val EXTRA_PACKAGE = "com.vellum.store.extra.PACKAGE"
    }
}

/** Small PackageManager helpers used by the UI to compute real install state. */
object PackageUtils {
    fun installedVersion(context: Context, pkg: String): Long? = try {
        val info = context.packageManager.getPackageInfo(pkg, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
    } catch (_: Throwable) { null }

    /** All installed packages visible to the app, with their version codes. */
    fun installedVersions(context: Context): Map<String, Long> {
        val out = HashMap<String, Long>()
        try {
            val list = context.packageManager.getInstalledPackages(0)
            for (pi in list) {
                val vc = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
                out[pi.packageName] = vc
            }
        } catch (_: Throwable) {}
        return out
    }

    fun canInstall(context: Context): Boolean = try {
        context.packageManager.canRequestPackageInstalls()
    } catch (_: Throwable) { false }

    fun launch(context: Context, pkg: String): Boolean {
        return try {
            val i = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(i)
            true
        } catch (_: Throwable) { false }
    }
}
