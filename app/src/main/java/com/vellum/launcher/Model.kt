package com.vellum.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.vellum.design.IconEngine
import com.vellum.design.VellumPrefs
import org.json.JSONArray
import org.json.JSONObject

data class InstalledApp(
    val pkg: String,
    val component: String,
    val flatten: String,
    val label: String,
    val versionCode: Long,
    val builtinKey: String?
)

data class AppRef(
    var type: String,                 // "app" | "action" | "folder"
    var id: String = "",
    var label: String? = null,        // folder names and explicit labels
    var children: MutableList<AppRef>? = null
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("type", type)
        if (id.isNotEmpty()) o.put("id", id)
        if (label != null) o.put("label", label)
        children?.let { list ->
            val a = JSONArray()
            list.forEach { a.put(it.toJson()) }
            o.put("children", a)
        }
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): AppRef {
            val ch = o.optJSONArray("children")
            var list: MutableList<AppRef>? = null
            if (ch != null) {
                list = ArrayList()
                for (i in 0 until ch.length()) list.add(fromJson(ch.getJSONObject(i)))
            }
            return AppRef(o.optString("type", "app"), o.optString("id", ""), if (o.has("label") && !o.isNull("label")) o.optString("label") else null, list)
        }
    }
}

data class VirtualApp(val action: String, val label: String, val iconKey: String, val component: String?)

object VirtualApps {
    val all = listOf(
        VirtualApp("dial", "Phone", "phone", null),
        VirtualApp("mail", "Mail", "mail", null),
        VirtualApp("music", "iPod", "ipod", null),
        VirtualApp("vellum_settings", "Settings", "settings", "com.vellum.settings/com.vellum.settings.SettingsActivity"),
        VirtualApp("vellum_browser", "Safari", "safari", "com.vellum.browser/com.vellum.browser.BrowserActivity"),
        VirtualApp("vellum_store", "Store", "store", "com.vellum.store/com.vellum.store.StoreActivity"),
        VirtualApp("vellum_keyboard", "Keyboard", "keyboard", "com.vellum.keyboard/com.vellum.keyboard.KeyboardSetupActivity"),
        VirtualApp("notes", "Notes", "notes", "com.vellum.apps/com.vellum.apps.NotesActivity"),
        VirtualApp("calculator", "Calculator", "calculator", "com.vellum.apps/com.vellum.apps.CalculatorActivity"),
        VirtualApp("calendar", "Calendar", "calendar", "com.vellum.apps/com.vellum.apps.CalendarActivity"),
        VirtualApp("compass", "Compass", "compass", "com.vellum.apps/com.vellum.apps.CompassActivity"),
        VirtualApp("vellum_extras", "Extras", "extras", "com.vellum.extras/com.vellum.extras.ExtrasActivity")
    )
    private val map = all.associateBy { it.action }
    fun find(action: String): VirtualApp? = map[action]
}

object AppRepository {
    private const val OWN_PACKAGE = "com.vellum.launcher"

    fun load(context: Context): List<InstalledApp> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = try { pm.queryIntentActivities(intent, 0) } catch (_: Throwable) { emptyList() }
        val versions = HashMap<String, Long>()
        val out = ArrayList<InstalledApp>()
        val seen = HashSet<String>()
        for (ri in resolved) {
            val ai = ri.activityInfo ?: continue
            val pkg = ai.applicationInfo?.packageName ?: continue
            if (pkg == OWN_PACKAGE || pkg.startsWith("com.vellum.")) continue
            val comp = ComponentName(pkg, ai.name).flattenToString()
            if (!seen.add(comp)) continue
            val vc = versions.getOrPut(pkg) {
                try {
                    val pi = pm.getPackageInfo(pkg, 0)
                    if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
                } catch (_: Throwable) { 0L }
            }
            val builtin = IconEngine.builtinKeyForPackage(pkg)
            val realLabel = try { ri.loadLabel(pm).toString().trim() } catch (_: Throwable) { pkg }
            val label = if (builtin != null) IconEngine.prettyName(builtin) else realLabel.ifEmpty { pkg }
            out.add(InstalledApp(pkg, ai.name, comp, label, vc, builtin))
        }
        out.sortWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
        return out
    }

    fun isInstalled(context: Context, app: InstalledApp): Boolean = try {
        val cn = ComponentName.unflattenFromString(app.flatten) ?: return false
        val ai = context.packageManager.getActivityInfo(cn, 0)
        ai.exported || true
    } catch (_: Throwable) { false }

    /** Exclude entries that are represented by the default dock or are duplicates. */
    fun defaultExcluded(app: InstalledApp): Boolean =
        app.builtinKey == "phone" || app.builtinKey == "mail" || app.builtinKey == "ipod" || app.pkg == "com.android.settings"
}

fun Workspace.pageCountFor(cap: Int): Int = (items.size / cap + 1).coerceAtLeast(1)

class Workspace {
    val items = ArrayList<AppRef>()
    val dock = ArrayList<AppRef>()

    fun toJson(): String {
        val root = JSONObject()
        root.put("v", 1)
        root.put("items", JSONArray().also { a -> items.forEach { a.put(it.toJson()) } })
        root.put("dock", JSONArray().also { a -> dock.forEach { a.put(it.toJson()) } })
        return root.toString()
    }

    fun save(context: Context) {
        VellumPrefs.get(context).edit().putString(VellumPrefs.LAYOUT, toJson()).apply()
    }

    fun allAppRefs(): List<AppRef> {
        val out = ArrayList<AppRef>()
        fun walk(r: AppRef) {
            out.add(r)
            if (r.type == "folder") r.children?.forEach { walk(it) }
        }
        items.forEach { walk(it) }
        dock.forEach { walk(it) }
        return out
    }

    /** Remove uninstalled apps and append newly installed ones (skipping hidden/excluded ones). */
    fun reconcile(context: Context, installed: List<InstalledApp>) {
        val byFlatten = installed.associateBy { it.flatten }
        fun cleanList(list: MutableList<AppRef>): Boolean {
            var changed = false
            val it = list.iterator()
            while (it.hasNext()) {
                val r = it.next()
                if (r.type == "app" && !byFlatten.containsKey(r.id)) { it.remove(); changed = true }
                else if (r.type == "folder") {
                    val ch = r.children
                    if (ch != null) {
                        val old = ch.size
                        ch.removeAll { it.type == "app" && !byFlatten.containsKey(it.id) }
                        if (ch.isEmpty()) { it.remove(); changed = true } else if (ch.size != old) changed = true
                    }
                }
            }
            return changed
        }
        cleanList(items)
        cleanList(dock)
        val hidden = loadHidden(context)
        // Make sure newly-shipped Vellum built-ins appear on workspaces saved by older builds.
        val presentActions = allAppRefs().filter { it.type == "action" }.map { it.id }.toMutableSet()
        for (a in listOf("vellum_settings", "vellum_store", "notes", "calculator", "calendar", "compass", "vellum_keyboard", "vellum_extras")) {
            if (presentActions.contains(a) || hidden.contains(a)) continue
            val v = VirtualApps.find(a) ?: continue
            items.add(AppRef("action", a))
            presentActions.add(a)
        }
        val present = allAppRefs().filter { it.type == "app" }.map { it.id }.toMutableSet()
        for (app in installed) {
            if (app.pkg == "com.vellum.launcher" || AppRepository.defaultExcluded(app)) continue
            if (present.contains(app.flatten)) continue
            if (hidden.contains(app.flatten) || hidden.contains(app.pkg)) continue
            items.add(AppRef("app", app.flatten))
            present.add(app.flatten)
        }
    }

    companion object {
        fun loadHidden(context: Context): MutableSet<String> {
            val s = VellumPrefs.get(context).getString(VellumPrefs.HIDDEN_ITEMS, "[]") ?: "[]"
            val set = HashSet<String>()
            try { val a = JSONArray(s); for (i in 0 until a.length()) set.add(a.getString(i)) } catch (_: Throwable) {}
            return set
        }

        fun saveHidden(context: Context, set: Set<String>) {
            VellumPrefs.get(context).edit().putString(VellumPrefs.HIDDEN_ITEMS, JSONArray(set.toList()).toString()).apply()
        }

        fun defaultWorkspace(context: Context, installed: List<InstalledApp>): Workspace {
            val ws = Workspace()
            // First page: the Vellum built-ins (iOS 4 style first row), then every real installed
            // app that is not already represented by the dock or a built-in action.
            for (a in listOf("vellum_settings", "vellum_store", "notes", "calculator", "calendar", "compass", "vellum_keyboard", "vellum_extras")) {
                ws.items.add(AppRef("action", a))
            }
            val hidden = HashSet<String>()
            for (app in installed) {
                if (AppRepository.defaultExcluded(app)) { hidden.add(app.pkg); continue }
                ws.items.add(AppRef("app", app.flatten))
            }
            // Classic four-icon dock.
            ws.dock.add(AppRef("action", "dial"))
            ws.dock.add(AppRef("action", "mail"))
            ws.dock.add(AppRef("action", "vellum_browser"))
            ws.dock.add(AppRef("action", "music"))
            saveHidden(context, hidden)
            ws.save(context)
            return ws
        }

        fun loadOrCreate(context: Context, installed: List<InstalledApp>): Workspace {
            val raw = VellumPrefs.get(context).getString(VellumPrefs.LAYOUT, null)
            val ws = Workspace()
            if (raw.isNullOrEmpty()) {
                return defaultWorkspace(context, installed)
            }
            try {
                val root = JSONObject(raw)
                val ia = root.optJSONArray("items")
                if (ia != null) for (i in 0 until ia.length()) ws.items.add(AppRef.fromJson(ia.getJSONObject(i)))
                val da = root.optJSONArray("dock")
                if (da != null) for (i in 0 until da.length()) ws.dock.add(AppRef.fromJson(da.getJSONObject(i)))
            } catch (_: Throwable) {
                return defaultWorkspace(context, installed)
            }
            ws.reconcile(context, installed)
            ws.save(context)
            return ws
        }
    }
}
