package xyz.amasuda.ws

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Checks the user scripts shipped in `assets/userscripts` (unit tests run in the module directory). */
class BundledScriptTest {
    private val vimKeys = UserScript(File("src/main/assets/userscripts/vim-keys.user.js").readText(), builtin = true)

    @Test
    fun ifTheVimKeysScriptIsReadItShouldRunEarlyOnWebPagesButNotOnGithubDev() {
        val meta = vimKeys.meta
        assertEquals(RunAt.DOCUMENT_START, meta.runAt)
        assertTrue(meta.runsOn("https://github.com/go-zen-chu/ws"))
        assertTrue(meta.runsOn("http://example.com/"))
        assertFalse(meta.runsOn("https://github.dev/go-zen-chu/ws"))
        assertFalse(meta.runsOn("https://fluffy-space-1234.github.dev/"))
    }

    @Test
    fun ifTheVimKeysScriptIsReadItShouldGetTheWsApisItUses() {
        val meta = vimKeys.meta
        assertTrue(meta.allows(GmApi.WS_MODE) && meta.allows(GmApi.WS_RUN))
        assertFalse(meta.allows(GmApi.XHR))
    }

    @Test
    fun ifTheVimKeysScriptRunsTabCommandsTheyShouldAllBeRunnable() {
        val used = Regex("run\\('([A-Z_]+)'\\)").findAll(vimKeys.source).map { it.groupValues[1] }.toSet()
        assertEquals(UserScriptBridge.RUNNABLE.map { it.name }.toSet(), used)
    }
}
