package com.vellum.store

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.jar.JarFile

/** Progress of a catalog fetch, delivered on a worker thread. */
data class CatalogProgress(val phase: Int, val done: Long, val total: Long, val label: String) {
    companion object {
        const val PHASE_DOWNLOAD = 0
        const val PHASE_PARSE = 1
    }
}

/**
 * Catalog source abstraction. The store UI and repository only ever talk to this interface,
 * so a different repository format could be plugged in without touching the screens.
 */
interface AppCatalogProvider {
    val repoUrl: String
    /**
     * Fetches and parses the whole catalog. Blocking; call from a worker thread.
     * @throws IOException (or other exceptions) on network, disk or format problems.
     */
    fun fetch(progress: (CatalogProgress) -> Unit): List<StoreApp>
}

/**
 * Reader for the public F-Droid repository index ({repo}/index-v1.jar -> index-v1.json).
 *
 * This is a clean-room implementation written against the publicly documented F-Droid index
 * format for interoperability and research; it contains no code from the F-Droid client or
 * any other store client. The JSON is parsed with a streaming JsonReader straight from the
 * JAR entry, so the ~80 MB index is never held in memory as a DOM.
 */
class FDroidCatalogProvider(
    private val context: Context,
    repoUrl: String
) : AppCatalogProvider {
    override val repoUrl: String = repoUrl.trimEnd('/')

    override fun fetch(progress: (CatalogProgress) -> Unit): List<StoreApp> {
        val dir = File(context.cacheDir, "store").apply { mkdirs() }
        if (!dir.isDirectory) throw IOException("Cannot create the store cache directory")
        val jar = File(dir, "index-v1.jar")
        val tmp = File(dir, "index-v1.jar.tmp")
        try {
            downloadIndex(tmp, jar, progress)
            progress(CatalogProgress(CatalogProgress.PHASE_PARSE, -1, -1, "Reading catalog…"))
            val parsed = parseIndex(jar, progress)
            val apps = buildApps(parsed)
            if (apps.size < MIN_APPS) {
                throw IOException("The repository index looks incomplete (only ${apps.size} usable apps).")
            }
            return apps
        } catch (e: Throwable) {
            if (e !is IOException) throw IOException(e.message ?: "Catalog update failed (${e.javaClass.simpleName})", e)
            throw e
        }
    }

    // ---------------------------------------------------------------------------------------
    // Download
    // ---------------------------------------------------------------------------------------

    private fun downloadIndex(tmp: File, jar: File, progress: (CatalogProgress) -> Unit) {
        try { if (tmp.exists()) tmp.delete() } catch (_: Throwable) {}
        val url = URL("$repoUrl/index-v1.jar")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("User-Agent", "VellumStore/1.0 (Android)")
            setRequestProperty("Accept-Encoding", "identity")
        }
        try {
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                throw IOException("Repository server returned HTTP $code while downloading the catalog index.")
            }
            val total = conn.contentLengthLong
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
                        done += n
                        if (total > 0) {
                            val pct = ((done * 100) / total).toInt().coerceIn(0, 100)
                            val now = System.currentTimeMillis()
                            if (pct != lastPct && (pct == 100 || now - lastEmit >= 200)) {
                                lastPct = pct; lastEmit = now
                                progress(CatalogProgress(CatalogProgress.PHASE_DOWNLOAD, done, total, "Updating catalog… $pct%"))
                            }
                        } else {
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 400) {
                                lastEmit = now
                                progress(CatalogProgress(CatalogProgress.PHASE_DOWNLOAD, done, -1L,
                                    "Updating catalog… ${StoreFormat.size(done)}"))
                            }
                        }
                    }
                    out.flush()
                }
            }
            if (done <= 0L) throw IOException("The repository sent an empty catalog index.")
            progress(CatalogProgress(CatalogProgress.PHASE_DOWNLOAD, done, if (total > 0) total else done, "Verifying catalog…"))
            if (jar.exists()) jar.delete()
            if (!tmp.renameTo(jar)) {
                tmp.copyTo(jar, overwrite = true)
                tmp.delete()
            }
        } catch (e: Throwable) {
            try { tmp.delete() } catch (_: Throwable) {}
            try { conn.disconnect() } catch (_: Throwable) {}
            if (e is IOException) throw e
            throw IOException("Catalog download failed: ${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    // ---------------------------------------------------------------------------------------
    // Streaming index parser
    // ---------------------------------------------------------------------------------------

    private class LocaleText(
        val name: String?, val summary: String?, val description: String?, val icon: String?,
        val screenshots: List<String>
    )

    private class AppAccum {
        var packageName: String = ""
        var categories: List<String> = emptyList()
        var license: String = ""
        var lastUpdated: Long = 0L
        var topIcon: String = ""
        var topName: String = ""
        var en: LocaleText? = null
        var fallback: LocaleText? = null
    }

    private class LatestPackage(
        var versionName: String, var versionCode: Long, var size: Long, var hash: String,
        var apkName: String, var permissions: List<String>, var added: Long
    )

    private class ParsedIndex(val apps: List<AppAccum>, val packages: Map<String, LatestPackage>)

    private fun parseIndex(jar: File, progress: (CatalogProgress) -> Unit): ParsedIndex {
        val apps = ArrayList<AppAccum>(5500)
        val packages = HashMap<String, LatestPackage>(6000)
        try {
            val jarFile = try {
                JarFile(jar)
            } catch (e: Throwable) {
                try { jar.delete() } catch (_: Throwable) {}
                throw IOException("The downloaded catalog index is corrupt and was discarded. Pull to retry.", e)
            }
            jarFile.use { jf ->
                val entry = jf.getJarEntry("index-v1.json")
                    ?: jf.entries().asSequence().firstOrNull { !it.isDirectory && it.name.endsWith("index-v1.json") }
                    ?: throw IOException("The catalog archive does not contain index-v1.json.")
                jf.getInputStream(entry).use { raw ->
                    // BufferedReader over InputStreamReader is wrapped in JsonReader; read in chunks.
                    val reader = JsonReader(BufferedReader(InputStreamReader(BufferedInputStream(raw, 128 * 1024), Charsets.UTF_8), 128 * 1024))
                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "apps" -> {
                                if (reader.peek() != JsonToken.BEGIN_ARRAY) { reader.skipValue(); continue }
                                reader.beginArray()
                                while (reader.hasNext()) {
                                    val a = parseApp(reader)
                                    if (a != null) apps.add(a)
                                    if (apps.size % 500 == 0) {
                                        progress(CatalogProgress(CatalogProgress.PHASE_PARSE, apps.size.toLong(), 5200L, "Reading catalog… ${apps.size} apps"))
                                    }
                                }
                                reader.endArray()
                            }
                            "packages" -> {
                                if (reader.peek() != JsonToken.BEGIN_OBJECT) { reader.skipValue(); continue }
                                reader.beginObject()
                                while (reader.hasNext()) {
                                    val pkgName = reader.nextName()
                                    if (reader.peek() != JsonToken.BEGIN_ARRAY) { reader.skipValue(); continue }
                                    reader.beginArray()
                                    var best: LatestPackage? = null
                                    while (reader.hasNext()) {
                                        val p = parsePackage(reader)
                                        if (p != null) {
                                            val cur = best
                                            if (cur == null || p.versionCode > cur.versionCode) best = p
                                        }
                                    }
                                    reader.endArray()
                                    if (best != null && pkgName.isNotEmpty()) packages[pkgName] = best
                                }
                                reader.endObject()
                            }
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                }
            }
        } catch (e: IOException) {
            throw e
        } catch (e: Throwable) {
            throw IOException("Could not read the catalog index: ${e.message ?: e.javaClass.simpleName}", e)
        }
        progress(CatalogProgress(CatalogProgress.PHASE_PARSE, 5200L, 5200L, "Building catalog…"))
        return ParsedIndex(apps, packages)
    }

    private fun parseApp(r: JsonReader): AppAccum? {
        val acc = AppAccum()
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "packageName" -> acc.packageName = r.stringOrEmpty()
                "categories" -> acc.categories = r.stringList()
                "license" -> acc.license = r.stringOrEmpty()
                "lastUpdated" -> acc.lastUpdated = r.longLoose(0L)
                "icon" -> acc.topIcon = r.stringOrEmpty()
                "name" -> acc.topName = r.stringOrEmpty()
                "suggestedVersionCode" -> r.skipLoose()
                "localized" -> parseLocalized(r, acc)
                else -> r.skipValue()
            }
        }
        r.endObject()
        if (acc.packageName.isEmpty()) return null
        // F-Droid apps sometimes keep all text at top level and use a top-level "description".
        if (acc.en == null && acc.fallback == null && acc.topName.isNotEmpty()) {
            acc.fallback = LocaleText(TextClean.plain(acc.topName, 120), null, null, null, emptyList())
        }
        return acc
    }

    private fun parseLocalized(r: JsonReader, acc: AppAccum) {
        if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); return }
        r.beginObject()
        while (r.hasNext()) {
            val locale = r.nextName()
            if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); continue }
            when {
                locale == "en-US" -> {
                    acc.en = parseLocaleText(r, acc.topName, acc.topIcon)
                    acc.fallback = null // English wins; drop any earlier fallback to free its strings
                }
                acc.fallback == null && acc.en == null -> acc.fallback = parseLocaleText(r, acc.topName, acc.topIcon)
                else -> r.skipValue()
            }
        }
        r.endObject()
    }

    private fun parseLocaleText(r: JsonReader, topName: String, topIcon: String): LocaleText {
        var name: String? = topName.takeIf { it.isNotEmpty() }
        var summary: String? = null
        var description: String? = null
        var icon: String? = topIcon.takeIf { it.isNotEmpty() }
        var shots: List<String> = emptyList()
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                // Text is converted to plain text and truncated immediately so the raw HTML
                // strings are released as soon as each field has been read.
                "name" -> r.stringOrNull()?.let { name = TextClean.plain(it, 120) }
                "summary" -> r.stringOrNull()?.let { summary = TextClean.plain(it, 300) }
                "description" -> r.stringOrNull()?.let { description = TextClean.plain(it, MAX_DESCRIPTION) }
                "icon" -> r.stringOrNull()?.takeIf { it.isNotBlank() }?.let { icon = it }
                "phoneScreenshots" -> shots = r.stringList()
                else -> r.skipValue()
            }
        }
        r.endObject()
        return LocaleText(name, summary, description, icon, shots)
    }

    private fun parsePackage(r: JsonReader): LatestPackage? {
        if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); return null }
        var versionName = ""
        var versionCode = -1L
        var size = 0L
        var hash = ""
        var apkName = ""
        var permissions: List<String> = emptyList()
        var added = 0L
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "versionName" -> versionName = r.stringOrEmpty()
                "versionCode" -> versionCode = r.longLoose(-1L)
                "size" -> size = r.longLoose(0L)
                "hash" -> hash = r.stringOrEmpty()
                "apkName" -> apkName = r.stringOrEmpty()
                "uses-permission" -> permissions = readPermissions(r)
                "added" -> added = r.longLoose(0L)
                else -> r.skipValue()
            }
        }
        r.endObject()
        if (apkName.isEmpty() || versionCode <= 0L) return null
        return LatestPackage(versionName, versionCode, size, hash, apkName, permissions, added)
    }

    /** uses-permission entries are [name, maxSdkVersion|null] pairs; plain strings are tolerated. */
    private fun readPermissions(r: JsonReader): List<String> {
        if (r.peek() != JsonToken.BEGIN_ARRAY) { r.skipValue(); return emptyList() }
        val out = ArrayList<String>()
        r.beginArray()
        while (r.hasNext()) {
            when (r.peek()) {
                JsonToken.BEGIN_ARRAY -> {
                    r.beginArray()
                    var first: String? = null
                    while (r.hasNext()) {
                        if (r.peek() == JsonToken.STRING) {
                            val s = r.nextString()
                            if (first == null) first = s
                        } else r.skipValue()
                    }
                    r.endArray()
                    if (!first.isNullOrBlank()) out.add(first!!)
                }
                JsonToken.STRING -> r.nextString().takeIf { it.isNotBlank() }?.let { out.add(it) }
                else -> r.skipValue()
            }
        }
        r.endArray()
        return out
    }

    // ---------------------------------------------------------------------------------------
    // Join apps with their latest package
    // ---------------------------------------------------------------------------------------

    private fun buildApps(parsed: ParsedIndex): List<StoreApp> {
        val out = ArrayList<StoreApp>(parsed.apps.size)
        val seen = HashSet<String>(parsed.apps.size * 2)
        for (acc in parsed.apps) {
            if (!seen.add(acc.packageName)) continue
            val p = parsed.packages[acc.packageName] ?: continue
            val loc = acc.en ?: acc.fallback
            val name = (loc?.name ?: TextClean.plain(acc.topName, 120)).trim()
            if (name.isEmpty()) continue
            val summary = loc?.summary?.trim().orEmpty()
            val description = loc?.description?.trim().orEmpty()
            val icon = (loc?.icon ?: acc.topIcon).trim()
            val shots = (loc?.screenshots ?: emptyList()).map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(12)
            val cats = acc.categories.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            val updated = maxOf(acc.lastUpdated, p.added)
            out.add(
                StoreApp(
                    packageName = acc.packageName,
                    name = name,
                    summary = summary,
                    description = description,
                    icon = icon,
                    screenshots = shots,
                    categories = cats,
                    license = acc.license.trim(),
                    versionName = p.versionName.trim().ifEmpty { p.versionCode.toString() },
                    versionCode = p.versionCode,
                    size = p.size,
                    hash = p.hash.trim().lowercase(Locale.US),
                    apkName = p.apkName.trim(),
                    permissions = p.permissions.distinct(),
                    updatedAt = updated
                )
            )
        }
        return out
    }

    // ---------------------------------------------------------------------------------------
    // JsonReader helpers (tolerant of unexpected token types)
    // ---------------------------------------------------------------------------------------

    private fun JsonReader.stringOrNull(): String? = when (peek()) {
        JsonToken.STRING, JsonToken.NUMBER -> nextString()
        JsonToken.NULL -> { nextNull(); null }
        else -> { skipValue(); null }
    }

    private fun JsonReader.stringOrEmpty(): String = stringOrNull() ?: ""

    private fun JsonReader.longLoose(def: Long): Long = when (peek()) {
        JsonToken.NUMBER -> try { nextLong() } catch (_: Throwable) { nextDouble().toLong() }
        JsonToken.STRING -> nextString().trim().toLongOrNull() ?: def
        JsonToken.NULL -> { nextNull(); def }
        else -> { skipValue(); def }
    }

    private fun JsonReader.skipLoose() { skipValue() }

    private fun JsonReader.stringList(): List<String> {
        if (peek() == JsonToken.NULL) { nextNull(); return emptyList() }
        if (peek() != JsonToken.BEGIN_ARRAY) { skipValue(); return emptyList() }
        val out = ArrayList<String>()
        beginArray()
        while (hasNext()) {
            when (peek()) {
                JsonToken.STRING, JsonToken.NUMBER -> out.add(nextString())
                else -> skipValue()
            }
        }
        endArray()
        return out
    }

    companion object {
        const val MIN_APPS = 50
        const val MAX_DESCRIPTION = 4000
    }
}

/** Converts F-Droid's HTML-ish descriptions into compact plain text. */
object TextClean {
    private val brRe = Regex("(?i)<br\\s*/?>")
    private val pCloseRe = Regex("(?i)</p\\s*>")
    private val liOpenRe = Regex("(?i)<li[^>]*>")
    private val liCloseRe = Regex("(?i)</li\\s*>")
    private val blockCloseRe = Regex("(?i)</(div|h[1-6]|tr|ul|ol)\\s*>")
    private val tagRe = Regex("<[^>]*>")
    private val spacesRe = Regex("[ \\t\\u00A0]+")
    private val lineSpacesRe = Regex(" *\\n *")
    private val manyNlRe = Regex("\\n{3,}")
    private val numEntityRe = Regex("&#(x?)([0-9a-fA-F]+);")

    fun plain(input: String?, maxLen: Int): String {
        if (input.isNullOrEmpty()) return ""
        var t = input.replace("\r\n", "\n").replace('\r', '\n')
        t = brRe.replace(t, "\n")
        t = pCloseRe.replace(t, "\n\n")
        t = liOpenRe.replace(t, "• ")
        t = liCloseRe.replace(t, "\n")
        t = blockCloseRe.replace(t, "\n")
        t = tagRe.replace(t, "")
        t = entities(t)
        t = spacesRe.replace(t, " ")
        t = lineSpacesRe.replace(t, "\n")
        t = manyNlRe.replace(t, "\n\n").trim()
        if (t.length > maxLen) {
            var cut = t.substring(0, maxLen)
            val lastSpace = cut.lastIndexOfAny(charArrayOf(' ', '\n'))
            if (lastSpace > maxLen - 200) cut = cut.substring(0, lastSpace)
            t = cut.trimEnd() + "…"
        }
        return t
    }

    private fun entities(s: String): String {
        var t = s
            .replace("&nbsp;", " ")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&apos;", "'").replace("&#39;", "'").replace("&hellip;", "…")
            .replace("&mdash;", "—").replace("&ndash;", "–").replace("&amp;", "&")
        return try {
            numEntityRe.replace(t) { m ->
                val hex = m.groupValues[1] == "x"
                val code = m.groupValues[2].toIntOrNull(if (hex) 16 else 10)
                if (code != null && code > 0 && code <= 0x10FFFF) String(Character.toChars(code)) else m.value
            }
        } catch (_: Throwable) { t }
    }
}
