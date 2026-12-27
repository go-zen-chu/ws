package xyz.amasuda.ws

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.Patterns
import android.util.TypedValue
import android.view.ContextMenu
import android.view.DragEvent
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.Menu
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.PopupWindow
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedDispatcher
import java.io.File
import java.net.URISyntaxException
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.RejectedExecutionException
import kotlin.math.abs

class MainActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var starStore: StarStore
    private lateinit var sessionStore: SessionStore
    private lateinit var keymapStore: KeymapStore
    private lateinit var faviconStore: FaviconStore
    private lateinit var snapshotIo: ExecutorService
    private lateinit var snapshotStore: PageSnapshotStore
    private lateinit var keymap: Keymap
    private lateinit var userScriptStore: UserScriptStore
    private lateinit var builtinScripts: BuiltinScripts
    private lateinit var userScriptInstaller: UserScriptInstaller
    private lateinit var keyboardWatcher: KeyboardWatcher
    private lateinit var httpFetcher: HttpFetcher
    private lateinit var historyIo: ScheduledExecutorService
    private lateinit var historyStore: HistoryStore
    private lateinit var widgetPageStore: WidgetPageStore
    private lateinit var widgetSnapshotStore: WidgetSnapshotStore
    private val digestCapture = DigestCapture(PageExtractors.DEFAULT)

    /** Runs the delayed widget captures; each tab's are posted with the tab as the token so a new load replaces them. */
    private val widgetHandler = Handler(Looper.getMainLooper())

    /** Network and file work for user scripts (installing, GM_xmlhttpRequest). */
    private val io: ExecutorService = Executors.newFixedThreadPool(IO_THREADS)
    private val appVersion by lazy { packageInfo().versionName.orEmpty() }

    private val tabs = mutableListOf<BrowserTab>()
    private var activeIndex = -1
    private val activeTab: BrowserTab? get() = tabs.getOrNull(activeIndex)
    private val closedTabs = ArrayDeque<TabState>()
    private var tabDisplay = TabDisplay.DEFAULT
    private var groups = listOf<TabGroup>()

    /** What each child of [tabList] shows: a group header or a tab. */
    private var renderedRows = listOf<TabRow>()

    /** The tab, or the id of the group, being moved by a long-press drag. */
    private var dragTab: BrowserTab? = null
    private var dragGroup: String? = null

    /** Name of the session being worked on; null until the tabs are saved as a session. */
    private var sessionName: String? = null

    /** The session being worked on is an autosave, so it expires if left unused (see [Session.pruneAutosaves]). */
    private var sessionAutosave = false
    private var restoring = false
    private var desktopMode = true
    private var fullscreen = true
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private val defaultUserAgent by lazy { WebSettings.getDefaultUserAgent(this) }

    private lateinit var tabList: LinearLayout

    /** Holds the "New tab" row after the last tab; outside [tabList] so its children stay one per rendered row. */
    private lateinit var tabListEnd: FrameLayout
    private lateinit var tabScroll: ScrollView
    private lateinit var dropIndicator: View
    private lateinit var dropLabel: TextView
    private lateinit var tabHeader: LinearLayout
    private lateinit var tabHeaderLabel: View
    private lateinit var starButton: ImageView
    private lateinit var fullscreenButton: ImageView
    private lateinit var address: EditText

    /** The address bar's suggestions, shown under it while typing; [selectedSuggestion] is what Enter picks. */
    private var omnibox: PopupWindow? = null
    private lateinit var omniboxList: LinearLayout
    private var suggestions = listOf<Suggestion>()
    private var selectedSuggestion = 0
    private lateinit var progress: ProgressBar

    /** The window's rows: [toolbar] and [progress] move above or below [body] (see [BarPosition]). */
    private lateinit var root: LinearLayout
    private lateinit var toolbar: View
    private lateinit var body: View
    private lateinit var sidebar: View
    private lateinit var sidebarHandle: View
    private lateinit var sidebarHandleLine: View
    private lateinit var sidebarGrip: View
    private lateinit var sidebarWidthLabel: TextView
    private lateinit var scrim: View
    private lateinit var content: View
    private lateinit var webArea: FrameLayout
    private lateinit var home: View
    private lateinit var homeList: LinearLayout

    /** Where the app's own pages ([InternalPage]) are drawn, over the web area like Home. */
    private lateinit var pageScroll: ScrollView
    private lateinit var pageList: LinearLayout

    /** The Settings page's shortcut heading, which "Keyboard shortcuts" scrolls to. */
    private var shortcutsHeading: View? = null
    private lateinit var pullIndicator: TextView
    private lateinit var modeIndicator: LinearLayout
    private lateinit var modeDot: View
    private lateinit var modeText: TextView
    private lateinit var pullGesture: PullGesture
    private lateinit var pinchDetector: ScaleGestureDetector
    private val pinchSteps = PinchSteps()
    private var pinching = false
    private var textZoomToast: Toast? = null

    /** When the user last pressed a mouse button or touched a page; pages can only open tabs right after. */
    private var lastPointerPress = 0L

    /** When the user last pressed a key; link hints can only open tabs right after. */
    private var lastKeyPress = 0L

    /** The sections picked for the export in progress, while the system file picker is open. */
    private var exportSections: Set<BackupSection> = BackupSection.entries.toSet()

    /** Tooltips that show the current shortcut, refreshed when the keymap changes. */
    private val shortcutHints = mutableListOf<() -> Unit>()

    /** Toolbar buttons hidden on phone-sized windows, where back is a gesture and the rest is in the menu. */
    private val wideOnly = mutableListOf<View>()

    /** Phone-sized window: the sidebar overlays the page like a drawer and starts hidden. */
    private val compact: Boolean get() = resources.configuration.screenWidthDp < COMPACT_WIDTH_DP

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        starStore = StarStore(this)
        sessionStore = SessionStore(this)
        keymapStore = KeymapStore(this)
        faviconStore = FaviconStore(this)
        snapshotIo = Executors.newSingleThreadExecutor()
        snapshotStore = PageSnapshotStore(this, snapshotIo)
        historyIo = Executors.newSingleThreadScheduledExecutor()
        historyStore = HistoryStore(File(filesDir, HISTORY_FILE), historyIo, System::currentTimeMillis, historyRetention())
        widgetPageStore = WidgetPageStore(prefs)
        widgetSnapshotStore = PageWidgets.snapshotStore(this)
        keymap = keymapStore.load()
        val webViewUserAgent = defaultUserAgent
        httpFetcher = UrlConnectionFetcher(WebViewCookieJar()) { userAgent() ?: webViewUserAgent }
        userScriptStore = UserScriptStore(File(filesDir, USER_SCRIPT_DIR))
        userScriptInstaller = UserScriptInstaller(httpFetcher)
        builtinScripts = BuiltinScripts(userScriptStore, bundledUserScripts())
        builtinScripts.sync()
        desktopMode = prefs.getBoolean(KEY_DESKTOP, true)
        fullscreen = prefs.getBoolean(KEY_FULLSCREEN, true)
        keyboardWatcher = KeyboardWatcher(this, ::onKeyboardChanged)

        WebView.setWebContentsDebuggingEnabled((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0)
        CookieManager.getInstance().setAcceptCookie(true)

        setContentView(buildLayout())
        applyFullscreen()
        applyWindowSize()
        restoreSession(sessionStore.loadCurrent())
        sessionStore.pruneAutosaves(System.currentTimeMillis(), open = sessionName)
        keyboardWatcher.start()
        if (savedInstanceState == null) handleIntent(intent)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
                goBackOrLeave()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Moving between the phone screen and DeX arrives here instead of recreating the activity.
        applyWindowSize()
        applyFullscreen()
        keyboardWatcher.refresh()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Before Android 11 the immersive flags are cleared whenever a dialog or the keyboard takes focus.
        if (hasFocus && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) applyFullscreen()
    }

    override fun onStart() {
        super.onStart()
        historyStore.prune()
        tabs.forEach { it.webView?.onResume() }
    }

    override fun onStop() {
        persist()
        saveSnapshot()
        activeTab?.let { captureWidget(it) }
        CookieManager.getInstance().flush()
        historyStore.flush()
        tabs.forEach { it.webView?.onPause() }
        super.onStop()
    }

    override fun onDestroy() {
        keyboardWatcher.stop()
        widgetHandler.removeCallbacksAndMessages(null)
        tabs.forEach { destroyWebView(it) }
        io.shutdownNow()
        snapshotIo.shutdown()
        historyIo.shutdown()
        super.onDestroy()
    }

    // Only used before Android 13; newer versions go through the OnBackInvokedCallback in onCreate.
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        goBackOrLeave()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQUEST_INSTALL_SCRIPT) {
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) readUserScriptFile(uri)
            return
        }
        if (requestCode == REQUEST_EXPORT_SETTINGS || requestCode == REQUEST_IMPORT_SETTINGS) {
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) {
                if (requestCode == REQUEST_EXPORT_SETTINGS) writeBackup(uri, exportSections) else readBackup(uri)
            }
            return
        }
        if (requestCode != REQUEST_FILE) return super.onActivityResult(requestCode, resultCode, data)
        val uris = if (resultCode != RESULT_OK) null else data?.clipData?.let { clip ->
            Array(clip.itemCount) { clip.getItemAt(it).uri }
        } ?: WebChromeClient.FileChooserParams.parseResult(resultCode, data)
        fileCallback?.onReceiveValue(uris)
        fileCallback = null
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            lastKeyPress = SystemClock.uptimeMillis()
            activeTab?.let { uncover(it) }
            val binding = KeyBinding.of(event)
            val action = keymap.actionFor(binding)
            if (action != null) {
                perform(action)
                return true
            }
            if (forwardToPage(event)) return true
        }
        return super.dispatchKeyEvent(event)
    }

    /**
     * Plain keys are the Vim keys script's commands, but the page only sees keys while the WebView has focus.
     * When the focus is elsewhere (a toolbar button, nothing at all) and not in a text field, hand a printable
     * key to the page, as long as its script is in visual mode (so nothing happens when the script is off).
     */
    private fun forwardToPage(event: KeyEvent): Boolean {
        if (event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) return false
        if (!event.isPrintingKey || event.keyCode == KeyEvent.KEYCODE_SPACE) return false
        val tab = activeTab ?: return false
        val wv = tab.webView ?: return false
        val focus = currentFocus
        if (tab.inputMode != InputMode.VISUAL || focus === wv || focus is EditText || wv.visibility != View.VISIBLE) return false
        wv.requestFocus()
        return wv.dispatchKeyEvent(event)
    }

    /**
     * Shows the active page's input mode and how to switch, bottom right, while a hardware keyboard is attached
     * (the modes only matter for keys); hidden on the home screen.
     */
    private fun updateModeIndicator() {
        val tab = activeTab
        val mode = tab?.inputMode
        if (!keyboardWatcher.connected || tab == null || tab.isHome || mode == null) {
            modeIndicator.visibility = View.GONE
            return
        }
        val style = ModeStyle.of(mode)
        val label = getString(style.name)
        modeText.text = SpannableString("$label  ${getString(style.help)}").apply {
            setSpan(StyleSpan(Typeface.BOLD), 0, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(style.label), 0, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(Palette.MUTED), label.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        (modeDot.background as GradientDrawable).setColor(style.dot)
        (modeIndicator.background as GradientDrawable).setStroke(dp(1), style.border)
        modeIndicator.visibility = View.VISIBLE
    }

    /** Grows the mode display out of the bottom-right corner when a keyboard is plugged in, and folds it away when unplugged. */
    private fun onKeyboardChanged(connected: Boolean) {
        val view = modeIndicator
        view.animate().cancel()
        view.scaleX = 1f
        view.alpha = MODE_INDICATOR_ALPHA
        if (connected) {
            updateModeIndicator()
            if (view.visibility != View.VISIBLE) return
            view.scaleX = MODE_INDICATOR_FOLDED_SCALE
            view.alpha = 0f
            view.animate().scaleX(1f).alpha(MODE_INDICATOR_ALPHA).setDuration(MODE_INDICATOR_ANIM_MS).start()
        } else if (view.visibility == View.VISIBLE) {
            view.animate().scaleX(MODE_INDICATOR_FOLDED_SCALE).alpha(0f).setDuration(MODE_INDICATOR_ANIM_MS).withEndAction {
                view.scaleX = 1f
                view.alpha = MODE_INDICATOR_ALPHA
                updateModeIndicator()
            }.start()
        }
    }

    /**
     * Asks the page's scripts for link hints with a `ws:command` event (the Vim keys script listens for it), for
     * the keyboard shortcuts that work even outside the page. A script that handles it cancels the event.
     */
    private fun showLinkHints(newTab: Boolean) {
        val wv = activeTab?.webView ?: return
        wv.requestFocus()
        val command = if (newTab) "hints-new-tab" else "hints"
        wv.evaluateJavascript("!window.dispatchEvent(new CustomEvent('ws:command',{detail:'$command',cancelable:true}))") { handled ->
            if (handled != "true") toast(getString(R.string.no_link_hints))
        }
    }

    /** The user scripts that come with the app, from `assets/userscripts`. */
    private fun bundledUserScripts(): List<String> =
        assets.list(BUILTIN_SCRIPT_DIR).orEmpty().filter { it.endsWith(".user.js") }.sorted()
            .map { name -> assets.open("$BUILTIN_SCRIPT_DIR/$name").bufferedReader().use { it.readText() } }

    // ---- Layout ---------------------------------------------------------------------------

    private fun buildLayout(): View {
        tabHeaderLabel = sectionLabel(getString(R.string.section_tabs)).apply { setPadding(dp(10), 0, 0, 0) }
        tabHeader = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(tabHeaderLabel, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(
                iconButton(R.drawable.ic_search, getString(R.string.search_tabs), ShortcutAction.SEARCH_TABS) { searchTabsDialog() },
            )
        }
        tabList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), 0, dp(4), dp(12))
        }
        // Shows where a dragged tab will land: a line between rows, or a box around the tab or group it joins,
        // with a label saying what the drop does to its group.
        dropIndicator = View(this).apply { visibility = View.GONE }
        dropLabel = TextView(this).apply {
            visibility = View.GONE
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(8), dp(2), dp(8), dp(2))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Palette.ACCENT)
            }
        }
        tabScroll = ScrollView(this).apply {
            id = R.id.tab_list
            isVerticalScrollBarEnabled = false
            tabListEnd = FrameLayout(context)
            addView(FrameLayout(context).apply {
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(tabList, MATCH_PARENT, WRAP_CONTENT)
                    addView(tabListEnd, MATCH_PARENT, WRAP_CONTENT)
                }, MATCH_PARENT, WRAP_CONTENT)
                addView(dropIndicator, FrameLayout.LayoutParams(MATCH_PARENT, dp(2)))
                addView(dropLabel, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.END or Gravity.TOP).apply {
                    marginEnd = dp(8)
                })
            })
            setOnDragListener(TabDragListener(HoldDrag(ViewConfiguration.get(context).scaledTouchSlop.toFloat())))
        }

        address = EditText(this).apply {
            setSingleLine()
            textSize = 14f
            setTextColor(Palette.TEXT)
            setHintTextColor(Palette.MUTED)
            hint = withShortcut(getString(R.string.address_hint), ShortcutAction.FOCUS_ADDRESS)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            setSelectAllOnFocus(true)
            // A full-height touch target, with the pill drawn smaller inside it.
            minHeight = dp(TOUCH_TARGET_DP)
            val pill = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Palette.INPUT)
            }
            background = InsetDrawable(pill, 0, dp(ADDRESS_INSET_DP), 0, dp(ADDRESS_INSET_DP))
            setPadding(dp(14), dp(6), dp(14), dp(6))
            setOnEditorActionListener { _, actionId, event ->
                val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
                if (actionId == EditorInfo.IME_ACTION_GO || enter) {
                    val picked = suggestions.getOrNull(selectedSuggestion)?.takeIf { omnibox?.isShowing == true }
                    if (picked != null) pickSuggestion(picked) else navigate(text.toString())
                    true
                } else {
                    false
                }
            }
            setOnKeyListener { _, keyCode, event -> suggestionKey(keyCode, event) }
            setOnFocusChangeListener { _, focused -> if (!focused) hideSuggestions() }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

                // Only typing shows suggestions; the bar is filled with the page's URL while it has no focus.
                override fun afterTextChanged(s: Editable?) {
                    if (hasFocus()) updateSuggestions()
                }
            })
        }
        omniboxList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Palette.BG)
            setPadding(dp(4), dp(2), dp(4), dp(2))
            addView(iconButton(R.drawable.ic_menu, getString(R.string.sidebar), ShortcutAction.TOGGLE_SIDEBAR) { toggleSidebar() })
            addView(
                iconButton(R.drawable.ic_back, getString(R.string.back), ShortcutAction.BACK) { goBack() }
                    .also { onHold(it) { anchor -> historyMenu(anchor, back = true) }; wideOnly += it },
            )
            addView(
                iconButton(R.drawable.ic_forward, getString(R.string.forward), ShortcutAction.FORWARD) { goForward() }
                    .also { onHold(it) { anchor -> historyMenu(anchor, back = false) }; wideOnly += it },
            )
            addView(iconButton(R.drawable.ic_refresh, getString(R.string.reload), ShortcutAction.RELOAD) { reload() })
            addView(address, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(iconButton(R.drawable.ic_star_border, getString(R.string.stars_menu), ShortcutAction.SHOW_STARS) { showStarMenu(it) }.also { starButton = it })
            addView(
                iconButton(R.drawable.ic_fullscreen, getString(R.string.fullscreen), ShortcutAction.TOGGLE_FULLSCREEN) { setFullscreen(!fullscreen) }
                    .also { fullscreenButton = it; wideOnly += it },
            )
            addView(iconButton(R.drawable.ic_terminal, "Termux", ShortcutAction.OPEN_TERMUX) { openTermux() })
            addView(iconButton(R.drawable.ic_more, getString(R.string.menu)) { showMenu(it) })
        }

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }

        sidebarHandleLine = View(this)
        sidebarGrip = View(this).apply {
            background = GradientDrawable().apply { cornerRadius = dp(2).toFloat() }
        }
        // Drag the right edge to resize; the strip around the edge (see SidebarEdge) is the touch target, the line
        // and the grip are what show. It sits over both the sidebar and the page, so it is a sibling of the sidebar.
        sidebarHandle = FrameLayout(this).apply {
            contentDescription = getString(R.string.sidebar_width)
            tooltipText = getString(R.string.sidebar_width_hint)
            pointerIcon = PointerIcon.getSystemIcon(context, PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW)
            // Above the sidebar's elevation, which would otherwise draw over it and take its touches.
            elevation = dp(SIDEBAR_ELEVATION_DP + 1).toFloat()
            addView(sidebarHandleLine, FrameLayout.LayoutParams(dp(1), MATCH_PARENT, Gravity.START))
            addView(sidebarGrip, FrameLayout.LayoutParams(dp(SIDEBAR_GRIP_WIDTH_DP), dp(SIDEBAR_GRIP_HEIGHT_DP), Gravity.START or Gravity.CENTER_VERTICAL).apply {
                marginStart = dp(SidebarEdge.INSIDE_DP / 2) - dp(SIDEBAR_GRIP_WIDTH_DP) / 2
            })
            val resizer = SidebarResizer()
            setOnTouchListener(resizer)
            setOnHoverListener { _, e -> resizer.hover(e) }
        }
        sidebarWidthLabel = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = dp(4).toFloat()
                setColor(Palette.ACCENT)
            }
            elevation = dp(2).toFloat()
            visibility = View.GONE
        }
        sidebar = FrameLayout(this).apply {
            id = R.id.sidebar
            setBackgroundColor(Palette.PANEL)
            elevation = dp(SIDEBAR_ELEVATION_DP).toFloat()
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(tabHeader, MATCH_PARENT, WRAP_CONTENT)
                addView(tabScroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            }, MATCH_PARENT, MATCH_PARENT)
            addView(sidebarWidthLabel, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL).apply {
                marginEnd = dp(SidebarEdge.INSIDE_DP)
            })
        }
        showSidebarResize(SidebarResizeLook.IDLE)
        // Compact only: dims the page behind the drawer; tapping it closes the drawer.
        scrim = View(this).apply {
            id = R.id.scrim
            setBackgroundColor(0x80000000.toInt())
            visibility = View.GONE
            contentDescription = getString(R.string.hide_sidebar)
            setOnClickListener { setSidebarVisible(false) }
        }

        webArea = FrameLayout(this)
        homeList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(32), dp(24), dp(32), dp(24))
        }
        home = ScrollView(this).apply {
            setBackgroundColor(Palette.BG)
            addView(homeList)
        }
        pageList = MaxWidthLayout(this, dp(PAGE_MAX_WIDTH_DP)).apply { orientation = LinearLayout.VERTICAL }
        pageScroll = ScrollView(this).apply {
            setBackgroundColor(Palette.BG)
            visibility = View.GONE
            addView(FrameLayout(context).apply {
                addView(pageList, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
            })
        }
        pullIndicator = TextView(this).apply {
            text = "⟳"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(Palette.TEXT)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Palette.INPUT)
            }
            elevation = dp(4).toFloat()
            visibility = View.GONE
        }
        modeDot = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL }
        }
        modeText = TextView(this).apply {
            textSize = 11f
            setTextColor(Palette.TEXT)
            maxLines = 1
        }
        modeIndicator = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(MODE_INDICATOR_HEIGHT_DP)
            setPadding(dp(9), 0, dp(10), 0)
            background = GradientDrawable().apply {
                cornerRadius = dp(MODE_INDICATOR_HEIGHT_DP).toFloat() / 2
                setColor(MODE_INDICATOR_BG)
            }
            addView(modeDot, LinearLayout.LayoutParams(dp(MODE_DOT_DP), dp(MODE_DOT_DP)).apply { marginEnd = dp(8) })
            addView(modeText)
            alpha = MODE_INDICATOR_ALPHA
            // Fold into and grow out of the bottom-right corner.
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                v.pivotX = v.width.toFloat()
                v.pivotY = v.height / 2f
            }
            // Not clickable, so taps and clicks go through to the page underneath.
            isClickable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            visibility = View.GONE
        }
        pullGesture = PullGesture(
            triggerPx = dp(PULL_TRIGGER_DP).toFloat(),
            slopPx = ViewConfiguration.get(this).scaledTouchSlop.toFloat(),
        )
        pinchDetector = ScaleGestureDetector(this, PinchListener()).apply { isQuickScaleEnabled = false }
        content = FrameLayout(this).apply {
            addView(webArea, MATCH_PARENT, MATCH_PARENT)
            addView(home, MATCH_PARENT, MATCH_PARENT)
            addView(pageScroll, MATCH_PARENT, MATCH_PARENT)
            addView(
                pullIndicator,
                FrameLayout.LayoutParams(dp(PULL_INDICATOR_DP), dp(PULL_INDICATOR_DP), Gravity.TOP or Gravity.CENTER_HORIZONTAL),
            )
            addView(modeIndicator, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
                setMargins(dp(8), dp(8), dp(8), dp(8))
            })
        }
        // The sidebar sits on top of the content; on wide windows the content is inset next to it.
        body = FrameLayout(this).apply {
            addView(content, MATCH_PARENT, MATCH_PARENT)
            addView(scrim, MATCH_PARENT, MATCH_PARENT)
            addView(sidebar, FrameLayout.LayoutParams(dp(SidebarWidth.DEFAULT_DP), MATCH_PARENT, Gravity.START))
            addView(sidebarHandle, FrameLayout.LayoutParams(0, MATCH_PARENT, Gravity.START))
        }

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
            addView(body, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        toolbar.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        progress.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(3))
        placeBar(barPosition())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Draw edge-to-edge on every version and pad for system bars and the keyboard ourselves.
            @Suppress("DEPRECATION") // Edge-to-edge is already the default from Android 15.
            window.setDecorFitsSystemWindows(false)
            root.setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime(),
                )
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                WindowInsets.CONSUMED
            }
        }
        return root
    }

    /** A 48dp button showing a vector [icon]; its label (with the shortcut) is the tooltip and what screen readers say. */
    private fun iconButton(
        icon: Int,
        hint: String,
        action: ShortcutAction? = null,
        onClick: (View) -> Unit,
    ) = ImageView(this).apply {
        setImageResource(icon)
        scaleType = ImageView.ScaleType.CENTER
        minimumWidth = dp(TOUCH_TARGET_DP)
        minimumHeight = dp(TOUCH_TARGET_DP)
        val update = {
            val text = withShortcut(hint, action)
            contentDescription = text
            tooltipText = text
        }
        update()
        shortcutHints += update
        background = rippleBackground()
        setOnClickListener { onClick(it) }
    }

    /** Runs [action] on a long-press with touch, or a right-click with a mouse on DeX. */
    private fun onHold(view: View, action: (View) -> Unit) {
        view.setOnLongClickListener { action(it); true }
        view.setOnContextClickListener { action(it); true }
    }

    private fun withShortcut(label: String, action: ShortcutAction?): String =
        action?.let { keymap.label(it) }?.let { "$label ($it)" } ?: label

    private fun refreshShortcutHints() {
        address.hint = withShortcut(getString(R.string.address_hint), ShortcutAction.FOCUS_ADDRESS)
        shortcutHints.forEach { it() }
        renderTabs()
    }

    private fun rippleBackground(): Drawable? {
        val value = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackground, value, true)
        return getDrawable(value.resourceId)
    }

    private fun sectionLabel(text: String) = TextView(this).apply {
        this.text = text
        textSize = 12f
        letterSpacing = 0.08f
        setTextColor(Palette.MUTED)
        setPadding(dp(10), dp(16), dp(10), dp(4))
        isAccessibilityHeading = true
    }

    /**
     * A tappable row of a title and an optional subtitle, with an optional [icon] at its start. [titleColor] dims rows
     * that are not the main results, and [description] replaces what a screen reader says for the row.
     */
    private fun listRow(
        title: String,
        subtitle: String?,
        onClick: () -> Unit,
        onLongClick: (() -> Unit)? = null,
        highlighted: Boolean = false,
        icon: View? = null,
        titleColor: Int = Palette.TEXT,
        description: String? = null,
    ): View = LinearLayout(this).apply {
        orientation = if (icon == null) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(TOUCH_TARGET_DP)
        setPadding(dp(10), dp(7), dp(10), dp(7))
        background = if (highlighted) ColorDrawable(Palette.SELECTED) else rippleBackground()
        val text = if (icon == null) this else LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        if (icon != null) {
            icon.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(icon)
            addView(text, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
        }
        text.addView(TextView(context).apply {
            this.text = title
            textSize = 14f
            setTextColor(titleColor)
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        })
        if (subtitle != null) {
            text.addView(TextView(context).apply {
                this.text = subtitle
                textSize = 11f
                setTextColor(Palette.MUTED)
                setSingleLine()
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        if (description != null) contentDescription = description
        setOnClickListener { onClick() }
        if (onLongClick != null) {
            // Long-press on touch, right-click with a mouse on DeX.
            setOnLongClickListener { onLongClick(); true }
            setOnContextClickListener { onLongClick(); true }
        }
    }

    private fun renderTabs() {
        tabList.removeAllViews()
        renderedRows = TabGroups.rows(tabs.map { it.slot() }, groups)
        renderedRows.forEach { row ->
            when (row) {
                is TabRow.Header -> groups.firstOrNull { it.id == row.group }?.let { tabList.addView(groupHeader(it, row)) }
                    ?: tabList.addView(View(this))
                is TabRow.Tab -> tabList.addView(swipeToClose(tabRow(tabs[row.index], row.index), tabs[row.index]))
            }
        }
        tabListEnd.removeAllViews()
        tabListEnd.addView(newTabRow())
        // While a tab or group is dragged the list follows the finger instead of the active tab.
        if (dragTab != null || dragGroup != null) return
        tabScroll.post { tabList.getChildAt(TabGroups.rowShowing(renderedRows, activeIndex))?.let { scrollTabIntoView(it) } }
    }

    private fun rowOf(index: Int): View? =
        tabList.getChildAt(renderedRows.indexOfFirst { it is TabRow.Tab && it.index == index })

    private fun tabRow(tab: BrowserTab, index: Int): View {
        val home = getString(R.string.home)
        val iconOnly = tabDisplay == TabDisplay.ICON
        val selected = index == activeIndex
        val showIcon = tab.pinned || tabDisplay != TabDisplay.TITLE
        // Rows have no close button: tabs close by swiping left, Ctrl+W, the tab menu or the screen reader's "Close tab" action.
        val lastPinned = tab.pinned && tabs.getOrNull(index + 1)?.pinned != true
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (iconOnly) Gravity.CENTER else Gravity.CENTER_VERTICAL
            minimumHeight = dp(tabRowDp())
            setPadding(dp(if (iconOnly) 0 else 8), 0, dp(if (iconOnly) 0 else 8), 0)
            val base = GradientDrawable().apply {
                cornerRadius = dp(4).toFloat()
                setColor(if (selected) Palette.SELECTED else Palette.PANEL)
            }
            background = groups.firstOrNull { it.id == tab.group }?.color?.let { groupAccent(base, it) } ?: base
            alpha = if (tab === dragTab) DRAGGED_TAB_ALPHA else 1f
            contentDescription = tab.label(home)
            tooltipText = tab.details(home)
            accessibilityDelegate = closeTabAction(tab)
            if (showIcon) addView(tabIcon(tab))
            if (!iconOnly) {
                addView(TextView(context).apply {
                    text = tab.label(home)
                    textSize = 13f
                    setSingleLine()
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(if (selected) Palette.TEXT else Palette.MUTED)
                    if (showIcon) setPadding(dp(8), 0, 0, 0)
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }
            setOnClickListener { selectTab(tabs.indexOf(tab)) }
            setOnLongClickListener { startTabDrag(it, tab) }
            setOnContextClickListener { tabMenu(it, tab); true }
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                // Grouped tabs are indented under their header; a gap separates the pinned tabs from the rest.
                if (tab.group != null && !iconOnly) marginStart = dp(GROUP_INDENT_DP)
                bottomMargin = dp(if (lastPinned) PINNED_GAP_DP else 1)
            }
        }
    }

    /**
     * The row after the last tab that opens a new tab (the list's only + button; Ctrl+T does the same). It looks like
     * a tab row but cannot be dragged or swiped; a tab dropped on it lands at the end of the list.
     */
    private fun newTabRow(): View {
        val iconOnly = tabDisplay == TabDisplay.ICON
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (iconOnly) Gravity.CENTER else Gravity.CENTER_VERTICAL
            minimumHeight = dp(tabRowDp())
            setPadding(dp(if (iconOnly) 0 else 8), 0, dp(if (iconOnly) 0 else 8), 0)
            background = rippleBackground()
            contentDescription = withShortcut(getString(R.string.new_tab), ShortcutAction.NEW_TAB)
            tooltipText = contentDescription
            addView(TextView(context).apply {
                text = "+"
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(Palette.MUTED)
                minWidth = dp(TAB_ICON_DP)
                minHeight = dp(TAB_ICON_DP)
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            if (!iconOnly) {
                addView(TextView(context).apply {
                    text = getString(R.string.new_tab)
                    textSize = 13f
                    setSingleLine()
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(Palette.MUTED)
                    setPadding(dp(8), 0, 0, 0)
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }
            setOnClickListener {
                closeSidebarIfCompact()
                newTab()
            }
        }
    }

    /** Offers screen readers a "Close tab" action on a tab row, since swiping and × are not reachable that way. */
    private fun closeTabAction(tab: BrowserTab) = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction(R.id.action_close_tab, getString(R.string.action_close_tab)))
        }

        override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
            if (action != R.id.action_close_tab) return super.performAccessibilityAction(host, action, args)
            closeTab(tabs.indexOf(tab))
            return true
        }
    }

    /**
     * Lets a tab row be swiped left to close its tab: the row follows the finger or mouse over a red trash,
     * which lights up (with a tick) once releasing closes the tab; released earlier, the row springs back.
     * Pinned tabs, which have no ×, are not swiped away.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun swipeToClose(row: View, tab: BrowserTab): View {
        if (tab.pinned) return row
        val trash = FrameLayout(this).apply {
            visibility = View.INVISIBLE
            alpha = TAB_SWIPE_IDLE_ALPHA
            background = GradientDrawable().apply {
                cornerRadius = dp(4).toFloat()
                setColor(TAB_SWIPE_RED)
            }
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_trash) },
                FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL).apply {
                    marginEnd = dp(TAB_SWIPE_TRASH_MARGIN_DP)
                })
        }
        val container = FrameLayout(this).apply {
            layoutParams = row.layoutParams
            addView(trash, MATCH_PARENT, MATCH_PARENT)
            addView(row, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        val gesture = TabSwipe(
            ViewConfiguration.get(this).scaledTouchSlop.toFloat(),
            dp(TAB_SWIPE_TRASH_MARGIN_DP * 2 + TAB_SWIPE_TRASH_DP).toFloat(),
        )
        row.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    gesture.down(e.rawX, e.rawY, v.width.toFloat())
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    // A long-press has picked the tab up to move it.
                    if (dragTab != null) gesture.cancel()
                    val wasSwiping = gesture.swiping
                    val wasArmed = gesture.armed
                    gesture.move(e.rawX, e.rawY)
                    if (!gesture.swiping) return@setOnTouchListener false
                    if (!wasSwiping) {
                        // From here the swipe owns the touch: no list scroll, no tap, no long-press.
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        v.cancelLongPress()
                        v.onTouchEvent(MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL })
                        trash.visibility = View.VISIBLE
                    }
                    v.translationX = gesture.offset
                    if (gesture.armed != wasArmed) {
                        trash.alpha = if (gesture.armed) 1f else TAB_SWIPE_IDLE_ALPHA
                        if (gesture.armed) v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val wasSwiping = gesture.swiping
                    val close = if (e.actionMasked == MotionEvent.ACTION_UP) gesture.up() else false.also { gesture.cancel() }
                    when {
                        close -> slideOutAndClose(container, v, tab)
                        wasSwiping -> v.animate().translationX(0f).setDuration(TAB_SWIPE_ANIM_MS)
                            .withEndAction { trash.visibility = View.INVISIBLE }
                    }
                    wasSwiping
                }
                else -> false
            }
        }
        return container
    }

    /** Slides a swiped row out, folds its space away, then closes the tab like ×. */
    private fun slideOutAndClose(container: View, row: View, tab: BrowserTab) {
        row.isEnabled = false
        row.animate().translationX(-row.width.toFloat()).setDuration(TAB_SWIPE_ANIM_MS).withEndAction {
            val height = container.height
            ValueAnimator.ofInt(height, 0).apply {
                duration = TAB_SWIPE_ANIM_MS
                addUpdateListener {
                    container.layoutParams = container.layoutParams.apply { this.height = it.animatedValue as Int }
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) = closeTab(tabs.indexOf(tab))
                })
                start()
            }
        }
    }

    /**
     * A group's header: tap to fold or unfold it, long-press and drag to move the group, long-press and release
     * (or right-click) for the group menu.
     */
    private fun groupHeader(group: TabGroup, row: TabRow.Header): View {
        val iconOnly = tabDisplay == TabDisplay.ICON
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (iconOnly) Gravity.CENTER else Gravity.CENTER_VERTICAL
            // The whole header toggles the group, so its height is the chevron's touch target.
            minimumHeight = dp(tabRowDp())
            setPadding(dp(if (iconOnly) 0 else 4), 0, dp(if (iconOnly) 0 else 8), 0)
            val chevron = dp(if (iconOnly) GROUP_CHEVRON_RAIL_DP else GROUP_CHEVRON_DP)
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_chevron)
                imageTintList = ColorStateList.valueOf(Palette.TEXT)
                rotation = if (group.collapsed) -90f else 0f
            }, LinearLayout.LayoutParams(chevron, chevron))
            group.color?.let { addView(groupColorDot(it), LinearLayout.LayoutParams(dp(GROUP_DOT_DP), dp(GROUP_DOT_DP)).apply { marginStart = dp(if (iconOnly) 2 else 6); marginEnd = dp(if (iconOnly) 2 else 6) }) }
            addView(TextView(context).apply {
                text = if (iconOnly) group.name.take(1) else group.name
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Palette.TEXT)
                setSingleLine()
                ellipsize = TextUtils.TruncateAt.END
            }, if (iconOnly) LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT) else LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            // The name takes the remaining width, so a long name is cut short and the count stays visible.
            if (!iconOnly) addView(groupCountBadge(row.size), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(6) })
            contentDescription = "${group.name} · ${tabCount(row.size)}"
            tooltipText = "${group.name} · ${tabCount(row.size)}"
            // A collapsed group hides the shown tab's row, so its header stands in for it.
            val holdsShownTab = group.collapsed && activeIndex in row.firstIndex until row.firstIndex + row.size
            background = if (holdsShownTab) {
                GradientDrawable().apply {
                    cornerRadius = dp(4).toFloat()
                    setColor(Palette.SELECTED)
                }
            } else {
                rippleBackground()
            }
            setOnClickListener { setGroupCollapsed(group.id, !group.collapsed) }
            alpha = if (group.id == dragGroup) DRAGGED_TAB_ALPHA else 1f
            setOnLongClickListener { startGroupDrag(it, group.id) }
            setOnContextClickListener { groupMenu(it, group.id); true }
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(if (compact) 4 else 2) }
        }
    }

    /** The mark of a group's color on its header. */
    private fun groupColorDot(color: GroupColor): View = View(this).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color.argb)
        }
    }

    /** A tab's [base] background with a thin bar of its group's color along the start edge. */
    private fun groupAccent(base: Drawable, color: GroupColor): Drawable =
        LayerDrawable(arrayOf(base, GradientDrawable().apply { setColor(color.argb) })).apply {
            setLayerGravity(1, Gravity.START or Gravity.FILL_VERTICAL)
            setLayerWidth(1, dp(GROUP_ACCENT_DP))
            setLayerInsetTop(1, dp(4))
            setLayerInsetBottom(1, dp(4))
        }

    /** The number of tabs in a group, in a circle (a pill once it has more digits) at the header's right end. */
    private fun groupCountBadge(count: Int): View = TextView(this).apply {
        text = count.toString()
        textSize = 10f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setTextColor(Palette.TEXT)
        minWidth = dp(GROUP_BADGE_DP)
        minHeight = dp(GROUP_BADGE_DP)
        setPadding(dp(4), 0, dp(4), 0)
        background = GradientDrawable().apply {
            cornerRadius = dp(GROUP_BADGE_DP).toFloat()
            setColor(Palette.INPUT)
        }
    }

    private fun scrollTabIntoView(row: View) {
        val top = tabScroll.scrollY
        val bottom = top + tabScroll.height
        when {
            row.top < top -> tabScroll.smoothScrollTo(0, row.top - dp(TAB_SCROLL_MARGIN_DP))
            row.bottom > bottom -> tabScroll.smoothScrollTo(0, row.bottom - tabScroll.height + dp(TAB_SCROLL_MARGIN_DP))
        }
    }

    /** Fits the tab list's header to the display: a row with a label, or stacked buttons on the icon rail. */
    private fun applyTabHeader() {
        val iconOnly = tabDisplay == TabDisplay.ICON
        tabHeader.orientation = if (iconOnly) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        tabHeaderLabel.visibility = if (iconOnly) View.GONE else View.VISIBLE
        sidebarHandle.visibility = if (iconOnly || sidebar.visibility != View.VISIBLE) View.GONE else View.VISIBLE
        // The rail is exactly one touch target wide, so its rows take the full width.
        tabList.setPadding(dp(if (iconOnly) 0 else 4), 0, dp(if (iconOnly) 0 else 4), 0)
        tabListEnd.setPadding(dp(if (iconOnly) 0 else 4), 0, dp(if (iconOnly) 0 else 4), dp(12))
    }

    /** The tab's favicon, or a letter badge until the page has sent one. */
    private fun tabIcon(tab: BrowserTab): View {
        tab.page?.let { return rowIcon(it.iconRes) }
        return siteIcon(tab.url, tab.title, tab.favicon.shown(tab.url, faviconStore))
    }

    /** A page's favicon, or its site's first letter (⌂ for no page) until the site has sent one. */
    private fun siteIcon(url: String, title: String, icon: Bitmap? = faviconStore.load(url)): View {
        if (icon != null) {
            return ImageView(this).apply {
                setImageBitmap(icon)
                layoutParams = LinearLayout.LayoutParams(dp(TAB_ICON_DP), dp(TAB_ICON_DP))
            }
        }
        // The letter may grow with the font scale, so the badge only has a minimum size.
        return TextView(this).apply {
            text = if (url.isBlank()) "⌂" else Favicons.fallbackLetter(url, title)
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Palette.TEXT)
            background = GradientDrawable().apply {
                cornerRadius = dp(3).toFloat()
                setColor(Palette.INPUT)
            }
            minWidth = dp(TAB_ICON_DP)
            minHeight = dp(TAB_ICON_DP)
            layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
        }
    }

    /** Long-press picks a tab up to move it; releasing it without moving opens its menu instead. */
    private fun startTabDrag(view: View, tab: BrowserTab): Boolean {
        dragTab = tab
        view.alpha = DRAGGED_TAB_ALPHA
        if (!view.startDragAndDrop(ClipData.newPlainText("", ""), View.DragShadowBuilder(view), null, 0)) {
            dragTab = null
            view.alpha = 1f
            tabMenu(view, tab)
        }
        return true
    }

    /** Long-press picks a group up by its header to move it; releasing it without moving opens its menu instead. */
    private fun startGroupDrag(header: View, groupId: String): Boolean {
        dragGroup = groupId
        header.alpha = DRAGGED_TAB_ALPHA
        if (!header.startDragAndDrop(ClipData.newPlainText("", ""), View.DragShadowBuilder(header), null, 0)) {
            dragGroup = null
            header.alpha = 1f
            groupMenu(header, groupId)
        }
        return true
    }

    /**
     * Shows where the dragged tab or group would land, drops it there, and scrolls the list at its edges.
     * [hold] tells a drag that moved from a long-press released in place, which opens the menu instead.
     */
    private inner class TabDragListener(private val hold: HoldDrag) : View.OnDragListener {
        override fun onDrag(v: View, event: DragEvent): Boolean {
            val tab = dragTab
            val group = dragGroup
            if (tab == null && group == null) return false
            when (event.action) {
                DragEvent.ACTION_DRAG_STARTED -> hold.start(event.y)
                DragEvent.ACTION_DRAG_LOCATION -> {
                    hold.move(event.y)
                    val edge = dp(TAB_DRAG_EDGE_DP)
                    when {
                        event.y < edge -> tabScroll.scrollBy(0, -dp(TAB_DRAG_SCROLL_DP))
                        event.y > tabScroll.height - edge -> tabScroll.scrollBy(0, dp(TAB_DRAG_SCROLL_DP))
                    }
                    val y = event.y.toInt() + tabScroll.scrollY
                    when {
                        !hold.moved -> showDropIndicator(null, null)
                        tab != null -> {
                            val target = dropTarget(y)
                            showDropIndicator(target, target?.let { TabGroups.effect(tabs.map { t -> t.slot() }, tabs.indexOf(tab), it) })
                        }
                        group != null -> showGroupDropIndicator(group, groupGap(y))
                    }
                }
                DragEvent.ACTION_DRAG_EXITED -> {
                    hold.leave()
                    showDropIndicator(null, null)
                }
                DragEvent.ACTION_DROP -> if (hold.moved) {
                    val y = event.y.toInt() + tabScroll.scrollY
                    if (tab != null) dropTarget(y)?.let { dropTab(tab, it) }
                    if (group != null) groupGap(y)?.let { dropGroup(group, it) }
                }
                DragEvent.ACTION_DRAG_ENDED -> {
                    if (tab != null) finishTabDrag(tab, hold.moved)
                    if (group != null) finishGroupDrag(group, hold.moved)
                }
            }
            return true
        }
    }

    /** The gap a dragged group would be dropped into at [y] in the tab list's coordinates, or null until laid out. */
    private fun groupGap(y: Int): Int? {
        if (tabList.isLayoutRequested || tabList.childCount != renderedRows.size) return null
        val spans = List(tabList.childCount) { tabList.getChildAt(it).let { c -> c.top until c.bottom } }
        return TabGroups.gapAt(renderedRows, spans, y, tabs.size)
    }

    /** Draws a line where the dragged group lands, or nothing when dropping it at [gap] would not move it. */
    private fun showGroupDropIndicator(groupId: String, gap: Int?) {
        val slots = tabs.map { it.slot() }
        if (gap == null || TabGroups.moveGroup(slots, groupId, gap) == null) {
            showDropIndicator(null, null)
            return
        }
        val landing = TabGroups.groupGap(slots, groupId, gap)
        showDropIndicator(if (landing < tabs.size) TabDrop.Before(landing) else TabDrop.End, DropEffect.Move)
    }

    /** The drop target at [y] in the tab list's coordinates, or null until the redrawn list is laid out. */
    private fun dropTarget(y: Int): TabDrop? {
        if (tabList.isLayoutRequested || tabList.childCount != renderedRows.size) return null
        val spans = List(tabList.childCount) { tabList.getChildAt(it).let { c -> c.top until c.bottom } }
        return TabGroups.dropAt(renderedRows, spans, y)
    }

    /**
     * Draws where the dragged tab lands and what that does: a box around the tab or header it groups with,
     * otherwise a line, indented when the tab ends up in a group. A label spells out the effect.
     */
    private fun showDropIndicator(target: TabDrop?, effect: DropEffect?) {
        val box = (target is TabDrop.Onto || target is TabDrop.IntoGroup) && (effect is DropEffect.Join || effect == DropEffect.NewGroup)
        val rowIndex = when (target) {
            null -> -1
            // Before a group's first tab means above the group's header.
            is TabDrop.Before -> renderedRows.indexOfFirst { it is TabRow.Header && it.firstIndex == target.index }
                .takeIf { it >= 0 } ?: renderedRows.indexOfFirst { it is TabRow.Tab && it.index == target.index }
            is TabDrop.After -> renderedRows.indexOfFirst { it is TabRow.Tab && it.index == target.index }
            is TabDrop.Onto -> renderedRows.indexOfFirst { it is TabRow.Tab && it.index == target.index }
            is TabDrop.IntoGroup -> renderedRows.indexOfFirst { it is TabRow.Header && it.group == target.group }
            TabDrop.End -> renderedRows.lastIndex
        }
        val row = tabList.getChildAt(rowIndex)
        if (target == null || effect == null || row == null) {
            dropIndicator.visibility = View.GONE
            dropLabel.visibility = View.GONE
            return
        }
        val inGroup = effect is DropEffect.Join || (effect == DropEffect.Move && dragTab?.group != null)
        val indent = if (box || !inGroup || tabDisplay == TabDisplay.ICON) 0 else dp(GROUP_INDENT_DP)
        dropIndicator.layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, if (box) row.height else dp(2)).apply {
            leftMargin = tabList.paddingLeft + indent
            rightMargin = tabList.paddingRight
        }
        dropIndicator.background = if (box) {
            GradientDrawable().apply {
                cornerRadius = dp(4).toFloat()
                setColor((Palette.ACCENT and 0xFFFFFF) or (DROP_BOX_FILL_ALPHA shl 24))
                setStroke(dp(2), Palette.ACCENT)
            }
        } else {
            ColorDrawable(Palette.ACCENT)
        }
        val top = when {
            box -> row.top
            target is TabDrop.Before -> row.top - dp(1)
            else -> row.bottom - dp(1)
        }
        dropIndicator.translationY = top.toFloat()
        dropIndicator.visibility = View.VISIBLE
        showDropLabel(effect, top + (if (box) row.height else dp(2)) / 2)
    }

    /** The label for a drop, centered on [centerY]; left out on the icon rail, which has no room for text. */
    private fun showDropLabel(effect: DropEffect, centerY: Int) {
        if (tabDisplay == TabDisplay.ICON) {
            dropLabel.visibility = View.GONE
            return
        }
        fun name(id: String) = groups.firstOrNull { it.id == id }?.name.orEmpty()
        dropLabel.text = when (effect) {
            DropEffect.Move -> getString(R.string.drop_move)
            DropEffect.NewGroup -> getString(R.string.new_group)
            is DropEffect.Join -> getString(R.string.drop_join, name(effect.group))
            is DropEffect.Leave -> getString(R.string.drop_leave, name(effect.group))
        }
        dropLabel.maxWidth = tabList.width * 3 / 4
        dropLabel.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        dropLabel.translationY = (centerY - dropLabel.measuredHeight / 2).coerceAtLeast(0).toFloat()
        dropLabel.visibility = View.VISIBLE
    }

    /** Moves the tab to the drop target, joining, leaving or creating a group as [TabGroups.drop] decides. */
    private fun dropTab(tab: BrowserTab, target: TabDrop) {
        val newGroupId = TabGroup.newId()
        val placed = TabGroups.drop(tabs.map { it.slot() }, tabs.indexOf(tab), target, newGroupId) ?: return
        applyPlacement(placed)
        if (placed.any { it.group == newGroupId }) groups = groups + TabGroup(newGroupId, newGroupName(), color = GroupColors.next(groups.map { it.color }))
    }

    /** Moves all the tabs of the dragged group to [gap], keeping their order. */
    private fun dropGroup(groupId: String, gap: Int) {
        TabGroups.moveGroup(tabs.map { it.slot() }, groupId, gap)?.let { applyPlacement(it) }
    }

    /** Ends a group drag: saves a move, or opens the group's menu when the header was released in place. */
    private fun finishGroupDrag(groupId: String, moved: Boolean) {
        dragGroup = null
        showDropIndicator(null, null)
        renderTabs()
        if (moved) {
            persist()
        } else {
            tabList.post {
                val header = tabList.getChildAt(renderedRows.indexOfFirst { it is TabRow.Header && it.group == groupId })
                header?.let { groupMenu(it, groupId) }
            }
        }
    }

    private fun finishTabDrag(tab: BrowserTab, moved: Boolean) {
        dragTab = null
        showDropIndicator(null, null)
        renderTabs()
        if (moved) {
            persist()
        } else {
            tabList.post { rowOf(tabs.indexOf(tab))?.let { tabMenu(it, tab) } }
        }
    }

    private fun tabMenu(anchor: View, tab: BrowserTab) {
        val popup = PopupMenu(this, anchor)
        popup.menu.add(getString(if (tab.pinned) R.string.unpin_tab else R.string.pin_tab))
            .setOnMenuItemClickListener { togglePin(tab); true }
        if (!tab.pinned) {
            popup.menu.addSubMenu(getString(R.string.add_to_group)).apply {
                add(getString(R.string.new_group)).setOnMenuItemClickListener { moveToNewGroup(tab); true }
                groups.filter { it.id != tab.group }.forEach { group ->
                    add(group.name).setOnMenuItemClickListener { moveToGroup(tab, group.id); true }
                }
            }
            if (tab.group != null) {
                popup.menu.add(getString(R.string.remove_from_group)).setOnMenuItemClickListener {
                    applyPlacement(TabGroups.removeFromGroup(tabs.map { it.slot() }, tabs.indexOf(tab)))
                    renderTabs()
                    persist()
                    true
                }
            }
        }
        addTabDisplayMenu(popup.menu)
        popup.menu.add(getString(R.string.action_close_tab)).setOnMenuItemClickListener { closeTab(tabs.indexOf(tab)); true }
        popup.show()
    }

    private fun groupMenu(anchor: View, groupId: String) {
        val group = groups.firstOrNull { it.id == groupId } ?: return
        val popup = PopupMenu(this, anchor)
        popup.setForceShowIcon(true)
        popup.menu.add(getString(R.string.group_new_tab)).setIcon(R.drawable.ic_add)
            .setOnMenuItemClickListener { newTabInGroup(groupId); true }
        popup.menu.add(getString(R.string.rename_group)).setOnMenuItemClickListener { renameGroupDialog(groupId); true }
        popup.menu.add(getString(if (group.collapsed) R.string.expand_group else R.string.collapse_group))
            .setOnMenuItemClickListener { setGroupCollapsed(groupId, !group.collapsed); true }
        popup.menu.addSubMenu(getString(R.string.group_color)).apply {
            add(getString(R.string.group_color_auto)).setOnMenuItemClickListener {
                setGroupColor(groupId, GroupColors.auto(groups, groupId))
                true
            }
            GroupColor.entries.forEach { color ->
                add(GROUP_ITEMS, Menu.NONE, Menu.NONE, colorSwatchLabel(color))
                    .setCheckable(true)
                    .setChecked(color == group.color)
                    .setOnMenuItemClickListener { setGroupColor(groupId, color); true }
            }
            setGroupCheckable(GROUP_ITEMS, true, true)
        }
        popup.menu.add(getString(R.string.ungroup)).setOnMenuItemClickListener {
            tabs.filter { it.group == groupId }.forEach { it.group = null }
            groups = TabGroups.prune(groups, tabs.map { it.slot() })
            renderTabs()
            persist()
            true
        }
        popup.menu.add(getString(R.string.close_group)).setOnMenuItemClickListener {
            tabs.filter { it.group == groupId }.forEach { closeTab(tabs.indexOf(it)) }
            true
        }
        popup.show()
    }

    /** Opens a blank tab at the end of the group and shows it, expanding the group so the tab is visible. */
    private fun newTabInGroup(groupId: String) {
        val index = TabGroups.newTabIndex(tabs.map { it.slot() }, groupId) ?: return
        groups = groups.map { if (it.id == groupId) it.copy(collapsed = false) else it }
        newTab(index = index, group = groupId)
    }

    /** Applies a new tab arrangement from [TabGroups], dropping groups left without tabs. */
    private fun applyPlacement(placed: List<Placed>) {
        val old = tabs.toList()
        placed.forEach { old[it.from].group = it.group }
        reorderTabs(placed.map { old[it.from] })
        groups = TabGroups.prune(groups, tabs.map { it.slot() })
    }

    private fun moveToNewGroup(tab: BrowserTab) {
        applyPlacement(TabGroups.removeFromGroup(tabs.map { it.slot() }, tabs.indexOf(tab)))
        val group = TabGroup(TabGroup.newId(), newGroupName(), color = GroupColors.next(groups.map { it.color }))
        tab.group = group.id
        groups = groups + group
        renderTabs()
        persist()
    }

    private fun moveToGroup(tab: BrowserTab, groupId: String) {
        val last = tabs.indexOfLast { it.group == groupId }
        if (last < 0) return
        TabGroups.drop(tabs.map { it.slot() }, tabs.indexOf(tab), TabDrop.Onto(last), "")?.let { applyPlacement(it) }
        renderTabs()
        persist()
    }

    private fun setGroupCollapsed(groupId: String, collapsed: Boolean) {
        groups = groups.map { if (it.id == groupId) it.copy(collapsed = collapsed) else it }
        renderTabs()
        persist()
    }

    private fun setGroupColor(groupId: String, color: GroupColor) {
        groups = groups.map { if (it.id == groupId) it.copy(color = color) else it }
        renderTabs()
        persist()
    }

    /** A color's name after a swatch of it, for the group color menu. */
    private fun colorSwatchLabel(color: GroupColor): CharSequence {
        val name = getString(
            when (color) {
                GroupColor.BLUE -> R.string.color_blue
                GroupColor.RED -> R.string.color_red
                GroupColor.YELLOW -> R.string.color_yellow
                GroupColor.GREEN -> R.string.color_green
                GroupColor.PINK -> R.string.color_pink
                GroupColor.PURPLE -> R.string.color_purple
                GroupColor.CYAN -> R.string.color_cyan
                GroupColor.ORANGE -> R.string.color_orange
                GroupColor.GREY -> R.string.color_grey
            },
        )
        return SpannableString("●  $name").apply {
            setSpan(ForegroundColorSpan(color.argb), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(RelativeSizeSpan(1.4f), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun renameGroupDialog(groupId: String) {
        val group = groups.firstOrNull { it.id == groupId } ?: return
        val input = dialogInput(getString(R.string.group_name), group.name)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.rename_group))
            .setView(form(input))
            .setPositiveButton(getString(R.string.rename_button)) { _, _ ->
                val name = input.text.toString().trim().ifEmpty { return@setPositiveButton }
                groups = groups.map { if (it.id == groupId) it.copy(name = name) else it }
                renderTabs()
                persist()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    /** "Group N" with the smallest N not already used. */
    private fun newGroupName(): String {
        val names = groups.map { it.name }.toSet()
        return generateSequence(1) { it + 1 }.map { getString(R.string.group_default_name, it) }.first { it !in names }
    }

    private fun addTabDisplayMenu(menu: Menu) {
        menu.addSubMenu(getString(R.string.tab_display)).apply {
            TabDisplay.entries.forEach { mode ->
                add(getString(mode.labelRes)).setCheckable(true).setChecked(mode == tabDisplay)
                    .setOnMenuItemClickListener { setTabDisplay(mode); true }
            }
        }
    }

    private fun renderHome() {
        homeList.removeAllViews()
        homeList.addView(TextView(this).apply {
            text = "ws"
            textSize = 34f
            typeface = Typeface.MONOSPACE
            setTextColor(Palette.TEXT)
        })
        homeList.addView(TextView(this).apply {
            text = sessionName?.let { getString(R.string.home_session, it) } ?: getString(R.string.home_tagline)
            setTextColor(Palette.MUTED)
        })
        homeList.addView(sectionLabel(getString(R.string.section_stars)))
        starStore.load().forEach { star ->
            homeList.addView(listRow(star.name, starSubtitle(star), { openStar(star) }, { starActions(star) }, icon = siteIcon(star.url, star.name)))
        }
        val named = sessionStore.listNamed().filter { it.name != sessionName }
        if (named.isNotEmpty()) {
            homeList.addView(sectionLabel(getString(R.string.section_resume)))
            named.take(8).forEach { session ->
                homeList.addView(listRow(
                    session.name.orEmpty(),
                    "${tabCount(session.tabs.size)} · ${formatTime(session.savedAt)}",
                    { switchSession(session) },
                    icon = kindIcon(R.drawable.ic_layers),
                ))
            }
        }
        homeList.addView(sectionLabel(getString(R.string.section_tips)))
        homeList.addView(TextView(this).apply {
            text = getString(R.string.home_tips)
            setTextColor(Palette.MUTED)
            setPadding(dp(10), 0, dp(10), 0)
        })
    }

    private fun refreshLists() {
        updateStarButton()
        if (home.visibility == View.VISIBLE) renderHome()
        refreshPage()
    }

    private fun starSubtitle(star: Star): String {
        val host = Uri.parse(star.url).host ?: star.url
        return if (star.external) "$host ↗" else host
    }

    // ---- Tabs ---------------------------------------------------------------------------

    private fun newTab(
        url: String = "",
        title: String = "",
        index: Int = tabs.size,
        textZoom: Int = TextZoom.DEFAULT,
        pinned: Boolean = false,
        group: String? = null,
    ): BrowserTab {
        val tab = BrowserTab(url, title, textZoom, pinned, group)
        activate(insertTab(index, tab))
        if (url.isBlank()) focusAddress()
        return tab
    }

    /** Adds a tab after the current one without switching to it; it loads when first shown. */
    private fun backgroundTab(url: String) {
        insertTab(activeIndex + 1, BrowserTab(url, url, activeTab?.textZoom ?: TextZoom.DEFAULT, group = activeTab?.group))
        renderTabs()
        persist()
    }

    /**
     * Adds a tab as close to [index] as the pinned tabs allow and returns where it went. It keeps its group
     * (its opener's) only next to that group, and joins the group it lands inside so groups stay together.
     */
    private fun insertTab(index: Int, tab: BrowserTab): Int {
        val at = TabOrder.insertionIndex(index, tabs.count { it.pinned }, tabs.size, tab.pinned)
        val wanted = tab.group?.takeIf { id -> groups.any { it.id == id } }
        tab.group = if (tab.pinned) null else TabGroups.groupForInsert(tabs.getOrNull(at - 1)?.group, tabs.getOrNull(at)?.group, wanted)
        tabs.add(at, tab)
        if (at <= activeIndex) activeIndex++
        return at
    }

    /** Replaces the tab order, keeping the same tab active. */
    private fun reorderTabs(order: List<BrowserTab>) {
        val active = activeTab
        tabs.clear()
        tabs.addAll(order)
        activeIndex = active?.let { tabs.indexOf(it) } ?: -1
    }

    /** Pinned tabs stay at the start of the strip as icons, in every session they are saved in. */
    private fun togglePin(tab: BrowserTab) {
        if (!tab.pinned) applyPlacement(TabGroups.removeFromGroup(tabs.map { it.slot() }, tabs.indexOf(tab)))
        tab.pinned = !tab.pinned
        reorderTabs(TabOrder.pinnedFirst(tabs) { it.pinned })
        renderTabs()
        persist()
    }

    private fun setTabDisplay(mode: TabDisplay) {
        tabDisplay = mode
        applySidebar()
        renderTabs()
        persist()
    }

    /** Finds open tabs by title or URL. */
    private fun searchTabsDialog() {
        val home = getString(R.string.home)
        val input = dialogInput(getString(R.string.search_tabs_hint), "").apply { imeOptions = EditorInfo.IME_ACTION_GO }
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val dialog = AlertDialog.Builder(this)
            .setTitle(withShortcut(getString(R.string.search_tabs), ShortcutAction.SEARCH_TABS))
            .setView(form(input, ScrollView(this).apply { addView(results) }))
            .setNegativeButton(getString(R.string.close), null)
            .create()
        fun matches() = TabSearch.filter(tabs.map { it.state() }, input.text.toString())
        fun open(index: Int) {
            dialog.dismiss()
            activate(index)
        }
        fun render() {
            results.removeAllViews()
            val found = matches()
            if (found.isEmpty()) {
                results.addView(TextView(this).apply {
                    text = getString(R.string.no_matching_tabs)
                    setTextColor(Palette.MUTED)
                    setPadding(dp(10), dp(12), dp(10), dp(12))
                })
            }
            found.forEach { i -> results.addView(tabSuggestionRow(tabs[i], highlighted = i == activeIndex) { open(i) }) }
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = render()
        })
        // Enter opens the first match, so a few letters and Enter are enough to switch.
        input.setOnEditorActionListener { _, _, event ->
            if (event == null || event.action == KeyEvent.ACTION_DOWN) matches().firstOrNull()?.let { open(it) }
            true
        }
        render()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        input.requestFocus()
    }

    // ---- Browsing history ---------------------------------------------------------------

    private fun historyRetention(): HistoryRetention = HistoryRetention.decode(prefs.getString(KEY_HISTORY_RETENTION, null))

    /**
     * The History page: the visited pages by day, newest first, with a search box and Clear history. Picking a page
     * opens it in this tab, like Chrome's history.
     */
    private fun renderHistoryPage(list: LinearLayout) {
        val input = pageInput(getString(R.string.search_history_hint))
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var visits: List<Visit>? = null
        list.addView(input)
        list.addView(listRow(getString(R.string.clear_history), null, { clearHistoryDialog() }, icon = kindIcon(R.drawable.ic_trash)))
        list.addView(results)
        fun render() {
            results.removeAllViews()
            val all = visits ?: return
            val query = input.text.toString()
            val found = BrowsingHistory.search(all, query)
            if (found.isEmpty()) results.addView(pageNote(getString(if (query.isBlank()) R.string.no_history else R.string.no_matching_history)))
            val zone = ZoneId.systemDefault()
            BrowsingHistory.byDay(found.take(HISTORY_SHOWN), zone).forEach { (day, dayVisits) ->
                results.addView(sectionLabel(dayLabel(day, zone)))
                dayVisits.forEach { visit ->
                    val subtitle = "${DateFormat.getTimeFormat(this).format(Date(visit.time))} · ${visit.url}"
                    results.addView(listRow(visit.label(), subtitle, { openVisit(visit, newTab = false) }, {
                        visitActions(visit) {
                            visits = visits?.filter { it.id != visit.id }
                            render()
                        }
                    }, icon = siteIcon(visit.url, visit.title)))
                }
            }
            if (found.size > HISTORY_SHOWN) results.addView(pageNote(getString(R.string.history_more, found.size - HISTORY_SHOWN)))
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = render()
        })
        historyStore.load { loaded ->
            mainExecutor.execute {
                // The page may have been left or drawn again meanwhile.
                if (!input.isAttachedToWindow) return@execute
                visits = loaded
                render()
            }
        }
    }

    /** Open, open in a new tab, copy or delete a visit; [onDelete] runs after deleting. */
    private fun visitActions(visit: Visit, onDelete: () -> Unit) {
        val actions = arrayOf(getString(R.string.open), getString(R.string.open_in_new_tab), getString(R.string.copy_link), getString(R.string.delete))
        AlertDialog.Builder(this)
            .setTitle(visit.label())
            .setItems(actions) { _, which ->
                when (which) {
                    0, 1 -> openVisit(visit, newTab = which == 1)
                    2 -> copyToClipboard(visit.url)
                    3 -> {
                        historyStore.delete(visit.id)
                        onDelete()
                    }
                }
            }
            .show()
    }

    /** When a visit was made: "Today 14:05", "Yesterday 09:30" or the date and time. */
    private fun visitTime(time: Long): String {
        val zone = ZoneId.systemDefault()
        val day = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
        return "${dayLabel(day, zone)} ${DateFormat.getTimeFormat(this).format(Date(time))}"
    }

    /** A favicon-sized icon, e.g. an app page's in its tab row. */
    private fun rowIcon(drawable: Int): View = ImageView(this).apply {
        setImageResource(drawable)
        layoutParams = LinearLayout.LayoutParams(dp(TAB_ICON_DP), dp(TAB_ICON_DP))
    }

    /** A 20dp icon at the start of a row that shows what it is or does (a suggestion's kind, a page action); larger than a favicon so it reads at a glance. */
    private fun kindIcon(drawable: Int): View = ImageView(this).apply {
        setImageResource(drawable)
        layoutParams = LinearLayout.LayoutParams(dp(KIND_ICON_DP), dp(KIND_ICON_DP))
    }

    // ---- Address bar suggestions ----------------------------------------------------------

    /** Looks up suggestions for what is typed in the address bar off the main thread, then shows them. */
    private fun updateSuggestions() {
        val input = address.text.toString()
        if (input.isBlank()) return hideSuggestions()
        val states = tabs.map { it.state() }
        val active = activeIndex
        historyStore.load { history ->
            val found = Omnibox.suggest(input, states, active, history, System.currentTimeMillis())
            mainExecutor.execute {
                // Typing went on (or the bar was left) meanwhile: a newer lookup is on its way, or none is wanted.
                if (address.hasFocus() && address.text.toString() == input) showSuggestions(found)
            }
        }
    }

    private fun showSuggestions(found: List<Suggestion>) {
        if (found.isEmpty()) return hideSuggestions()
        suggestions = found
        selectedSuggestion = 0
        renderSuggestions()
        val width = maxOf(address.width, dp(OMNIBOX_MIN_WIDTH_DP)).coerceAtMost(window.decorView.width - dp(16))
        val popup = omnibox ?: PopupWindow(ScrollView(this).apply { addView(omniboxList) }, width, WRAP_CONTENT, false).apply {
            // Not focusable, so the address bar keeps the focus and the keyboard while the list is shown.
            inputMethodMode = PopupWindow.INPUT_METHOD_NEEDED
            isOutsideTouchable = true
            setBackgroundDrawable(ColorDrawable(Palette.PANEL))
            elevation = dp(SIDEBAR_ELEVATION_DP).toFloat()
        }.also { omnibox = it }
        val place = suggestionPlacement(width)
        if (popup.isShowing) return popup.update(address, 0, place.yOffset, width, place.height)
        // Wrapping when the list fits lets its text grow with the font size; a fixed height only when it must scroll.
        popup.height = if (place.height < omniboxList.measuredHeight) place.height else WRAP_CONTENT
        popup.showAsDropDown(address, 0, place.yOffset)
    }

    /** Fits the suggestion list, [width] wide, between the address bar and the far edge of the window's content area. */
    private fun suggestionPlacement(width: Int): DropdownPlacement {
        omniboxList.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val anchor = IntArray(2).also { address.getLocationInWindow(it) }
        val area = IntArray(2).also { root.getLocationInWindow(it) }
        return barPosition().suggestionPlacement(
            anchorTop = anchor[1],
            anchorBottom = anchor[1] + address.height,
            areaTop = area[1] + root.paddingTop,
            areaBottom = area[1] + root.height - root.paddingBottom,
            contentHeight = omniboxList.measuredHeight,
        )
    }

    private fun hideSuggestions() {
        suggestions = emptyList()
        omnibox?.dismiss()
    }

    private fun renderSuggestions() {
        omniboxList.removeAllViews()
        val typed = address.text.toString().trim()
        suggestions.forEachIndexed { i, suggestion ->
            val highlighted = i == selectedSuggestion
            val pick = { pickSuggestion(suggestion) }
            // The leading icon alone tells the kind of row (search / address, open tab, history); screen readers get it in words.
            omniboxList.addView(when (suggestion) {
                is Suggestion.Go -> listRow(
                    typed,
                    null,
                    pick,
                    highlighted = highlighted,
                    icon = kindIcon(if (suggestion.search) R.drawable.ic_search else R.drawable.ic_go),
                    description = getString(if (suggestion.search) R.string.omnibox_search else R.string.omnibox_go, typed),
                )
                is Suggestion.OpenTab -> {
                    val tab = tabs[suggestion.index]
                    val home = getString(R.string.home)
                    listRow(
                        tab.label(home),
                        tab.url,
                        pick,
                        highlighted = highlighted,
                        icon = kindIcon(R.drawable.ic_tab),
                        description = getString(R.string.open_tab_description, tab.details(home).replace("\n", ", ")),
                    ).also { row -> groups.firstOrNull { it.id == tab.group }?.color?.let { row.background = groupAccent(row.background, it) } }
                }
                is Suggestion.Page -> {
                    val title = suggestion.title.ifBlank { suggestion.url }
                    listRow(
                        title,
                        suggestion.url,
                        pick,
                        highlighted = highlighted,
                        icon = kindIcon(R.drawable.ic_history),
                        description = getString(R.string.history_visit_description, title, visitTime(suggestion.lastVisit), suggestion.url),
                    )
                }
            })
        }
    }

    /** An open tab as a search result: its favicon, group color and "Switch to tab", read out as "Open tab: …". */
    private fun tabSuggestionRow(tab: BrowserTab, highlighted: Boolean, onClick: () -> Unit): View {
        val home = getString(R.string.home)
        val row = listRow(
            tab.label(home),
            listOf(getString(R.string.switch_to_tab), tab.url).filter { it.isNotBlank() }.joinToString(" · "),
            onClick,
            highlighted = highlighted,
            icon = tabIcon(tab),
            description = getString(R.string.open_tab_description, tab.details(home).replace("\n", ", ")),
        )
        groups.firstOrNull { it.id == tab.group }?.color?.let { row.background = groupAccent(row.background, it) }
        return row
    }

    /** Arrow keys, Tab and Esc work the list while it is shown; Enter picks through the editor action. */
    private fun suggestionKey(keyCode: Int, event: KeyEvent): Boolean {
        if (omnibox?.isShowing != true || suggestions.isEmpty() || event.action != KeyEvent.ACTION_DOWN) return false
        val step = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_DOWN -> 1
            KeyEvent.KEYCODE_DPAD_UP -> -1
            KeyEvent.KEYCODE_TAB -> if (event.isShiftPressed) -1 else 1
            KeyEvent.KEYCODE_ESCAPE -> {
                hideSuggestions()
                return true
            }
            else -> return false
        }
        selectedSuggestion = (selectedSuggestion + step).mod(suggestions.size)
        renderSuggestions()
        return true
    }

    /** Opens what was typed, switches to an open tab (never opening it twice) or loads a history page here. */
    private fun pickSuggestion(suggestion: Suggestion) {
        val typed = address.text.toString()
        hideSuggestions()
        when (suggestion) {
            is Suggestion.Go -> navigate(typed)
            is Suggestion.Page -> navigate(suggestion.url)
            is Suggestion.OpenTab -> {
                val index = tabs.indexOfFirst { it.url == suggestion.url }
                if (index < 0) return navigate(suggestion.url)
                hideKeyboard()
                selectTab(index)
            }
        }
    }

    private fun openVisit(visit: Visit, newTab: Boolean) {
        val current = activeTab
        if (newTab || current == null) newTab(visit.url, visit.title, activeIndex + 1) else load(current, visit.url)
    }

    /** "Today", "Yesterday" or the date, for a day's heading in the history. */
    private fun dayLabel(day: LocalDate, zone: ZoneId): String {
        val today = LocalDate.now(zone)
        return when (day) {
            today -> getString(R.string.today)
            today.minusDays(1) -> getString(R.string.yesterday)
            else -> DateUtils.formatDateTime(
                this,
                day.atStartOfDay(zone).toInstant().toEpochMilli(),
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_YEAR,
            )
        }
    }

    private fun retentionLabel(retention: HistoryRetention): String =
        retention.days?.let { resources.getQuantityString(R.plurals.history_days, it, it) } ?: getString(R.string.history_forever)

    /** Sets how long the history is kept; a shorter period deletes the older visits right away. */
    private fun setHistoryRetention(retention: HistoryRetention) {
        prefs.edit().putString(KEY_HISTORY_RETENTION, retention.name).apply()
        historyStore.retention = retention
        historyStore.prune()
    }

    /** Deletes the last hour, the last day or all of the history, then redraws the History page if it is shown. */
    private fun clearHistoryDialog() {
        val ranges = listOf(R.string.clear_last_hour to HOUR_MS, R.string.clear_last_day to 24 * HOUR_MS, R.string.clear_all_time to null)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.clear_history))
            .setItems(ranges.map { getString(it.first) }.toTypedArray()) { _, which ->
                val span = ranges[which].second
                if (span == null) {
                    confirm(getString(R.string.clear_all_history_confirm)) {
                        historyStore.clearSince(0)
                        refreshPage()
                    }
                } else {
                    historyStore.clearSince(System.currentTimeMillis() - span)
                    refreshPage()
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    /** Switches to a tab picked from the tab list; on a phone the drawer gets out of the way. */
    private fun selectTab(index: Int) {
        closeSidebarIfCompact()
        activate(index)
    }

    private fun activate(index: Int) {
        if (tabs.isEmpty()) tabs.add(BrowserTab())
        activeIndex = index.coerceIn(0, tabs.lastIndex)
        val tab = tabs[activeIndex]
        val page = tab.page
        if (tab.webView == null && tab.url.isNotBlank() && page == null && !InternalPage.isInternal(tab.url)) {
            attachWebView(tab).loadUrl(tab.url)
            coverWithSnapshot(tab)
        }
        tabs.forEach {
            val visibility = if (it === tab) View.VISIBLE else View.GONE
            it.webView?.visibility = visibility
            it.snapshot?.visibility = visibility
        }
        home.visibility = if (tab.isHome) View.VISIBLE else View.GONE
        pageScroll.visibility = if (page != null) View.VISIBLE else View.GONE
        when {
            tab.isHome -> renderHome()
            page != null -> renderPage(tab, page)
            else -> tab.webView?.requestFocus()
        }
        progress.visibility = View.GONE
        updateAddress()
        updateModeIndicator()
        renderTabs()
        persist()
    }

    private fun load(tab: BrowserTab, url: String) {
        if (InternalPage.isInternal(url)) return
        // Leaving an app page: its title is not the web page's.
        if (tab.page != null) tab.title = ""
        tab.url = url
        (tab.webView ?: attachWebView(tab)).loadUrl(url)
        if (tab === activeTab) activate(activeIndex)
    }

    private fun closeTab(index: Int) {
        val tab = tabs.getOrNull(index) ?: return
        if (tab.url.isNotBlank()) {
            closedTabs.addLast(tab.state())
            while (closedTabs.size > MAX_CLOSED_TABS) closedTabs.removeFirst()
        }
        destroyWebView(tab)
        tabs.removeAt(index)
        groups = TabGroups.prune(groups, tabs.map { it.slot() })
        val next = when {
            index < activeIndex -> activeIndex - 1
            index == activeIndex -> index.coerceAtMost(tabs.lastIndex)
            else -> activeIndex
        }
        activate(next.coerceAtLeast(0))
    }

    private fun reopenClosedTab() {
        val state = closedTabs.removeLastOrNull() ?: return
        newTab(state.url, state.title, activeIndex + 1, state.textZoom, state.pinned, state.group)
    }

    private fun destroyWebView(tab: BrowserTab) {
        uncover(tab)
        val wv = tab.webView ?: return
        tab.webView = null
        tab.userScripts?.newPage()
        tab.userScripts = null
        webArea.removeView(wv)
        wv.stopLoading()
        wv.destroy()
    }

    // The touch listener only watches: it consumes pinches (never clicks), so taps still reach the WebView's own click handling.
    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun attachWebView(tab: BrowserTab): WebView {
        val wv = WebView(this)
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            userAgentString = userAgent()
            textZoom = tab.textZoom
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
        wv.webViewClient = TabClient(tab)
        wv.webChromeClient = TabChromeClient(tab)
        wv.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            download(url, userAgent, contentDisposition, mimeType)
        }
        wv.setOnCreateContextMenuListener { menu, _, _ -> linkMenu(menu, wv) }
        wv.addJavascriptInterface(LinkBridge(tab), LinkClicks.INTERFACE)
        wv.addJavascriptInterface(PullBridge(tab), PullToRefresh.INTERFACE)
        val scripts = UserScriptBridge(userScriptStore, httpFetcher, TabScriptHost(tab, wv), mainExecutor, io, appVersion)
        wv.addJavascriptInterface(scripts, UserScriptBridge.INTERFACE)
        tab.userScripts = scripts
        // Record presses without consuming them (a middle click arrives as a generic motion event).
        // Only pinches and Ctrl+wheel are consumed: they change the text size instead of zooming the page.
        wv.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN) lastPointerPress = SystemClock.uptimeMillis()
            trackPull(wv, e)
            trackPinch(wv, e)
        }
        wv.setOnGenericMotionListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_BUTTON_PRESS) lastPointerPress = SystemClock.uptimeMillis()
            wheelTextZoom(e)
        }
        wv.visibility = if (tab === activeTab) View.VISIBLE else View.GONE
        webArea.addView(wv, MATCH_PARENT, MATCH_PARENT)
        tab.webView = wv
        return wv
    }

    private inner class TabClient(private val tab: BrowserTab) : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (request.isForMainFrame && UserScript.isInstallUrl(request.url.toString())) {
                installUserScript(request.url.toString())
                return true
            }
            // The app's own pages are never reachable from the web.
            if (InternalPage.isInternal(request.url.toString())) return true
            return when (request.url.scheme?.lowercase()) {
                "http", "https", "about", "data", "blob", "javascript" -> false
                else -> {
                    openExternal(request.url.toString())
                    true
                }
            }
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            if (url != null && !InternalPage.isInternal(url)) {
                tab.url = url
                tab.favicon.navigated(url)
            }
            tab.inputMode = null
            tab.userScripts?.newPage()
            if (tab === activeTab) {
                updateAddress()
                updateModeIndicator()
            }
        }

        // Also fires for history.pushState, which SPAs like GitHub and Claude use for navigation.
        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            if (url != null && !InternalPage.isInternal(url)) {
                tab.url = url
                // The title here may still be the previous page's; the page's own arrives in onReceivedTitle.
                historyStore.record(tab, url, "")
            }
            if (tab === activeTab) updateAddress()
            applyPageFixes(view, url)
            scheduleWidgetCapture(tab, url)
            persist()
        }

        // The new document exists from here on, the earliest point evaluateJavascript reliably reaches it.
        override fun onPageCommitVisible(view: WebView, url: String?) {
            runUserScripts(tab, view, url, EARLY_RUN_AT)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            if (url != null) historyStore.retitle(tab, url, view.title.orEmpty())
            applyPageFixes(view, url)
            runUserScripts(tab, view, url, RunAt.entries.toSet())
            scheduleWidgetCapture(tab, url)
            persist()
            // Wait until the loaded page is actually drawn, so the snapshot never gives way to a blank page.
            if (tab.snapshot != null) {
                view.postVisualStateCallback(0, object : WebView.VisualStateCallback() {
                    override fun onComplete(requestId: Long) = uncover(tab)
                })
            }
        }

        // A killed renderer would otherwise crash the app; recreate the tab when it is shown again.
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (tab.webView === view) {
                destroyWebView(tab)
            } else {
                webArea.removeView(view)
                view.destroy()
            }
            webArea.post {
                val i = tabs.indexOf(tab)
                if (i >= 0 && i == activeIndex) activate(i)
            }
            return true
        }
    }

    private inner class TabChromeClient(private val tab: BrowserTab) : WebChromeClient() {
        override fun onReceivedTitle(view: WebView, title: String?) {
            tab.title = title.orEmpty()
            historyStore.retitle(tab, view.url ?: tab.url, tab.title)
            renderTabs()
            persist()
        }

        override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
            if (icon != null && tab.favicon.receive(view.url ?: tab.url, icon, faviconStore)) renderTabs()
        }

        override fun onProgressChanged(view: WebView, newProgress: Int) {
            if (tab !== activeTab) return
            progress.progress = newProgress
            progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
        }

        // target="_blank" and window.open (including OAuth popups) open as a new tab.
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            val child = BrowserTab(textZoom = tab.textZoom, group = tab.group)
            val index = insertTab(tabs.indexOf(tab) + 1, child)
            (resultMsg.obj as WebView.WebViewTransport).webView = attachWebView(child)
            resultMsg.sendToTarget()
            activate(index)
            return true
        }

        override fun onCloseWindow(window: WebView) {
            val i = tabs.indexOfFirst { it.webView === window }
            if (i >= 0) closeTab(i)
        }

        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: FileChooserParams,
        ): Boolean {
            fileCallback?.onReceiveValue(null)
            fileCallback = filePathCallback
            val intent = fileChooserParams.createIntent()
            if (fileChooserParams.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
            return try {
                @Suppress("DEPRECATION")
                startActivityForResult(intent, REQUEST_FILE)
                true
            } catch (e: ActivityNotFoundException) {
                fileCallback = null
                false
            }
        }
    }

    private fun applyPageFixes(view: WebView, url: String?) {
        view.evaluateJavascript(LinkClicks.SCRIPT, null)
        view.evaluateJavascript(PullToRefresh.SCRIPT, null)
        PageFixes.scriptFor(url)?.let { view.evaluateJavascript(it, null) }
    }

    /** Runs the user scripts for [phases] that have not run on the tab's current document yet. */
    private fun runUserScripts(tab: BrowserTab, view: WebView, url: String?, phases: Set<RunAt>) {
        if (url == null || view !== tab.webView) return
        tab.userScripts?.injections(url, phases)?.forEach { view.evaluateJavascript(it, null) }
    }

    /** Does what a tab's user scripts ask of the app through [UserScriptBridge]. */
    private inner class TabScriptHost(private val tab: BrowserTab, private val wv: WebView) : UserScriptHost {
        override fun openTab(url: String, background: Boolean) {
            val at = tabs.indexOf(tab).let { if (it < 0) tabs.size else it + 1 }
            if (background) {
                insertTab(at, BrowserTab(url, url, tab.textZoom, group = tab.group))
                renderTabs()
                persist()
                toast(getString(R.string.opened_in_background))
            } else {
                newTab(url, index = at, textZoom = tab.textZoom, group = tab.group)
            }
        }

        override fun copyText(text: String) {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("text", text))
        }

        override fun notify(scriptName: String, text: String) = toast(getString(R.string.user_script_notification, scriptName, text))

        override fun askToConnect(scriptName: String, host: String, answer: (Boolean) -> Unit) {
            AlertDialog.Builder(this@MainActivity)
                .setTitle(getString(R.string.user_script_connect_title))
                .setMessage(getString(R.string.user_script_connect_message, scriptName, host))
                .setPositiveButton(getString(R.string.allow)) { _, _ -> answer(true) }
                .setNegativeButton(getString(R.string.deny)) { _, _ -> answer(false) }
                .setOnCancelListener { answer(false) }
                .show()
        }

        override fun runInPage(js: String) {
            if (tab.webView === wv) wv.evaluateJavascript(js, null)
        }

        override fun setMode(mode: InputMode) {
            if (tab.webView !== wv) return
            tab.inputMode = mode
            if (tab === activeTab) updateModeIndicator()
        }

        override fun isUserTyping(): Boolean =
            tab === activeTab && tab.webView === wv && SystemClock.uptimeMillis() - lastKeyPress <= LINK_CLICK_WINDOW_MS

        override fun perform(action: ShortcutAction) = this@MainActivity.perform(action)
    }

    /** Receives Ctrl+click / middle-click on links from [LinkClicks.SCRIPT]. */
    private inner class LinkBridge(private val tab: BrowserTab) {
        @JavascriptInterface
        fun open(url: String?, foreground: Boolean) {
            if (!LinkClicks.isOpenable(url)) return
            webArea.post {
                // Ignore calls a page makes on its own, without a click in the tab being looked at.
                if (tab !== activeTab || SystemClock.uptimeMillis() - lastPointerPress > LINK_CLICK_WINDOW_MS) return@post
                lastPointerPress = 0L
                if (foreground) {
                    newTab(url!!, index = activeIndex + 1, textZoom = tab.textZoom, group = tab.group)
                } else {
                    backgroundTab(url!!)
                    toast(getString(R.string.opened_in_background))
                }
            }
        }
    }

    /** Receives whether a touch may pull to refresh from [PullToRefresh.SCRIPT]. */
    private inner class PullBridge(private val tab: BrowserTab) {
        @JavascriptInterface
        fun start(atTop: Boolean) {
            webArea.post { if (tab === activeTab) pullGesture.pageReported(atTop) }
        }

        @JavascriptInterface
        fun block() {
            webArea.post {
                if (tab !== activeTab) return@post
                pullGesture.block()
                showPull()
            }
        }
    }

    /** Follows finger drags on the page without consuming them; a long enough pull at the top reloads. */
    private fun trackPull(wv: WebView, e: MotionEvent) {
        if (e.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER) return
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> pullGesture.down(e.x, e.y, documentAtTop = !wv.canScrollVertically(-1))
            MotionEvent.ACTION_MOVE -> pullGesture.move(e.x, e.y)
            MotionEvent.ACTION_UP -> if (pullGesture.up()) wv.reload()
            else -> pullGesture.cancel()
        }
        showPull()
    }

    /**
     * Follows two-finger pinches (touch screen or touchpad) and turns them into text size steps.
     * Returns true while a pinch is going on, so the page neither zooms nor sees the rest of the touch.
     */
    private fun trackPinch(wv: WebView, e: MotionEvent): Boolean {
        pinchDetector.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> if (!pinching) {
                pinching = true
                pinchSteps.start()
                // The page already got the first finger's ACTION_DOWN; end that touch for it.
                val cancel = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }
                wv.onTouchEvent(cancel)
                cancel.recycle()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (pinching) {
                pinching = false
                return true
            }
        }
        return pinching
    }

    private inner class PinchListener : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            stepTextZoom(pinchSteps.scaleBy(detector.scaleFactor))
            return true
        }
    }

    /** Ctrl + mouse wheel changes the text size, like page zoom in desktop browsers. */
    private fun wheelTextZoom(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_SCROLL || e.metaState and KeyEvent.META_CTRL_ON == 0) return false
        stepTextZoom(WheelZoom.step(e.getAxisValue(MotionEvent.AXIS_VSCROLL)))
        return true
    }

    /** Makes the text one step larger (1) or smaller (-1); 0 leaves it as it is. */
    private fun stepTextZoom(step: Int) {
        when (step) {
            1 -> setTextZoom { TextZoom.larger(it) }
            -1 -> setTextZoom { TextZoom.smaller(it) }
        }
    }

    /** Slides the reload indicator down with the pull; it turns blue once releasing would reload. */
    private fun showPull() {
        if (!pullGesture.pulling) {
            pullIndicator.visibility = View.GONE
            return
        }
        val progress = pullGesture.progress.coerceAtMost(PULL_MAX_PROGRESS)
        pullIndicator.visibility = View.VISIBLE
        pullIndicator.translationY = progress * dp(PULL_TRIGGER_DP) - dp(PULL_INDICATOR_DP)
        pullIndicator.rotation = progress * 270f
        pullIndicator.alpha = progress.coerceAtMost(1f)
        (pullIndicator.background as GradientDrawable).setColor(if (progress >= 1f) Palette.ACCENT else Palette.INPUT)
    }

    private fun linkMenu(menu: ContextMenu, wv: WebView) {
        val hit = wv.hitTestResult
        if (hit.type != WebView.HitTestResult.SRC_ANCHOR_TYPE) return
        val url = hit.extra?.takeUnless { InternalPage.isInternal(it) } ?: return
        menu.setHeaderTitle(url)
        menu.add(getString(R.string.open_in_new_tab)).setOnMenuItemClickListener {
            newTab(url, index = activeIndex + 1, textZoom = activeTab?.textZoom ?: TextZoom.DEFAULT, group = activeTab?.group)
            true
        }
        menu.add(getString(R.string.open_in_background_tab)).setOnMenuItemClickListener { backgroundTab(url); true }
        menu.add(getString(R.string.open_in_external_browser)).setOnMenuItemClickListener { openExternal(url); true }
        menu.add(getString(R.string.copy_link)).setOnMenuItemClickListener { copyToClipboard(url); true }
    }

    // ---- Navigation ---------------------------------------------------------------------

    private fun navigate(input: String) {
        val url = UrlInput.resolve(input) ?: return
        if (InternalPage.isInternal(url)) {
            hideKeyboard()
            InternalPage.of(url)?.let { openPage(it) } ?: run {
                updateAddress()
                toast(getString(R.string.unknown_page, url))
            }
            return
        }
        if (UserScript.isInstallUrl(url)) {
            hideKeyboard()
            installUserScript(url)
            return
        }
        val tab = activeTab ?: newTab()
        load(tab, url)
        hideKeyboard()
        tab.webView?.requestFocus()
    }

    private fun openStar(star: Star) {
        closeSidebarIfCompact()
        if (star.external) {
            openExternal(star.url)
            return
        }
        val stars = starStore.load()
        val existing = tabs.indexOfFirst { Star.ownerOf(it.url, stars)?.id == star.id }
        val current = activeTab
        when {
            existing >= 0 -> activate(existing)
            current != null && current.isHome -> load(current, star.url)
            else -> newTab(star.url, star.name)
        }
    }

    private fun goBack() {
        activeTab?.webView?.takeIf { it.canGoBack() }?.goBack()
    }

    private fun goForward() {
        activeTab?.webView?.takeIf { it.canGoForward() }?.goForward()
    }

    /** Lists the pages behind (or ahead of) the current one so any of them is one tap away. */
    private fun historyMenu(anchor: View, back: Boolean) {
        val popup = PopupMenu(this, anchor)
        if (addHistoryItems(popup.menu, back)) popup.show()
    }

    /** Adds the current tab's pages behind (or ahead of) the current one to [menu]; false when there are none. */
    private fun addHistoryItems(menu: Menu, back: Boolean): Boolean {
        val wv = activeTab?.webView ?: return false
        val jumps = historyJumps(wv, back)
        jumps.forEach { jump ->
            menu.add(jump.label).setOnMenuItemClickListener {
                if (wv.canGoBackOrForward(jump.steps)) wv.goBackOrForward(jump.steps)
                true
            }
        }
        return jumps.isNotEmpty()
    }

    /** The pages behind (or ahead of) [wv]'s current one, nearest first. */
    private fun historyJumps(wv: WebView, back: Boolean): List<HistoryJump> {
        val list = wv.copyBackForwardList()
        val entries = (0 until list.size).map { i ->
            list.getItemAtIndex(i).let { HistoryEntry(it.title.orEmpty(), it.url.orEmpty()) }
        }
        return if (back) History.back(entries, list.currentIndex) else History.forward(entries, list.currentIndex)
    }

    /**
     * Gives the menu one-tap Back and Forward (greyed out with nowhere to go) for windows without the toolbar's ← / →.
     * Their long-press lists follow only when there is more than one page to pick from, to keep the menu short.
     */
    private fun addHistoryMenu(menu: Menu) {
        val wv = activeTab?.webView
        listOf(true, false).forEach { back ->
            val (label, action, icon) = if (back) {
                Triple(R.string.back, ShortcutAction.BACK, R.drawable.ic_back)
            } else {
                Triple(R.string.forward, ShortcutAction.FORWARD, R.drawable.ic_forward)
            }
            val canGo = if (back) wv?.canGoBack() == true else wv?.canGoForward() == true
            menu.add(withShortcut(getString(label), action)).setEnabled(canGo).setIcon(icon)
                .setOnMenuItemClickListener { if (back) goBack() else goForward(); true }
            if (wv != null && History.offersList(historyJumps(wv, back))) {
                val pages = menu.addSubMenu(getString(if (back) R.string.back_history else R.string.forward_history))
                pages.item.setIcon(R.drawable.ic_history)
                addHistoryItems(pages, back)
            }
        }
    }

    private fun reload() {
        activeTab?.webView?.reload() ?: refreshPage()
    }

    private fun goBackOrLeave() {
        val wv = activeTab?.webView
        if (wv != null && wv.canGoBack()) wv.goBack() else moveTaskToBack(true)
    }

    private fun updateAddress() {
        if (!address.hasFocus()) address.setText(activeTab?.url.orEmpty())
        updateStarButton()
    }

    /** ★ is filled while the shown page is one of the stars, so it says so without opening the menu. */
    private fun updateStarButton() {
        val url = activeTab?.takeIf { !it.isHome && it.page == null }?.url
        val starred = url != null && Star.isStarred(url, starStore.load())
        starButton.setImageResource(if (starred) R.drawable.ic_star else R.drawable.ic_star_border)
    }

    private fun focusAddress() {
        address.requestFocus()
        address.selectAll()
        getSystemService(InputMethodManager::class.java).showSoftInput(address, 0)
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(address.windowToken, 0)
        address.clearFocus()
    }

    private fun sidebarKey() = if (compact) KEY_SIDEBAR_COMPACT else KEY_SIDEBAR

    private fun applyWindowSize() {
        wideOnly.forEach { it.visibility = if (compact) View.GONE else View.VISIBLE }
        applySidebar()
        renderTabs()
    }

    /**
     * Height of tab rows and group headers (and the width of their ×). The list is dense so many tabs fit: a little
     * taller on phones for fingers, tighter on wide windows (DeX, used with a mouse or trackpad). Both stay well above
     * WCAG 2.5.8's 24px minimum target.
     */
    private fun tabRowDp(): Int = if (compact) TAB_ROW_TOUCH_DP else TAB_ROW_POINTER_DP

    private fun applySidebar() {
        val show = prefs.getBoolean(sidebarKey(), !compact)
        sidebar.visibility = if (show) View.VISIBLE else View.GONE
        scrim.visibility = if (show && compact) View.VISIBLE else View.GONE
        // The drawer covers the page, so screen readers should not reach what is underneath it.
        content.importantForAccessibility =
            if (show && compact) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        applyTabHeader()
        applySidebarWidth(
            SidebarWidth.of(tabDisplay, prefs.getInt(KEY_SIDEBAR_WIDTH, SidebarWidth.DEFAULT_DP), resources.configuration.screenWidthDp, compact),
        )
    }

    private fun sidebarWidthDp(widthDp: Int = prefs.getInt(KEY_SIDEBAR_WIDTH, SidebarWidth.DEFAULT_DP)): Int = SidebarWidth.clamp(
        widthDp,
        resources.configuration.screenWidthDp,
        compact,
    )

    /** Sizes the sidebar and, on wide windows, moves the page next to it. */
    private fun applySidebarWidth(widthDp: Int) {
        sidebar.layoutParams = (sidebar.layoutParams as FrameLayout.LayoutParams).apply { width = dp(widthDp) }
        sidebarHandle.layoutParams = (sidebarHandle.layoutParams as FrameLayout.LayoutParams).apply {
            width = dp(SidebarEdge.widthDp(compact))
            leftMargin = dp(SidebarEdge.startDp(widthDp))
            marginStart = leftMargin
        }
        // Reassign the params (not just mutate them): a changed marginStart is not re-resolved
        // after the first layout, which left a blank strip where a hidden sidebar used to be.
        val inset = if (sidebar.visibility == View.VISIBLE && !compact) dp(widthDp) else 0
        content.layoutParams = (content.layoutParams as FrameLayout.LayoutParams).apply {
            leftMargin = inset
            marginStart = inset
        }
    }

    private enum class SidebarResizeLook { IDLE, HOVERED, DRAGGING }

    /** Shows how far the resize has gone: a dim grip at rest, a lit edge on hover, and a tinted, outlined sidebar with its width while dragging. */
    private fun showSidebarResize(look: SidebarResizeLook) {
        val lit = look != SidebarResizeLook.IDLE
        val dragging = look == SidebarResizeLook.DRAGGING
        val edgeColor = when (look) {
            SidebarResizeLook.IDLE -> Palette.PANEL_DARK
            SidebarResizeLook.HOVERED -> Palette.ACCENT
            SidebarResizeLook.DRAGGING -> Palette.ACCENT_STRONG
        }
        sidebarHandleLine.setBackgroundColor(edgeColor)
        // The line runs along the inside of the sidebar's edge, which is SidebarEdge.INSIDE_DP into the handle.
        sidebarHandleLine.layoutParams = (sidebarHandleLine.layoutParams as FrameLayout.LayoutParams).apply {
            width = dp(if (dragging) SIDEBAR_DRAG_LINE_DP else 1)
            marginStart = dp(SidebarEdge.INSIDE_DP) - width
        }
        (sidebarGrip.background as GradientDrawable).setColor(if (lit) edgeColor else Palette.MUTED)
        sidebarGrip.alpha = if (lit) 1f else SIDEBAR_GRIP_IDLE_ALPHA
        sidebar.foreground = if (dragging) {
            GradientDrawable().apply {
                setColor(Palette.ACCENT_STRONG and 0x00FFFFFF or SIDEBAR_RESIZE_TINT_ALPHA)
                setStroke(dp(2), Palette.ACCENT_STRONG)
            }
        } else {
            null
        }
        sidebarWidthLabel.visibility = if (dragging) View.VISIBLE else View.GONE
    }

    /** Puts the width being dragged to, and whether it hit a bound, on the label beside the edge. */
    private fun showSidebarWidthLabel(widthDp: Int) {
        sidebarWidthLabel.text = when (SidebarWidth.limitOf(widthDp, resources.configuration.screenWidthDp, compact)) {
            SidebarWidth.Limit.MIN -> getString(R.string.sidebar_width_min, widthDp)
            SidebarWidth.Limit.MAX -> getString(R.string.sidebar_width_max, widthDp)
            SidebarWidth.Limit.NONE -> getString(R.string.sidebar_width_value, widthDp)
        }
    }

    /** Drags the sidebar's edge to resize it; a double tap (double-click) goes back to the default width. */
    private inner class SidebarResizer : View.OnTouchListener {
        private var startX = 0f
        private var startWidthDp = 0
        private var widthDp = 0
        private var dragging = false
        private var hovered = false
        private val doubleTap = GestureDetector(this@MainActivity, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                widthDp = sidebarWidthDp(SidebarWidth.DEFAULT_DP)
                applySidebarWidth(widthDp)
                prefs.edit().putInt(KEY_SIDEBAR_WIDTH, widthDp).apply()
                return true
            }
        })

        /** Lights the edge while a mouse pointer is over it. */
        fun hover(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER -> hovered = true
                MotionEvent.ACTION_HOVER_EXIT -> hovered = false
                else -> return false
            }
            if (!dragging) showSidebarResize(if (hovered) SidebarResizeLook.HOVERED else SidebarResizeLook.IDLE)
            return false
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, event: MotionEvent): Boolean {
            // On the second tap the reset is stored first, so the drag that ACTION_DOWN starts begins from it.
            doubleTap.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startWidthDp = sidebarWidthDp()
                    widthDp = startWidthDp
                    dragging = true
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    showSidebarWidthLabel(widthDp)
                    showSidebarResize(SidebarResizeLook.DRAGGING)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - startX) / resources.displayMetrics.density
                    val next = sidebarWidthDp(startWidthDp + dx.toInt())
                    if (next != widthDp) {
                        widthDp = next
                        applySidebarWidth(next)
                        showSidebarWidthLabel(next)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    showSidebarResize(if (hovered) SidebarResizeLook.HOVERED else SidebarResizeLook.IDLE)
                    prefs.edit().putInt(KEY_SIDEBAR_WIDTH, widthDp).apply()
                }
                else -> return false
            }
            return true
        }
    }

    private fun setSidebarVisible(show: Boolean) {
        prefs.edit().putBoolean(sidebarKey(), show).apply()
        applySidebar()
    }

    private fun toggleSidebar() = setSidebarVisible(sidebar.visibility != View.VISIBLE)

    /** On a phone the sidebar is a drawer: picking something from it closes it. */
    private fun closeSidebarIfCompact() {
        if (compact && sidebar.visibility == View.VISIBLE) setSidebarVisible(false)
    }

    /** Where the browser bar goes, as saved in Settings (bottom until the user picks). */
    private fun barPosition(): BarPosition = BarPosition.decode(prefs.getString(KEY_BAR_POSITION, null))

    /** Saves where the browser bar goes and moves it there right away. */
    private fun setBarPosition(position: BarPosition) {
        prefs.edit().putString(KEY_BAR_POSITION, position.name).apply()
        placeBar(position)
    }

    /** Moves the browser bar and the progress bar above or below the page, leaving the page (and its WebViews) attached. */
    private fun placeBar(position: BarPosition) {
        hideSuggestions()
        root.removeView(toolbar)
        root.removeView(progress)
        position.stack(toolbar, progress, body).forEachIndexed { i, row -> if (row !== body) root.addView(row, i) }
    }

    private fun setFullscreen(enabled: Boolean) {
        fullscreen = enabled
        prefs.edit().putBoolean(KEY_FULLSCREEN, enabled).apply()
        applyFullscreen()
    }

    /** Hides the status and navigation bars; swiping from an edge shows them for a moment. */
    private fun applyFullscreen() {
        fullscreenButton.setImageResource(if (fullscreen) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val controller = window.insetsController ?: return
            if (fullscreen) {
                controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsets.Type.systemBars())
            } else {
                controller.show(WindowInsets.Type.systemBars())
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (fullscreen) {
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            } else {
                0
            }
        }
    }

    /** Changes the current tab's text size; it is saved with the tab in the session. */
    private fun setTextZoom(change: (Int) -> Int) {
        val tab = activeTab ?: return
        tab.textZoom = TextZoom.clamp(change(tab.textZoom))
        tab.webView?.settings?.textZoom = tab.textZoom
        // Replace the previous toast so a pinch through several steps shows only the latest value.
        textZoomToast?.cancel()
        textZoomToast = Toast.makeText(this, getString(R.string.text_size_toast, tab.textZoom), Toast.LENGTH_SHORT)
            .apply { show() }
        persist()
    }

    private fun userAgent(): String? = if (desktopMode) UserAgent.desktop(defaultUserAgent) else null

    private fun setDesktopMode(enabled: Boolean) {
        desktopMode = enabled
        prefs.edit().putBoolean(KEY_DESKTOP, enabled).apply()
        tabs.forEach { it.webView?.settings?.userAgentString = userAgent() }
        reload()
    }

    private fun perform(action: ShortcutAction) {
        when (action) {
            ShortcutAction.NEW_TAB -> newTab()
            ShortcutAction.CLOSE_TAB -> closeTab(activeIndex)
            ShortcutAction.REOPEN_TAB -> reopenClosedTab()
            ShortcutAction.NEXT_TAB -> activate((activeIndex + 1).mod(tabs.size))
            ShortcutAction.PREV_TAB -> activate((activeIndex - 1).mod(tabs.size))
            ShortcutAction.TAB_1, ShortcutAction.TAB_2, ShortcutAction.TAB_3, ShortcutAction.TAB_4,
            ShortcutAction.TAB_5, ShortcutAction.TAB_6, ShortcutAction.TAB_7, ShortcutAction.TAB_8 ->
                activate((action.ordinal - ShortcutAction.TAB_1.ordinal).coerceAtMost(tabs.lastIndex))
            ShortcutAction.LAST_TAB -> activate(tabs.lastIndex)
            ShortcutAction.SEARCH_TABS -> searchTabsDialog()
            ShortcutAction.SHOW_HISTORY -> openPage(InternalPage.HISTORY)
            ShortcutAction.SHOW_SETTINGS -> openPage(InternalPage.SETTINGS)
            ShortcutAction.SHOW_USER_SCRIPTS -> openPage(InternalPage.USER_SCRIPTS)
            ShortcutAction.TOGGLE_PIN -> activeTab?.let { togglePin(it) }
            ShortcutAction.FOCUS_ADDRESS -> focusAddress()
            ShortcutAction.RELOAD -> reload()
            ShortcutAction.BACK -> goBack()
            ShortcutAction.FORWARD -> goForward()
            ShortcutAction.ZOOM_IN -> setTextZoom { TextZoom.larger(it) }
            ShortcutAction.ZOOM_OUT -> setTextZoom { TextZoom.smaller(it) }
            ShortcutAction.ZOOM_RESET -> setTextZoom { TextZoom.DEFAULT }
            ShortcutAction.TOGGLE_SIDEBAR -> toggleSidebar()
            ShortcutAction.TOGGLE_FULLSCREEN -> setFullscreen(!fullscreen)
            ShortcutAction.SAVE_SESSION -> saveSessionDialog()
            ShortcutAction.SHOW_STARS -> showStarMenu(starButton)
            ShortcutAction.LINK_HINTS -> showLinkHints(newTab = false)
            ShortcutAction.LINK_HINTS_NEW_TAB -> showLinkHints(newTab = true)
            ShortcutAction.OPEN_TERMUX -> openTermux()
            ShortcutAction.SHOW_SHORTCUTS -> showShortcutSettings()
        }
    }

    // ---- Shortcut settings --------------------------------------------------------------

    /** Opens Settings at its keyboard shortcuts. */
    private fun showShortcutSettings() {
        openPage(InternalPage.SETTINGS)
        pageScroll.post { shortcutsHeading?.let { pageScroll.smoothScrollTo(0, it.top) } }
    }

    /** Every operation and its keys as a two-column table; picking a row edits its keys. */
    private fun addShortcutTable(list: LinearLayout) {
        list.addView(shortcutRow(getString(R.string.shortcut_column_action), getString(R.string.shortcut_column_keys), header = true))
        ShortcutAction.entries.forEachIndexed { i, action ->
            val bindings = keymap.bindingsFor(action)
            val keys = bindings.joinToString(", ") { it.label() }.ifEmpty { getString(R.string.none) }
            list.addView(shortcutRow(actionLabel(action), keys, bindings, striped = i % 2 == 1) { shortcutActions(action) })
        }
        list.addView(listRow(getString(R.string.reset_all), null, {
            confirm(getString(R.string.reset_all_confirm)) { updateKeymap(Keymap.DEFAULT) }
        }, icon = kindIcon(R.drawable.ic_restore)))
    }

    /** One key drawn as a keycap, so a shortcut reads like the keys to press. */
    private fun keycap(key: String) = TextView(this).apply {
        text = key
        textSize = 12f
        typeface = Typeface.MONOSPACE
        setTextColor(Palette.TEXT)
        setPadding(dp(6), dp(1), dp(6), dp(2))
        background = GradientDrawable().apply {
            cornerRadius = dp(4).toFloat()
            setColor(Palette.INPUT)
            setStroke(dp(1), Palette.MUTED)
        }
    }

    /** The keys of [bindings] as rows of keycaps, one row per binding, or "None". */
    private fun keycaps(bindings: List<KeyBinding>): View {
        if (bindings.isEmpty()) {
            return TextView(this).apply {
                text = getString(R.string.none)
                textSize = 13f
                setTextColor(Palette.MUTED)
            }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            bindings.forEachIndexed { i, binding ->
                addView(LinearLayout(context).apply {
                    gravity = Gravity.END or Gravity.CENTER_VERTICAL
                    binding.keys().forEachIndexed { k, key ->
                        addView(keycap(key), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { if (k > 0) marginStart = dp(3) })
                    }
                }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { if (i > 0) topMargin = dp(4) })
            }
        }
    }

    /**
     * A row of the shortcut table: the operation and its keys, as keycaps when [bindings] is given (the header has
     * none). Screen readers hear the operation and the keys in words.
     */
    private fun shortcutRow(
        action: String,
        keys: String,
        bindings: List<KeyBinding>? = null,
        header: Boolean = false,
        striped: Boolean = false,
        onClick: (() -> Unit)? = null,
    ): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(TOUCH_TARGET_DP)
        setPadding(dp(10), dp(8), dp(10), dp(8))
        background = when {
            header -> ColorDrawable(Palette.PANEL_DARK)
            onClick != null -> rippleBackground()
            else -> null
        }
        if (striped) foreground = ColorDrawable(STRIPE_COLOR)
        addView(TextView(context).apply {
            text = action
            textSize = if (header) 12f else 14f
            setTextColor(if (header) Palette.MUTED else Palette.TEXT)
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val keysView = if (bindings == null) {
            TextView(context).apply {
                text = keys
                textSize = 12f
                setTextColor(Palette.MUTED)
                gravity = Gravity.END
            }
        } else {
            keycaps(bindings)
        }
        addView(keysView, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12) })
        if (bindings != null) contentDescription = "$action, $keys"
        if (onClick != null) setOnClickListener { onClick() }
    }

    private fun shortcutActions(action: ShortcutAction) {
        val defaults = action.defaults.joinToString(" / ") { it.label() }.ifEmpty { getString(R.string.none) }
        val choices = arrayOf(getString(R.string.add_key), getString(R.string.remove_keys), getString(R.string.reset_to_default, defaults))
        AlertDialog.Builder(this)
            .setTitle(actionLabel(action))
            .setItems(choices) { _, which ->
                when (which) {
                    0 -> captureKey(action)
                    1 -> updateKeymap(keymap.clear(action))
                    2 -> updateKeymap(keymap.reset(action))
                }
            }
            .show()
    }

    private fun captureKey(action: ShortcutAction) {
        val dialog = AlertDialog.Builder(this)
            .setTitle(actionLabel(action))
            .setMessage(getString(R.string.press_key))
            .setNegativeButton(getString(R.string.cancel), null)
            .create()
        // The dialog sees keys before its buttons, so every key (Enter and Tab included) can be captured.
        dialog.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN || KeyEvent.isModifierKey(keyCode)) return@setOnKeyListener true
            if (keyCode == KeyEvent.KEYCODE_ESCAPE || keyCode == KeyEvent.KEYCODE_BACK) {
                dialog.dismiss()
                return@setOnKeyListener true
            }
            val binding = KeyBinding.of(event)
            if (!binding.isUsableShortcut()) {
                toast(getString(R.string.key_not_usable, binding.label()))
                return@setOnKeyListener true
            }
            val previous = keymap.actionFor(binding)
            updateKeymap(keymap.assign(action, binding))
            if (previous != null && previous != action) toast(getString(R.string.key_moved, binding.label(), actionLabel(previous)))
            dialog.dismiss()
            true
        }
        dialog.show()
    }

    // ---- Backup export / import ----------------------------------------------------------

    /** Asks which sections to export, then where to save the file (the result arrives in [onActivityResult]). */
    private fun exportBackup() {
        val boxes = BackupSection.entries.associateWith { section ->
            CheckBox(this).apply {
                text = getString(section.labelRes)
                isChecked = true
                minHeight = dp(TOUCH_TARGET_DP)
            }
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.export_title))
            .setView(ScrollView(this).apply { addView(form(*boxes.values.toTypedArray())) })
            .setPositiveButton(getString(R.string.export_button)) { _, _ ->
                val selected = boxes.filterValues { it.isChecked }.keys
                if (selected.isEmpty()) return@setPositiveButton
                exportSections = selected
                val name = "ws-backup-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".json"
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(Backup.MIME_TYPE)
                    .putExtra(Intent.EXTRA_TITLE, name)
                startDocumentPicker(intent, REQUEST_EXPORT_SETTINGS)
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun importBackup() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            // Files from chat apps or Drive are often typed text/plain or octet-stream rather than JSON.
            .setType("*/*")
        startDocumentPicker(intent, REQUEST_IMPORT_SETTINGS)
    }

    private fun startDocumentPicker(intent: Intent, requestCode: Int) {
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, requestCode)
        } catch (e: ActivityNotFoundException) {
            toast(getString(R.string.settings_file_failed))
        }
    }

    /**
     * Writes the chosen sections to [uri]. What lives in memory or SharedPreferences is read here; the history,
     * user scripts and the write itself run on the history thread, since the history is only read there.
     */
    private fun writeBackup(uri: Uri, sections: Set<BackupSection>) {
        val open = snapshot()
        // The list may hold an older copy of the open session; the file should have what is on screen.
        val named = sessionStore.listNamed().let { if (open.name != null) Session.upsert(it, open) else it }
        val base = Backup(
            exportedAt = System.currentTimeMillis(),
            appVersion = packageInfo().versionName,
            settings = currentAppSettings(),
            keymap = keymap,
            stars = starStore.load(),
            sessions = SessionsBackup(open, named),
        )
        val resolver = contentResolver
        historyStore.load { visits ->
            val written = runCatching {
                val backup = Backup(
                    base.exportedAt, base.appVersion, base.settings, base.keymap, base.stars, base.sessions,
                    userScripts = userScriptStore.backups(),
                    history = visits,
                ).only(sections)
                resolver.openOutputStream(uri, "wt")?.use { it.write(backup.encode().toByteArray()) } != null
            }.getOrDefault(false)
            runOnUiThread {
                if (!isDestroyed) toast(getString(if (written) R.string.settings_exported else R.string.settings_file_failed))
            }
        }
    }

    /** The app-wide settings; sidebar ones the user never changed are left out so the other device keeps its defaults. */
    private fun currentAppSettings() = AppSettings(
        desktopMode = desktopMode,
        fullscreen = fullscreen,
        sidebarVisible = if (prefs.contains(KEY_SIDEBAR)) prefs.getBoolean(KEY_SIDEBAR, true) else null,
        sidebarVisibleCompact = if (prefs.contains(KEY_SIDEBAR_COMPACT)) prefs.getBoolean(KEY_SIDEBAR_COMPACT, false) else null,
        sidebarWidthDp = if (prefs.contains(KEY_SIDEBAR_WIDTH)) prefs.getInt(KEY_SIDEBAR_WIDTH, SidebarWidth.DEFAULT_DP) else null,
        historyRetention = historyRetention(),
        termuxPlacement = termuxPlacement(),
        barPosition = barPosition(),
    )

    /** Reads and checks a backup off the main thread, then lets the user pick what to import. */
    private fun readBackup(uri: Uri) {
        val resolver = contentResolver
        try {
            io.execute {
                val result = runCatching {
                    val bytes = resolver.openInputStream(uri)?.use { Backup.readAtMost(it, Backup.MAX_BYTES) } ?: error("cannot open $uri")
                    bytes?.let { Backup.decode(String(it)) }
                }
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    val backup = result.getOrNull()
                    val error = result.exceptionOrNull()
                    when {
                        error is BackupRejectedException -> backupRejectedDialog(error.problems)
                        result.isFailure -> toast(getString(R.string.settings_file_failed))
                        backup == null -> toast(getString(R.string.backup_too_large, Backup.MAX_BYTES shr 20))
                        backup.sections.isEmpty() -> toast(getString(R.string.backup_empty))
                        else -> importBackupDialog(backup)
                    }
                }
            }
        } catch (e: RejectedExecutionException) {
            toast(getString(R.string.settings_file_failed))
        }
    }

    /** Says why a file cannot be imported: a newer format on its own, otherwise the first problems found. */
    private fun backupRejectedDialog(problems: List<BackupProblem>) {
        val wholeFile = setOf(BackupProblemKind.NEWER_VERSION, BackupProblemKind.NOT_JSON, BackupProblemKind.NOT_BACKUP, BackupProblemKind.UNSUPPORTED_VERSION)
        val lines = problems.take(BACKUP_PROBLEMS_SHOWN).map {
            if (it.kind in wholeFile) getString(it.kind.messageRes, it.detail) else getString(it.kind.messageRes, it.path, it.detail)
        }
        val more = problems.size - lines.size
        val message = if (problems.singleOrNull()?.kind in wholeFile) {
            lines.single()
        } else {
            val rest = if (more > 0) resources.getQuantityString(R.plurals.backup_more_problems, more, more) else null
            (listOf(getString(R.string.backup_rejected_nothing_imported)) + lines.map { "• $it" } + listOfNotNull(rest)).joinToString("\n")
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.backup_rejected_title))
            .setMessage(message)
            .setPositiveButton(getString(R.string.close), null)
            .show()
    }

    /** Shows what the file holds; each section can be ticked and, where it makes sense, merged or replaced. */
    private fun importBackupDialog(backup: Backup) {
        val info = listOfNotNull(
            backup.exportedAt?.let { getString(R.string.backup_info, formatTime(it), backup.appVersion ?: "-") },
        )
        val views = mutableListOf<View>()
        val choices = backup.sections.associateWith { section ->
            val label = getString(R.string.backup_section_count, getString(section.labelRes), backup.count(section) ?: 0)
            val box = CheckBox(this).apply {
                text = label
                isChecked = true
                minHeight = dp(TOUCH_TARGET_DP)
            }
            views += box
            val modes = section.modes.associateWith { mode ->
                RadioButton(this).apply {
                    id = View.generateViewId()
                    text = getString(mode.labelRes)
                    isChecked = mode == section.defaultMode
                    minHeight = dp(TOUCH_TARGET_DP)
                }
            }
            if (modes.size > 1) {
                val group = RadioGroup(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(dp(GROUP_INDENT_DP * 2), 0, 0, 0)
                    modes.values.forEach { addView(it) }
                }
                box.setOnCheckedChangeListener { _, checked -> modes.values.forEach { it.isEnabled = checked } }
                views += group
            } else {
                views += TextView(this).apply {
                    text = getString(R.string.backup_replaces)
                    setPadding(dp(GROUP_INDENT_DP * 2), 0, 0, dp(8))
                }
            }
            box to modes
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.import_title))
            .apply { if (info.isNotEmpty()) setMessage(info.joinToString("\n")) }
            .setView(ScrollView(this).apply { addView(form(*views.toTypedArray())) })
            .setPositiveButton(getString(R.string.import_button)) { _, _ ->
                val picked = choices.filterValues { (box, _) -> box.isChecked }
                    .mapValues { (_, choice) -> choice.second.entries.first { it.value.isChecked }.key }
                val replaced = picked.filterValues { it == ImportMode.REPLACE }.keys
                when {
                    picked.isEmpty() -> Unit
                    replaced.isEmpty() -> applyBackup(backup, picked)
                    else -> confirm(getString(R.string.import_replace_confirm, replaced.joinToString { getString(it.labelRes) })) {
                        applyBackup(backup, picked)
                    }
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    /** Imports the picked sections in [BackupSection] order, each the way [BackupMerge] describes. */
    private fun applyBackup(backup: Backup, picked: Map<BackupSection, ImportMode>) {
        for ((section, mode) in picked.entries.sortedBy { it.key.ordinal }) {
            when (section) {
                BackupSection.SETTINGS -> backup.settings?.let { applyAppSettings(it) }
                BackupSection.SHORTCUTS -> backup.keymap?.let { updateKeymap(it) }
                BackupSection.STARS -> backup.stars?.let { starStore.save(BackupMerge.stars(starStore.load(), it, mode)) }
                BackupSection.SESSIONS -> backup.sessions?.let {
                    val imported = it.toImport(getString(R.string.imported_session_name, formatTime(it.current?.savedAt ?: System.currentTimeMillis())))
                    sessionStore.replaceNamed(BackupMerge.sessions(sessionStore.listNamed(), imported, mode))
                }
                BackupSection.USER_SCRIPTS -> backup.userScripts?.let {
                    val plan = BackupMerge.userScripts(userScriptStore.backups(), it, mode)
                    plan.write.forEach { s -> userScriptStore.restore(s) }
                    plan.delete.forEach { id -> userScriptStore.delete(id) }
                }
                BackupSection.HISTORY -> backup.history?.let { historyStore.import(it, mode) }
            }
        }
        refreshLists()
        toast(getString(R.string.settings_imported))
    }

    /** Applies the settings the file has, leaving the others as they are. */
    private fun applyAppSettings(settings: AppSettings) {
        settings.desktopMode?.takeIf { it != desktopMode }?.let { setDesktopMode(it) }
        settings.fullscreen?.let { setFullscreen(it) }
        settings.barPosition?.let { setBarPosition(it) }
        prefs.edit().apply {
            settings.sidebarVisible?.let { putBoolean(KEY_SIDEBAR, it) }
            settings.sidebarVisibleCompact?.let { putBoolean(KEY_SIDEBAR_COMPACT, it) }
            settings.sidebarWidthDp?.let { putInt(KEY_SIDEBAR_WIDTH, it) }
            settings.historyRetention?.let { putString(KEY_HISTORY_RETENTION, it.name) }
            settings.termuxPlacement?.let { putString(KEY_TERMUX_PLACEMENT, it.name) }
        }.apply()
        settings.historyRetention?.let {
            historyStore.retention = it
            historyStore.prune()
        }
        applySidebar()
    }

    private fun updateKeymap(updated: Keymap) {
        keymap = updated
        keymapStore.save(updated)
        refreshShortcutHints()
        refreshPage()
    }

    // ---- Home screen widgets ----------------------------------------------------------

    /** Turns the home screen widget on or off for [tab]'s page; turning it on saves the page's content at once. */
    private fun toggleWidgetPage(tab: BrowserTab) {
        val url = tab.url
        if (widgetPageStore.toggle(url, tab.title)) {
            toast(getString(R.string.widget_page_on))
            captureWidget(tab)
        } else {
            toast(getString(R.string.widget_page_off))
            snapshotIo.execute {
                widgetSnapshotStore.delete(url)
                PageWidgets.refresh(applicationContext, url)
            }
        }
    }

    /** Saves a widget page's content a few times after it loads, since pages such as GitHub's draw it after loading. */
    private fun scheduleWidgetCapture(tab: BrowserTab, url: String?) {
        if (url == null || !widgetPageStore.isWidgetPage(url)) return
        widgetHandler.removeCallbacksAndMessages(tab)
        WIDGET_CAPTURE_DELAYS_MS.forEach { delay -> widgetHandler.postDelayed({ captureWidget(tab) }, tab, delay) }
    }

    /** Reads what [tab]'s page shows now and saves it for the widgets, when the page is a widget page. */
    private fun captureWidget(tab: BrowserTab) {
        val view = tab.webView ?: return
        val url = view.url ?: return
        if (tabs.none { it === tab } || !widgetPageStore.isWidgetPage(url)) return
        digestCapture.capture(url, { script, result -> view.evaluateJavascript(script) { result(it) } }) { digest ->
            if (digest == null || tab.webView !== view) return@capture
            val snapshot = WidgetSnapshot(url, System.currentTimeMillis(), digest)
            // The executor is shut down with the activity; a capture that finishes after that is simply dropped.
            runCatching {
                snapshotIo.execute {
                    runCatching { widgetSnapshotStore.save(snapshot) }
                    PageWidgets.refresh(applicationContext, url)
                }
            }
        }
    }

    /** Opens a tapped widget's page: switches to a tab already showing it, otherwise opens it in a new tab. */
    private fun openWidgetPage(url: String?) {
        if (url == null || !WidgetPages.isEligible(url)) return
        hideSuggestions()
        when (val target = WidgetRouting.target(url, tabs.map { it.url }, activeIndex)) {
            is PageTarget.Switch -> selectTab(target.index)
            else -> {
                closeSidebarIfCompact()
                newTab(url)
            }
        }
    }

    // ---- Page snapshots ---------------------------------------------------------------

    /** Keeps a picture of the page in view, so it shows at once if Android ends the app in the background. */
    private fun saveSnapshot() {
        val tab = activeTab ?: return
        val wv = tab.webView ?: return
        if (tab.snapshot != null || wv.progress < 100 || wv.contentHeight == 0 || wv.width == 0 || wv.height == 0) return
        val bitmap = runCatching { Bitmap.createBitmap(wv.width, wv.height, Bitmap.Config.RGB_565) }.getOrNull() ?: return
        // A WebView draws its whole document; shifting by the scroll position leaves the part in view.
        Canvas(bitmap).apply { translate(-wv.scrollX.toFloat(), -wv.scrollY.toFloat()) }.let { wv.draw(it) }
        snapshotStore.save(tab.url, bitmap, System.currentTimeMillis())
    }

    /** Shows the page's last snapshot over a WebView that has just started loading it again. */
    @SuppressLint("ClickableViewAccessibility")
    private fun coverWithSnapshot(tab: BrowserTab) {
        val bitmap = snapshotStore.load(tab.url, System.currentTimeMillis()) ?: return
        val cover = ImageView(this)
        cover.setImageBitmap(bitmap)
        cover.scaleType = ImageView.ScaleType.MATRIX
        cover.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            val width = right - left
            if (PageSnapshots.fits(bitmap.width, bitmap.height, width, bottom - top)) {
                val scale = width.toFloat() / bitmap.width
                cover.imageMatrix = Matrix().apply { setScale(scale, scale) }
            } else {
                // Laid out at another size (e.g. phone vs DeX), the picture would not match the page.
                cover.visibility = View.INVISIBLE
                cover.post { if (tab.snapshot === cover) uncover(tab) }
            }
        }
        // Any touch or wheel goes on to the live page underneath.
        cover.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN) uncover(tab)
            false
        }
        cover.setOnGenericMotionListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_SCROLL) uncover(tab)
            false
        }
        webArea.addView(cover, MATCH_PARENT, MATCH_PARENT)
        tab.snapshot = cover
    }

    /** Removes the tab's snapshot, leaving its live page in view. */
    private fun uncover(tab: BrowserTab) {
        val cover = tab.snapshot ?: return
        tab.snapshot = null
        webArea.removeView(cover)
    }

    // ---- Sessions -----------------------------------------------------------------------

    private fun snapshot() =
        Session(sessionName, tabs.map { it.state() }, activeIndex.coerceAtLeast(0), System.currentTimeMillis(), tabDisplay, groups, sessionAutosave)

    /** Auto-saves the open tabs so the work is there on next launch (and in the named session). */
    private fun persist() {
        if (!restoring) sessionStore.saveCurrent(snapshot())
    }

    private fun restoreSession(session: Session?) {
        restoring = true
        tabs.forEach { destroyWebView(it) }
        tabs.clear()
        sessionName = session?.name
        sessionAutosave = session?.autosave ?: false
        tabDisplay = session?.tabDisplay ?: TabDisplay.DEFAULT
        groups = GroupColors.fillMissing(session?.groups.orEmpty())
        session?.tabs?.forEach { tabs.add(it.toTab()) }
        activeIndex = session?.activeIndex ?: 0
        reorderTabs(TabOrder.pinnedFirst(tabs) { it.pinned })
        applyPlacement(TabGroups.normalize(tabs.map { it.slot() }, groups))
        val index = activeIndex
        activeIndex = -1
        restoring = false
        activate(index)
        applySidebar()
        refreshLists()
    }

    private fun switchSession(target: Session?) {
        closeSidebarIfCompact()
        if (target != null && target.name == sessionName) return
        val current = snapshot()
        when {
            current.name != null -> sessionStore.saveNamed(current)
            // Never drop unsaved work when switching away from it.
            current.tabs.any { it.url.isNotBlank() } ->
                sessionStore.saveNamed(current.copy(name = getString(R.string.autosave_name, formatTime(current.savedAt)), autosave = true))
        }
        restoreSession(target?.name?.let { sessionStore.findNamed(it) } ?: target)
    }

    private fun saveSessionDialog() {
        val input = dialogInput(getString(R.string.session_name), sessionName ?: getString(R.string.default_session_name, formatTime(System.currentTimeMillis())))
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.save_session))
            .setMessage(getString(R.string.save_session_message))
            .setView(form(input))
            .setPositiveButton(getString(R.string.save)) { _, _ ->
                val name = input.text.toString().trim().ifEmpty { return@setPositiveButton }
                sessionName = name
                sessionAutosave = false
                sessionStore.saveNamed(snapshot())
                persist()
                refreshLists()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun sessionActions(session: Session) {
        val name = session.name ?: return
        val actions = arrayOf(getString(R.string.open), getString(R.string.add_tabs_to_current), getString(R.string.rename), getString(R.string.delete))
        AlertDialog.Builder(this)
            .setTitle(name)
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> switchSession(session)
                    1 -> {
                        session.tabs.forEach { insertTab(tabs.size, it.toTab()) }
                        renderTabs()
                        persist()
                    }
                    2 -> renameSessionDialog(name)
                    3 -> confirm(getString(R.string.delete_confirm, name)) {
                        sessionStore.deleteNamed(name)
                        if (sessionName == name) sessionName = null
                        persist()
                        refreshLists()
                    }
                }
            }
            .show()
    }

    private fun renameSessionDialog(oldName: String) {
        val input = dialogInput(getString(R.string.session_name), oldName)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.rename))
            .setView(form(input))
            .setPositiveButton(getString(R.string.rename_button)) { _, _ ->
                val newName = input.text.toString().trim()
                val stored = sessionStore.findNamed(oldName)
                if (newName.isEmpty() || newName == oldName || stored == null) return@setPositiveButton
                sessionStore.deleteNamed(oldName)
                sessionStore.saveNamed(stored.copy(name = newName, autosave = false))
                if (sessionName == oldName) {
                    sessionName = newName
                    sessionAutosave = false
                }
                persist()
                refreshLists()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    // ---- Stars --------------------------------------------------------------------------

    private fun starActions(star: Star) {
        val actions = arrayOf(getString(R.string.edit), getString(R.string.move_up), getString(R.string.move_down), getString(R.string.open_in_external_browser), getString(R.string.delete))
        AlertDialog.Builder(this)
            .setTitle(star.name)
            .setItems(actions) { _, which ->
                val list = starStore.load().toMutableList()
                val i = list.indexOfFirst { it.id == star.id }
                if (i < 0) return@setItems
                when (which) {
                    0 -> editStarDialog(star)
                    1 -> if (i > 0) Collections.swap(list, i, i - 1)
                    2 -> if (i < list.lastIndex) Collections.swap(list, i, i + 1)
                    3 -> openExternal(star.url)
                    4 -> list.removeAt(i)
                }
                if (which in 1..4) {
                    starStore.save(list)
                    refreshLists()
                }
            }
            .show()
    }

    private fun editStarDialog(star: Star?, name: String = "", url: String = "") {
        val nameInput = dialogInput(getString(R.string.name), star?.name ?: name)
        val urlInput = dialogInput("URL", star?.url ?: url).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        val external = CheckBox(this).apply {
            text = getString(R.string.external_checkbox)
            isChecked = star?.external ?: false
        }
        AlertDialog.Builder(this)
            .setTitle(if (star == null) getString(R.string.add_star) else getString(R.string.edit_star))
            .setView(form(nameInput, urlInput, external))
            .setPositiveButton(getString(R.string.save)) { _, _ ->
                val resolved = UrlInput.resolve(urlInput.text.toString()) ?: return@setPositiveButton
                val updated = Star(
                    id = star?.id ?: Star.newId(),
                    name = nameInput.text.toString().trim().ifEmpty { Uri.parse(resolved).host ?: resolved },
                    url = resolved,
                    external = external.isChecked,
                )
                val list = starStore.load()
                starStore.save(if (star == null) list + updated else list.map { if (it.id == star.id) updated else it })
                refreshLists()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    // ---- User scripts -------------------------------------------------------------------

    /** The current page's user script commands (`GM_registerMenuCommand`) in ⋮; nothing when it has none. */
    private fun addScriptCommandsMenu(menu: Menu) {
        val bridge = activeTab?.userScripts ?: return
        val commands = bridge.menuCommands
        if (commands.isEmpty()) return
        menu.addSubMenu(getString(R.string.script_commands)).apply {
            item.setIcon(R.drawable.ic_code)
            commands.forEach { command ->
                add(getString(R.string.menu_command, command.caption, command.scriptName))
                    .setOnMenuItemClickListener { bridge.runCommand(command); true }
            }
        }
    }

    /** A small outlined label, e.g. "built in" next to a script. */
    private fun badge(text: String) = TextView(this).apply {
        this.text = text
        textSize = 11f
        setTextColor(Palette.MUTED)
        setPadding(dp(6), dp(1), dp(6), dp(2))
        background = GradientDrawable().apply {
            cornerRadius = dp(8).toFloat()
            setStroke(dp(1), Palette.MUTED)
        }
    }

    /** The User scripts page: installing, then every script with its state, an on / off switch and its actions. */
    private fun renderUserScriptsPage(list: LinearLayout) {
        list.addView(listRow(getString(R.string.install_script_from_url), null, { installFromUrlDialog() }, icon = kindIcon(R.drawable.ic_link)))
        list.addView(listRow(getString(R.string.install_script_from_file), null, { pickUserScriptFile() }, icon = kindIcon(R.drawable.ic_file)))
        list.addView(listRow(getString(R.string.find_user_scripts), GREASY_FORK_URL, { newTab(GREASY_FORK_URL, index = activeIndex + 1) }, icon = kindIcon(R.drawable.ic_public)))
        list.addView(sectionLabel(getString(R.string.installed_user_scripts)))
        val scripts = userScriptStore.list()
        if (scripts.isEmpty()) list.addView(pageNote(getString(R.string.user_scripts_empty)))
        scripts.forEach { list.addView(userScriptRow(it)) }
    }

    /**
     * A script's name, version, stored values and where it runs; tapping it opens its actions. The switch shows and
     * changes whether it runs, and a "built in" badge marks the scripts that come with ws.
     */
    private fun userScriptRow(script: UserScript): View {
        val values = userScriptStore.valueKeys(script.id).size
        val runsOn = (script.meta.matches + script.meta.includes).ifEmpty { listOf(getString(R.string.user_script_everywhere)) }
        val subtitle = listOfNotNull(
            resources.getQuantityString(R.plurals.user_script_values, values, values).takeIf { values > 0 },
            runsOn.joinToString(", "),
        ).joinToString(" · ")
        val title = "${script.meta.name} ${script.meta.version}".trim()
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                listRow(title, subtitle, { userScriptActions(script) }, { userScriptActions(script) }, icon = kindIcon(R.drawable.ic_code)),
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f),
            )
            if (script.builtin) addView(badge(getString(R.string.user_script_builtin)))
            addView(Switch(context).apply {
                isChecked = script.enabled
                contentDescription = getString(R.string.run_user_script, script.meta.name)
                minWidth = dp(TOUCH_TARGET_DP)
                minHeight = dp(TOUCH_TARGET_DP)
                setPadding(dp(8), 0, dp(10), 0)
                setOnCheckedChangeListener { _, on ->
                    userScriptStore.setEnabled(script.id, on)
                    refreshPage()
                }
            })
        }
    }

    /** A built-in script can be turned off or reset but not deleted; it is updated with the app, not from the web. */
    private fun userScriptActions(script: UserScript) {
        val values = userScriptStore.valueKeys(script.id).size
        val actions = listOfNotNull<Pair<String, () -> Unit>>(
            getString(if (script.enabled) R.string.disable else R.string.enable) to {
                userScriptStore.setEnabled(script.id, !script.enabled)
                refreshPage()
            },
            getString(R.string.details) to { userScriptDetails(script) },
            (getString(R.string.stored_values, values) to { userScriptValues(script) }).takeIf { values > 0 },
            (getString(R.string.check_for_update) to { updateUserScript(script) }).takeUnless { script.builtin },
            (getString(R.string.reset_user_script) to {
                confirm(getString(R.string.reset_user_script_confirm, script.meta.name)) {
                    builtinScripts.reset(script.id)
                    toast(getString(R.string.user_script_reset, script.meta.name))
                    refreshPage()
                }
            }).takeIf { builtinScripts.isBundled(script.id) },
            (getString(R.string.delete) to {
                confirm(getString(R.string.delete_user_script_confirm, script.meta.name)) {
                    userScriptStore.delete(script.id)
                    refreshPage()
                }
            }).takeUnless { script.builtin },
        )
        AlertDialog.Builder(this)
            .setTitle(script.meta.name)
            .setItems(actions.map { it.first }.toTypedArray()) { _, which -> actions[which].second() }
            .show()
    }

    private fun userScriptDetails(script: UserScript) {
        AlertDialog.Builder(this)
            .setTitle(script.meta.name)
            .setMessage(userScriptSummary(script, null))
            .setPositiveButton(getString(R.string.close), null)
            .show()
    }

    /**
     * What a script keeps with `GM_setValue` (e.g. the sites the Vim keys are off on); picking one deletes it, so a
     * script's per-site choices can be undone here.
     */
    private fun userScriptValues(script: UserScript) {
        val keys = userScriptStore.valueKeys(script.id).sorted()
        if (keys.isEmpty()) return
        val items = keys.map { key -> "$key = ${userScriptStore.getValue(script.id, key).orEmpty().take(VALUE_PREVIEW_CHARS)}" }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.stored_values, keys.size))
            .setItems(items.toTypedArray()) { _, which ->
                confirm(getString(R.string.delete_confirm, keys[which])) {
                    userScriptStore.deleteValue(script.id, keys[which])
                    refreshPage()
                }
            }
            .setNeutralButton(getString(R.string.delete_all)) { _, _ ->
                confirm(getString(R.string.delete_all_values_confirm, script.meta.name)) {
                    keys.forEach { userScriptStore.deleteValue(script.id, it) }
                    refreshPage()
                }
            }
            .setNegativeButton(getString(R.string.close), null)
            .show()
    }

    /** What a script is and may do, for the install and details dialogs; [old] is the version it replaces. */
    private fun userScriptSummary(script: UserScript, old: UserScript?): String {
        val m = script.meta
        fun list(items: List<String>) = items.joinToString("") { "\n  $it" }
        val version = if (old != null && old.meta.version != m.version) {
            getString(R.string.user_script_version_change, old.meta.version.ifBlank { "-" }, m.version.ifBlank { "-" })
        } else {
            getString(R.string.user_script_version, m.version.ifBlank { "-" })
        }
        val runsOn = (m.matches + m.includes).ifEmpty { listOf(getString(R.string.user_script_everywhere)) }
        val grants = m.grants.ifEmpty { GmApi.entries.filterNot { it.explicitOnly }.map { it.grantNames.first() } }
        return listOfNotNull(
            m.description.takeIf { it.isNotBlank() },
            version,
            getString(R.string.user_script_runs_on, list(runsOn)),
            (m.excludes + m.excludeMatches).takeIf { it.isNotEmpty() }?.let { getString(R.string.user_script_not_on, list(it)) },
            getString(R.string.user_script_grants, list(grants)),
            m.connects.takeIf { it.isNotEmpty() }?.let { getString(R.string.user_script_connects, list(it)) },
            script.approvedHosts.takeIf { it.isNotEmpty() }?.let { getString(R.string.user_script_approved, list(it.sorted())) },
            script.sourceUrl.takeIf { it.isNotBlank() }?.let { getString(R.string.user_script_source, it) },
        ).joinToString("\n\n")
    }

    /** Shows what a downloaded script is and installs it (or updates the installed one) once the user agrees. */
    private fun confirmInstall(script: UserScript) {
        val old = userScriptStore.find(script.id)
        val message = userScriptSummary(script, old) + "\n\n" + getString(R.string.user_script_warning)
        AlertDialog.Builder(this)
            .setTitle(getString(if (old == null) R.string.install_user_script else R.string.update_user_script))
            .setMessage(script.meta.name + "\n\n" + message)
            .setPositiveButton(getString(if (old == null) R.string.install else R.string.update)) { _, _ ->
                userScriptStore.install(script)
                toast(getString(R.string.user_script_installed, script.meta.name))
                refreshPage()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun installUserScript(url: String) {
        toast(getString(R.string.downloading_user_script))
        prepareUserScript({ userScriptInstaller.download(url) }) { confirmInstall(it) }
    }

    private fun updateUserScript(script: UserScript) {
        val url = script.meta.updateSource(script.sourceUrl)
        if (url.isBlank()) {
            toast(getString(R.string.user_script_no_source, script.meta.name))
            return
        }
        prepareUserScript({ userScriptInstaller.download(url) }) { fresh ->
            if (fresh.source == script.source) {
                toast(getString(R.string.user_script_up_to_date, script.meta.name, script.meta.version))
            } else {
                confirmInstall(fresh)
            }
        }
    }

    /** Downloads a script (and its @require / @resource files) off the main thread, then hands it to [done]. */
    private fun prepareUserScript(work: () -> UserScript, done: (UserScript) -> Unit) {
        try {
            io.execute {
                val result = runCatching(work)
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    result.fold(done) { toast(getString(R.string.user_script_failed, it.message ?: it.javaClass.simpleName)) }
                }
            }
        } catch (e: RejectedExecutionException) {
            toast(getString(R.string.user_script_failed, e.message.orEmpty()))
        }
    }

    private fun installFromUrlDialog() {
        val input = dialogInput(getString(R.string.script_url), "").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.install_user_script))
            .setView(form(input))
            .setPositiveButton(getString(R.string.install)) { _, _ ->
                UrlInput.resolve(input.text.toString())?.takeIf { UrlPatterns.isWeb(it) }?.let { installUserScript(it) }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun pickUserScriptFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            // .user.js files are typed text/javascript, application/javascript or octet-stream depending on the app.
            .setType("*/*")
        startDocumentPicker(intent, REQUEST_INSTALL_SCRIPT)
    }

    private fun readUserScriptFile(uri: Uri) {
        val source = runCatching {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("cannot open $uri")
            require(bytes.size <= MAX_SCRIPT_BYTES) { "file too large" }
            String(bytes)
        }.getOrElse {
            toast(getString(R.string.settings_file_failed))
            return
        }
        prepareUserScript({ userScriptInstaller.build(source, "") }) { confirmInstall(it) }
    }

    // ---- Outside the app ----------------------------------------------------------------

    /** Opens Termux next to ws: where the setting says in a DeX window, in the other half of the split screen on a phone. */
    private fun openTermux() {
        val launch = packageManager.getLaunchIntentForPackage(TERMUX_PACKAGE)
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val bounds = if (inFreeformWindow()) termuxPlacement().launchBounds(windowBounds()) else null
            if (bounds == null) {
                startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT))
            } else {
                val rect = Rect(bounds.left, bounds.top, bounds.right, bounds.bottom)
                startActivity(launch, ActivityOptions.makeBasic().setLaunchBounds(rect).toBundle())
            }
            return
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.termux_missing_title))
            .setMessage(getString(R.string.termux_missing_message))
            .setPositiveButton(getString(R.string.open_fdroid)) { _, _ -> openExternal(TERMUX_FDROID_URL) }
            .setNegativeButton(getString(R.string.close), null)
            .show()
    }

    private fun termuxPlacement(): TermuxPlacement = TermuxPlacement.decode(prefs.getString(KEY_TERMUX_PLACEMENT, null))

    /** Whether ws is a freeform window (DeX or another desktop mode), the only place launch bounds are honoured. */
    private fun inFreeformWindow(): Boolean {
        val config = resources.configuration
        // No public API reports the windowing mode, but Configuration's text carries it; Samsung documents
        // semDesktopModeEnabled for detecting DeX.
        if (config.toString().contains("mWindowingMode=freeform")) return true
        return runCatching {
            config.javaClass.getField("semDesktopModeEnabled").getInt(config) ==
                config.javaClass.getField("SEM_DESKTOP_MODE_ENABLED").getInt(config)
        }.getOrDefault(false)
    }

    /** ws's window in screen pixels. */
    private fun windowBounds(): WindowBounds {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val r = windowManager.currentWindowMetrics.bounds
            return WindowBounds(r.left, r.top, r.right, r.bottom)
        }
        val decor = window.decorView
        val location = IntArray(2).also { decor.getLocationOnScreen(it) }
        return WindowBounds(location[0], location[1], location[0] + decor.width, location[1] + decor.height)
    }

    /** Opens a URL in another app; on DeX it opens in a window next to ws. */
    private fun openExternal(url: String) {
        val intent = try {
            if (url.startsWith("intent:")) {
                Intent.parseUri(url, Intent.URI_INTENT_SCHEME).apply {
                    // Pages must not be able to target arbitrary components.
                    component = null
                    selector = null
                    addCategory(Intent.CATEGORY_BROWSABLE)
                }
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
            }
        } catch (e: URISyntaxException) {
            return
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            val fallback = intent.getStringExtra("browser_fallback_url")
            val tab = activeTab
            if (fallback != null && URLUtil.isNetworkUrl(fallback) && tab != null) {
                load(tab, fallback)
            } else {
                toast(getString(R.string.no_app, url))
            }
        }
    }

    private fun download(url: String, userAgent: String, contentDisposition: String?, mimeType: String?) {
        val uri = Uri.parse(url)
        if (!URLUtil.isNetworkUrl(url)) {
            toast(getString(R.string.download_unsupported))
            return
        }
        val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
        val request = DownloadManager.Request(uri)
            .setMimeType(mimeType)
            .addRequestHeader("User-Agent", userAgent)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
        CookieManager.getInstance().getCookie(url)?.let { request.addRequestHeader("Cookie", it) }
        getSystemService(DownloadManager::class.java).enqueue(request)
        toast(getString(R.string.downloading, fileName))
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == PageWidgets.ACTION_OPEN_PAGE) return openWidgetPage(intent.dataString)
        if (intent?.action != Intent.ACTION_SEND) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val match = Patterns.WEB_URL.matcher(text)
        val url = UrlInput.resolve(if (match.find()) match.group() else text)?.takeUnless { InternalPage.isInternal(it) } ?: return
        newTab(url)
    }

    // ---- Menus and dialogs --------------------------------------------------------------

    private fun showMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        // An icon in front of each item lets the eye find it before reading the label.
        popup.setForceShowIcon(true)
        val menu = popup.menu
        val onPage = activeTab?.let { !it.isHome && it.page == null } == true
        // The back / forward buttons, and so their long-press lists, are hidden on compact: there is no room for them
        // beside the address, and the back gesture cannot go forward. So they lead the menu, like in Chrome.
        if (compact) addHistoryMenu(menu)
        // Operations on tabs live in the tab list (+, search, long-press a tab); reopening has no other button.
        menu.add(withShortcut(getString(R.string.action_reopen_tab), ShortcutAction.REOPEN_TAB)).setEnabled(closedTabs.isNotEmpty())
            .setIcon(R.drawable.ic_undo)
            .setOnMenuItemClickListener { reopenClosedTab(); true }
        menu.add(getString(R.string.open_in_external_browser)).setEnabled(onPage).setIcon(R.drawable.ic_open_in_new).setOnMenuItemClickListener {
            activeTab?.let { openExternal(it.url) }
            true
        }
        menu.add(getString(R.string.copy_link)).setEnabled(onPage).setIcon(R.drawable.ic_link).setOnMenuItemClickListener {
            activeTab?.let { copyToClipboard(it.url) }
            true
        }
        val widgetable = onPage && activeTab?.let { WidgetPages.isEligible(it.url) } == true
        menu.add(getString(R.string.widget_page)).setEnabled(widgetable).setIcon(R.drawable.ic_widgets)
            .setCheckable(true).setChecked(widgetable && activeTab?.let { widgetPageStore.isWidgetPage(it.url) } == true)
            .setOnMenuItemClickListener { activeTab?.let { toggleWidgetPage(it) }; true }
        val zoom = activeTab?.textZoom ?: TextZoom.DEFAULT
        menu.addSubMenu(getString(R.string.text_size_menu, zoom)).apply {
            item.setIcon(R.drawable.ic_text_size)
            add(withShortcut(getString(R.string.larger), ShortcutAction.ZOOM_IN)).setEnabled(zoom < TextZoom.LEVELS.last())
                .setOnMenuItemClickListener { setTextZoom { TextZoom.larger(it) }; true }
            add(withShortcut(getString(R.string.smaller), ShortcutAction.ZOOM_OUT)).setEnabled(zoom > TextZoom.LEVELS.first())
                .setOnMenuItemClickListener { setTextZoom { TextZoom.smaller(it) }; true }
            add(withShortcut(getString(R.string.reset_text_size, TextZoom.DEFAULT), ShortcutAction.ZOOM_RESET)).setEnabled(zoom != TextZoom.DEFAULT)
                .setOnMenuItemClickListener { setTextZoom { TextZoom.DEFAULT }; true }
        }
        addSessionMenu(menu)
        addScriptCommandsMenu(menu)
        menu.add(withShortcut(getString(R.string.fullscreen), ShortcutAction.TOGGLE_FULLSCREEN)).setCheckable(true).setChecked(fullscreen)
            .setIcon(R.drawable.ic_fullscreen)
            .setOnMenuItemClickListener { setFullscreen(!fullscreen); true }
        menu.add(getString(R.string.desktop_mode)).setCheckable(true).setChecked(desktopMode)
            .setIcon(R.drawable.ic_desktop)
            .setOnMenuItemClickListener { setDesktopMode(!desktopMode); true }
        // Everything else is managed on the app's own pages, like chrome://settings.
        listOf(
            InternalPage.HISTORY to ShortcutAction.SHOW_HISTORY,
            InternalPage.USER_SCRIPTS to ShortcutAction.SHOW_USER_SCRIPTS,
            InternalPage.SETTINGS to ShortcutAction.SHOW_SETTINGS,
        ).forEach { (page, action) ->
            menu.add(withShortcut(getString(page.titleRes), action)).setIcon(page.iconRes).setOnMenuItemClickListener { openPage(page); true }
        }
        popup.show()
    }

    // ---- The app's own pages ------------------------------------------------------------

    /** Shows [page] the way Chrome opens its settings: in the Home tab shown, the tab already showing it, or a new tab. */
    private fun openPage(page: InternalPage) {
        hideSuggestions()
        when (val target = InternalPages.target(page, tabs.map { it.url }, activeIndex, activeTab?.isHome == true)) {
            is PageTarget.Switch -> selectTab(target.index)
            PageTarget.Current -> {
                activeTab?.url = page.url
                activate(activeIndex)
            }
            PageTarget.NewTab -> selectTab(insertTab(activeIndex + 1, BrowserTab(page.url, getString(page.titleRes))))
        }
    }

    /** Draws the shown app page again (after its data changed), keeping where it was scrolled to. */
    private fun refreshPage() {
        val tab = activeTab ?: return
        val page = tab.page ?: return
        if (pageScroll.visibility != View.VISIBLE) return
        val scrollY = pageScroll.scrollY
        renderPage(tab, page)
        pageScroll.post { pageScroll.scrollTo(0, scrollY) }
    }

    private fun renderPage(tab: BrowserTab, page: InternalPage) {
        tab.title = getString(page.titleRes)
        pageList.removeAllViews()
        shortcutsHeading = null
        val side = dp(if (compact) PAGE_PADDING_COMPACT_DP else PAGE_PADDING_DP)
        pageList.setPadding(side, dp(24), side, dp(32))
        pageList.addView(TextView(this).apply {
            text = getString(page.titleRes)
            textSize = 26f
            setTextColor(Palette.TEXT)
            isAccessibilityHeading = true
            // Not just the page's name, which its tab row already says.
            contentDescription = getString(R.string.page_heading, text)
            setPadding(dp(10), 0, dp(10), dp(8))
        })
        when (page) {
            InternalPage.SETTINGS -> renderSettingsPage(pageList)
            InternalPage.HISTORY -> renderHistoryPage(pageList)
            InternalPage.USER_SCRIPTS -> renderUserScriptsPage(pageList)
        }
    }

    /** Settings: display, Termux, history, user scripts, keyboard shortcuts, backup and the version. */
    private fun renderSettingsPage(list: LinearLayout) {
        list.addView(sectionLabel(getString(R.string.settings_display)))
        list.addView(switchRow(withShortcut(getString(R.string.fullscreen), ShortcutAction.TOGGLE_FULLSCREEN), R.drawable.ic_fullscreen, fullscreen) { setFullscreen(it) })
        list.addView(switchRow(getString(R.string.desktop_mode), R.drawable.ic_desktop, desktopMode) { setDesktopMode(it) })
        list.addView(pageNote(getString(R.string.desktop_mode_note)))
        list.addView(inlineChoiceRow(getString(R.string.bar_position), BarPosition.entries, barPosition(), { getString(it.labelRes) }, { it.iconRes }) {
            setBarPosition(it)
        })

        list.addView(sectionLabel(getString(R.string.termux_placement)))
        list.addView(choiceGroup(TermuxPlacement.entries, termuxPlacement(), { getString(it.labelRes) }) {
            prefs.edit().putString(KEY_TERMUX_PLACEMENT, it.name).apply()
        })
        list.addView(pageNote(getString(R.string.termux_placement_note)))

        list.addView(sectionLabel(getString(R.string.keep_history)))
        list.addView(choiceGroup(HistoryRetention.entries, historyRetention(), ::retentionLabel) { setHistoryRetention(it) })
        list.addView(listRow(withShortcut(getString(R.string.show_history), ShortcutAction.SHOW_HISTORY), null, { openPage(InternalPage.HISTORY) }, icon = kindIcon(R.drawable.ic_history)))
        list.addView(listRow(getString(R.string.clear_history), null, { clearHistoryDialog() }, icon = kindIcon(R.drawable.ic_trash)))

        list.addView(sectionLabel(getString(R.string.user_scripts)))
        list.addView(listRow(getString(R.string.manage_user_scripts), null, { openPage(InternalPage.USER_SCRIPTS) }, icon = kindIcon(R.drawable.ic_code)))

        list.addView(sectionLabel(getString(R.string.shortcuts_title)).also { shortcutsHeading = it })
        addShortcutTable(list)

        list.addView(sectionLabel(getString(R.string.settings_backup)))
        list.addView(listRow(getString(R.string.export_settings), getString(R.string.export_note), { exportBackup() }, icon = kindIcon(R.drawable.ic_upload)))
        list.addView(listRow(getString(R.string.import_settings), null, { importBackup() }, icon = kindIcon(R.drawable.ic_download)))

        list.addView(sectionLabel(getString(R.string.about)))
        val about = aboutText()
        list.addView(pageNote(about))
        list.addView(listRow(getString(R.string.copy_version), null, { copyToClipboard(about) }, icon = kindIcon(R.drawable.ic_copy)))
    }

    /** A setting that is on or off, as a full-width switch with an [icon] before its label. */
    private fun switchRow(label: String, icon: Int, checked: Boolean, onChange: (Boolean) -> Unit): View = Switch(this).apply {
        text = label
        textSize = 14f
        setTextColor(Palette.TEXT)
        getDrawable(icon)?.let { d ->
            d.setBounds(0, 0, dp(KIND_ICON_DP), dp(KIND_ICON_DP))
            setCompoundDrawablesRelative(d, null, null, null)
        }
        compoundDrawablePadding = dp(10)
        isChecked = checked
        minHeight = dp(TOUCH_TARGET_DP)
        setPadding(dp(10), 0, dp(10), 0)
        setOnCheckedChangeListener { _, on -> onChange(on) }
    }

    /** Picks one of [options] with radio buttons; [onPick] gets the new choice. */
    private fun <T> choiceGroup(options: List<T>, current: T, label: (T) -> String, onPick: (T) -> Unit): View = RadioGroup(this).apply {
        orientation = RadioGroup.VERTICAL
        setPadding(dp(4), 0, dp(10), 0)
        options.forEach { option ->
            addView(RadioButton(context).apply {
                id = View.generateViewId()
                text = label(option)
                textSize = 14f
                setTextColor(Palette.TEXT)
                minHeight = dp(TOUCH_TARGET_DP)
                isChecked = option == current
                setOnCheckedChangeListener { _, checked -> if (checked) onPick(option) }
            }, RadioGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    /** A setting with a few short [options] on one row: its [label], then a radio button with an icon for each option. */
    private fun <T> inlineChoiceRow(
        label: String,
        options: List<T>,
        current: T,
        optionLabel: (T) -> String,
        optionIcon: (T) -> Int,
        onPick: (T) -> Unit,
    ): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(TOUCH_TARGET_DP)
        setPadding(dp(10), 0, dp(10), 0)
        val heading = TextView(context).apply {
            text = label
            textSize = 14f
            setTextColor(Palette.TEXT)
        }
        addView(heading, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(RadioGroup(context).apply {
            orientation = RadioGroup.HORIZONTAL
            options.forEach { option ->
                addView(RadioButton(context).apply {
                    id = View.generateViewId()
                    text = optionLabel(option)
                    textSize = 14f
                    setTextColor(Palette.TEXT)
                    minHeight = dp(TOUCH_TARGET_DP)
                    getDrawable(optionIcon(option))?.let { d ->
                        d.setBounds(0, 0, dp(KIND_ICON_DP), dp(KIND_ICON_DP))
                        setCompoundDrawablesRelative(d, null, null, null)
                    }
                    compoundDrawablePadding = dp(6)
                    isChecked = option == current
                    setOnCheckedChangeListener { _, checked -> if (checked) onPick(option) }
                }, RadioGroup.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(8) })
            }
        })
    }

    /** A search box on a page, as tall as a touch target. */
    private fun pageInput(hint: String) = EditText(this).apply {
        this.hint = hint
        setSingleLine()
        textSize = 14f
        setTextColor(Palette.TEXT)
        setHintTextColor(Palette.MUTED)
        minHeight = dp(TOUCH_TARGET_DP)
        background = GradientDrawable().apply {
            cornerRadius = dp(8).toFloat()
            setColor(Palette.INPUT)
        }
        setPadding(dp(12), dp(8), dp(12), dp(8))
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(10), dp(4), dp(10), dp(8)) }
    }

    /** Muted explanatory text on a page. */
    private fun pageNote(text: String) = TextView(this).apply {
        this.text = text
        textSize = 13f
        setTextColor(Palette.MUTED)
        setPadding(dp(10), dp(4), dp(10), dp(8))
    }

    /** The ★ menu: open a star, star the current page, or edit the stars. */
    private fun showStarMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        val menu = popup.menu
        menu.setGroupDividerEnabled(true)
        val stars = starStore.load()
        stars.forEach { star ->
            menu.add(GROUP_ITEMS, Menu.NONE, Menu.NONE, if (star.external) "${star.name} ↗" else star.name)
                .setOnMenuItemClickListener { openStar(star); true }
        }
        menu.add(GROUP_ACTIONS, Menu.NONE, Menu.NONE, getString(R.string.add_page_as_star)).setEnabled(activeTab?.let { !it.isHome && it.page == null } == true)
            .setOnMenuItemClickListener {
                activeTab?.let { editStarDialog(null, it.title, it.url) }
                true
            }
        menu.addSubMenu(GROUP_ACTIONS, Menu.NONE, Menu.NONE, getString(R.string.edit_stars)).apply {
            setGroupDividerEnabled(true)
            stars.forEach { star -> add(GROUP_ITEMS, Menu.NONE, Menu.NONE, star.name).setOnMenuItemClickListener { starActions(star); true } }
            add(GROUP_ACTIONS, Menu.NONE, Menu.NONE, getString(R.string.add_star)).setOnMenuItemClickListener { editStarDialog(null); true }
        }
        popup.show()
    }

    /** Sessions live in a submenu of ⋮: switch to one, save the tabs as one, or start or manage them. */
    private fun addSessionMenu(menu: Menu) {
        val named = sessionStore.listNamed()
        menu.addSubMenu(getString(R.string.section_sessions)).apply {
            item.setIcon(R.drawable.ic_layers)
            setGroupDividerEnabled(true)
            if (sessionName == null) {
                add(GROUP_ITEMS, Menu.NONE, Menu.NONE, getString(R.string.unsaved_session, tabCount(tabs.size)))
                    .setCheckable(true).setChecked(true)
                    .setOnMenuItemClickListener { saveSessionDialog(); true }
            }
            named.forEach { session ->
                add(GROUP_ITEMS, Menu.NONE, Menu.NONE, "${session.name} · ${tabCount(session.tabs.size)}")
                    .setCheckable(true).setChecked(session.name == sessionName)
                    .setOnMenuItemClickListener { switchSession(session); true }
            }
            add(GROUP_ACTIONS, Menu.NONE, Menu.NONE, withShortcut(getString(R.string.save_session), ShortcutAction.SAVE_SESSION))
                .setOnMenuItemClickListener { saveSessionDialog(); true }
            add(GROUP_ACTIONS, Menu.NONE, Menu.NONE, getString(R.string.new_session)).setOnMenuItemClickListener { switchSession(null); true }
            add(GROUP_ACTIONS, Menu.NONE, Menu.NONE, getString(R.string.manage_sessions)).setEnabled(named.isNotEmpty())
                .setOnMenuItemClickListener { manageSessionsDialog(); true }
        }
    }

    private fun manageSessionsDialog() {
        val named = sessionStore.listNamed()
        val items = named.map { "${it.name}\n${tabCount(it.tabs.size)} · ${formatTime(it.savedAt)}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.manage_sessions))
            .setItems(items) { _, which -> sessionActions(named[which]) }
            .setNegativeButton(getString(R.string.close), null)
            .show()
    }

    /** Which build of the app (and of the system WebView) is running, so it can be checked and reported. */
    private fun aboutText(): String {
        val info = packageInfo()
        val webView = WebView.getCurrentWebViewPackage()?.versionName ?: "-"
        return getString(R.string.about_text, info.versionName, info.longVersionCode, packageName, webView, Build.VERSION.RELEASE)
    }

    private fun packageInfo(): PackageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo(packageName, 0)
    }

    private fun confirm(message: String, onOk: () -> Unit) {
        AlertDialog.Builder(this)
            .setMessage(message)
            .setPositiveButton("OK") { _, _ -> onOk() }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun dialogInput(hint: String, value: String) = EditText(this).apply {
        this.hint = hint
        setText(value)
        setSingleLine()
        setSelectAllOnFocus(true)
        minHeight = dp(TOUCH_TARGET_DP)
    }

    private fun form(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), 0)
        views.forEach { addView(it) }
    }

    private fun copyToClipboard(text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("URL", text))
        toast(getString(R.string.copied))
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun tabCount(count: Int): String = resources.getQuantityString(R.plurals.tab_count, count, count)

    private fun actionLabel(action: ShortcutAction): String = when (action) {
        ShortcutAction.TAB_1, ShortcutAction.TAB_2, ShortcutAction.TAB_3, ShortcutAction.TAB_4,
        ShortcutAction.TAB_5, ShortcutAction.TAB_6, ShortcutAction.TAB_7, ShortcutAction.TAB_8 ->
            getString(action.labelRes, action.ordinal - ShortcutAction.TAB_1.ordinal + 1)
        else -> getString(action.labelRes)
    }

    private fun formatTime(millis: Long): String =
        SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date(millis))

    private companion object {
        const val KEY_DESKTOP = "desktop_mode"
        const val KEY_SIDEBAR = "sidebar_visible"
        const val KEY_SIDEBAR_COMPACT = "sidebar_visible_compact"
        const val KEY_FULLSCREEN = "fullscreen"
        const val COMPACT_WIDTH_DP = 600
        const val KEY_SIDEBAR_WIDTH = "sidebar_width"
        const val SIDEBAR_ELEVATION_DP = 8
        const val SIDEBAR_GRIP_WIDTH_DP = 4
        const val SIDEBAR_GRIP_HEIGHT_DP = 40
        const val SIDEBAR_GRIP_IDLE_ALPHA = 0.5f
        const val SIDEBAR_RESIZE_TINT_ALPHA = 0x2E000000
        const val SIDEBAR_DRAG_LINE_DP = 6
        const val REQUEST_FILE = 1
        const val REQUEST_EXPORT_SETTINGS = 2
        const val REQUEST_IMPORT_SETTINGS = 3
        const val REQUEST_INSTALL_SCRIPT = 4
        const val MAX_SCRIPT_BYTES = 8 shl 20
        const val USER_SCRIPT_DIR = "userscripts"
        const val HISTORY_FILE = "history.json"
        const val KEY_HISTORY_RETENTION = "history_retention"
        const val KEY_TERMUX_PLACEMENT = "termux_placement"
        const val KEY_BAR_POSITION = "bar_position"

        /** History rows drawn at once; more are reached by searching. */
        const val HISTORY_SHOWN = 200

        /** The app's pages stay readable on a wide DeX window instead of stretching across it. */
        const val PAGE_MAX_WIDTH_DP = 760
        const val PAGE_PADDING_DP = 32
        const val PAGE_PADDING_COMPACT_DP = 6
        const val VALUE_PREVIEW_CHARS = 120

        /** The suggestion list is at least this wide, so it stays readable under a narrow address bar on a phone. */
        const val OMNIBOX_MIN_WIDTH_DP = 320
        const val KIND_ICON_DP = 20
        const val HOUR_MS = 60L * 60 * 1000
        const val BUILTIN_SCRIPT_DIR = "userscripts"
        const val IO_THREADS = 4

        /** When a loaded widget page is read again: soon, and once more after slower pages have drawn their content. */
        val WIDGET_CAPTURE_DELAYS_MS = listOf(1_500L, 5_000L)
        val EARLY_RUN_AT = setOf(RunAt.DOCUMENT_START, RunAt.DOCUMENT_END)
        const val MAX_CLOSED_TABS = 25
        const val BACKUP_PROBLEMS_SHOWN = 10
        const val LINK_CLICK_WINDOW_MS = 1500L
        const val STRIPE_COLOR = 0x0DFFFFFF
        const val MODE_INDICATOR_BG = 0xE6181818.toInt()
        const val MODE_INDICATOR_ALPHA = 0.9f
        const val MODE_INDICATOR_HEIGHT_DP = 26
        const val MODE_DOT_DP = 8
        const val MODE_INDICATOR_ANIM_MS = 250L
        const val MODE_INDICATOR_FOLDED_SCALE = 0.2f
        const val TAB_ICON_DP = 16

        /** The smallest size of anything tappable (Android's accessibility guideline). */
        const val TOUCH_TARGET_DP = 48

        /** The tab list's target sizes on phones and on wide windows, where a pointer is the main input (see [tabRowDp]). */
        const val TAB_ROW_TOUCH_DP = 40
        const val TAB_ROW_POINTER_DP = 32
        const val ADDRESS_INSET_DP = 6
        const val DRAGGED_TAB_ALPHA = 0.4f
        const val TAB_SWIPE_RED = 0xFFC42B1C.toInt()
        const val TAB_SWIPE_IDLE_ALPHA = 0.55f
        const val TAB_SWIPE_TRASH_DP = 18
        const val TAB_SWIPE_TRASH_MARGIN_DP = 12
        const val TAB_SWIPE_ANIM_MS = 140L
        const val TAB_DRAG_EDGE_DP = 32
        const val TAB_DRAG_SCROLL_DP = 16
        const val PULL_TRIGGER_DP = 64
        const val PULL_INDICATOR_DP = 40
        const val PULL_MAX_PROGRESS = 1.5f
        const val PINNED_GAP_DP = 8
        const val TAB_SCROLL_MARGIN_DP = 8
        const val GROUP_INDENT_DP = 12
        const val DROP_BOX_FILL_ALPHA = 0x33
        const val GROUP_BADGE_DP = 18
        const val GROUP_DOT_DP = 8
        const val GROUP_CHEVRON_DP = 20
        const val GROUP_CHEVRON_RAIL_DP = 16
        const val GROUP_ACCENT_DP = 2
        const val GROUP_ITEMS = 1
        const val GROUP_ACTIONS = 2
    }
}

/** A vertical list no wider than [maxWidth] pixels. */
private class MaxWidthLayout(context: Context, private val maxWidth: Int) : LinearLayout(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = View.MeasureSpec.getSize(widthMeasureSpec)
        val spec = if (width > maxWidth) View.MeasureSpec.makeMeasureSpec(maxWidth, View.MeasureSpec.EXACTLY) else widthMeasureSpec
        super.onMeasure(spec, heightMeasureSpec)
    }
}

/** Lets requests from user scripts use and update the WebView's cookies, like requests from the page. */
private class WebViewCookieJar : CookieJar {
    override fun cookiesFor(url: String): String? = CookieManager.getInstance().getCookie(url)

    override fun store(url: String, setCookieHeaders: List<String>) {
        val cookies = CookieManager.getInstance()
        setCookieHeaders.forEach { cookies.setCookie(url, it) }
    }
}
