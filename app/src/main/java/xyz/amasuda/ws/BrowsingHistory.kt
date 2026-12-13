package xyz.amasuda.ws

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.WeakHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** One visit to a page, kept in the browsing history. [id] is unique within the history. */
data class Visit(val id: Long, val url: String, val title: String, val time: Long) {
    fun label(): String = title.ifBlank { url }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("url", url).put("title", title).put("time", time)

    companion object {
        fun fromJson(o: JSONObject) = Visit(o.getLong("id"), o.getString("url"), o.optString("title"), o.getLong("time"))
    }
}

/** How long the browsing history is kept; [days] is null for forever. */
enum class HistoryRetention(val days: Int?) {
    WEEK(7),
    MONTH(30),
    TWO_MONTHS(60),
    THREE_MONTHS(90),
    FOREVER(null),
    ;

    /** The oldest time still kept at [now], or null when nothing expires. */
    fun cutoff(now: Long): Long? = days?.let { now - it * DAY_MS }

    companion object {
        val DEFAULT = TWO_MONTHS
        const val DAY_MS = 24L * 60 * 60 * 1000

        fun decode(name: String?): HistoryRetention = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** Rules for the browsing history: what is recorded, how visits merge, expire and are found. Visits are newest first. */
object BrowsingHistory {
    /** A page replaced this soon by another page of the same tab was a redirect, so only the second one is kept. */
    const val REDIRECT_MS = 1500L

    /** The most visits kept, so the file stays small enough to read quickly. */
    const val MAX_VISITS = 10_000

    /** Only web pages are recorded: not the home screen, about:, data:, blob: or javascript: pages. */
    fun isRecordable(url: String): Boolean =
        runCatching { URI(url).scheme }.getOrNull()?.lowercase() in setOf("http", "https")

    /**
     * Adds a visit of [url] at [time] and returns the history and the visit as recorded. [previous] is the last visit
     * recorded from the same tab: a reload of it, or a redirect away from it, updates it instead of adding a visit.
     */
    fun record(visits: List<Visit>, previous: Visit?, url: String, title: String, time: Long): Pair<List<Visit>, Visit> {
        val last = previous?.let { p -> visits.firstOrNull { it.id == p.id } }
        val merges = last != null && (last.url == url || time - last.time in 0 until REDIRECT_MS)
        val visit = if (last != null && merges) {
            Visit(last.id, url, title.ifBlank { if (last.url == url) last.title else "" }, time)
        } else {
            Visit((visits.maxOfOrNull { it.id } ?: 0) + 1, url, title, time)
        }
        return (listOf(visit) + visits.filter { it.id != visit.id }).take(MAX_VISITS) to visit
    }

    /** Gives the visit [id] the page's title, which arrives after the page itself. */
    fun retitle(visits: List<Visit>, id: Long, title: String): List<Visit> =
        visits.map { if (it.id == id && title.isNotBlank()) it.copy(title = title) else it }

    /** Drops the visits [retention] no longer keeps at [now]. */
    fun prune(visits: List<Visit>, now: Long, retention: HistoryRetention): List<Visit> {
        val cutoff = retention.cutoff(now) ?: return visits
        return visits.filter { it.time >= cutoff }
    }

    /** Drops the visits made at or after [since] ("clear the last hour"); 0 clears everything. */
    fun clearSince(visits: List<Visit>, since: Long): List<Visit> = visits.filter { it.time < since }

    /** The visits whose title or URL contains every word of [query], ignoring case. */
    fun search(visits: List<Visit>, query: String): List<Visit> {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return visits
        return visits.filter { v ->
            val text = "${v.title}\n${v.url}".lowercase()
            words.all { it in text }
        }
    }

    /** [visits] split by the day they were made in [zone], keeping their order (newest day first). */
    fun byDay(visits: List<Visit>, zone: ZoneId): List<Pair<LocalDate, List<Visit>>> =
        visits.groupBy { Instant.ofEpochMilli(it.time).atZone(zone).toLocalDate() }.toList()

    /**
     * Adds imported visits to [visits], skipping ones already there (same page at the same time). Imported visits get
     * new ids, so the device's visits keep theirs; the result is newest first and capped at [MAX_VISITS].
     */
    fun merge(visits: List<Visit>, imported: List<Visit>): List<Visit> {
        val seen = visits.map { it.url to it.time }.toMutableSet()
        var nextId = (visits.maxOfOrNull { it.id } ?: 0) + 1
        val added = imported.filter { seen.add(it.url to it.time) }.map { it.copy(id = nextId++) }
        return (visits + added).sortedByDescending { it.time }.take(MAX_VISITS)
    }

    fun encode(visits: List<Visit>): String = JSONArray().apply { visits.forEach { put(it.toJson()) } }.toString()

    /** Reads a stored history, newest first; broken entries are skipped. */
    fun decode(json: String): List<Visit> {
        val arr = JSONArray(json)
        return List(arr.length()) { runCatching { Visit.fromJson(arr.getJSONObject(it)) }.getOrNull() }
            .filterNotNull()
            .sortedByDescending { it.time }
    }
}

/**
 * The browsing history, kept on the device only in [file]. Every read and change runs on [io] (one thread), so the
 * UI never waits for the disk; changes are written after [SAVE_DELAY_MS] so a burst of navigations is one write.
 * [retention] is applied by [prune] and before each write.
 */
class HistoryStore(
    private val file: File,
    private val io: ScheduledExecutorService,
    private val clock: () -> Long,
    @Volatile var retention: HistoryRetention,
) {
    private var visits: List<Visit>? = null

    /** The last visit recorded from each tab, so reloads and redirects merge into it. */
    private val lastVisit = WeakHashMap<Any, Visit>()
    private var pendingSave: ScheduledFuture<*>? = null

    /** Records a visit of [url] from the tab [source] (any object that stands for the tab). */
    fun record(source: Any, url: String, title: String) {
        if (!BrowsingHistory.isRecordable(url)) return
        val time = clock()
        change { all ->
            val (updated, visit) = BrowsingHistory.record(all, lastVisit[source], url, title, time)
            lastVisit[source] = visit
            updated
        }
    }

    /** Sets the title of the last visit from [source], if it is still a visit of [url]. */
    fun retitle(source: Any, url: String, title: String) {
        if (title.isBlank()) return
        change { all ->
            val last = lastVisit[source]?.takeIf { it.url == url } ?: return@change all
            lastVisit[source] = last.copy(title = title)
            BrowsingHistory.retitle(all, last.id, title)
        }
    }

    fun delete(id: Long) = change { all -> all.filter { it.id != id } }

    /** Deletes the visits made at or after [since]; 0 deletes the whole history. */
    fun clearSince(since: Long) = change { all ->
        lastVisit.clear()
        BrowsingHistory.clearSince(all, since)
    }

    /** Adds visits from a backup ([ImportMode.MERGE]) or puts them in place of the whole history ([ImportMode.REPLACE]). */
    fun import(imported: List<Visit>, mode: ImportMode) = change { all ->
        if (mode == ImportMode.REPLACE) lastVisit.clear()
        BrowsingHistory.prune(BrowsingHistory.merge(if (mode == ImportMode.REPLACE) emptyList() else all, imported), clock(), retention)
    }

    /** Applies [retention] now: on start, and right after it was shortened. */
    fun prune() = change { BrowsingHistory.prune(it, clock(), retention) }

    /** Hands every kept visit, newest first, to [done] on [io]. */
    fun load(done: (List<Visit>) -> Unit) {
        run { done(BrowsingHistory.prune(loaded(), clock(), retention)) }
    }

    /** Writes pending changes now, e.g. when the app goes to the background. */
    fun flush() {
        run {
            if (pendingSave?.cancel(false) == true) write()
        }
    }

    private fun change(update: (List<Visit>) -> List<Visit>) {
        run {
            val before = loaded()
            val after = update(before)
            visits = after
            when {
                after == before || pendingSave?.isDone == false -> Unit
                // Shutting down (the app is closing): nothing runs later, so write now.
                io.isShutdown -> write()
                else -> pendingSave = io.schedule(::write, SAVE_DELAY_MS, TimeUnit.MILLISECONDS)
            }
        }
    }

    /** Runs [task] on [io]; once [io] is shut down (the app is closing) the task is dropped. */
    private fun run(task: () -> Unit) {
        try {
            io.execute(task)
        } catch (_: RejectedExecutionException) {
        }
    }

    private fun loaded(): List<Visit> = visits ?: read().also { visits = it }

    private fun read(): List<Visit> =
        runCatching { if (file.isFile) BrowsingHistory.decode(file.readText()) else emptyList() }.getOrDefault(emptyList())

    private fun write() {
        val kept = BrowsingHistory.prune(loaded(), clock(), retention)
        visits = kept
        // Written aside and renamed, so a process killed mid-write never leaves a broken history.
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.writeText(BrowsingHistory.encode(kept))
            tmp.renameTo(file)
        }
    }

    private companion object {
        const val SAVE_DELAY_MS = 3000L
    }
}
