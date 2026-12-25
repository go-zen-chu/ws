package xyz.amasuda.ws

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/*
 * The backup file's sections as the file spells them. These DTOs and their mappers are the only code that knows the
 * file's field names and value spellings, so changing how the app stores a model never changes the file by accident.
 * Reading is strict: every field is checked through [StrictObject], and any problem rejects the whole file (see
 * "Backup file versions and validation" in docs/PROJECT.md). Writing leaves out what reading would refuse, so an
 * export always imports.
 */

/** Upgrades a backup file's JSON from an older supported version to [Backup.VERSION], one version at a time. */
object BackupMigrations {
    /** The oldest version this app reads; older files are refused. */
    const val OLDEST_READABLE = 2

    /** The step at key n turns a version n file into a version n + 1 file. */
    private val steps: Map<Int, (JSONObject) -> JSONObject> = mapOf(
        2 to ::v2ToV3,
    )

    /** Version 3 only added the optional `settings.barPosition`, so a version 2 file needs nothing but its new number. */
    private fun v2ToV3(json: JSONObject): JSONObject = JSONObject(json.toString()).put("version", 3)

    /** Whether a step from [version] to the next one exists. */
    fun hasStep(version: Int): Boolean = version in steps

    fun migrate(json: JSONObject, from: Int): JSONObject {
        var migrated = json
        for (version in from until Backup.VERSION) {
            val step = steps[version] ?: error("no migration from version $version")
            migrated = step(migrated)
        }
        return migrated
    }
}

/** Why a backup file was refused; [messageRes] takes the problem's path and detail. */
enum class BackupProblemKind(val messageRes: Int) {
    NOT_JSON(R.string.backup_problem_not_json),
    NOT_BACKUP(R.string.backup_problem_not_backup),
    NEWER_VERSION(R.string.backup_problem_newer_version),
    UNSUPPORTED_VERSION(R.string.backup_problem_unsupported_version),
    MISSING(R.string.backup_problem_missing),
    WRONG_TYPE(R.string.backup_problem_wrong_type),
    UNKNOWN_FIELD(R.string.backup_problem_unknown_field),
    UNKNOWN_VALUE(R.string.backup_problem_unknown_value),
    OUT_OF_RANGE(R.string.backup_problem_out_of_range),
    TOO_MANY(R.string.backup_problem_too_many),
    NOT_WEB_URL(R.string.backup_problem_not_web_url),
    DUPLICATE(R.string.backup_problem_duplicate),
    NOT_A_USER_SCRIPT(R.string.backup_problem_not_a_user_script),
    INVALID_KEY(R.string.backup_problem_invalid_key),
}

/** One problem found in a file: where ([path], e.g. `stars[2].url`), what, and a detail such as the expected type. */
data class BackupProblem(val path: String, val kind: BackupProblemKind, val detail: String = "")

/** Thrown when a file cannot be imported; nothing of it is imported. */
class BackupRejectedException(val problems: List<BackupProblem>) :
    IllegalArgumentException(problems.joinToString("; ") { "${it.path}: ${it.kind} ${it.detail}".trim() })

/** Collects the problems found while reading one file. */
class BackupProblems {
    private val found = mutableListOf<BackupProblem>()
    val all: List<BackupProblem> get() = found

    fun add(path: String, kind: BackupProblemKind, detail: String = "") {
        if (found.size < MAX) found += BackupProblem(path, kind, detail)
    }

    private companion object {
        /** Enough to show what is wrong without reading a whole broken file into the dialog. */
        const val MAX = 100
    }
}

/**
 * A JSON object read strictly: each read names its field and expected type, a missing or mistyped field is a problem,
 * and [finish] reports every field nobody asked for. Reads return a placeholder after a problem so reading can go on
 * and find the other problems; the result is never used, since any problem rejects the file.
 */
class StrictObject(private val o: JSONObject, val path: String, val problems: BackupProblems) {
    private val read = mutableSetOf<String>()

    fun at(key: String) = if (path.isEmpty()) key else "$path.$key"

    fun has(key: String): Boolean = o.has(key)

    private fun raw(key: String, required: Boolean): Any? {
        read += key
        if (!o.has(key)) {
            if (required) problems.add(at(key), BackupProblemKind.MISSING)
            return null
        }
        return o.get(key)
    }

    private inline fun <reified T> typed(key: String, required: Boolean, type: String): T? {
        val v = raw(key, required) ?: return null
        if (v is T) return v
        problems.add(at(key), BackupProblemKind.WRONG_TYPE, type)
        return null
    }

    fun string(key: String): String = typed<String>(key, true, TYPE_STRING).orEmpty()
    fun optString(key: String): String? = typed(key, false, TYPE_STRING)
    fun bool(key: String): Boolean = typed<Boolean>(key, true, TYPE_BOOLEAN) ?: false
    fun optBool(key: String): Boolean? = typed(key, false, TYPE_BOOLEAN)
    fun long(key: String): Long = integer(key, true) ?: 0L
    fun optLong(key: String): Long? = integer(key, false)
    fun int(key: String): Int = intOf(key, true) ?: 0
    fun optInt(key: String): Int? = intOf(key, false)

    /** A string or JSON null (null either way). */
    fun nullableString(key: String): String? {
        val v = raw(key, true)
        if (v == null || v == JSONObject.NULL || v is String) return v as? String
        problems.add(at(key), BackupProblemKind.WRONG_TYPE, TYPE_STRING)
        return null
    }

    fun obj(key: String): StrictObject? = typed<JSONObject>(key, true, TYPE_OBJECT)?.let { StrictObject(it, at(key), problems) }

    /** An object or JSON null. */
    fun nullableObj(key: String): StrictObject? {
        val v = raw(key, true)
        if (v == null || v == JSONObject.NULL) return null
        if (v is JSONObject) return StrictObject(v, at(key), problems)
        problems.add(at(key), BackupProblemKind.WRONG_TYPE, TYPE_OBJECT)
        return null
    }

    fun array(key: String, max: Int): StrictArray? = arrayOf(key, true, max)
    fun optArray(key: String, max: Int): StrictArray? = arrayOf(key, false, max)

    private fun arrayOf(key: String, required: Boolean, max: Int): StrictArray? {
        val arr = typed<JSONArray>(key, required, TYPE_ARRAY) ?: return null
        if (arr.length() > max) problems.add(at(key), BackupProblemKind.TOO_MANY, max.toString())
        return StrictArray(arr, at(key), problems)
    }

    /** Every field as raw JSON, for free-form maps such as a script's values; they all count as read. */
    fun entries(): Map<String, Any> = o.keys().asSequence().toList().onEach { read += it }.associateWith { o.get(it) }

    /** Reports the fields this version does not know. */
    fun finish() {
        o.keys().asSequence().filter { it !in read }.sorted().forEach { problems.add(at(it), BackupProblemKind.UNKNOWN_FIELD) }
    }

    private fun integer(key: String, required: Boolean): Long? {
        val v = raw(key, required) ?: return null
        if (v is Int || v is Long) return (v as Number).toLong()
        problems.add(at(key), BackupProblemKind.WRONG_TYPE, TYPE_INTEGER)
        return null
    }

    private fun intOf(key: String, required: Boolean): Int? {
        val v = integer(key, required) ?: return null
        if (v in Int.MIN_VALUE..Int.MAX_VALUE) return v.toInt()
        problems.add(at(key), BackupProblemKind.OUT_OF_RANGE, "${Int.MIN_VALUE}..${Int.MAX_VALUE}")
        return null
    }

    companion object {
        const val TYPE_STRING = "string"
        const val TYPE_BOOLEAN = "boolean"
        const val TYPE_INTEGER = "integer"
        const val TYPE_OBJECT = "object"
        const val TYPE_ARRAY = "array"
    }
}

/** A JSON array read strictly, element by element. */
class StrictArray(private val arr: JSONArray, val path: String, val problems: BackupProblems) {
    fun at(index: Int) = "$path[$index]"

    /** Reads each element as an object with [read], then reports its unknown fields; results keep their indexes. */
    fun <T> objects(read: (StrictObject) -> T): List<IndexedValue<T>> = (0 until arr.length()).mapNotNull { i ->
        val v = arr.get(i)
        if (v is JSONObject) {
            val item = StrictObject(v, at(i), problems)
            IndexedValue(i, read(item)).also { item.finish() }
        } else {
            problems.add(at(i), BackupProblemKind.WRONG_TYPE, StrictObject.TYPE_OBJECT)
            null
        }
    }

    fun strings(): List<String> = (0 until arr.length()).mapNotNull { i ->
        arr.get(i) as? String ?: null.also { problems.add(at(i), BackupProblemKind.WRONG_TYPE, StrictObject.TYPE_STRING) }
    }

    /** Reads a list of objects, reporting a duplicate [key] at the item that repeats it. */
    fun <T> uniqueObjects(read: (StrictObject) -> T, key: (T) -> Any?): List<T> {
        val items = objects(read)
        val seen = mutableSetOf<Any?>()
        items.forEach { (i, item) ->
            val k = key(item)
            if (!seen.add(k)) problems.add(at(i), BackupProblemKind.DUPLICATE, k.toString())
        }
        return items.map { it.value }
    }
}

/** Value checks shared by the sections. */
private object Check {
    fun isWebUrl(url: String): Boolean = runCatching { URI(url).scheme }.getOrNull()?.lowercase() in setOf("http", "https")

    fun webUrl(r: StrictObject, key: String, url: String, allowEmpty: Boolean = false) {
        if (allowEmpty && url.isEmpty()) return
        if (r.has(key) && !isWebUrl(url)) r.problems.add(r.at(key), BackupProblemKind.NOT_WEB_URL)
    }

    fun range(r: StrictObject, key: String, value: Long, range: LongRange) {
        if (value !in range) r.problems.add(r.at(key), BackupProblemKind.OUT_OF_RANGE, "${range.first}..${range.last}")
    }

    fun <T> known(r: StrictObject, key: String, name: String?, names: Map<String, T>): T? {
        if (name == null) return null
        return names[name] ?: null.also { r.problems.add(r.at(key), BackupProblemKind.UNKNOWN_VALUE, name) }
    }
}

/** The spellings of enum values in the file, kept apart from the enums' Kotlin names. */
private object FileNames {
    fun of(action: ShortcutAction): String = when (action) {
        ShortcutAction.NEW_TAB -> "NEW_TAB"
        ShortcutAction.CLOSE_TAB -> "CLOSE_TAB"
        ShortcutAction.REOPEN_TAB -> "REOPEN_TAB"
        ShortcutAction.NEXT_TAB -> "NEXT_TAB"
        ShortcutAction.PREV_TAB -> "PREV_TAB"
        ShortcutAction.TAB_1 -> "TAB_1"
        ShortcutAction.TAB_2 -> "TAB_2"
        ShortcutAction.TAB_3 -> "TAB_3"
        ShortcutAction.TAB_4 -> "TAB_4"
        ShortcutAction.TAB_5 -> "TAB_5"
        ShortcutAction.TAB_6 -> "TAB_6"
        ShortcutAction.TAB_7 -> "TAB_7"
        ShortcutAction.TAB_8 -> "TAB_8"
        ShortcutAction.LAST_TAB -> "LAST_TAB"
        ShortcutAction.SEARCH_TABS -> "SEARCH_TABS"
        ShortcutAction.SHOW_HISTORY -> "SHOW_HISTORY"
        ShortcutAction.SHOW_SETTINGS -> "SHOW_SETTINGS"
        ShortcutAction.SHOW_USER_SCRIPTS -> "SHOW_USER_SCRIPTS"
        ShortcutAction.TOGGLE_PIN -> "TOGGLE_PIN"
        ShortcutAction.FOCUS_ADDRESS -> "FOCUS_ADDRESS"
        ShortcutAction.RELOAD -> "RELOAD"
        ShortcutAction.BACK -> "BACK"
        ShortcutAction.FORWARD -> "FORWARD"
        ShortcutAction.ZOOM_IN -> "ZOOM_IN"
        ShortcutAction.ZOOM_OUT -> "ZOOM_OUT"
        ShortcutAction.ZOOM_RESET -> "ZOOM_RESET"
        ShortcutAction.TOGGLE_SIDEBAR -> "TOGGLE_SIDEBAR"
        ShortcutAction.TOGGLE_FULLSCREEN -> "TOGGLE_FULLSCREEN"
        ShortcutAction.SAVE_SESSION -> "SAVE_SESSION"
        ShortcutAction.SHOW_STARS -> "SHOW_STARS"
        ShortcutAction.LINK_HINTS -> "LINK_HINTS"
        ShortcutAction.LINK_HINTS_NEW_TAB -> "LINK_HINTS_NEW_TAB"
        ShortcutAction.OPEN_TERMUX -> "OPEN_TERMUX"
        ShortcutAction.SHOW_SHORTCUTS -> "SHOW_SHORTCUTS"
    }

    fun of(retention: HistoryRetention): String = when (retention) {
        HistoryRetention.WEEK -> "WEEK"
        HistoryRetention.MONTH -> "MONTH"
        HistoryRetention.TWO_MONTHS -> "TWO_MONTHS"
        HistoryRetention.THREE_MONTHS -> "THREE_MONTHS"
        HistoryRetention.FOREVER -> "FOREVER"
    }

    fun of(placement: TermuxPlacement): String = when (placement) {
        TermuxPlacement.RIGHT -> "RIGHT"
        TermuxPlacement.BOTTOM -> "BOTTOM"
    }

    fun of(position: BarPosition): String = when (position) {
        BarPosition.TOP -> "TOP"
        BarPosition.BOTTOM -> "BOTTOM"
    }

    fun of(display: TabDisplay): String = when (display) {
        TabDisplay.ICON_AND_TITLE -> "ICON_AND_TITLE"
        TabDisplay.TITLE -> "TITLE"
        TabDisplay.ICON -> "ICON"
    }

    fun of(color: GroupColor): String = when (color) {
        GroupColor.BLUE -> "blue"
        GroupColor.RED -> "red"
        GroupColor.YELLOW -> "yellow"
        GroupColor.GREEN -> "green"
        GroupColor.PINK -> "pink"
        GroupColor.PURPLE -> "purple"
        GroupColor.CYAN -> "cyan"
        GroupColor.ORANGE -> "orange"
        GroupColor.GREY -> "grey"
    }

    val actions = ShortcutAction.entries.associateBy(::of)
    val retentions = HistoryRetention.entries.associateBy(::of)
    val placements = TermuxPlacement.entries.associateBy(::of)
    val barPositions = BarPosition.entries.associateBy(::of)
    val displays = TabDisplay.entries.associateBy(::of)
    val colors = GroupColor.entries.associateBy(::of)
}

/**
 * Every enum value the file can hold, by kind, as the file spells it. A new value is a format change: an older app
 * would refuse it as unknown, so adding one bumps [Backup.VERSION] (checked by a frozen fixture in the tests).
 */
object BackupVocabulary {
    fun toJson(): JSONObject = JSONObject()
        .put("shortcutActions", JSONArray(FileNames.actions.keys.sorted()))
        .put("historyRetentions", JSONArray(FileNames.retentions.keys.sorted()))
        .put("termuxPlacements", JSONArray(FileNames.placements.keys.sorted()))
        .put("barPositions", JSONArray(FileNames.barPositions.keys.sorted()))
        .put("tabDisplays", JSONArray(FileNames.displays.keys.sorted()))
        .put("groupColors", JSONArray(FileNames.colors.keys.sorted()))
}

/** `settings`: each field is absent when not set. */
data class SettingsDto(
    val desktopMode: Boolean?,
    val fullscreen: Boolean?,
    val sidebarVisible: Boolean?,
    val sidebarVisibleCompact: Boolean?,
    val sidebarWidth: Int?,
    val historyRetention: HistoryRetention?,
    val termuxPlacement: TermuxPlacement?,
    val barPosition: BarPosition?,
) {
    fun toJson(): JSONObject = JSONObject()
        .putOpt("desktopMode", desktopMode)
        .putOpt("fullscreen", fullscreen)
        .putOpt("sidebarVisible", sidebarVisible)
        .putOpt("sidebarVisibleCompact", sidebarVisibleCompact)
        .putOpt("sidebarWidth", sidebarWidth)
        .putOpt("historyRetention", historyRetention?.let(FileNames::of))
        .putOpt("termuxPlacement", termuxPlacement?.let(FileNames::of))
        .putOpt("barPosition", barPosition?.let(FileNames::of))

    fun toModel() = AppSettings(desktopMode, fullscreen, sidebarVisible, sidebarVisibleCompact, sidebarWidth, historyRetention, termuxPlacement, barPosition)

    companion object {
        private val WIDTHS = SidebarWidth.MIN_DP.toLong()..SidebarWidth.MAX_DP

        /** A width outside the allowed range is left out, so the export always passes [read]. */
        fun from(s: AppSettings) = SettingsDto(
            s.desktopMode, s.fullscreen, s.sidebarVisible, s.sidebarVisibleCompact,
            s.sidebarWidthDp?.takeIf { it.toLong() in WIDTHS }, s.historyRetention, s.termuxPlacement, s.barPosition,
        )

        fun read(r: StrictObject) = SettingsDto(
            desktopMode = r.optBool("desktopMode"),
            fullscreen = r.optBool("fullscreen"),
            sidebarVisible = r.optBool("sidebarVisible"),
            sidebarVisibleCompact = r.optBool("sidebarVisibleCompact"),
            sidebarWidth = r.optInt("sidebarWidth")?.also { Check.range(r, "sidebarWidth", it.toLong(), WIDTHS) },
            historyRetention = Check.known(r, "historyRetention", r.optString("historyRetention"), FileNames.retentions),
            termuxPlacement = Check.known(r, "termuxPlacement", r.optString("termuxPlacement"), FileNames.placements),
            barPosition = Check.known(r, "barPosition", r.optString("barPosition"), FileNames.barPositions),
        )
    }
}

/**
 * `keymap`: only the actions changed from their defaults, each with its keys as `"<Android key code>:<modifier bits>"`
 * (Ctrl 1, Shift 2, Alt 4, Meta 8). Every key must be usable as a shortcut (see [KeyBinding.isUsableShortcut]).
 */
data class KeymapDto(val actions: Map<ShortcutAction, List<KeyBinding>>) {
    fun toJson(): JSONObject = JSONObject().apply {
        actions.forEach { (action, keys) -> put(FileNames.of(action), JSONArray(keys.map(::keyText))) }
    }

    fun toModel(): Keymap = Keymap(actions)

    companion object {
        // Modifier bits in the file; they happen to match KeyBinding's today but are mapped one by one.
        private val MODIFIERS = listOf(1 to KeyBinding.CTRL, 2 to KeyBinding.SHIFT, 4 to KeyBinding.ALT, 8 to KeyBinding.META)
        private const val ALL_BITS = 15
        private const val MAX_KEYS = 16

        /** Keys the app could not have assigned are left out, so the export always passes [read]. */
        fun from(keymap: Keymap) = KeymapDto(
            ShortcutAction.entries.filter { keymap.bindingsFor(it) != it.defaults }
                .associateWith { action -> keymap.bindingsFor(action).filter { it.isUsableShortcut() }.take(MAX_KEYS) },
        )

        fun read(r: StrictObject): KeymapDto {
            val actions = r.entries().mapNotNull { (name, value) ->
                val action = FileNames.actions[name]
                    ?: return@mapNotNull null.also { r.problems.add(r.at(name), BackupProblemKind.UNKNOWN_VALUE, name) }
                if (value !is JSONArray) {
                    r.problems.add(r.at(name), BackupProblemKind.WRONG_TYPE, StrictObject.TYPE_ARRAY)
                    return@mapNotNull null
                }
                if (value.length() > MAX_KEYS) r.problems.add(r.at(name), BackupProblemKind.TOO_MANY, MAX_KEYS.toString())
                val keys = StrictArray(value, r.at(name), r.problems).strings().mapIndexedNotNull { i, text ->
                    keyOf(text)?.takeIf { it.isUsableShortcut() }
                        ?: null.also { r.problems.add("${r.at(name)}[$i]", BackupProblemKind.INVALID_KEY, text) }
                }
                action to keys
            }
            return KeymapDto(actions.toMap())
        }

        private fun keyText(key: KeyBinding): String {
            val bits = MODIFIERS.filter { (_, mod) -> key.modifiers and mod != 0 }.sumOf { (bit, _) -> bit }
            return "${key.keyCode}:$bits"
        }

        private fun keyOf(text: String): KeyBinding? {
            val parts = text.split(':')
            if (parts.size != 2) return null
            val keyCode = parts[0].toIntOrNull()?.takeIf { it > 0 } ?: return null
            val bits = parts[1].toIntOrNull()?.takeIf { it in 0..ALL_BITS } ?: return null
            return KeyBinding(keyCode, MODIFIERS.filter { (bit, _) -> bits and bit != 0 }.fold(0) { acc, (_, mod) -> acc or mod })
        }
    }
}

/** One entry of `stars`; the URL must be a web page. */
data class StarDto(val id: String, val name: String, val url: String, val external: Boolean) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("url", url).put("external", external)

    fun toModel() = Star(id, name, url, external)

    companion object {
        fun from(s: Star) = StarDto(s.id, s.name, s.url, s.external)

        fun exportable(s: Star): Boolean = Check.isWebUrl(s.url)

        fun read(r: StrictObject) = StarDto(
            id = r.string("id"),
            name = r.string("name"),
            url = r.string("url").also { Check.webUrl(r, "url", it) },
            external = r.bool("external"),
        )
    }
}

/** A tab inside a session; the URL is a web page or empty (the home screen). Defaults are left out of the file. */
data class TabDto(val url: String, val title: String, val textZoom: Int, val pinned: Boolean, val group: String?) {
    fun toJson(): JSONObject = JSONObject().put("url", url).put("title", title).apply {
        if (textZoom != DEFAULT_ZOOM) put("textZoom", textZoom)
        if (pinned) put("pinned", true)
        if (group != null) put("group", group)
    }

    fun toModel() = TabState(url, title, textZoom, pinned, group)

    companion object {
        private const val DEFAULT_ZOOM = 100
        private val ZOOMS = TextZoom.LEVELS.first().toLong()..TextZoom.LEVELS.last()

        fun from(t: TabState) = TabDto(t.url, t.title, TextZoom.clamp(t.textZoom), t.pinned, t.group)

        fun exportable(t: TabState): Boolean = t.url.isEmpty() || Check.isWebUrl(t.url)

        fun read(r: StrictObject) = TabDto(
            url = r.string("url").also { Check.webUrl(r, "url", it, allowEmpty = true) },
            title = r.string("title"),
            textZoom = (r.optInt("textZoom") ?: DEFAULT_ZOOM).also { Check.range(r, "textZoom", it.toLong(), ZOOMS) },
            pinned = r.optBool("pinned") ?: false,
            group = r.optString("group"),
        )
    }
}

/** A tab group inside a session; `color` is a palette name such as `"blue"`, absent for an automatic color. */
data class GroupDto(val id: String, val name: String, val collapsed: Boolean, val color: GroupColor?) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).apply {
        if (collapsed) put("collapsed", true)
        if (color != null) put("color", FileNames.of(color))
    }

    fun toModel() = TabGroup(id, name, collapsed, color)

    companion object {
        fun from(g: TabGroup) = GroupDto(g.id, g.name, g.collapsed, g.color)

        fun read(r: StrictObject) = GroupDto(
            id = r.string("id"),
            name = r.string("name"),
            collapsed = r.optBool("collapsed") ?: false,
            color = Check.known(r, "color", r.optString("color"), FileNames.colors),
        )
    }
}

/** A session; `groups` is left out when empty and `autosave` when false. `active` is the index of a tab. */
data class SessionDto(
    val name: String?,
    val active: Int,
    val savedAt: Long,
    val tabDisplay: TabDisplay,
    val tabs: List<TabDto>,
    val groups: List<GroupDto>,
    val autosave: Boolean,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("name", name ?: JSONObject.NULL)
        .put("active", active)
        .put("savedAt", savedAt)
        .put("tabDisplay", FileNames.of(tabDisplay))
        .put("tabs", JSONArray().apply { tabs.forEach { put(it.toJson()) } })
        .apply { if (groups.isNotEmpty()) put("groups", JSONArray().apply { groups.forEach { put(it.toJson()) } }) }
        .apply { if (autosave) put("autosave", true) }

    fun toModel() = Session(name, tabs.map { it.toModel() }, active, savedAt, tabDisplay, groups.map { it.toModel() }, autosave)

    companion object {
        const val MAX_TABS = 1000
        const val MAX_GROUPS = 1000

        /** Tabs that are not web pages are left out and the active index kept on a tab, so the export always passes [read]. */
        fun from(s: Session): SessionDto {
            val kept = s.tabs.filter(TabDto::exportable).take(MAX_TABS)
            val active = kept.indexOf(s.tabs.getOrNull(s.activeIndex)).coerceAtLeast(0)
            val groups = s.groups.distinctBy { it.id }.take(MAX_GROUPS)
            return SessionDto(s.name, active, s.savedAt, s.tabDisplay, kept.map(TabDto::from), groups.map(GroupDto::from), s.autosave)
        }

        /** [named] sessions need a name; the open session's is a string or null. */
        fun read(r: StrictObject, named: Boolean): SessionDto {
            val name = if (named) {
                r.string("name").also { if (r.has("name") && it.isBlank()) r.problems.add(r.at("name"), BackupProblemKind.MISSING) }
            } else {
                r.nullableString("name")
            }
            val tabs = r.array("tabs", MAX_TABS)?.objects(TabDto::read).orEmpty().map { it.value }
            val active = r.int("active")
            Check.range(r, "active", active.toLong(), 0L..(tabs.size - 1).coerceAtLeast(0).toLong())
            return SessionDto(
                name = name,
                active = active,
                savedAt = r.long("savedAt"),
                tabDisplay = Check.known(r, "tabDisplay", r.string("tabDisplay").takeIf { r.has("tabDisplay") }, FileNames.displays)
                    ?: TabDisplay.DEFAULT,
                tabs = tabs,
                groups = r.optArray("groups", MAX_GROUPS)?.uniqueObjects(GroupDto::read) { it.id }.orEmpty(),
                autosave = r.optBool("autosave") ?: false,
            )
        }
    }
}

/** `sessions`: the session that was open (`current`, may be null) and the named ones (`named`, unique names). */
data class SessionsDto(val current: SessionDto?, val named: List<SessionDto>) {
    fun toJson(): JSONObject = JSONObject()
        .put("current", current?.toJson() ?: JSONObject.NULL)
        .put("named", JSONArray().apply { named.forEach { put(it.toJson()) } })

    fun toModel() = SessionsBackup(current?.toModel(), named.map { it.toModel() })

    companion object {
        const val MAX_SESSIONS = 500

        fun from(s: SessionsBackup) = SessionsDto(
            s.current?.let(SessionDto::from),
            s.named.filter { !it.name.isNullOrBlank() }.distinctBy { it.name }.take(MAX_SESSIONS).map(SessionDto::from),
        )

        fun read(r: StrictObject): SessionsDto {
            val current = r.nullableObj("current")?.let { c -> SessionDto.read(c, named = false).also { c.finish() } }
            val named = r.array("named", MAX_SESSIONS)?.uniqueObjects({ SessionDto.read(it, named = true) }) { it.name }.orEmpty()
            return SessionsDto(current, named)
        }
    }
}

/** A downloaded `@resource` of a user script, as base64. */
data class ScriptResourceDto(val url: String, val mimeType: String, val base64: String) {
    fun toJson(): JSONObject = JSONObject().put("url", url).put("mimeType", mimeType).put("base64", base64)

    companion object {
        fun read(r: StrictObject) = ScriptResourceDto(r.string("url"), r.string("mimeType"), r.string("base64"))
    }
}

/**
 * One entry of `userScripts`: the script (`script`, marked `"format": "ws-userscript", "version": 1`) and its
 * `GM_setValue` values (`values`, any JSON). The source must have a `==UserScript==` block with a name.
 */
data class ScriptDto(
    val source: String,
    val requires: List<String>,
    val resources: Map<String, ScriptResourceDto>,
    val sourceUrl: String,
    val enabled: Boolean,
    val approvedHosts: List<String>,
    val installedAt: Long,
    val updatedAt: Long,
    val builtin: Boolean,
    /** Each value as JSON text. */
    val values: Map<String, String>,
) {
    /** The script's id, or null when the source is not a user script. */
    val id: String? get() = runCatching { UserScriptMeta.parse(source).id }.getOrNull()

    fun toJson(): JSONObject {
        val script = JSONObject()
            .put("format", SCRIPT_FORMAT)
            .put("version", SCRIPT_VERSION)
            .put("source", source)
            .put("requires", JSONArray(requires))
            .put("resources", JSONObject().apply { resources.forEach { (name, r) -> put(name, r.toJson()) } })
            .put("sourceUrl", sourceUrl)
            .put("enabled", enabled)
            .put("approvedHosts", JSONArray(approvedHosts.sorted()))
            .put("installedAt", installedAt)
            .put("updatedAt", updatedAt)
            .put("builtin", builtin)
        return JSONObject()
            .put("script", script)
            .put("values", JSONObject().apply { values.forEach { (key, json) -> put(key, JSONArray("[$json]").get(0)) } })
    }

    fun toModel() = ScriptBackup(
        UserScript(
            source = source,
            requires = requires,
            resources = resources.mapValues { (_, r) -> ScriptResource(r.url, r.mimeType, r.base64) },
            sourceUrl = sourceUrl,
            enabled = enabled,
            approvedHosts = approvedHosts.toSet(),
            installedAt = installedAt,
            updatedAt = updatedAt,
            builtin = builtin,
        ),
        values,
    )

    companion object {
        private const val SCRIPT_FORMAT = "ws-userscript"
        private const val SCRIPT_VERSION = 1L
        private const val MAX_ITEMS = 1000

        fun from(b: ScriptBackup): ScriptDto {
            val s = b.script
            return ScriptDto(
                s.source, s.requires, s.resources.mapValues { (_, r) -> ScriptResourceDto(r.url, r.mimeType, r.base64) },
                s.sourceUrl, s.enabled, s.approvedHosts.sorted(), s.installedAt, s.updatedAt, s.builtin, b.values,
            )
        }

        fun read(r: StrictObject): ScriptDto {
            val values = r.obj("values")?.entries()
                ?.mapValues { (_, value) -> JSONArray().put(value).toString().removeSurrounding("[", "]") }.orEmpty()
            val s = r.obj("script")
                ?: return ScriptDto("", emptyList(), emptyMap(), "", false, emptyList(), 0, 0, false, values)
            val format = s.string("format")
            if (s.has("format") && format != SCRIPT_FORMAT) s.problems.add(s.at("format"), BackupProblemKind.UNKNOWN_VALUE, format)
            val version = s.long("version")
            if (s.has("version") && version != SCRIPT_VERSION) s.problems.add(s.at("version"), BackupProblemKind.UNKNOWN_VALUE, version.toString())
            val source = s.string("source")
            if (s.has("source") && runCatching { UserScriptMeta.parse(source) }.isFailure) {
                s.problems.add(s.at("source"), BackupProblemKind.NOT_A_USER_SCRIPT)
            }
            val dto = ScriptDto(
                source = source,
                requires = s.array("requires", MAX_ITEMS)?.strings().orEmpty(),
                resources = s.obj("resources")?.let(::readResources).orEmpty(),
                sourceUrl = s.string("sourceUrl"),
                enabled = s.bool("enabled"),
                approvedHosts = s.array("approvedHosts", MAX_ITEMS)?.strings().orEmpty(),
                installedAt = s.long("installedAt"),
                updatedAt = s.long("updatedAt"),
                builtin = s.bool("builtin"),
                values = values,
            )
            s.finish()
            return dto
        }

        private fun readResources(r: StrictObject): Map<String, ScriptResourceDto> = r.entries().mapNotNull { (name, value) ->
            if (value is JSONObject) {
                val res = StrictObject(value, r.at(name), r.problems)
                name to ScriptResourceDto.read(res).also { res.finish() }
            } else {
                r.problems.add(r.at(name), BackupProblemKind.WRONG_TYPE, StrictObject.TYPE_OBJECT)
                null
            }
        }.toMap()
    }
}

/** One entry of `history`; the URL must be a web page and ids unique. */
data class VisitDto(val id: Long, val url: String, val title: String, val time: Long) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("url", url).put("title", title).put("time", time)

    fun toModel() = Visit(id, url, title, time)

    companion object {
        fun from(v: Visit) = VisitDto(v.id, v.url, v.title, v.time)

        fun exportable(v: Visit): Boolean = Check.isWebUrl(v.url)

        fun read(r: StrictObject) = VisitDto(
            id = r.long("id"),
            url = r.string("url").also { Check.webUrl(r, "url", it) },
            title = r.string("title"),
            time = r.long("time"),
        )
    }
}
