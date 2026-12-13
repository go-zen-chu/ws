package xyz.amasuda.ws

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URI

/** How an imported section meets what is already on the device. */
enum class ImportMode(val labelRes: Int) {
    /** Adds what the device does not have; for things on both sides the file wins (see [BackupMerge]). */
    MERGE(R.string.import_merge),

    /** Throws away what the device has and keeps only the file's copy. */
    REPLACE(R.string.import_replace),
}

/**
 * The kinds of data a backup file holds, in the order they are shown and imported. [key] is the file's top-level
 * key; [modes] are the import modes offered, the first being the default. Settings go first so the imported history
 * retention applies to the imported history.
 */
enum class BackupSection(val key: String, val labelRes: Int, val modes: List<ImportMode>) {
    SETTINGS("settings", R.string.backup_settings, listOf(ImportMode.REPLACE)),
    SHORTCUTS("keymap", R.string.shortcut_settings, listOf(ImportMode.REPLACE)),
    STARS("stars", R.string.section_stars, listOf(ImportMode.MERGE, ImportMode.REPLACE)),
    SESSIONS("sessions", R.string.section_sessions, listOf(ImportMode.MERGE, ImportMode.REPLACE)),
    USER_SCRIPTS("userScripts", R.string.user_scripts, listOf(ImportMode.MERGE, ImportMode.REPLACE)),
    HISTORY("history", R.string.history, listOf(ImportMode.MERGE, ImportMode.REPLACE)),
    ;

    val defaultMode: ImportMode get() = modes.first()
}

/**
 * App-wide display settings. Each is null when the file does not have it (or has a value this version cannot use),
 * and then importing leaves the device's own value alone.
 */
data class AppSettings(
    val desktopMode: Boolean? = null,
    val fullscreen: Boolean? = null,
    val sidebarVisible: Boolean? = null,
    val sidebarVisibleCompact: Boolean? = null,
    val sidebarWidthDp: Int? = null,
    val historyRetention: HistoryRetention? = null,
    val termuxPlacement: TermuxPlacement? = null,
) {
    /** How many settings the file sets. */
    val count: Int
        get() = listOfNotNull(desktopMode, fullscreen, sidebarVisible, sidebarVisibleCompact, sidebarWidthDp, historyRetention, termuxPlacement).size

    fun toJson(): JSONObject = JSONObject()
        .putOpt("desktopMode", desktopMode)
        .putOpt("fullscreen", fullscreen)
        .putOpt("sidebarVisible", sidebarVisible)
        .putOpt("sidebarVisibleCompact", sidebarVisibleCompact)
        .putOpt("sidebarWidth", sidebarWidthDp)
        .putOpt("historyRetention", historyRetention?.name)
        .putOpt("termuxPlacement", termuxPlacement?.name)

    companion object {
        /** Reads the settings, ignoring values of the wrong type, out of range or unknown to this version. */
        fun fromJson(o: JSONObject) = AppSettings(
            desktopMode = o.opt("desktopMode") as? Boolean,
            fullscreen = o.opt("fullscreen") as? Boolean,
            sidebarVisible = o.opt("sidebarVisible") as? Boolean,
            sidebarVisibleCompact = o.opt("sidebarVisibleCompact") as? Boolean,
            sidebarWidthDp = (o.opt("sidebarWidth") as? Number)?.toInt()?.takeIf { it in SidebarWidth.MIN_DP..SidebarWidth.MAX_DP },
            historyRetention = HistoryRetention.entries.firstOrNull { it.name == o.opt("historyRetention") },
            termuxPlacement = TermuxPlacement.entries.firstOrNull { it.name == o.opt("termuxPlacement") },
        )
    }
}

/** The sessions in a backup: the one that was open ([current]) and the named ones. */
data class SessionsBackup(val current: Session?, val named: List<Session>) {
    /** The open session is only worth importing when it was unnamed (a named one is in [named]) and had pages. */
    private val unsavedCurrent: Session? get() = current?.takeIf { s -> s.name == null && s.tabs.any { it.url.isNotBlank() } }

    val count: Int get() = named.size + (if (unsavedCurrent != null) 1 else 0)

    /** The sessions to import; the open, unnamed session becomes a named one called [unsavedName]. */
    fun toImport(unsavedName: String): List<Session> =
        named + listOfNotNull(unsavedCurrent?.copy(name = unsavedName, autosave = false))

    fun toJson(): JSONObject = JSONObject()
        .put("current", current?.toJson() ?: JSONObject.NULL)
        .put("named", JSONArray().apply { named.forEach { put(it.toJson()) } })
}

/** A user script with its `GM_setValue` values, each value kept as JSON text. */
data class ScriptBackup(val script: UserScript, val values: Map<String, String> = emptyMap()) {
    val id: String get() = script.id

    fun toJson(): JSONObject = JSONObject()
        .put("script", script.toJson())
        .put("values", JSONObject().apply { values.forEach { (key, json) -> put(key, JSONArray("[$json]").get(0)) } })

    companion object {
        fun fromJson(o: JSONObject): ScriptBackup {
            val values = o.optJSONObject("values") ?: JSONObject()
            return ScriptBackup(
                UserScript.fromJson(o.getJSONObject("script").toString()),
                values.keys().asSequence().associateWith { key -> JSONArray().put(values.get(key)).toString().removeSurrounding("[", "]") },
            )
        }
    }
}

/**
 * A backup file: everything worth moving to another device or keeping, one optional section per [BackupSection].
 * Not in it: secrets and caches (cookies, site data, page snapshots, favicons). A section is null when the file
 * does not have it; [unreadable] lists sections that were there but broken, and [newerVersion] says the file was
 * written by a newer ws, whose extra sections are skipped.
 */
class Backup(
    val exportedAt: Long? = null,
    val appVersion: String? = null,
    val settings: AppSettings? = null,
    val keymap: Keymap? = null,
    val stars: List<Star>? = null,
    val sessions: SessionsBackup? = null,
    val userScripts: List<ScriptBackup>? = null,
    val history: List<Visit>? = null,
    val unreadable: Set<BackupSection> = emptySet(),
    val newerVersion: Boolean = false,
) {
    /** The sections the file has, in import order. */
    val sections: List<BackupSection> get() = BackupSection.entries.filter { count(it) != null }

    /** How many items a section holds (changed shortcuts, stars, visits …), or null when the file does not have it. */
    fun count(section: BackupSection): Int? = when (section) {
        BackupSection.SETTINGS -> settings?.count
        BackupSection.SHORTCUTS -> keymap?.let { JSONObject(it.encode()).length() }
        BackupSection.STARS -> stars?.size
        BackupSection.SESSIONS -> sessions?.count
        BackupSection.USER_SCRIPTS -> userScripts?.size
        BackupSection.HISTORY -> history?.size
    }

    /** The same backup with only [keep]. */
    fun only(keep: Set<BackupSection>): Backup = Backup(
        exportedAt = exportedAt,
        appVersion = appVersion,
        settings = settings.takeIf { BackupSection.SETTINGS in keep },
        keymap = keymap.takeIf { BackupSection.SHORTCUTS in keep },
        stars = stars.takeIf { BackupSection.STARS in keep },
        sessions = sessions.takeIf { BackupSection.SESSIONS in keep },
        userScripts = userScripts.takeIf { BackupSection.USER_SCRIPTS in keep },
        history = history.takeIf { BackupSection.HISTORY in keep },
    )

    fun encode(): String = JSONObject()
        .put("format", FORMAT)
        .put("version", VERSION)
        .putOpt("exportedAt", exportedAt)
        .putOpt("appVersion", appVersion)
        .putOpt(BackupSection.SETTINGS.key, settings?.toJson())
        .putOpt(BackupSection.SHORTCUTS.key, keymap?.let { JSONObject(it.encode()) })
        .putOpt(BackupSection.STARS.key, stars?.let { JSONArray(Star.encode(it)) })
        .putOpt(BackupSection.SESSIONS.key, sessions?.toJson())
        .putOpt(BackupSection.USER_SCRIPTS.key, userScripts?.let { list -> JSONArray().apply { list.forEach { put(it.toJson()) } } })
        .putOpt(BackupSection.HISTORY.key, history?.let { JSONArray(BrowsingHistory.encode(it)) })
        .toString()

    companion object {
        /** Kept from version 1, which held only shortcuts and stars, so those files still import. */
        const val FORMAT = "ws-settings"
        const val VERSION = 2
        const val MIME_TYPE = "application/json"

        /** The largest file read; a full history plus large user scripts stays well below it. */
        const val MAX_BYTES = 32 shl 20
        const val MAX_STARS = 1000
        const val MAX_SESSIONS = 500
        const val MAX_TABS = 1000
        const val MAX_SCRIPTS = 200

        /** Reads [input] to the end, or returns null as soon as it turns out longer than [limit] bytes. */
        fun readAtMost(input: InputStream, limit: Int): ByteArray? {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(BUFFER_BYTES)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) return out.toByteArray()
                if (out.size() + n > limit) return null
                out.write(buffer, 0, n)
            }
        }

        private const val BUFFER_BYTES = 64 shl 10

        /**
         * Reads a backup file. Throws [IllegalArgumentException] when it is not one at all; a broken section is
         * listed in [Backup.unreadable] and the rest still imports. Items that could not come from the app (keys
         * without a modifier, stars and pages that are not web pages) are dropped, and lists are capped.
         */
        fun decode(json: String): Backup {
            val o = try {
                JSONObject(json)
            } catch (e: JSONException) {
                throw IllegalArgumentException("not a JSON object: ${e.message}", e)
            }
            require(o.optString("format") == FORMAT) { "not a $FORMAT file" }
            val version = o.opt("version") as? Int
            require(version != null && version >= 1) { "unsupported version ${o.opt("version")}" }
            val unreadable = mutableSetOf<BackupSection>()

            fun <T> section(section: BackupSection, read: (Any) -> T): T? {
                val raw = o.opt(section.key)?.takeIf { it != JSONObject.NULL } ?: return null
                return try {
                    read(raw)
                } catch (e: JSONException) {
                    unreadable += section
                    null
                } catch (e: IllegalArgumentException) {
                    unreadable += section
                    null
                } catch (e: ClassCastException) {
                    unreadable += section
                    null
                }
            }

            return Backup(
                exportedAt = (o.opt("exportedAt") as? Number)?.toLong(),
                appVersion = o.opt("appVersion") as? String,
                settings = section(BackupSection.SETTINGS) { AppSettings.fromJson(it as JSONObject) },
                keymap = section(BackupSection.SHORTCUTS) { usableKeysOnly(Keymap.decode((it as JSONObject).toString())) },
                stars = section(BackupSection.STARS) { raw ->
                    Star.decode((raw as JSONArray).toString()).filter { isWebPage(it.url) }.distinctBy { it.id }.take(MAX_STARS)
                },
                sessions = section(BackupSection.SESSIONS) { decodeSessions(it as JSONObject) },
                userScripts = section(BackupSection.USER_SCRIPTS) { decodeScripts(it as JSONArray) },
                history = section(BackupSection.HISTORY) { raw ->
                    BrowsingHistory.decode((raw as JSONArray).toString())
                        .filter { BrowsingHistory.isRecordable(it.url) }
                        .take(BrowsingHistory.MAX_VISITS)
                },
                unreadable = unreadable,
                newerVersion = version > VERSION,
            )
        }

        private fun decodeSessions(o: JSONObject): SessionsBackup {
            val current = o.optJSONObject("current")?.let { session(it) }
            val named = o.optJSONArray("named") ?: JSONArray()
            val sessions = List(named.length()) { runCatching { session(named.getJSONObject(it)) }.getOrNull() }
                .filterNotNull()
                .filter { !it.name.isNullOrBlank() }
                .distinctBy { it.name }
                .take(MAX_SESSIONS)
            return SessionsBackup(current, sessions)
        }

        /** A stored session with only the tabs ws can open (web pages and the home screen), its active tab kept in range. */
        private fun session(o: JSONObject): Session {
            val s = Session.fromJson(o)
            val tabs = s.tabs.filter { it.url.isBlank() || isWebPage(it.url) }.take(MAX_TABS)
            return s.copy(tabs = tabs, activeIndex = s.activeIndex.coerceIn(0, (tabs.size - 1).coerceAtLeast(0)))
        }

        private fun decodeScripts(arr: JSONArray): List<ScriptBackup> =
            List(arr.length()) { i -> runCatching { ScriptBackup.fromJson(arr.getJSONObject(i)) }.getOrNull() }
                .filterNotNull()
                .distinctBy { it.id }
                .take(MAX_SCRIPTS)

        private fun usableKeysOnly(keymap: Keymap): Keymap =
            ShortcutAction.entries.fold(Keymap.DEFAULT) { result, action ->
                val keys = keymap.bindingsFor(action).filter { it.isUsableShortcut() }
                if (keys == action.defaults) result else keys.fold(result.clear(action)) { acc, key -> acc.assign(action, key) }
            }

        private fun isWebPage(url: String): Boolean =
            runCatching { URI(url).scheme }.getOrNull()?.lowercase() in setOf("http", "https")
    }
}

/** What importing user scripts changes: the scripts to write with their full values, and the ids to delete. */
data class ScriptImport(val write: List<ScriptBackup>, val delete: List<String>)

/** How each imported section combines with what the device has. */
object BackupMerge {
    /** Merge adds the stars the device has neither by id nor by URL, after its own. */
    fun stars(local: List<Star>, imported: List<Star>, mode: ImportMode): List<Star> = when (mode) {
        ImportMode.REPLACE -> imported
        ImportMode.MERGE -> local + imported.filter { s -> local.none { it.id == s.id || it.url == s.url } }
    }

    /** Merge keeps, for each name, the session saved last; the list stays newest first. */
    fun sessions(local: List<Session>, imported: List<Session>, mode: ImportMode): List<Session> {
        val all = if (mode == ImportMode.REPLACE) imported else local + imported
        return all.groupBy { it.name }.values.map { same -> same.maxBy { it.savedAt } }.sortedByDescending { it.savedAt }
    }

    /**
     * Imports user scripts into [local]. A script on both sides takes the code of the newer one (by `updatedAt`)
     * and the on / off state from the file; merge also keeps the device's approved hosts and values, with the
     * file's values winning per key. A built-in script only takes its state from the file, since its code follows
     * the app, and one this app does not have is skipped. Replace deletes the device's other scripts, except
     * built-in ones, which cannot be deleted.
     */
    fun userScripts(local: List<ScriptBackup>, imported: List<ScriptBackup>, mode: ImportMode): ScriptImport {
        val byId = local.associateBy { it.id }
        val write = imported.mapNotNull { theirs ->
            val ours = byId[theirs.id]
            when {
                ours == null -> theirs.takeUnless { it.script.builtin }
                mode == ImportMode.REPLACE -> ScriptBackup(code(ours, theirs).copy(enabled = theirs.script.enabled, approvedHosts = theirs.script.approvedHosts), theirs.values)
                else -> ScriptBackup(
                    code(ours, theirs).copy(
                        enabled = theirs.script.enabled,
                        approvedHosts = ours.script.approvedHosts + theirs.script.approvedHosts,
                    ),
                    ours.values + theirs.values,
                )
            }
        }
        val keep = imported.map { it.id }.toSet()
        val delete = if (mode == ImportMode.REPLACE) local.filter { it.id !in keep && !it.script.builtin }.map { it.id } else emptyList()
        return ScriptImport(write, delete)
    }

    private fun code(ours: ScriptBackup, theirs: ScriptBackup): UserScript = when {
        ours.script.builtin || theirs.script.builtin -> ours.script
        theirs.script.updatedAt > ours.script.updatedAt -> theirs.script.copy(installedAt = minOf(ours.script.installedAt, theirs.script.installedAt))
        else -> ours.script
    }
}
