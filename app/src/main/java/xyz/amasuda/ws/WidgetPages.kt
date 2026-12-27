package xyz.amasuda.ws

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A page the user turned the home screen widget on for; ws saves its content each time it loads. */
data class WidgetPage(val url: String, val title: String)

/** Rules for widget pages: which URLs can be one, how pages are matched, and how the list is stored. */
object WidgetPages {
    const val MAX_PAGES = 50
    const val MAX_URL = 2048

    /** Whether [url] can be a widget page: an http(s) address of sensible length. */
    fun isEligible(url: String): Boolean =
        url.length <= MAX_URL && (url.startsWith("https://") || url.startsWith("http://")) && url.none { it.isWhitespace() }

    /** The form pages are matched in: without the fragment and a trailing slash, so `…/1/` and `…/1#x` are `…/1`. */
    fun normalize(url: String): String = url.substringBefore('#').trimEnd('/')

    /** The widget page [url] shows, or null. */
    fun find(url: String, pages: List<WidgetPage>): WidgetPage? = pages.firstOrNull { normalize(it.url) == normalize(url) }

    /** [pages] with [url] turned off if it was on, or on (with [title], newest first) if it was off. */
    fun toggled(pages: List<WidgetPage>, url: String, title: String): List<WidgetPage> {
        if (find(url, pages) != null) return pages.filterNot { normalize(it.url) == normalize(url) }
        if (!isEligible(url)) return pages
        return (listOf(WidgetPage(url, PageDigest.clean(title, PageDigest.MAX_TITLE))) + pages).take(MAX_PAGES)
    }

    fun encode(pages: List<WidgetPage>): String =
        JSONArray().apply { pages.forEach { put(JSONObject().put("url", it.url).put("title", it.title)) } }.toString()

    /** The pages in [json], skipping invalid entries; empty for malformed JSON. */
    fun decode(json: String?): List<WidgetPage> {
        if (json == null) return emptyList()
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return arr.objects()
            .map { WidgetPage(it.optString("url"), it.optString("title")) }
            .filter { isEligible(it.url) }
            .take(MAX_PAGES)
    }
}

/** Where a tapped widget opens its page: the tab already showing it, or a new tab. */
object WidgetRouting {
    /** The tab to switch to for [url] among the open tabs' [tabUrls] (the active one first), else a new tab. */
    fun target(url: String, tabUrls: List<String>, activeIndex: Int): PageTarget {
        val wanted = WidgetPages.normalize(url)
        val matches = tabUrls.indices.filter { WidgetPages.normalize(tabUrls[it]) == wanted }
        val index = if (activeIndex in matches) activeIndex else matches.firstOrNull()
        return if (index != null) PageTarget.Switch(index) else PageTarget.NewTab
    }
}

/** The widget pages and the page each placed widget shows, kept in SharedPreferences. */
class WidgetPageStore(private val prefs: SharedPreferences) {
    fun pages(): List<WidgetPage> = WidgetPages.decode(prefs.getString(KEY_PAGES, null))

    fun isWidgetPage(url: String): Boolean = WidgetPages.find(url, pages()) != null

    /** Turns the widget on or off for [url]; true when it is now on. */
    fun toggle(url: String, title: String): Boolean {
        val updated = WidgetPages.toggled(pages(), url, title)
        prefs.edit().putString(KEY_PAGES, WidgetPages.encode(updated)).apply()
        return WidgetPages.find(url, updated) != null
    }

    /** The page URL the widget [widgetId] shows, or null when it has not been set up. */
    fun boundUrl(widgetId: Int): String? = bindings().optString(widgetId.toString()).takeIf { WidgetPages.isEligible(it) }

    /** Makes the widget [widgetId] show [url]. */
    fun bind(widgetId: Int, url: String) {
        prefs.edit().putString(KEY_BINDINGS, bindings().put(widgetId.toString(), url).toString()).apply()
    }

    /** Forgets removed widgets. */
    fun unbind(widgetIds: IntArray) {
        val bindings = bindings()
        widgetIds.forEach { bindings.remove(it.toString()) }
        prefs.edit().putString(KEY_BINDINGS, bindings.toString()).apply()
    }

    /** The widgets that show [url]. */
    fun widgetsFor(url: String): List<Int> {
        val bindings = bindings()
        return bindings.keys().asSequence()
            .filter { WidgetPages.normalize(bindings.optString(it)) == WidgetPages.normalize(url) }
            .mapNotNull { it.toIntOrNull() }
            .toList()
    }

    private fun bindings(): JSONObject =
        runCatching { JSONObject(prefs.getString(KEY_BINDINGS, null) ?: "{}") }.getOrDefault(JSONObject())

    private companion object {
        const val KEY_PAGES = "widget_pages"
        const val KEY_BINDINGS = "widget_bindings"
    }
}

/** The last saved content of each widget page, one JSON file per page (named like [PageSnapshots.keyFor]). */
class WidgetSnapshotStore(private val dir: File) {
    /** The saved snapshot of [url], or null when there is none or it cannot be read. */
    fun load(url: String): WidgetSnapshot? {
        val file = fileFor(url)?.takeIf { it.isFile && it.length() <= WidgetSnapshot.MAX_BYTES } ?: return null
        return runCatching { WidgetSnapshot.decode(file.readText()) }.getOrNull()
    }

    /** Stores [snapshot] as its page's content, replacing the previous one; call it off the main thread. */
    fun save(snapshot: WidgetSnapshot) {
        val file = fileFor(snapshot.url) ?: return
        dir.mkdirs()
        // Written aside and renamed, so a process killed mid-write never leaves a broken file for the widget.
        val tmp = File(dir, file.name + ".tmp")
        tmp.writeText(snapshot.encode())
        if (!tmp.renameTo(file)) tmp.delete()
    }

    /** Drops the saved content of [url]. */
    fun delete(url: String) {
        fileFor(url)?.delete()
    }

    private fun fileFor(url: String): File? = PageSnapshots.keyFor(WidgetPages.normalize(url))?.let { File(dir, "$it.json") }
}
