package xyz.amasuda.ws

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BuiltinScriptsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val v1 = userScriptSource("namespace ws", "version 1", name = "Vim", body = "one();")
    private val v2 = userScriptSource("namespace ws", "version 2", name = "Vim", body = "two();")
    private val id = UserScriptMeta.parse(v1).id

    private fun store() = UserScriptStore(folder.root)

    private fun builtins(store: UserScriptStore, source: String) = BuiltinScripts(store, listOf(source)) { 5L }

    @Test
    fun ifTheScriptIsNotInstalledItShouldBeInstalledTurnedOnAndMarkedBuiltin() {
        val store = store()
        builtins(store, v1).sync()
        val script = store().find(id)!!
        assertTrue(script.enabled && script.builtin)
        assertEquals(v1, script.source)
    }

    @Test
    fun ifTheAppShipsADifferentCopyItShouldReplaceTheInstalledOneKeepingOnOffAndValues() {
        val store = store()
        builtins(store, v1).sync()
        store.setEnabled(id, false)
        store.setValue(id, "disabledSites", """["a.test"]""")
        builtins(store, v2).sync()
        val script = store.find(id)!!
        assertEquals(v2, script.source)
        assertFalse(script.enabled)
        assertEquals("""["a.test"]""", store.getValue(id, "disabledSites"))
    }

    @Test
    fun ifTheUserInstalledTheirOwnCopyItShouldBeLeftAloneUntilReset() {
        val store = store()
        builtins(store, v1).sync()
        val mine = userScriptSource("namespace ws", "version 9", name = "Vim", body = "mine();")
        store.install(UserScript(mine, sourceUrl = "https://me.test/vim.user.js"))
        val builtins = builtins(store, v2)
        builtins.sync()
        assertEquals(mine, store.find(id)!!.source)
        assertFalse(store.find(id)!!.builtin)

        builtins.reset(id)
        assertEquals(v2, store.find(id)!!.source)
        assertTrue(store.find(id)!!.builtin)
    }

    @Test
    fun ifAnIdIsNotShippedWithTheAppItShouldNotBeBundledOrReset() {
        val store = store()
        val builtins = builtins(store, v1)
        val other = UserScriptMeta.parse(userScriptSource(name = "Other")).id
        assertTrue(builtins.isBundled(id))
        assertFalse(builtins.isBundled(other))
        builtins.reset(other)
        assertNull(store.find(other))
    }
}
