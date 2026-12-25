package xyz.amasuda.ws

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream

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
    val barPosition: BarPosition? = null,
) {
    /** How many settings the file sets. */
    val count: Int
        get() = listOfNotNull(desktopMode, fullscreen, sidebarVisible, sidebarVisibleCompact, sidebarWidthDp, historyRetention, termuxPlacement, barPosition).size
}

/** The sessions in a backup: the one that was open ([current]) and the named ones. */
data class SessionsBackup(val current: Session?, val named: List<Session>) {
    /** The open session is only worth importing when it was unnamed (a named one is in [named]) and had pages. */
    private val unsavedCurrent: Session? get() = current?.takeIf { s -> s.name == null && s.tabs.any { it.url.isNotBlank() } }

    val count: Int get() = named.size + (if (unsavedCurrent != null) 1 else 0)

    /** The sessions to import; the open, unnamed session becomes a named one called [unsavedName]. */
    fun toImport(unsavedName: String): List<Session> =
        named + listOfNotNull(unsavedCurrent?.copy(name = unsavedName, autosave = false))
}

/** A user script with its `GM_setValue` values, each value kept as JSON text. */
data class ScriptBackup(val script: UserScript, val values: Map<String, String> = emptyMap()) {
    val id: String get() = script.id
}

/**
 * A backup file: everything worth moving to another device or keeping, one optional section per [BackupSection].
 * Not in it: secrets and caches (cookies, site data, page snapshots, favicons). A section is null when the file
 * does not have it.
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
) {
    /** The sections the file has, in import order. */
    val sections: List<BackupSection> get() = BackupSection.entries.filter { count(it) != null }

    /** How many items a section holds (changed shortcuts, stars, visits …), or null when the file does not have it. */
    fun count(section: BackupSection): Int? = when (section) {
        BackupSection.SETTINGS -> settings?.count
        BackupSection.SHORTCUTS -> keymap?.let { k -> ShortcutAction.entries.count { k.bindingsFor(it) != it.defaults } }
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

    /**
     * Writes the file. What [decode] would refuse is left out (pages that are not web pages, keys the app could not
     * assign, duplicates, items over the limits), so every export imports.
     */
    fun encode(): String = JSONObject()
        .put(KEY_FORMAT, FORMAT)
        .put(KEY_VERSION, VERSION)
        .put(KEY_EXPORTED_AT, exportedAt ?: 0L)
        .put(KEY_APP_VERSION, appVersion.orEmpty())
        .putOpt(BackupSection.SETTINGS.key, settings?.let { SettingsDto.from(it).toJson() })
        .putOpt(BackupSection.SHORTCUTS.key, keymap?.let { KeymapDto.from(it).toJson() })
        .putOpt(BackupSection.STARS.key, stars?.let { list ->
            JSONArray(list.filter(StarDto::exportable).distinctBy { it.id }.take(MAX_STARS).map { StarDto.from(it).toJson() })
        })
        .putOpt(BackupSection.SESSIONS.key, sessions?.let { SessionsDto.from(it).toJson() })
        .putOpt(BackupSection.USER_SCRIPTS.key, userScripts?.let { list ->
            JSONArray(list.distinctBy { it.id }.take(MAX_SCRIPTS).map { ScriptDto.from(it).toJson() })
        })
        .putOpt(BackupSection.HISTORY.key, history?.let { list ->
            JSONArray(list.filter(VisitDto::exportable).distinctBy { it.id }.take(BrowsingHistory.MAX_VISITS).map { VisitDto.from(it).toJson() })
        })
        .toString()

    companion object {
        const val FORMAT = "ws-settings"

        /**
         * The file format this app writes and the newest it reads. Any change to what export writes bumps it (see
         * "Backup file versions and validation" in docs/PROJECT.md); files with a higher version are refused.
         */
        const val VERSION = 3
        const val MIME_TYPE = "application/json"

        /** The largest file read; a full history plus large user scripts stays well below it. */
        const val MAX_BYTES = 32 shl 20
        const val MAX_STARS = 1000
        const val MAX_SCRIPTS = 200

        private const val KEY_FORMAT = "format"
        private const val KEY_VERSION = "version"
        private const val KEY_EXPORTED_AT = "exportedAt"
        private const val KEY_APP_VERSION = "appVersion"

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
         * Reads and checks a whole backup file. Throws [BackupRejectedException] listing every problem when anything
         * is wrong: not a backup, a newer or unsupported version, a missing, mistyped or unknown field, an unknown
         * value, a list over its limit, a page that is not a web page, a duplicate or a key that cannot be a shortcut.
         * Nothing is dropped or fixed silently, so a file either imports completely or not at all.
         */
        fun decode(json: String): Backup {
            val file = try {
                JSONObject(json)
            } catch (e: JSONException) {
                throw rejected("", BackupProblemKind.NOT_JSON)
            }
            if (file.opt(KEY_FORMAT) != FORMAT) throw rejected(KEY_FORMAT, BackupProblemKind.NOT_BACKUP)
            val version = file.opt(KEY_VERSION) as? Int ?: throw rejected(KEY_VERSION, BackupProblemKind.UNSUPPORTED_VERSION, "${file.opt(KEY_VERSION)}")
            if (version > VERSION) throw rejected(KEY_VERSION, BackupProblemKind.NEWER_VERSION, version.toString())
            if (version < BackupMigrations.OLDEST_READABLE) throw rejected(KEY_VERSION, BackupProblemKind.UNSUPPORTED_VERSION, version.toString())

            val problems = BackupProblems()
            val r = StrictObject(BackupMigrations.migrate(file, version), "", problems)
            r.string(KEY_FORMAT)
            r.int(KEY_VERSION)
            val exportedAt = r.long(KEY_EXPORTED_AT)
            val appVersion = r.string(KEY_APP_VERSION)
            val settings = section(r, BackupSection.SETTINGS, SettingsDto::read)
            val keymap = section(r, BackupSection.SHORTCUTS, KeymapDto::read)
            val stars = list(r, BackupSection.STARS, MAX_STARS, StarDto::read) { it.id }
            val sessions = section(r, BackupSection.SESSIONS, SessionsDto::read)
            val userScripts = list(r, BackupSection.USER_SCRIPTS, MAX_SCRIPTS, ScriptDto::read) { it.id }
            val history = list(r, BackupSection.HISTORY, BrowsingHistory.MAX_VISITS, VisitDto::read) { it.id }
            r.finish()
            if (problems.all.isNotEmpty()) throw BackupRejectedException(problems.all)
            // Only a file without problems is turned into models.
            return Backup(
                exportedAt = exportedAt,
                appVersion = appVersion,
                settings = settings?.toModel(),
                keymap = keymap?.toModel(),
                stars = stars?.map { it.toModel() },
                sessions = sessions?.toModel(),
                userScripts = userScripts?.map { it.toModel() },
                history = history?.map { it.toModel() }?.sortedByDescending { it.time },
            )
        }

        private fun rejected(path: String, kind: BackupProblemKind, detail: String = "") =
            BackupRejectedException(listOf(BackupProblem(path, kind, detail)))

        /** An object section, read and then checked for unknown fields; null when the file does not have it. */
        private fun <T> section(r: StrictObject, section: BackupSection, read: (StrictObject) -> T): T? {
            if (!r.has(section.key)) return null
            val o = r.obj(section.key) ?: return null
            return read(o).also { o.finish() }
        }

        /** A list section with unique [key]s; null when the file does not have it. */
        private fun <T> list(r: StrictObject, section: BackupSection, max: Int, read: (StrictObject) -> T, key: (T) -> Any?): List<T>? {
            if (!r.has(section.key)) return null
            return r.array(section.key, max)?.uniqueObjects(read, key).orEmpty()
        }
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
