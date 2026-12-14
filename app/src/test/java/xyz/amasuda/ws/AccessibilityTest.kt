package xyz.amasuda.ws

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckPreset
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResult.AccessibilityCheckResultType
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityHierarchyCheckResult
import com.google.android.apps.common.testing.accessibility.framework.Parameters
import com.google.android.apps.common.testing.accessibility.framework.uielement.AccessibilityHierarchyAndroid
import com.google.android.apps.common.testing.accessibility.framework.utils.contrast.BitmapImage
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.util.Locale

/**
 * Runs Google's Accessibility Test Framework over MainActivity's screens on the JVM: touch target size,
 * text and image contrast (on a real rendering of the window), missing and duplicate labels, and the rest of the
 * latest preset. Each test fails with every problem found.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AccessibilityTest {
    @Test
    @Config(qualifiers = WIDE)
    fun ifTheWideWindowShowsHomeAndTabs_itShouldHaveNoAccessibilityErrors() {
        seedSession(TabDisplay.ICON_AND_TITLE)
        assertNoAccessibilityErrors(launch())
    }

    @Test
    @Config(qualifiers = "ja-$WIDE")
    fun ifTheDeviceIsJapanese_itShouldHaveNoAccessibilityErrors() {
        seedSession(TabDisplay.ICON_AND_TITLE)
        assertNoAccessibilityErrors(launch())
    }

    @Test
    @Config(qualifiers = WIDE)
    fun ifTabsShowTitlesOnly_itShouldHaveNoAccessibilityErrors() {
        seedSession(TabDisplay.TITLE)
        assertNoAccessibilityErrors(launch())
    }

    @Test
    @Config(qualifiers = WIDE)
    fun ifTabsShowAsAnIconRail_itShouldHaveNoAccessibilityErrors() {
        seedSession(TabDisplay.ICON)
        assertNoAccessibilityErrors(launch())
    }

    @Test
    @Config(qualifiers = COMPACT)
    fun ifThePhoneDrawerIsOpen_itShouldHaveNoAccessibilityErrors() {
        seedSession(TabDisplay.ICON_AND_TITLE)
        prefs().edit().putBoolean("sidebar_visible_compact", true).commit()
        assertNoAccessibilityErrors(launch())
    }

    @Test
    @Config(qualifiers = COMPACT)
    fun ifThePhoneShowsHome_itShouldHaveNoAccessibilityErrors() {
        assertNoAccessibilityErrors(launch())
    }

    @Test
    @Config(qualifiers = WIDE)
    fun ifTheTabSearchDialogIsOpen_itShouldHaveNoAccessibilityErrors() {
        seedSession(TabDisplay.ICON_AND_TITLE)
        val activity = launch()
        val ctrlShiftA = KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A, 0, KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON)
        activity.dispatchKeyEvent(ctrlShiftA)
        activity.dispatchKeyEvent(KeyEvent.changeAction(ctrlShiftA, KeyEvent.ACTION_UP))
        ShadowLooper.idleMainLooper()
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull("The tab search dialog did not open", dialog)
        assertNoAccessibilityErrors(dialog.window!!.decorView)
    }

    @Test
    @Config(qualifiers = WIDE)
    fun ifTheHistoryPageIsOpen_itShouldHaveNoAccessibilityErrors() {
        seedSession(TabDisplay.ICON_AND_TITLE)
        seedHistory()
        val activity = launch()
        press(activity, KeyEvent.KEYCODE_H, KeyEvent.META_CTRL_ON)
        val root = activity.window.decorView
        waitForText(root, "Kotlin examples")
        assertNoAccessibilityErrors(root)
    }

    @Test
    @Config(qualifiers = COMPACT)
    fun ifThePhoneShowsTheHistoryPage_itShouldHaveNoAccessibilityErrors() {
        seedHistory()
        val activity = launch()
        press(activity, KeyEvent.KEYCODE_H, KeyEvent.META_CTRL_ON)
        val root = activity.window.decorView
        waitForText(root, "Kotlin examples")
        assertNoAccessibilityErrors(root)
    }

    @Test
    @Config(qualifiers = WIDE)
    fun ifTheSettingsPageIsOpen_itShouldHaveNoAccessibilityErrors() {
        seedSession(TabDisplay.ICON_AND_TITLE)
        val activity = launch()
        press(activity, KeyEvent.KEYCODE_COMMA, KeyEvent.META_CTRL_ON)
        ShadowLooper.idleMainLooper()
        assertNoAccessibilityErrors(activity)
    }

    @Test
    @Config(qualifiers = "ja-$COMPACT")
    fun ifThePhoneShowsTheSettingsPageInJapanese_itShouldHaveNoAccessibilityErrors() {
        val activity = launch()
        press(activity, KeyEvent.KEYCODE_COMMA, KeyEvent.META_CTRL_ON)
        ShadowLooper.idleMainLooper()
        assertNoAccessibilityErrors(activity)
    }

    @Test
    @Config(qualifiers = WIDE)
    fun ifTheUserScriptsPageIsOpen_itShouldHaveNoAccessibilityErrors() {
        seedSession(TabDisplay.ICON_AND_TITLE)
        val activity = launch()
        activity.navigateTo(InternalPage.USER_SCRIPTS.url)
        assertTrue("The built-in Vim keys were not listed", showsTextStartingWith(activity.window.decorView, "ws Vim keys"))
        assertNoAccessibilityErrors(activity)
    }

    @Test
    @Config(qualifiers = WIDE)
    fun ifTheAddressBarSuggestsTabsAndHistory_itShouldHaveNoAccessibilityErrors() {
        seedSession(TabDisplay.ICON_AND_TITLE)
        seedHistory()
        val activity = launch()
        val address = findEditText(activity.window.decorView)!!
        address.requestFocus()
        address.setText("example")
        // The suggestions are looked up on a background thread, so wait for the list.
        val deadline = System.currentTimeMillis() + 10_000
        fun list(): View? = windowRoots().lastOrNull { it !== activity.window.decorView && it.isShown }
        while (list()?.let { showsText(it, "Kotlin examples") } != true && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
            ShadowLooper.idleMainLooper()
        }
        val root = list()
        assertNotNull("The suggestions were not shown", root)
        assertTrue("The open tab was not suggested", showsText(root!!, "Example"))
        assertTrue("The history page was not suggested", showsText(root, "Kotlin examples"))
        assertNoAccessibilityErrors(root)
    }

    /** The root views of every window shown, popups included; Robolectric has no public API for popups any more. */
    private fun windowRoots(): List<View> {
        val global = Class.forName("android.view.WindowManagerGlobal")
        val instance = global.getMethod("getInstance").invoke(null)
        val views = global.getDeclaredField("mViews").apply { isAccessible = true }.get(instance) as List<*>
        return views.filterIsInstance<View>()
    }

    /** Leaves visits from today and yesterday in the history file, one of them a page no tab has open. */
    private fun seedHistory() {
        val now = System.currentTimeMillis()
        val visits = listOf(
            Visit(4, "https://kotlinlang.org/docs/examples", "Kotlin examples", now),
            Visit(3, "https://github.com/pulls", "Pull requests", now - 30_000),
            Visit(2, "https://example.com", "", now - 60_000),
            Visit(1, "https://developer.android.com", "Android Developers", now - HistoryRetention.DAY_MS),
        )
        RuntimeEnvironment.getApplication().filesDir.resolve("history.json").writeText(BrowsingHistory.encode(visits))
    }

    private fun press(activity: Activity, keyCode: Int, meta: Int) {
        val down = KeyEvent(0, 0, KeyEvent.ACTION_DOWN, keyCode, 0, meta)
        activity.dispatchKeyEvent(down)
        activity.dispatchKeyEvent(KeyEvent.changeAction(down, KeyEvent.ACTION_UP))
    }

    /** The history is read on a background thread, so its rows appear a moment after the dialog. */
    private fun waitForText(root: View, text: String) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!showsText(root, text) && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
            ShadowLooper.idleMainLooper()
        }
        assertTrue("\"$text\" was not shown", showsText(root, text))
    }

    private fun findEditText(view: View): EditText? = when (view) {
        is EditText -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findEditText(view.getChildAt(it)) }
        else -> null
    }

    private fun showsText(view: View, text: String): Boolean = when (view) {
        is TextView -> view.text.toString() == text && view.isShown
        is ViewGroup -> (0 until view.childCount).any { showsText(view.getChildAt(it), text) }
        else -> false
    }

    private fun showsTextStartingWith(view: View, text: String): Boolean = when (view) {
        is TextView -> view.text.startsWith(text) && view.isShown
        is ViewGroup -> (0 until view.childCount).any { showsTextStartingWith(view.getChildAt(it), text) }
        else -> false
    }

    /** Types [url] into the address bar and presses Enter, as a user would. */
    private fun Activity.navigateTo(url: String) {
        val address = findEditText(window.decorView)!!
        address.requestFocus()
        address.setText(url)
        address.onEditorAction(EditorInfo.IME_ACTION_GO)
        ShadowLooper.idleMainLooper()
    }

    private fun prefs() = RuntimeEnvironment.getApplication().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Opens Home next to a pinned tab and an expanded and a collapsed group, so every kind of tab row is drawn. */
    private fun seedSession(display: TabDisplay) {
        val groups = listOf(
            TabGroup("g1", "Review", color = GroupColor.BLUE),
            TabGroup("g2", "Docs", collapsed = true, color = GroupColor.GREEN),
        )
        val tabs = listOf(
            TabState("https://github.com/notifications", "Notifications", pinned = true),
            TabState("", ""),
            TabState("https://github.com/pulls", "Pull requests", group = "g1"),
            TabState("https://github.dev", "github.dev", group = "g1"),
            TabState("https://developer.android.com", "Android Developers", group = "g2"),
            TabState("https://example.com", "Example"),
        )
        SessionStore(RuntimeEnvironment.getApplication()).saveCurrent(
            Session(name = null, tabs = tabs, activeIndex = 1, savedAt = 0, tabDisplay = display, groups = groups),
        )
    }

    private fun launch(): Activity {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper()
        return activity
    }

    private fun assertNoAccessibilityErrors(activity: Activity) = assertNoAccessibilityErrors(activity.window.decorView)

    private fun assertNoAccessibilityErrors(root: View) {
        val errors = accessibilityErrors(root)
        val report = errors.joinToString("\n") { result ->
            val element = result.element
            "${result.sourceCheckClass.simpleName}: ${result.getMessage(Locale.ENGLISH)}" +
                " [${element?.className} \"${element?.contentDescription ?: element?.text ?: ""}\" ${element?.boundsInScreen}]"
        }
        assertTrue("Accessibility errors:\n$report", errors.isEmpty())
    }

    internal companion object {
        const val WIDE = "w1280dp-h800dp-land-hdpi"
        const val COMPACT = "w400dp-h800dp-port-xxhdpi"

        /**
         * Every error and warning the latest ATF preset finds under [root], judging contrast on a real rendering of it.
         * Warnings count because ATF reports contrast and duplicate labels as warnings.
         */
        fun accessibilityErrors(root: View): List<AccessibilityHierarchyCheckResult> {
            val hierarchy = AccessibilityHierarchyAndroid.newBuilder(root).build()
            val parameters = Parameters().apply { putScreenCapture(BitmapImage(render(root))) }
            val dimmed = root.findViewById<View>(R.id.scrim)?.takeIf { it.isShown }?.let(::screenBounds)
            val tabList = root.findViewById<View>(R.id.tab_list)?.takeIf { it.isShown }?.let {
                val compact = root.resources.configuration.screenWidthDp < COMPACT_WIDTH_DP
                DenseArea(screenBounds(it), (if (compact) TAB_ROW_TOUCH_DP else TAB_ROW_POINTER_DP) * root.resources.displayMetrics.density)
            }
            return AccessibilityCheckPreset.getAccessibilityHierarchyChecksForPreset(AccessibilityCheckPreset.LATEST)
                .flatMap { it.runCheckOnHierarchy(hierarchy, null, parameters) }
                .filter { it.type == AccessibilityCheckResultType.ERROR || it.type == AccessibilityCheckResultType.WARNING }
                .filterNot { isIntended(it, dimmed, tabList) }
        }

        /** A part of the screen whose touch targets may be [minPx] instead of ATF's 48dp. */
        private class DenseArea(val bounds: Rect, val minPx: Float)

        /** The findings that follow from a design choice rather than a defect. */
        private fun isIntended(result: AccessibilityHierarchyCheckResult, dimmed: Rect?, tabList: DenseArea?): Boolean {
            val element = result.element ?: return false
            val check = result.sourceCheckClass.simpleName
            val bounds = element.boundsInScreen
            // The sidebar's width is fixed on purpose: the user drags it to the width they want, and its rows ellipsize.
            if (check == "TextSizeCheck" && element.resourceName == "xyz.amasuda.ws:id/sidebar") return true
            // The tab list is dense on purpose so many tabs fit: 40dp rows on phones, 32dp on wide windows (DeX, used
            // with a pointer), both well above WCAG 2.5.8's 24px minimum. Only its rows, × and group headers get the
            // smaller size; everything else is held to 48dp.
            if (check == "TouchTargetSizeCheck" && tabList != null &&
                tabList.bounds.contains(bounds.left, bounds.top, bounds.right, bounds.bottom) &&
                bounds.width >= tabList.minPx && bounds.height >= tabList.minPx
            ) {
                return true
            }
            // Behind the open phone drawer the page is dimmed on purpose and hidden from screen readers.
            if (dimmed == null || element.isImportantForAccessibility || check !in CONTRAST_CHECKS) return false
            return dimmed.contains(bounds.left, bounds.top, bounds.right, bounds.bottom)
        }

        private const val COMPACT_WIDTH_DP = 600
        private const val TAB_ROW_TOUCH_DP = 40
        private const val TAB_ROW_POINTER_DP = 32

        private val CONTRAST_CHECKS = setOf("TextContrastCheck", "ImageContrastCheck")

        private fun screenBounds(view: View): Rect {
            val location = IntArray(2).also { view.getLocationOnScreen(it) }
            return Rect(location[0], location[1], location[0] + view.width, location[1] + view.height)
        }

        /** Draws [root] where it sits on the screen, since ATF looks up elements by their screen bounds. */
        private fun render(root: View): Bitmap {
            val bounds = screenBounds(root)
            val bitmap = Bitmap.createBitmap(bounds.right, bounds.bottom, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).apply { translate(bounds.left.toFloat(), bounds.top.toFloat()) }.also(root::draw)
            return bitmap
        }
    }
}
