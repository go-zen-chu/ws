package xyz.amasuda.ws

import android.view.KeyEvent
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

/**
 * Regression guards for the backup file format, with the files in `testdata/backup`:
 * - `v<N>.json` is the golden file of format version N. Today's export must equal the current version's, and each
 *   is frozen by its hash in [FROZEN_FIXTURES], so changing what export writes forces a version bump.
 * - `v<N>-vocabulary.json` lists every enum value version N may hold, frozen the same way, so adding one (a new
 *   shortcut action, color …) also forces a version bump.
 * - each file in `invalid/` must be refused with exactly the listed problems.
 */
class BackupFormatTest {
    private companion object {
        /**
         * SHA-256 of each version's golden file. Never edit an entry: when export changes, bump [Backup.VERSION], add
         * `v<N>.json` and its hash here, and add the migration step from the previous version.
         */
        val FROZEN_FIXTURES = mapOf(
            2 to "6bd5dc9b271a252058eb32ecbf1864b14d0ad3f3fb55d6bd1377128ccaa60a96",
            3 to "83608732a86d8ba153fff264586fecf44227f7e1c6d290ef46f14860529dea36",
        )

        /** SHA-256 of each version's `v<N>-vocabulary.json`: every enum value the file may hold. Same rules as above. */
        val FROZEN_VOCABULARIES = mapOf(
            2 to "70c8788f69898fa73ef0e146af24ff576d4cfbf0f996a232a2289d1e8860e2e9",
            3 to "a2908d3a9bf643cfb41bf7c9189c449205988c377bee17261c9a41fe39524b82",
        )

        const val SCRIPT_SOURCE = "// ==UserScript==\n// @name S\n// ==/UserScript==\n"
    }

    private fun fixtureOrNull(name: String): String? = javaClass.getResource("/testdata/backup/$name")?.readText()?.replace("\r\n", "\n")

    private fun fixture(name: String): String = requireNotNull(fixtureOrNull(name)) { "missing fixture $name" }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    /** [json] with object keys sorted at every level, so two files compare by content rather than key order. */
    private fun canonical(json: Any?): String = when (json) {
        is JSONObject -> json.keys().asSequence().sorted().joinToString(",", "{", "}") { "${JSONObject.quote(it)}:${canonical(json.get(it))}" }
        is JSONArray -> List(json.length()) { canonical(json.get(it)) }.joinToString(",", "[", "]")
        is String -> JSONObject.quote(json)
        else -> json.toString()
    }

    private fun problemsOf(name: String): Set<Pair<String, BackupProblemKind>> {
        val e = assertThrows(name, BackupRejectedException::class.java) { Backup.decode(fixture("invalid/$name")) }
        return e.problems.map { it.path to it.kind }.toSet()
    }

    private fun script(source: String, enabled: Boolean = true, builtin: Boolean = false, sourceUrl: String = "",
                       requires: List<String> = emptyList(), resources: Map<String, ScriptResource> = emptyMap(),
                       hosts: Set<String> = emptySet(), installedAt: Long = 0, updatedAt: Long = 0) =
        UserScript(source, requires, resources, sourceUrl, enabled, hosts, installedAt, updatedAt, builtin)

    /** The models that `v3.json` holds. */
    private fun v3() = Backup(
        exportedAt = 1765600000000,
        appVersion = "0.1.151",
        settings = AppSettings(
            desktopMode = false, fullscreen = true, sidebarVisible = true, sidebarVisibleCompact = false, sidebarWidthDp = 300,
            historyRetention = HistoryRetention.FOREVER, termuxPlacement = TermuxPlacement.BOTTOM,
            barPosition = BarPosition.TOP,
        ),
        keymap = Keymap(
            mapOf(
                ShortcutAction.SHOW_SHORTCUTS to listOf(KeyBinding.ctrl(KeyEvent.KEYCODE_K)),
                ShortcutAction.CLOSE_TAB to emptyList(),
                ShortcutAction.OPEN_TERMUX to listOf(KeyBinding(KeyEvent.KEYCODE_T, KeyBinding.ALT or KeyBinding.META), KeyBinding(KeyEvent.KEYCODE_F1)),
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
    fun ifTodaysExportIsWrittenItShouldEqualTheCurrentVersionsGoldenFile() {
        // A failure means export changed: bump Backup.VERSION and add a new golden file (see FROZEN_FIXTURES).
        assertEquals(canonical(JSONObject(fixture("v${Backup.VERSION}.json"))), canonical(JSONObject(v3().encode())))
    }

    @Test
    fun ifTheCurrentGoldenFileIsImportedItShouldGiveEverySectionUnchanged() {
        val expected = v3()
        val actual = Backup.decode(fixture("v${Backup.VERSION}.json"))
        assertEquals(expected.exportedAt, actual.exportedAt)
        assertEquals(expected.appVersion, actual.appVersion)
        assertEquals(expected.settings, actual.settings)
        ShortcutAction.entries.forEach { assertEquals(it.name, expected.keymap!!.bindingsFor(it), actual.keymap!!.bindingsFor(it)) }
        assertEquals(expected.stars, actual.stars)
        assertEquals(expected.sessions, actual.sessions)
        assertEquals(expected.userScripts, actual.userScripts)
        assertEquals(expected.history, actual.history)
        assertEquals(BackupSection.entries, actual.sections)
    }

    @Test
    fun ifAGoldenFileWasEditedOrAVersionHasNoneTheFrozenHashesShouldFail() {
        assertEquals(
            "every readable version needs a frozen golden file",
            (BackupMigrations.OLDEST_READABLE..Backup.VERSION).toSet(), FROZEN_FIXTURES.keys,
        )
        FROZEN_FIXTURES.forEach { (version, hash) ->
            val text = fixture("v$version.json")
            assertEquals("v$version.json was edited; add a new version instead", hash, sha256(text))
            assertEquals(version, JSONObject(text).getInt("version"))
        }
        assertEquals("no golden file for a version this app cannot read", null, fixtureOrNull("v${Backup.VERSION + 1}.json"))
    }

    @Test
    fun ifAnEnumValueIsAddedOrRenamedTheVocabularyShouldForceAVersionBump() {
        // A new shortcut action, color, etc. is refused by older apps, so it needs a new version like any format change.
        assertEquals((BackupMigrations.OLDEST_READABLE..Backup.VERSION).toSet(), FROZEN_VOCABULARIES.keys)
        FROZEN_VOCABULARIES.forEach { (version, hash) ->
            assertEquals("v$version-vocabulary.json was edited; add a new version instead", hash, sha256(fixture("v$version-vocabulary.json")))
        }
        assertEquals(
            "enum values changed: bump Backup.VERSION and add v<N>-vocabulary.json",
            canonical(JSONObject(fixture("v${Backup.VERSION}-vocabulary.json"))),
            canonical(BackupVocabulary.toJson()),
        )
    }

    @Test
    fun ifTheVersionWasBumpedEveryOlderVersionShouldHaveAMigrationAndStillImport() {
        for (version in BackupMigrations.OLDEST_READABLE until Backup.VERSION) {
            assertTrue("no migration from v$version", BackupMigrations.hasStep(version))
            assertNotNull(Backup.decode(fixture("v$version.json")))
        }
    }

    @Test
    fun ifAVersion2FileIsImportedItShouldKeepItsSettingsAndLeaveTheBarPositionAlone() {
        val actual = Backup.decode(fixture("v2.json"))
        assertEquals(v3().settings!!.copy(barPosition = null), actual.settings)
    }

    @Test
    fun ifTheFileIsFromANewerVersionItShouldBeRefusedAsAWhole() {
        val e = assertThrows(BackupRejectedException::class.java) { Backup.decode(fixture("invalid/newer-version.json")) }
        assertEquals(listOf(BackupProblem("version", BackupProblemKind.NEWER_VERSION, "4")), e.problems)
    }

    @Test
    fun ifTheGoldenFileComesFromTheNextVersionItShouldBeRefused() {
        val next = JSONObject(fixture("v2.json")).put("version", Backup.VERSION + 1)
        val e = assertThrows(BackupRejectedException::class.java) { Backup.decode(next.toString()) }
        assertEquals(BackupProblemKind.NEWER_VERSION, e.problems.single().kind)
    }

    @Test
    fun ifTheFileIsNotABackupOrTooOldItShouldBeRefused() {
        assertEquals(setOf("" to BackupProblemKind.NOT_JSON), problemsOf("not-json.json"))
        assertEquals(setOf("format" to BackupProblemKind.NOT_BACKUP), problemsOf("not-backup.json"))
        assertEquals(setOf("version" to BackupProblemKind.UNSUPPORTED_VERSION), problemsOf("older-version.json"))
    }

    @Test
    fun ifFieldsHaveWrongTypesEachShouldBeReported() {
        assertEquals(
            setOf(
                "settings.fullscreen" to BackupProblemKind.WRONG_TYPE,
                "stars[0].external" to BackupProblemKind.WRONG_TYPE,
                "history[0].time" to BackupProblemKind.WRONG_TYPE,
                "sessions" to BackupProblemKind.WRONG_TYPE,
            ),
            problemsOf("wrong-types.json"),
        )
    }

    @Test
    fun ifRequiredFieldsAreMissingEachShouldBeReported() {
        assertEquals(
            setOf(
                "exportedAt" to BackupProblemKind.MISSING,
                "stars[0].url" to BackupProblemKind.MISSING,
                "sessions.named[0].name" to BackupProblemKind.MISSING,
                "history[0].id" to BackupProblemKind.MISSING,
            ),
            problemsOf("missing-fields.json"),
        )
    }

    @Test
    fun ifEnumValuesAreUnknownEachShouldBeReported() {
        assertEquals(
            setOf(
                "settings.historyRetention" to BackupProblemKind.UNKNOWN_VALUE,
                "settings.barPosition" to BackupProblemKind.UNKNOWN_VALUE,
                "keymap.FUTURE_ACTION" to BackupProblemKind.UNKNOWN_VALUE,
                "sessions.current.tabDisplay" to BackupProblemKind.UNKNOWN_VALUE,
                "sessions.current.groups[0].color" to BackupProblemKind.UNKNOWN_VALUE,
            ),
            problemsOf("unknown-enum.json"),
        )
    }

    @Test
    fun ifFieldsOrSectionsAreUnknownEachShouldBeReported() {
        assertEquals(
            setOf(
                "passwords" to BackupProblemKind.UNKNOWN_FIELD,
                "stars[0].icon" to BackupProblemKind.UNKNOWN_FIELD,
                "sessions.pinned" to BackupProblemKind.UNKNOWN_FIELD,
                "sessions.current.tabs[0].favicon" to BackupProblemKind.UNKNOWN_FIELD,
                "userScripts[0].script.extra" to BackupProblemKind.UNKNOWN_FIELD,
            ),
            problemsOf("unknown-field.json"),
        )
    }

    @Test
    fun ifNumbersAreOutOfRangeEachShouldBeReported() {
        assertEquals(
            setOf(
                "settings.sidebarWidth" to BackupProblemKind.OUT_OF_RANGE,
                "sessions.current.tabs[0].textZoom" to BackupProblemKind.OUT_OF_RANGE,
                "sessions.current.active" to BackupProblemKind.OUT_OF_RANGE,
            ),
            problemsOf("out-of-range.json"),
        )
    }

    @Test
    fun ifAddressesAreNotWebPagesEachShouldBeReported() {
        assertEquals(
            setOf(
                "stars[0].url" to BackupProblemKind.NOT_WEB_URL,
                "sessions.current.tabs[0].url" to BackupProblemKind.NOT_WEB_URL,
                "history[0].url" to BackupProblemKind.NOT_WEB_URL,
            ),
            problemsOf("not-web-url.json"),
        )
    }

    @Test
    fun ifItemsAreDuplicatedEachRepeatShouldBeReported() {
        assertEquals(
            setOf(
                "stars[1]" to BackupProblemKind.DUPLICATE,
                "sessions.named[1]" to BackupProblemKind.DUPLICATE,
                "userScripts[1]" to BackupProblemKind.DUPLICATE,
                "history[1]" to BackupProblemKind.DUPLICATE,
            ),
            problemsOf("duplicates.json"),
        )
    }

    @Test
    fun ifKeysCannotBeShortcutsEachShouldBeReported() {
        assertEquals(
            setOf(
                "keymap.SHOW_SHORTCUTS[0]" to BackupProblemKind.INVALID_KEY,
                "keymap.SHOW_SHORTCUTS[1]" to BackupProblemKind.INVALID_KEY,
                "keymap.SHOW_SHORTCUTS[2]" to BackupProblemKind.INVALID_KEY,
                "keymap.SHOW_SHORTCUTS[3]" to BackupProblemKind.WRONG_TYPE,
            ),
            problemsOf("bad-keys.json"),
        )
    }

    @Test
    fun ifAScriptHasNoMetadataBlockItShouldBeReported() {
        assertEquals(setOf("userScripts[0].script.source" to BackupProblemKind.NOT_A_USER_SCRIPT), problemsOf("not-a-script.json"))
    }

    @Test
    fun ifAListIsOverItsLimitItShouldBeReported() {
        assertEquals(setOf("stars" to BackupProblemKind.TOO_MANY), problemsOf("oversized.json"))
    }

    @Test
    fun ifOneSectionIsInvalidNothingShouldBeImported() {
        val file = JSONObject(fixture("v2.json"))
        file.getJSONArray("history").getJSONObject(0).put("time", "late")
        assertThrows(BackupRejectedException::class.java) { Backup.decode(file.toString()) }
    }

    @Test
    fun ifAMinimalFileIsGivenItShouldImportWithNoSections() {
        val minimal = JSONObject().put("format", Backup.FORMAT).put("version", Backup.VERSION).put("exportedAt", 1).put("appVersion", "t")
        assertEquals(emptyList<BackupSection>(), Backup.decode(minimal.toString()).sections)
        val withScript = JSONObject(minimal.toString()).put(
            "userScripts",
            JSONArray().put(ScriptDto.from(ScriptBackup(script(SCRIPT_SOURCE))).toJson()),
        )
        assertEquals(listOf(BackupSection.USER_SCRIPTS), Backup.decode(withScript.toString()).sections)
    }
}
