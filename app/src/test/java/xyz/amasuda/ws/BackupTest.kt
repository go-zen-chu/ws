package xyz.amasuda.ws

import android.view.KeyEvent
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class BackupTest {
    private val ctrlK = KeyBinding.ctrl(KeyEvent.KEYCODE_K)

    private fun backupJson(version: Int = 2, sections: String = "") =
        """{"format":"ws-settings","version":$version${if (sections.isEmpty()) "" else ",$sections"}}"""

    private fun script(name: String, updatedAt: Long = 0, enabled: Boolean = true, builtin: Boolean = false, hosts: Set<String> = emptySet()) =
        UserScript(
            "// ==UserScript==\n// @name $name\n// @version $updatedAt\n// ==/UserScript==\n",
            enabled = enabled,
            approvedHosts = hosts,
            installedAt = updatedAt,
            updatedAt = updatedAt,
            builtin = builtin,
        )

    private fun session(name: String?, savedAt: Long, vararg urls: String) =
        Session(name, urls.map { TabState(it, it) }, 0, savedAt)

    private fun visit(id: Long, url: String, time: Long) = Visit(id, url, url, time)

    private fun fullBackup() = Backup(
        exportedAt = 1_700_000_000_000,
        appVersion = "0.1.150",
        settings = AppSettings(desktopMode = false, sidebarWidthDp = 300, historyRetention = HistoryRetention.FOREVER, termuxPlacement = TermuxPlacement.BOTTOM),
        keymap = Keymap.DEFAULT.assign(ShortcutAction.SHOW_SHORTCUTS, ctrlK).clear(ShortcutAction.CLOSE_TAB),
        stars = listOf(Star("a", "A", "https://a.example", external = true)),
        sessions = SessionsBackup(
            Session(null, listOf(TabState("https://x.example", "X", 125, pinned = true, group = "g")), 0, 5, TabDisplay.ICON, listOf(TabGroup("g", "G", color = GroupColor.BLUE))),
            listOf(session("Work", 4, "https://w.example")),
        ),
        userScripts = listOf(ScriptBackup(script("Vim keys", builtin = true, enabled = false), mapOf("disabledSites" to """["a.example"]"""))),
        history = listOf(visit(2, "https://b.example", 20), visit(1, "https://a.example", 10)),
    )

    @Test
    fun ifEverySectionIsExportedItShouldImportUnchanged() {
        val original = fullBackup()
        val decoded = Backup.decode(original.encode())
        assertEquals(original.exportedAt, decoded.exportedAt)
        assertEquals(original.appVersion, decoded.appVersion)
        assertEquals(original.settings, decoded.settings)
        assertEquals(original.keymap!!.encode(), decoded.keymap!!.encode())
        assertEquals(original.stars, decoded.stars)
        assertEquals(original.sessions, decoded.sessions)
        assertEquals(original.userScripts, decoded.userScripts)
        assertEquals(original.history, decoded.history)
        assertEquals(BackupSection.entries, decoded.sections)
        assertTrue(decoded.unreadable.isEmpty())
        assertFalse(decoded.newerVersion)
    }

    @Test
    fun ifOnlySomeSectionsArePickedTheFileShouldHoldOnlyThose() {
        val o = JSONObject(fullBackup().only(setOf(BackupSection.STARS, BackupSection.HISTORY)).encode())
        assertTrue(o.has("stars") && o.has("history"))
        assertFalse(o.has("sessions") || o.has("keymap") || o.has("settings") || o.has("userScripts"))
        assertEquals(listOf(BackupSection.STARS, BackupSection.HISTORY), Backup.decode(o.toString()).sections)
    }

    @Test
    fun ifABackupIsReadItShouldCountEachSection() {
        val b = fullBackup()
        assertEquals(4, b.count(BackupSection.SETTINGS))
        assertEquals(2, b.count(BackupSection.SHORTCUTS))
        assertEquals(1, b.count(BackupSection.STARS))
        assertEquals(2, b.count(BackupSection.SESSIONS))
        assertEquals(1, b.count(BackupSection.USER_SCRIPTS))
        assertEquals(2, b.count(BackupSection.HISTORY))
        assertNull(Backup().count(BackupSection.HISTORY))
    }

    @Test
    fun ifAVersion1FileIsGivenItsShortcutsAndStarsShouldImport() {
        val v1 = """{"format":"ws-settings","version":1,"keymap":{"SHOW_SHORTCUTS":["${ctrlK.encode()}"]},"stars":[{"id":"a","name":"A","url":"https://a.example"}]}"""
        val decoded = Backup.decode(v1)
        assertEquals(listOf(BackupSection.SHORTCUTS, BackupSection.STARS), decoded.sections)
        assertEquals(listOf(ctrlK), decoded.keymap!!.bindingsFor(ShortcutAction.SHOW_SHORTCUTS))
        assertNull(decoded.exportedAt)
    }

    @Test
    fun ifANewerFileIsGivenUnknownSectionsShouldBeSkipped() {
        val decoded = Backup.decode(backupJson(version = 9, sections = """"stars":[],"passwords":{"x":1}"""))
        assertTrue(decoded.newerVersion)
        assertEquals(listOf(BackupSection.STARS), decoded.sections)
    }

    @Test
    fun ifAnotherFileIsGivenItShouldBeRejected() {
        listOf("not json", "[]", """{"stars":[]}""", backupJson(version = 0), """{"format":"ws-settings","version":"2"}""").forEach {
            assertThrows(it, IllegalArgumentException::class.java) { Backup.decode(it) }
        }
    }

    @Test
    fun ifASectionIsBrokenTheOthersShouldStillImport() {
        val decoded = Backup.decode(backupJson(sections = """"stars":{"no":"array"},"keymap":[1],"history":[{"id":1,"url":"https://a.example","time":5}]"""))
        assertEquals(setOf(BackupSection.STARS, BackupSection.SHORTCUTS), decoded.unreadable)
        assertEquals(listOf(BackupSection.HISTORY), decoded.sections)
    }

    @Test
    fun ifKeysWithoutModifiersAreGivenTheyShouldBeDropped() {
        val plainK = KeyBinding(KeyEvent.KEYCODE_K).encode()
        val decoded = Backup.decode(backupJson(sections = """"keymap":{"SHOW_SHORTCUTS":["$plainK","${ctrlK.encode()}"]}"""))
        assertEquals(listOf(ctrlK), decoded.keymap!!.bindingsFor(ShortcutAction.SHOW_SHORTCUTS))
        assertEquals(ShortcutAction.NEW_TAB.defaults, decoded.keymap!!.bindingsFor(ShortcutAction.NEW_TAB))
    }

    @Test
    fun ifItemsAreNotWebPagesTheyShouldBeDropped() {
        val decoded = Backup.decode(
            backupJson(
                sections = """
                "stars":[{"id":"a","name":"A","url":"https://a.example"},{"id":"b","name":"B","url":"javascript:alert(1)"}],
                "history":[{"id":1,"url":"file:///etc/hosts","time":1},{"id":2,"url":"https://a.example","time":2}],
                "sessions":{"current":null,"named":[{"name":"S","active":5,"savedAt":1,"tabs":[{"url":""},{"url":"content://x"},{"url":"https://a.example"}]}]}
                """.trimIndent(),
            ),
        )
        assertEquals(listOf("a"), decoded.stars!!.map { it.id })
        assertEquals(listOf("https://a.example"), decoded.history!!.map { it.url })
        val s = decoded.sessions!!.named.single()
        assertEquals(listOf("", "https://a.example"), s.tabs.map { it.url })
        assertEquals(1, s.activeIndex)
    }

    @Test
    fun ifSettingsHaveWrongTypesOrUnknownValuesTheyShouldBeLeftOut() {
        val s = SettingsDto.fromJson(JSONObject("""{"desktopMode":"yes","fullscreen":true,"sidebarWidth":5000,"historyRetention":"DECADE","termuxPlacement":"BOTTOM"}""")).toModel()
        assertEquals(AppSettings(fullscreen = true, termuxPlacement = TermuxPlacement.BOTTOM), s)
        assertEquals(2, s.count)
    }

    @Test
    fun ifTheOpenSessionWasUnnamedItShouldImportUnderTheGivenName() {
        val sessions = SessionsBackup(session(null, 9, "https://a.example"), listOf(session("Work", 1, "https://w.example")))
        assertEquals(listOf("Work", "Imported"), sessions.toImport("Imported").map { it.name })
        assertEquals(1, SessionsBackup(session(null, 9, ""), sessions.named).count)
        assertEquals(1, SessionsBackup(session("Work", 9, "https://a.example"), sessions.named).count)
    }

    @Test
    fun ifStarsAreMergedOnlyNewOnesShouldBeAdded() {
        val local = listOf(Star("a", "A", "https://a.example"), Star("b", "B", "https://b.example"))
        val imported = listOf(Star("a", "A2", "https://a2.example"), Star("c", "C", "https://b.example"), Star("d", "D", "https://d.example"))
        assertEquals(listOf("a", "b", "d"), BackupMerge.stars(local, imported, ImportMode.MERGE).map { it.id })
        assertEquals(imported, BackupMerge.stars(local, imported, ImportMode.REPLACE))
    }

    @Test
    fun ifSessionsAreMergedTheNewerOfTheSameNameShouldWin() {
        val local = listOf(session("A", 5, "https://local.example"), session("B", 1))
        val imported = listOf(session("A", 3, "https://old.example"), session("B", 7, "https://new.example"), session("C", 2))
        val merged = BackupMerge.sessions(local, imported, ImportMode.MERGE)
        assertEquals(listOf("B" to 7L, "A" to 5L, "C" to 2L), merged.map { it.name to it.savedAt })
        assertEquals(listOf("B", "A", "C"), BackupMerge.sessions(local, imported, ImportMode.REPLACE).map { it.name })
        assertEquals(3L, BackupMerge.sessions(local, imported, ImportMode.REPLACE).first { it.name == "A" }.savedAt)
    }

    @Test
    fun ifUserScriptsAreMergedTheNewerCodeAndTheFilesStateShouldWin() {
        val local = listOf(
            ScriptBackup(script("A", updatedAt = 5, hosts = setOf("x.example")), mapOf("k" to "1", "mine" to "true")),
            ScriptBackup(script("Mine", updatedAt = 1)),
        )
        val imported = listOf(
            ScriptBackup(script("A", updatedAt = 9, enabled = false, hosts = setOf("y.example")), mapOf("k" to "2")),
            ScriptBackup(script("New", updatedAt = 1)),
        )
        val plan = BackupMerge.userScripts(local, imported, ImportMode.MERGE)
        val a = plan.write.first { it.script.meta.name == "A" }
        assertEquals(9L, a.script.updatedAt)
        assertFalse(a.script.enabled)
        assertEquals(setOf("x.example", "y.example"), a.script.approvedHosts)
        assertEquals(mapOf("k" to "2", "mine" to "true"), a.values)
        assertEquals(listOf("A", "New"), plan.write.map { it.script.meta.name })
        assertTrue(plan.delete.isEmpty())
    }

    @Test
    fun ifUserScriptsAreReplacedOthersShouldBeDeletedExceptBuiltIns() {
        val vim = script("Vim", updatedAt = 50, builtin = true)
        val local = listOf(ScriptBackup(script("Mine")), ScriptBackup(vim, mapOf("a" to "1")))
        val imported = listOf(ScriptBackup(script("Vim", updatedAt = 1, enabled = false, builtin = true), mapOf("b" to "2")))
        val plan = BackupMerge.userScripts(local, imported, ImportMode.REPLACE)
        val written = plan.write.single()
        assertEquals(vim.source, written.script.source)
        assertFalse(written.script.enabled)
        assertEquals(mapOf("b" to "2"), written.values)
        assertEquals(listOf(script("Mine").id), plan.delete)
    }

    @Test
    fun ifABuiltInScriptTheAppDoesNotShipIsImportedItShouldBeSkipped() {
        val plan = BackupMerge.userScripts(emptyList(), listOf(ScriptBackup(script("Gone", builtin = true))), ImportMode.MERGE)
        assertTrue(plan.write.isEmpty())
    }

    @Test
    fun ifHistoryIsMergedDuplicatesShouldBeSkippedAndIdsStayUnique() {
        val local = listOf(visit(2, "https://b.example", 20), visit(1, "https://a.example", 10))
        val imported = listOf(visit(1, "https://c.example", 30), visit(2, "https://a.example", 10), visit(3, "https://d.example", 5))
        val merged = BrowsingHistory.merge(local, imported)
        assertEquals(listOf("https://c.example", "https://b.example", "https://a.example", "https://d.example"), merged.map { it.url })
        assertEquals(merged.size, merged.map { it.id }.toSet().size)
        assertEquals(listOf(2L, 1L), merged.filter { it.url in setOf("https://a.example", "https://b.example") }.map { it.id })
    }

    @Test
    fun ifAStreamIsLongerThanTheLimitItShouldNotBeRead() {
        val bytes = ByteArray(100) { it.toByte() }
        assertArrayEquals(bytes, Backup.readAtMost(ByteArrayInputStream(bytes), 100))
        assertNull(Backup.readAtMost(ByteArrayInputStream(bytes), 99))
    }
}
