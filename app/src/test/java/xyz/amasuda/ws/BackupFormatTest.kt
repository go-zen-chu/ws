package xyz.amasuda.ws

import android.view.KeyEvent
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Golden files in `testdata/backup`: what each file version imports as, and what today's export writes. */
class BackupFormatTest {
    private fun fixture(name: String): String =
        requireNotNull(javaClass.getResource("/testdata/backup/$name")) { "missing fixture $name" }.readText()

    /** [json] with object keys sorted at every level, so two files compare by content rather than key order. */
    private fun canonical(json: Any?): String = when (json) {
        is JSONObject -> json.keys().asSequence().sorted().joinToString(",", "{", "}") { "${JSONObject.quote(it)}:${canonical(json.get(it))}" }
        is JSONArray -> List(json.length()) { canonical(json.get(it)) }.joinToString(",", "[", "]")
        is String -> JSONObject.quote(json)
        else -> json.toString()
    }

    private fun keymapOf(vararg bindings: Pair<ShortcutAction, List<KeyBinding>>) = Keymap(bindings.toMap())

    private fun assertSameKeymap(expected: Keymap, actual: Keymap?) {
        ShortcutAction.entries.forEach { assertEquals(it.name, expected.bindingsFor(it), actual?.bindingsFor(it)) }
    }

    private fun script(source: String, enabled: Boolean = true, builtin: Boolean = false, sourceUrl: String = "",
                       requires: List<String> = emptyList(), resources: Map<String, ScriptResource> = emptyMap(),
                       hosts: Set<String> = emptySet(), installedAt: Long = 0, updatedAt: Long = 0) =
        UserScript(source, requires, resources, sourceUrl, enabled, hosts, installedAt, updatedAt, builtin)

    /** The models that `v2-export.json` holds. */
    private fun v2Export() = Backup(
        exportedAt = 1765600000000,
        appVersion = "0.1.151",
        settings = AppSettings(
            desktopMode = false, fullscreen = true, sidebarVisible = true, sidebarVisibleCompact = false, sidebarWidthDp = 300,
            historyRetention = HistoryRetention.FOREVER, termuxPlacement = TermuxPlacement.BOTTOM,
        ),
        keymap = keymapOf(
            ShortcutAction.SHOW_SHORTCUTS to listOf(KeyBinding.ctrl(KeyEvent.KEYCODE_K)),
            ShortcutAction.CLOSE_TAB to emptyList(),
            ShortcutAction.OPEN_TERMUX to listOf(
                KeyBinding(KeyEvent.KEYCODE_T, KeyBinding.ALT or KeyBinding.META),
                KeyBinding(KeyEvent.KEYCODE_F1),
            ),
        ),
        stars = listOf(
            Star("github", "GitHub", "https://github.com"),
            Star("mail", "Mail", "https://mail.example/inbox?tab=1#top", external = true),
        ),
        sessions = SessionsBackup(
            Session(
                name = null,
                tabs = listOf(
                    TabState("", ""),
                    TabState("https://github.com/pulls", "Pull requests", 125, pinned = true),
                    TabState("https://github.com/go-zen-chu/ws", "ws", group = "g1"),
                    TabState("https://docs.example/a", "Doc A", group = "g2"),
                ),
                activeIndex = 1,
                savedAt = 1765590000000,
                tabDisplay = TabDisplay.ICON,
                groups = listOf(TabGroup("g1", "Work", collapsed = true, color = GroupColor.BLUE), TabGroup("g2", "Docs")),
            ),
            listOf(
                Session("Review", listOf(TabState("https://github.com/notifications", "Notifications", 90)), 0, 1765580000000),
                Session(
                    "Autosave 2026/12/13 10:00", listOf(TabState("https://grey.example", "Grey", group = "g3")), 0, 1765570000000,
                    TabDisplay.TITLE, listOf(TabGroup("g3", "", color = GroupColor.GREY)), autosave = true,
                ),
            ),
        ),
        userScripts = listOf(
            ScriptBackup(
                script(
                    "// ==UserScript==\n// @name ws Vim keys\n// @namespace https://github.com/go-zen-chu/ws\n// @match *://*/*\n// ==/UserScript==\n",
                    enabled = false, builtin = true, installedAt = 1765000000000, updatedAt = 1765100000000,
                ),
                mapOf("disabledSites" to """["mail.example","docs.example"]"""),
            ),
            ScriptBackup(
                script(
                    "// ==UserScript==\n// @name Tidy\n// @namespace https://tidy.example\n// @require https://cdn.example/lib.js\n" +
                        "// @resource icon https://cdn.example/icon.png\n// ==/UserScript==\nconsole.log('tidy');\n",
                    sourceUrl = "https://tidy.example/tidy.user.js",
                    requires = listOf("window.lib = 1;"),
                    resources = mapOf("icon" to ScriptResource("https://cdn.example/icon.png", "image/png", "iVBORw0KGgo=")),
                    hosts = setOf("b.example", "api.example"),
                    installedAt = 1765200000000,
                    updatedAt = 1765300000000,
                ),
                mapOf(
                    "count" to "3", "flag" to "true", "name" to "\"x\"", "nothing" to "null", "ratio" to "1.5",
                    "nested" to """{"list":[1,"two"]}""",
                ),
            ),
        ),
        history = listOf(
            Visit(3, "https://github.com/pulls", "Pull requests", 1765590000000),
            Visit(2, "https://docs.example/a", "", 1765580000000),
            Visit(1, "http://old.example/", "Old", 1765500000000),
        ),
    )

    @Test
    fun ifTodaysExportIsWrittenItShouldMatchTheCommittedVersion2File() {
        // A failure here means the file format changed: update the fixture on purpose and decide on a version bump.
        assertEquals(canonical(JSONObject(fixture("v2-export.json"))), canonical(JSONObject(v2Export().encode())))
    }

    @Test
    fun ifTheVersion2FileIsImportedItShouldGiveEverySectionUnchanged() {
        val expected = v2Export()
        val actual = Backup.decode(fixture("v2-export.json"))
        assertEquals(expected.exportedAt, actual.exportedAt)
        assertEquals(expected.appVersion, actual.appVersion)
        assertEquals(expected.settings, actual.settings)
        assertSameKeymap(expected.keymap!!, actual.keymap)
        assertEquals(expected.stars, actual.stars)
        assertEquals(expected.sessions, actual.sessions)
        assertEquals(expected.userScripts, actual.userScripts)
        assertEquals(expected.history, actual.history)
        assertEquals(BackupSection.entries, actual.sections)
        assertTrue(actual.unreadable.isEmpty())
        assertFalse(actual.newerVersion)
    }

    @Test
    fun ifTheVersion1FileIsImportedItShouldGiveItsUsableShortcutsAndWebStars() {
        val actual = Backup.decode(fixture("v1.json"))
        assertEquals(listOf(BackupSection.SHORTCUTS, BackupSection.STARS), actual.sections)
        assertSameKeymap(
            keymapOf(ShortcutAction.SHOW_SHORTCUTS to listOf(KeyBinding.ctrl(KeyEvent.KEYCODE_K)), ShortcutAction.CLOSE_TAB to emptyList()),
            actual.keymap,
        )
        assertEquals(listOf(Star("a", "A", "https://a.example", external = true), Star("c", "C", "http://c.example")), actual.stars)
        assertNull(actual.exportedAt)
    }

    @Test
    fun ifTheEdgeCaseFileIsImportedItShouldKeepOnlyWhatIsValid() {
        val actual = Backup.decode(fixture("v2-edge-cases.json"))
        assertTrue(actual.unreadable.isEmpty())
        assertNull(actual.exportedAt)
        assertEquals(AppSettings(fullscreen = false, termuxPlacement = TermuxPlacement.RIGHT), actual.settings)
        assertSameKeymap(keymapOf(ShortcutAction.SHOW_SHORTCUTS to listOf(KeyBinding.ctrl(KeyEvent.KEYCODE_K))), actual.keymap)
        assertEquals(listOf(Star("a", "A", "https://a.example")), actual.stars)

        val sessions = actual.sessions!!
        assertEquals(Session(null, listOf(TabState("https://a.example", "", TextZoom.LEVELS.last())), 0, 1), sessions.current)
        assertEquals(
            listOf(Session("Dup", listOf(TabState("https://new.example", "New")), 0, 3, TabDisplay.DEFAULT, listOf(TabGroup("g", "G")))),
            sessions.named,
        )

        assertEquals(listOf("Plain"), actual.userScripts!!.map { it.script.meta.name })
        assertEquals("// ==UserScript==\n// @name Plain\n// ==/UserScript==\n", actual.userScripts!!.single().script.source)
        assertEquals(listOf(Visit(4, "https://c.example", "", 20), Visit(1, "https://a.example", "A", 10)), actual.history)
    }

    @Test
    fun ifAVersion1FileIsMigratedItShouldBecomeVersion2WithTheSameSections() {
        val v1 = JSONObject(fixture("v1.json"))
        val migrated = BackupMigrations.migrate(v1, 1)
        assertEquals(2, migrated.getInt("version"))
        assertEquals(canonical(v1.getJSONObject("keymap")), canonical(migrated.getJSONObject("keymap")))
        assertEquals(canonical(v1.getJSONArray("stars")), canonical(migrated.getJSONArray("stars")))
        assertEquals(1, v1.getInt("version"))
    }

    @Test
    fun ifAnyReadableOlderVersionIsMigratedItShouldReachTheCurrentVersion() {
        // Bumping Backup.VERSION without adding its migration step fails here.
        for (version in BackupMigrations.readable) {
            val migrated = BackupMigrations.migrate(JSONObject().put("format", Backup.FORMAT).put("version", version), version)
            assertEquals(Backup.VERSION, migrated.getInt("version"))
        }
    }

    @Test
    fun ifANewerFileHasUnknownFieldsAndSectionsTheKnownOnesShouldStillImport() {
        val newer = JSONObject(fixture("v2-export.json")).put("version", Backup.VERSION + 1).put("bookmarks", JSONArray().put("x"))
        newer.getJSONArray("stars").getJSONObject(0).put("icon", "future")
        val actual = Backup.decode(newer.toString())
        assertTrue(actual.newerVersion)
        assertEquals(BackupSection.entries, actual.sections)
        assertEquals(v2Export().stars, actual.stars)
    }
}
