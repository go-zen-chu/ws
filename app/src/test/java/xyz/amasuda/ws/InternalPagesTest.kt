package xyz.amasuda.ws

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InternalPagesTest {
    @Test
    fun ifAPageAddressIsGiven_itShouldNameThePageInAnyCaseWithOrWithoutATrailingSlash() {
        assertEquals(InternalPage.SETTINGS, InternalPage.of("wsapp://settings"))
        assertEquals(InternalPage.HISTORY, InternalPage.of(" WSAPP://History/ "))
        assertEquals(InternalPage.USER_SCRIPTS, InternalPage.of(InternalPage.USER_SCRIPTS.url))
    }

    @Test
    fun ifAnotherAddressIsGiven_itShouldNameNoPage() {
        assertNull(InternalPage.of("wsapp://nope"))
        assertNull(InternalPage.of("https://settings"))
        assertNull(InternalPage.of("ws://settings"))
        assertNull(InternalPage.of("about:blank"))
        assertNull(InternalPage.of(""))
    }

    @Test
    fun ifAnyAddressInTheAppSpaceIsGiven_itShouldBeInternalSoNoWebViewLoadsIt() {
        assertTrue(InternalPage.isInternal("wsapp://settings"))
        assertTrue(InternalPage.isInternal("WsApp://unknown/page"))
        assertFalse(InternalPage.isInternal("about:blank"))
        assertFalse(InternalPage.isInternal("https://example.com/wsapp://settings"))
    }

    @Test
    fun ifAddressBarInputNamesAPage_itShouldResolveToThatPage() {
        assertEquals(InternalPage.HISTORY, UrlInput.resolve("wsapp://history")?.let { InternalPage.of(it) })
    }

    @Test
    fun ifThePageIsAlreadyOpen_itShouldSwitchToItsTab() {
        val urls = listOf("https://github.com", "", InternalPage.HISTORY.url)
        assertEquals(PageTarget.Switch(2), InternalPages.target(InternalPage.HISTORY, urls, activeIndex = 1, activeIsHome = true))
    }

    @Test
    fun ifHomeIsShownAndThePageIsNotOpen_itShouldOpenInTheHomeTab() {
        val urls = listOf("https://github.com", "")
        assertEquals(PageTarget.Current, InternalPages.target(InternalPage.SETTINGS, urls, activeIndex = 1, activeIsHome = true))
    }

    @Test
    fun ifAWebPageIsShownAndThePageIsNotOpen_itShouldOpenANewTab() {
        val urls = listOf("https://github.com", InternalPage.HISTORY.url)
        assertEquals(PageTarget.NewTab, InternalPages.target(InternalPage.SETTINGS, urls, activeIndex = 0, activeIsHome = false))
        assertEquals(PageTarget.NewTab, InternalPages.target(InternalPage.SETTINGS, emptyList(), activeIndex = -1, activeIsHome = false))
    }

    @Test
    fun ifARestoredTabHasAPageAddress_itShouldShowThatPageRatherThanHome() {
        val tab = BrowserTab(InternalPage.SETTINGS.url)
        assertEquals(InternalPage.SETTINGS, tab.page)
        assertFalse(tab.isHome)
    }
}
