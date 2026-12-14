package xyz.amasuda.ws

import org.json.JSONArray
import org.json.JSONObject

/*
 * The backup file's sections as the file spells them. These DTOs and their mappers are the only code that knows the
 * file's field names and value spellings, so changing how the app stores a model never changes the file by accident.
 * Readers ignore fields they do not know; see "Backup file versions" in docs/PROJECT.md for when to bump the version.
 */

/** Upgrades a backup file's JSON from an older version to [Backup.VERSION], one version at a time, before it is mapped. */
object BackupMigrations {
    /** The step at key n turns a version n file into a version n + 1 file. */
    private val steps: Map<Int, (JSONObject) -> JSONObject> = mapOf(
        1 to ::v1ToV2,
        // 2 to ::v2ToV3 goes here when version 3 changes the shape of a section.
    )

    /** Every version that can be read (newer files are read as the current one, see [Backup.decode]). */
    val readable: IntRange get() = 1..Backup.VERSION

    fun migrate(json: JSONObject, from: Int): JSONObject {
        var migrated = json
        for (version in from until Backup.VERSION) {
            val step = steps[version] ?: error("no migration from version $version")
            migrated = step(migrated)
        }
        return migrated
    }

    /** Version 1 held only `keymap` and `stars`, already in the version 2 shape; version 2 added the other sections. */
    private fun v1ToV2(json: JSONObject): JSONObject = JSONObject(json.toString()).put("version", 2)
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
    val displays = TabDisplay.entries.associateBy(::of)
    val colors = GroupColor.entries.associateBy(::of)
}

/** `settings`: each field is absent when not set. */
data class SettingsDto(
    val desktopMode: Boolean?,
    val fullscreen: Boolean?,
    val sidebarVisible: Boolean?,
    val sidebarVisibleCompact: Boolean?,
    val sidebarWidth: Int?,
    val historyRetention: String?,
    val termuxPlacement: String?,
) {
    fun toJson(): JSONObject = JSONObject()
        .putOpt("desktopMode", desktopMode)
        .putOpt("fullscreen", fullscreen)
        .putOpt("sidebarVisible", sidebarVisible)
        .putOpt("sidebarVisibleCompact", sidebarVisibleCompact)
        .putOpt("sidebarWidth", sidebarWidth)
        .putOpt("historyRetention", historyRetention)
        .putOpt("termuxPlacement", termuxPlacement)

    /** Values of the wrong type, out of range or unknown to this version are left out. */
    fun toModel() = AppSettings(
        desktopMode = desktopMode,
        fullscreen = fullscreen,
        sidebarVisible = sidebarVisible,
        sidebarVisibleCompact = sidebarVisibleCompact,
        sidebarWidthDp = sidebarWidth?.takeIf { it in SidebarWidth.MIN_DP..SidebarWidth.MAX_DP },
        historyRetention = FileNames.retentions[historyRetention],
        termuxPlacement = FileNames.placements[termuxPlacement],
    )

    companion object {
        fun from(s: AppSettings) = SettingsDto(
            s.desktopMode, s.fullscreen, s.sidebarVisible, s.sidebarVisibleCompact, s.sidebarWidthDp,
            s.historyRetention?.let(FileNames::of), s.termuxPlacement?.let(FileNames::of),
        )

        fun fromJson(o: JSONObject) = SettingsDto(
            o.opt("desktopMode") as? Boolean,
            o.opt("fullscreen") as? Boolean,
            o.opt("sidebarVisible") as? Boolean,
            o.opt("sidebarVisibleCompact") as? Boolean,
            (o.opt("sidebarWidth") as? Number)?.toInt(),
            o.opt("historyRetention") as? String,
            o.opt("termuxPlacement") as? String,
        )
    }
}

/** `keymap`: only the actions changed from their defaults, each with its keys as `"<Android key code>:<modifier bits>"`. */
data class KeymapDto(val actions: Map<String, List<String>>) {
    fun toJson(): JSONObject = JSONObject().apply { actions.forEach { (name, keys) -> put(name, JSONArray(keys)) } }

    /** Actions this version does not have and keys it cannot read are skipped. */
    fun toModel(): Keymap = Keymap(
        actions.mapNotNull { (name, keys) -> FileNames.actions[name]?.let { it to keys.mapNotNull(::keyOf) } }.toMap(),
    )

    companion object {
        // Modifier bits in the file; they happen to match KeyBinding's today but are mapped one by one.
        private val MODIFIERS = listOf(1 to KeyBinding.CTRL, 2 to KeyBinding.SHIFT, 4 to KeyBinding.ALT, 8 to KeyBinding.META)

        fun from(keymap: Keymap) = KeymapDto(
            ShortcutAction.entries.filter { keymap.bindingsFor(it) != it.defaults }
                .associate { action -> FileNames.of(action) to keymap.bindingsFor(action).map(::keyText) },
        )

        /** An action whose keys are not a list is skipped, like one this version does not know. */
        fun fromJson(o: JSONObject) = KeymapDto(
            o.keys().asSequence().mapNotNull { name ->
                o.optJSONArray(name)?.let { keys -> name to List(keys.length()) { keys.optString(it) } }
            }.toMap(),
        )

        private fun keyText(key: KeyBinding): String {
            val bits = MODIFIERS.filter { (_, mod) -> key.modifiers and mod != 0 }.sumOf { (bit, _) -> bit }
            return "${key.keyCode}:$bits"
        }

        private fun keyOf(text: String): KeyBinding? {
            val parts = text.split(':')
            if (parts.size != 2) return null
            val keyCode = parts[0].toIntOrNull() ?: return null
            val bits = parts[1].toIntOrNull() ?: return null
            return KeyBinding(keyCode, MODIFIERS.filter { (bit, _) -> bits and bit != 0 }.fold(0) { acc, (_, mod) -> acc or mod })
        }
    }
}

/** One entry of `stars`. */
data class StarDto(val id: String, val name: String, val url: String, val external: Boolean) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("url", url).put("external", external)

    fun toModel() = Star(id, name, url, external)

    companion object {
        fun from(s: Star) = StarDto(s.id, s.name, s.url, s.external)

        /** Throws [org.json.JSONException] without an id, name or URL. */
        fun fromJson(o: JSONObject) = StarDto(o.getString("id"), o.getString("name"), o.getString("url"), o.optBoolean("external"))
    }
}

/** A tab inside a session; defaults are left out of the file. */
data class TabDto(val url: String, val title: String, val textZoom: Int, val pinned: Boolean, val group: String?) {
    fun toJson(): JSONObject = JSONObject().put("url", url).put("title", title).apply {
        if (textZoom != DEFAULT_ZOOM) put("textZoom", textZoom)
        if (pinned) put("pinned", true)
        if (group != null) put("group", group)
    }

    fun toModel() = TabState(url, title, TextZoom.clamp(textZoom), pinned, group)

    companion object {
        private const val DEFAULT_ZOOM = 100

        fun from(t: TabState) = TabDto(t.url, t.title, t.textZoom, t.pinned, t.group)

        fun fromJson(o: JSONObject) = TabDto(
            o.optString("url"),
            o.optString("title"),
            o.optInt("textZoom", DEFAULT_ZOOM),
            o.optBoolean("pinned"),
            if (o.isNull("group")) null else o.optString("group").ifEmpty { null },
        )
    }
}

/** A tab group inside a session; `color` is a palette name such as `"blue"`. */
data class GroupDto(val id: String, val name: String, val collapsed: Boolean, val color: String?) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).apply {
        if (collapsed) put("collapsed", true)
        if (color != null) put("color", color)
    }

    /** An unknown color is dropped; the app then picks one. */
    fun toModel() = TabGroup(id, name, collapsed, FileNames.colors[color])

    companion object {
        fun from(g: TabGroup) = GroupDto(g.id, g.name, g.collapsed, g.color?.let(FileNames::of))

        /** Throws [org.json.JSONException] without an id. */
        fun fromJson(o: JSONObject) = GroupDto(o.getString("id"), o.optString("name"), o.optBoolean("collapsed"), o.optString("color").ifEmpty { null })
    }
}

/** A session; `groups` is left out when empty and `autosave` when false. */
data class SessionDto(
    val name: String?,
    val active: Int,
    val savedAt: Long,
    val tabDisplay: String?,
    val tabs: List<TabDto>,
    val groups: List<GroupDto>,
    val autosave: Boolean,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("name", name ?: JSONObject.NULL)
        .put("active", active)
        .put("savedAt", savedAt)
        .putOpt("tabDisplay", tabDisplay)
        .put("tabs", JSONArray().apply { tabs.forEach { put(it.toJson()) } })
        .apply { if (groups.isNotEmpty()) put("groups", JSONArray().apply { groups.forEach { put(it.toJson()) } }) }
        .apply { if (autosave) put("autosave", true) }

    fun toModel() = Session(
        name = name,
        tabs = tabs.map { it.toModel() },
        activeIndex = active,
        savedAt = savedAt,
        tabDisplay = FileNames.displays[tabDisplay] ?: TabDisplay.DEFAULT,
        groups = groups.map { it.toModel() },
        autosave = autosave,
    )

    companion object {
        fun from(s: Session) = SessionDto(
            s.name, s.activeIndex, s.savedAt, FileNames.of(s.tabDisplay),
            s.tabs.map(TabDto::from), s.groups.map(GroupDto::from), s.autosave,
        )

        /** Throws [org.json.JSONException] when a tab or group is not an object or a group has no id. */
        fun fromJson(o: JSONObject): SessionDto {
            val tabs = o.optJSONArray("tabs") ?: JSONArray()
            val groups = o.optJSONArray("groups") ?: JSONArray()
            return SessionDto(
                name = if (o.isNull("name")) null else o.optString("name"),
                active = o.optInt("active"),
                savedAt = o.optLong("savedAt"),
                tabDisplay = o.optString("tabDisplay").ifEmpty { null },
                tabs = List(tabs.length()) { TabDto.fromJson(tabs.getJSONObject(it)) },
                groups = List(groups.length()) { GroupDto.fromJson(groups.getJSONObject(it)) },
                autosave = o.optBoolean("autosave"),
            )
        }
    }
}

/** `sessions`: the session that was open (`current`, may be null) and the named ones (`named`). */
data class SessionsDto(val current: SessionDto?, val named: List<SessionDto?>) {
    fun toJson(): JSONObject = JSONObject()
        .put("current", current?.toJson() ?: JSONObject.NULL)
        .put("named", JSONArray().apply { named.filterNotNull().forEach { put(it.toJson()) } })

    companion object {
        fun from(s: SessionsBackup) = SessionsDto(s.current?.let(SessionDto::from), s.named.map(SessionDto::from))

        /** A named session that cannot be read is null; a broken `current` throws [org.json.JSONException]. */
        fun fromJson(o: JSONObject): SessionsDto {
            val named = o.optJSONArray("named") ?: JSONArray()
            return SessionsDto(
                o.optJSONObject("current")?.let(SessionDto::fromJson),
                List(named.length()) { i -> runCatching { SessionDto.fromJson(named.getJSONObject(i)) }.getOrNull() },
            )
        }
    }
}

/** A downloaded `@resource` of a user script, as base64. */
data class ScriptResourceDto(val url: String, val mimeType: String, val base64: String) {
    fun toJson(): JSONObject = JSONObject().put("url", url).put("mimeType", mimeType).put("base64", base64)

    companion object {
        fun fromJson(o: JSONObject) = ScriptResourceDto(o.getString("url"), o.optString("mimeType"), o.getString("base64"))
    }
}

/**
 * One entry of `userScripts`: the script (`script`) and its `GM_setValue` values (`values`, any JSON). The script
 * object carries `"format": "ws-userscript", "version": 1` as version 2 files always have; readers do not need them.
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

    /** Throws [IllegalArgumentException] when the source has no `==UserScript==` block with a name. */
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
        private const val SCRIPT_VERSION = 1

        fun from(b: ScriptBackup): ScriptDto {
            val s = b.script
            return ScriptDto(
                s.source, s.requires, s.resources.mapValues { (_, r) -> ScriptResourceDto(r.url, r.mimeType, r.base64) },
                s.sourceUrl, s.enabled, s.approvedHosts.sorted(), s.installedAt, s.updatedAt, s.builtin, b.values,
            )
        }

        /** Throws [org.json.JSONException] without a script or its source. */
        fun fromJson(o: JSONObject): ScriptDto {
            val s = o.getJSONObject("script")
            val requires = s.optJSONArray("requires") ?: JSONArray()
            val resources = s.optJSONObject("resources") ?: JSONObject()
            val hosts = s.optJSONArray("approvedHosts") ?: JSONArray()
            val values = o.optJSONObject("values") ?: JSONObject()
            return ScriptDto(
                source = s.getString("source"),
                requires = List(requires.length()) { requires.getString(it) },
                resources = resources.keys().asSequence().associateWith { ScriptResourceDto.fromJson(resources.getJSONObject(it)) },
                sourceUrl = s.optString("sourceUrl"),
                enabled = s.optBoolean("enabled", true),
                approvedHosts = List(hosts.length()) { hosts.getString(it) },
                installedAt = s.optLong("installedAt"),
                updatedAt = s.optLong("updatedAt"),
                builtin = s.optBoolean("builtin"),
                values = values.keys().asSequence().associateWith { key -> JSONArray().put(values.get(key)).toString().removeSurrounding("[", "]") },
            )
        }
    }
}

/** One entry of `history`. */
data class VisitDto(val id: Long, val url: String, val title: String, val time: Long) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("url", url).put("title", title).put("time", time)

    fun toModel() = Visit(id, url, title, time)

    companion object {
        fun from(v: Visit) = VisitDto(v.id, v.url, v.title, v.time)

        /** Throws [org.json.JSONException] without an id, URL or time. */
        fun fromJson(o: JSONObject) = VisitDto(o.getLong("id"), o.getString("url"), o.optString("title"), o.getLong("time"))
    }
}
