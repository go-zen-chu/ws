package xyz.amasuda.ws

import org.json.JSONArray
import org.json.JSONObject

/** How a page's content is laid out in its widget. */
enum class DigestKind {
    /** Headings with their list items and table rows. */
    OUTLINE,

    /** Board columns with their card titles. */
    BOARD,
}

/** A titled group of short lines: a heading with its items, or a board column with its cards. */
data class DigestSection(
    val heading: String,
    val items: List<String>,
    /** How many items the page said the section has (a board column's counter), when it said so. */
    val count: Int? = null,
)

/** What a page showed, reduced to short text parts a home screen widget can draw. */
data class PageDigest(val title: String, val kind: DigestKind, val sections: List<DigestSection>) {
    companion object {
        const val MAX_TITLE = 200
        const val MAX_TEXT = 160
        const val MAX_SECTIONS = 20
        const val MAX_ITEMS_PER_SECTION = 50
        const val MAX_ITEMS = 200
        const val MAX_COUNT = 1_000_000

        /**
         * A digest within the size limits: every text on one line and cut to length, blank parts dropped, and at
         * most [MAX_SECTIONS] sections and [MAX_ITEMS] items in all. Null when nothing is left to show.
         */
        fun bounded(title: String, kind: DigestKind, sections: List<DigestSection>): PageDigest? {
            var budget = MAX_ITEMS
            val kept = sections.asSequence()
                .map { section ->
                    val items = section.items.map { clean(it, MAX_TEXT) }.filter { it.isNotEmpty() }
                        .take(minOf(MAX_ITEMS_PER_SECTION, budget))
                    budget -= items.size
                    DigestSection(clean(section.heading, MAX_TEXT), items, section.count?.takeIf { it in 0..MAX_COUNT })
                }
                .filter { it.heading.isNotEmpty() || it.items.isNotEmpty() }
                .take(MAX_SECTIONS)
                .toList()
            if (kept.isEmpty()) return null
            return PageDigest(clean(title, MAX_TITLE), kind, kept)
        }

        /** [text] on a single line without control characters, cut to [max] characters with an ellipsis. */
        fun clean(text: String, max: Int): String {
            val line = text.filterNot { it.isISOControl() && !it.isWhitespace() }.replace(WHITESPACE, " ").trim()
            return if (line.length <= max) line else line.take(max - 1).trimEnd() + "…"
        }

        private val WHITESPACE = Regex("\\s+")
    }
}

/** A page's digest as saved for its widgets, with the page it came from and when it was taken. */
data class WidgetSnapshot(val url: String, val savedAt: Long, val digest: PageDigest) {
    /** The JSON file form, read back by [decode]. */
    fun encode(): String = JSONObject()
        .put(KEY_VERSION, VERSION)
        .put(KEY_URL, url)
        .put(KEY_SAVED_AT, savedAt)
        .put(KEY_TITLE, digest.title)
        .put(KEY_KIND, digest.kind.name)
        .put(KEY_SECTIONS, JSONArray().apply {
            digest.sections.forEach { section ->
                put(JSONObject()
                    .put(KEY_HEADING, section.heading)
                    .put(KEY_ITEMS, JSONArray(section.items))
                    .apply { section.count?.let { put(KEY_COUNT, it) } })
            }
        })
        .toString()

    companion object {
        const val VERSION = 1

        /** Snapshot files larger than this are not read; a bounded digest is far smaller. */
        const val MAX_BYTES = 256 shl 10
        private const val KEY_VERSION = "version"
        private const val KEY_URL = "url"
        private const val KEY_SAVED_AT = "savedAt"
        private const val KEY_TITLE = "title"
        private const val KEY_KIND = "kind"
        private const val KEY_SECTIONS = "sections"
        private const val KEY_HEADING = "heading"
        private const val KEY_ITEMS = "items"
        private const val KEY_COUNT = "count"

        /** The snapshot in [json], bounded again; null when it is malformed, from another version or empty. */
        fun decode(json: String): WidgetSnapshot? = runCatching {
            if (json.length > MAX_BYTES) return null
            val o = JSONObject(json)
            if (o.getInt(KEY_VERSION) != VERSION) return null
            val url = o.getString(KEY_URL).takeIf { WidgetPages.isEligible(it) } ?: return null
            val savedAt = o.getLong(KEY_SAVED_AT).takeIf { it > 0 } ?: return null
            val kind = DigestKind.entries.firstOrNull { it.name == o.getString(KEY_KIND) } ?: return null
            val sections = o.getJSONArray(KEY_SECTIONS).objects().map { s ->
                DigestSection(
                    s.getString(KEY_HEADING),
                    s.getJSONArray(KEY_ITEMS).strings(),
                    if (s.has(KEY_COUNT)) s.getInt(KEY_COUNT) else null,
                )
            }
            val digest = PageDigest.bounded(o.getString(KEY_TITLE), kind, sections) ?: return null
            WidgetSnapshot(url, savedAt, digest)
        }.getOrNull()
    }
}

/** The objects in this array, skipping anything else. */
internal fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

/** The strings in this array, skipping anything else. */
internal fun JSONArray.strings(): List<String> = (0 until length()).mapNotNull { opt(it) as? String }
