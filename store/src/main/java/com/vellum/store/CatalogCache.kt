package com.vellum.store

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Compact on-disk catalog (filesDir/catalog.json.gz). Written with JsonWriter and read back
 * with a streaming JsonReader so the huge upstream index is never materialised as one object.
 */
object CatalogCache {
    private const val FILE = "catalog.json.gz"
    private const val FORMAT_VERSION = 1

    fun file(c: Context): File = File(c.filesDir, FILE)

    fun exists(c: Context): Boolean = file(c).let { it.isFile && it.length() > 0L }

    fun write(c: Context, repo: String, apps: List<StoreApp>) {
        val target = file(c)
        val tmp = File(c.filesDir, "$FILE.tmp")
        try {
            BufferedWriter(OutputStreamWriter(GZIPOutputStream(FileOutputStream(tmp), 64 * 1024), Charsets.UTF_8), 64 * 1024).use { w ->
                val jw = JsonWriter(w)
                jw.beginObject()
                jw.name("version").value(FORMAT_VERSION)
                jw.name("repo").value(repo)
                jw.name("savedAt").value(System.currentTimeMillis())
                jw.name("apps")
                jw.beginArray()
                for (a in apps) {
                    jw.beginObject()
                    jw.name("packageName").value(a.packageName)
                    jw.name("name").value(a.name)
                    jw.name("summary").value(a.summary)
                    jw.name("description").value(a.description)
                    jw.name("icon").value(a.icon)
                    jw.name("screenshots")
                    jw.beginArray(); for (s in a.screenshots) jw.value(s); jw.endArray()
                    jw.name("categories")
                    jw.beginArray(); for (s in a.categories) jw.value(s); jw.endArray()
                    jw.name("license").value(a.license)
                    jw.name("versionName").value(a.versionName)
                    jw.name("versionCode").value(a.versionCode)
                    jw.name("size").value(a.size)
                    jw.name("hash").value(a.hash)
                    jw.name("apkName").value(a.apkName)
                    jw.name("permissions")
                    jw.beginArray(); for (s in a.permissions) jw.value(s); jw.endArray()
                    jw.name("updatedAt").value(a.updatedAt)
                    jw.endObject()
                }
                jw.endArray()
                jw.endObject()
                jw.flush()
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        } catch (e: Throwable) {
            try { tmp.delete() } catch (_: Throwable) {}
            throw IOException("Could not save the catalog cache: ${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    /** Returns the cached catalog, or null when missing, unreadable or belonging to another repository. */
    fun read(c: Context, repo: String): List<StoreApp>? {
        val f = file(c)
        if (!f.isFile || f.length() == 0L) return null
        return try {
            BufferedReader(InputStreamReader(GZIPInputStream(FileInputStream(f), 64 * 1024), Charsets.UTF_8), 64 * 1024).use { r ->
                val jr = JsonReader(r)
                jr.beginObject()
                var version = 0
                var cachedRepo: String? = null
                var apps: ArrayList<StoreApp>? = null
                while (jr.hasNext()) {
                    when (jr.nextName()) {
                        "version" -> version = intOf(jr)
                        "repo" -> cachedRepo = stringOf(jr)
                        "savedAt" -> jr.skipValue()
                        "apps" -> {
                            val list = ArrayList<StoreApp>(5500)
                            jr.beginArray()
                            while (jr.hasNext()) {
                                val a = readApp(jr)
                                if (a != null) list.add(a)
                            }
                            jr.endArray()
                            apps = list
                        }
                        else -> jr.skipValue()
                    }
                }
                jr.endObject()
                if (version != FORMAT_VERSION || apps == null) return null
                if (cachedRepo != null && cachedRepo != repo) return null
                if (apps.size < FDroidCatalogProvider.MIN_APPS) return null
                apps
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun readApp(r: JsonReader): StoreApp? {
        var pkg = ""; var name = ""; var summary = ""; var description = ""; var icon = ""
        var screenshots: List<String> = emptyList(); var categories: List<String> = emptyList()
        var license = ""; var versionName = ""; var versionCode = 0L; var size = 0L; var hash = ""
        var apkName = ""; var permissions: List<String> = emptyList(); var updatedAt = 0L
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "packageName" -> pkg = stringOf(r)
                "name" -> name = stringOf(r)
                "summary" -> summary = stringOf(r)
                "description" -> description = stringOf(r)
                "icon" -> icon = stringOf(r)
                "screenshots" -> screenshots = stringList(r)
                "categories" -> categories = stringList(r)
                "license" -> license = stringOf(r)
                "versionName" -> versionName = stringOf(r)
                "versionCode" -> versionCode = longOf(r)
                "size" -> size = longOf(r)
                "hash" -> hash = stringOf(r)
                "apkName" -> apkName = stringOf(r)
                "permissions" -> permissions = stringList(r)
                "updatedAt" -> updatedAt = longOf(r)
                else -> r.skipValue()
            }
        }
        r.endObject()
        if (pkg.isEmpty() || name.isEmpty()) return null
        return StoreApp(pkg, name, summary, description, icon, screenshots, categories, license,
            versionName, versionCode, size, hash, apkName, permissions, updatedAt)
    }

    private fun stringOf(r: JsonReader): String = when (r.peek()) {
        JsonToken.STRING, JsonToken.NUMBER -> r.nextString()
        JsonToken.NULL -> { r.nextNull(); "" }
        else -> { r.skipValue(); "" }
    }

    private fun longOf(r: JsonReader): Long = when (r.peek()) {
        JsonToken.NUMBER -> try { r.nextLong() } catch (_: Throwable) { r.nextDouble().toLong() }
        JsonToken.STRING -> r.nextString().toLongOrNull() ?: 0L
        JsonToken.NULL -> { r.nextNull(); 0L }
        else -> { r.skipValue(); 0L }
    }

    private fun intOf(r: JsonReader): Int = longOf(r).toInt()

    private fun stringList(r: JsonReader): List<String> {
        if (r.peek() == JsonToken.NULL) { r.nextNull(); return emptyList() }
        if (r.peek() != JsonToken.BEGIN_ARRAY) { r.skipValue(); return emptyList() }
        val out = ArrayList<String>()
        r.beginArray()
        while (r.hasNext()) {
            when (r.peek()) {
                JsonToken.STRING, JsonToken.NUMBER -> out.add(r.nextString())
                else -> r.skipValue()
            }
        }
        r.endArray()
        return out
    }
}
