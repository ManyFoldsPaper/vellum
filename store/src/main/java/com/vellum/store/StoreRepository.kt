package com.vellum.store

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Collections
import java.util.concurrent.Executors
import javax.net.ssl.SSLException

/**
 * Owns the in-memory catalog, decides when to sync (24 h freshness policy) and runs all
 * network / disk work off the main thread. Every callback is delivered on the main thread.
 */
class StoreRepository(private val context: Context, private val listener: Listener) {

    interface Listener {
        /** Sync progress text changed ("Updating catalog… 42%"). */
        fun onCatalogProgress(text: String)
        /** Informational note for the banner (offline, failed update, Wi-Fi only) or null. */
        fun onCatalogNote(note: String?)
        /** Catalog contents or load state changed; screens should rebuild. */
        fun onCatalogChanged()
    }

    var catalog: List<StoreApp> = emptyList()
        private set
    var byPackage: Map<String, StoreApp> = emptyMap()
        private set
    var loaded: Boolean = false
        private set
    var syncing: Boolean = false
        private set
    var error: String? = null
        private set
    var note: String? = null
        private set
    var progressText: String? = null
        private set
    var lastSync: Long = 0L
        private set
    var repoUrl: String = StorePrefs.DEFAULT_REPO
        private set

    private val main = Handler(Looper.getMainLooper())
    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "store-catalog").apply { isDaemon = true } }
    @Volatile private var destroyed = false
    private var started = false

    fun start() {
        if (started) return
        started = true
        repoUrl = StorePrefs.repo(context)
        val repo = repoUrl
        val savedSync = StorePrefs.lastSync(context)
        listener.onCatalogProgress("Loading saved catalog…")
        exec.execute {
            val cached = CatalogCache.read(context, repo)
            main.post {
                if (destroyed) return@post
                progressText = null
                if (cached != null) {
                    applyCatalog(cached)
                    loaded = true
                    error = null
                    lastSync = savedSync
                    listener.onCatalogChanged()
                    val age = System.currentTimeMillis() - savedSync
                    if (savedSync <= 0L || age >= FRESH_MS) {
                        sync(manual = false)
                    } else {
                        note = null
                        listener.onCatalogNote(null)
                    }
                } else {
                    sync(manual = false)
                }
            }
        }
    }

    /** Manual refresh (nav bar "Refresh"). Always re-downloads unless already syncing. */
    fun refresh() {
        if (syncing) return
        if (!started) { start(); return }
        // If the repository setting changed since the last load, drop the old catalog first.
        val current = StorePrefs.repo(context)
        if (current != repoUrl) {
            repoUrl = current
            catalog = emptyList()
            byPackage = emptyMap()
            loaded = false
            lastSync = 0L
            error = null
            note = null
            listener.onCatalogNote(null)
            listener.onCatalogChanged()
        }
        sync(manual = true)
    }

    private fun sync(manual: Boolean) {
        if (syncing || destroyed) return
        val repo = repoUrl
        if (!NetworkState.isOnline(context)) {
            if (loaded) {
                val when_ = if (lastSync > 0) " Last synced ${StoreFormat.date(lastSync)}." else ""
                setNote("Offline — showing saved catalog.$when_")
            } else {
                error = "No internet connection. Connect to a network, then tap Retry."
                listener.onCatalogChanged()
            }
            return
        }
        if (StorePrefs.wifiOnly(context) && !NetworkState.isUnmetered(context)) {
            if (loaded) {
                setNote("Wi-Fi only is on — waiting for Wi-Fi to update. Showing the saved catalog.")
            } else {
                error = "Wi-Fi only is on and this network is metered. Connect to Wi-Fi, or turn off Wi-Fi only in Vellum settings, then tap Retry."
                listener.onCatalogChanged()
            }
            return
        }
        syncing = true
        error = null
        note = null
        progressText = "Updating catalog…"
        listener.onCatalogNote(null)
        if (!loaded) listener.onCatalogChanged() else listener.onCatalogProgress(progressText!!)

        exec.execute {
            try {
                val provider = FDroidCatalogProvider(context, repo)
                val apps = provider.fetch { p ->
                    if (!destroyed) main.post {
                        if (destroyed) return@post
                        progressText = p.label
                        listener.onCatalogProgress(p.label)
                    }
                }
                main.post { if (!destroyed) { progressText = "Saving catalog…"; listener.onCatalogProgress("Saving catalog…") } }
                CatalogCache.write(context, repo, apps)
                val now = System.currentTimeMillis()
                StorePrefs.setLastSync(context, now)
                main.post {
                    if (destroyed) return@post
                    syncing = false
                    progressText = null
                    lastSync = now
                    applyCatalog(apps)
                    loaded = true
                    error = null
                    note = null
                    listener.onCatalogNote(null)
                    listener.onCatalogChanged()
                }
            } catch (e: Throwable) {
                val msg = friendlyError(e)
                main.post {
                    if (destroyed) return@post
                    syncing = false
                    progressText = null
                    if (loaded) {
                        progressText = null
                        setNote("Update failed: $msg Showing the saved catalog.")
                    } else {
                        error = msg
                        listener.onCatalogChanged()
                    }
                }
            }
        }
    }

    private fun setNote(text: String?) {
        note = text
        listener.onCatalogNote(text)
    }

    private fun applyCatalog(apps: List<StoreApp>) {
        val sorted = ArrayList(apps)
        // Stable, locale-independent ordering by display name; screens re-sort as needed.
        Collections.sort(sorted) { a, b ->
            val c = a.name.compareTo(b.name, ignoreCase = true)
            if (c != 0) c else a.packageName.compareTo(b.packageName)
        }
        catalog = sorted
        val map = HashMap<String, StoreApp>(sorted.size * 2)
        for (a in sorted) map[a.packageName] = a
        byPackage = map
    }

    fun destroy() {
        destroyed = true
        started = false
        exec.shutdownNow()
        main.removeCallbacksAndMessages(null)
    }

    private fun friendlyError(e: Throwable): String = when (e) {
        is UnknownHostException -> "Could not reach the repository. Check your connection and try again."
        is SocketTimeoutException -> "The repository took too long to respond. Try again later."
        is ConnectException -> "Could not connect to the repository. Try again later."
        is SSLException -> "The secure connection to the repository failed."
        is IOException -> e.message?.takeIf { it.isNotBlank() } ?: "Catalog update failed."
        else -> e.message?.takeIf { it.isNotBlank() } ?: "Catalog update failed (${e.javaClass.simpleName})."
    }

    companion object {
        const val FRESH_MS = 24L * 60L * 60L * 1000L
    }
}

/** Connectivity helpers; never throws. */
object NetworkState {
    fun isOnline(c: Context): Boolean = try {
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) true else {
            val net = cm.activeNetwork
            val caps = if (net != null) cm.getNetworkCapabilities(net) else null
            caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
    } catch (_: Throwable) { true }

    fun isUnmetered(c: Context): Boolean = try {
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) false else {
            val net = cm.activeNetwork
            val caps = if (net != null) cm.getNetworkCapabilities(net) else null
            caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
        }
    } catch (_: Throwable) { false }
}
