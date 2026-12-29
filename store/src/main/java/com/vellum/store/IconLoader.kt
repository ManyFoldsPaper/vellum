package com.vellum.store

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Loads real app icons and screenshots: memory LRU -> disk cache (cacheDir/store_icons,
 * cacheDir/store_shots) -> network. Everything is delivered on the main thread. Missing or
 * failed images simply never call back; views keep drawing their monogram placeholder.
 */
class IconLoader(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val exec = Executors.newFixedThreadPool(3) { r -> Thread(r, "store-images").apply { isDaemon = true } }

    private val iconCache = object : LruCache<String, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val shotCache = object : LruCache<String, Bitmap>(18 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private val lock = Any()
    private val inFlight = HashSet<String>()
    private val failed = HashSet<String>()
    private val waiters = HashMap<String, ArrayList<(Bitmap?) -> Unit>>()
    @Volatile private var destroyed = false

    private val iconDir = File(context.cacheDir, "store_icons")
    private val shotDir = File(context.cacheDir, "store_shots")

    fun peekIcon(url: String?): Bitmap? = if (url == null) null else iconCache.get(url)
    fun peekShot(url: String?): Bitmap? = if (url == null) null else shotCache.get(url)

    fun requestIcon(repo: String, app: StoreApp, targetPx: Int, onLoaded: (Bitmap?) -> Unit) {
        val url = RepoUrls.iconUrl(repo, app) ?: return
        load(url, iconCache, iconDir, targetPx, 4 * 1024 * 1024, onLoaded)
    }

    fun requestShot(repo: String, app: StoreApp, shot: String, targetPx: Int, onLoaded: (Bitmap?) -> Unit) {
        requestShotUrl(RepoUrls.screenshotUrl(repo, app, shot), targetPx, onLoaded)
    }

    fun requestShotUrl(url: String, targetPx: Int, onLoaded: (Bitmap?) -> Unit) {
        load(url, shotCache, shotDir, targetPx, 12 * 1024 * 1024, onLoaded)
    }

    fun hasFailed(url: String?): Boolean = url != null && synchronized(lock) { failed.contains(url) }

    /** Allows a manual refresh to retry images that failed earlier in this session. */
    fun clearFailures() = synchronized(lock) { failed.clear() }

    private fun load(url: String, cache: LruCache<String, Bitmap>, dir: File, targetPx: Int, maxBytes: Int, onLoaded: (Bitmap?) -> Unit) {
        if (destroyed) return
        cache.get(url)?.let { onLoaded(it); return }
        val start: Boolean
        synchronized(lock) {
            if (failed.contains(url) || inFlight.contains(url)) {
                if (inFlight.contains(url)) {
                    waiters.getOrPut(url) { ArrayList() }.add(onLoaded)
                }
                return
            }
            inFlight.add(url)
            waiters.getOrPut(url) { ArrayList() }.add(onLoaded)
            start = true
        }
        if (!start) return
        exec.execute {
            var bmp: Bitmap? = null
            try {
                if (!dir.isDirectory) dir.mkdirs()
                val disk = File(dir, sha1(url))
                if (disk.isFile && disk.length() > 0L) {
                    bmp = decode(disk, targetPx)
                    if (bmp == null) { try { disk.delete() } catch (_: Throwable) {} }
                }
                if (bmp == null) {
                    val bytes = download(url, maxBytes)
                    if (bytes != null) {
                        val tmp = File(dir, sha1(url) + ".tmp")
                        try {
                            FileOutputStream(tmp).use { it.write(bytes) }
                            if (disk.exists()) disk.delete()
                            if (!tmp.renameTo(disk)) { tmp.copyTo(disk, overwrite = true); tmp.delete() }
                        } catch (_: Throwable) {
                            try { tmp.delete() } catch (_: Throwable) {}
                        }
                        bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        })
                    }
                }
            } catch (_: Throwable) {
                bmp = null
            }
            val result = bmp
            if (destroyed) return@execute
            main.post {
                if (destroyed) return@post
                val cbs: List<(Bitmap?) -> Unit>
                synchronized(lock) {
                    inFlight.remove(url)
                    cbs = waiters.remove(url) ?: emptyList()
                    if (result == null) failed.add(url) else {
                        if (result.byteCount <= cache.maxSize()) cache.put(url, result)
                    }
                }
                if (result != null) for (cb in cbs) cb(result)
            }
        }
    }

    private fun download(url: String, maxBytes: Int): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "VellumStore/1.0 (Android)")
                setRequestProperty("Accept", "image/*,*/*;q=0.8")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream(32 * 1024)
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) return null
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        } catch (_: Throwable) {
            null
        } finally {
            try { conn?.disconnect() } catch (_: Throwable) {}
        }
    }

    private fun decode(file: File, targetPx: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return null
            var sample = 1
            val target = targetPx.coerceAtLeast(64)
            while (w / (sample * 2) >= target && h / (sample * 2) >= target) sample *= 2
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: Throwable) {
            null
        }
    }

    fun destroy() {
        destroyed = true
        exec.shutdownNow()
        main.removeCallbacksAndMessages(null)
        synchronized(lock) { waiters.clear(); inFlight.clear() }
    }

    private fun sha1(s: String): String {
        val d = MessageDigest.getInstance("SHA-1").digest(s.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(d.size * 2)
        for (b in d) sb.append(String.format("%02x", b.toInt() and 0xFF))
        return sb.toString()
    }
}
