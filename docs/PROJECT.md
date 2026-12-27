# ws project

An Android app that turns Samsung Galaxy DeX into a personal development environment.
This page records the design, architecture and TODOs. When the behavior changes, update this page in the same change.

- [Vision](#vision)
- [Design](#design)
- [Architecture](#architecture)
- [Releases and testing on a device](#releases-and-testing-on-a-device)
- [TODO](#todo)
- [Decision log](#decision-log)

## Vision

- A development workspace that **feels good both on DeX and as an ordinary phone app**
- Gathers the web services used for development (GitHub notifications and pull requests / github.dev / Codespaces …) as stars that open in tabs, so you can resume work right away
- No home-made terminal: leave it to Termux and integrate with it

Out of scope: polish as a general-purpose browser (extensions, sync, elaborate bookmark management) and implementing a terminal.

## Design

### Where it is used

| Setting | Screen | Input | Use |
| --- | --- | --- | --- |
| DeX (monitor) | Landscape, wide (≥ 600dp) | Physical keyboard + mouse | Main development. Termux or an external browser in windows next to it |
| Phone alone | Portrait, narrow (< 600dp) | Touch + soft keyboard | Checking things on the go, reviews, talking to Claude |
| Tablet / foldable | Either | Both | Switches between the two above by width |

At 600dp the layout switches between **wide** and **compact**.

### Layout

```
wide (DeX)                                    compact (phone)
┌──────────────────────────────────────┐      ┌───────────────────┐
│ ☰ ← → ⟳ [ address bar  ] ★ ⛶ >_ ⋮    │      │ ☰ [address] ★ >_ ⋮│
├────────┬─────────────────────────────┤      ├───────────────────┤
│Tabs   ⌕│                             │      │┌──────┐           │
│ pinned │   WebView / Home            │      ││Tabs  │  WebView  │
│▾ Group │                             │      ││      │           │
│   tab  │                             │      │└──────┘ (overlay) │
│ + New  │                             │      └───────────────────┘
└────────┴─────────────────────────────┘
```

- Two rows: **content → toolbar** by default (the browser bar at the bottom, in thumb reach on a phone), or **toolbar → content** with Settings → Display → "Browser bar" set to Top. The sidebar (the **vertical tab list**) sits left of the content. The thin progress bar is always between the toolbar and the content. Changing the setting moves the toolbar right away (`BarPosition`; the content and its WebViews stay attached). Address bar suggestions open toward the content: under the bar at the top, above it at the bottom, cut to the room left and scrollable; menus anchored to toolbar buttons flip on their own. The keyboard pushes a bottom bar up with the window (`adjustResize` and the IME inset)
- ★ at the top right opens the stars; the menu ⋮ has the page's actions, sessions and a few toggles, and opens the app's own pages (Settings, History, User scripts; see [App pages](#app-pages))
- wide: the sidebar sits beside the content (its visibility is remembered)
- Drag the sidebar's right edge to resize it (touch and mouse; on DeX the pointer becomes a left-right arrow). The grab strip straddles the edge (`SidebarEdge`): 12dp into the sidebar and 8dp over the page on wide windows, 24dp over the dim area on phones, above the tab rows so a row's swipe never takes it. A grip (a short bar) in the middle of the edge shows where to grab, and the tooltip explains it; the edge and grip turn blue while hovered. From the moment the edge is grabbed until release, the edge thickens to 6dp in a brighter blue, the sidebar gets a blue tint and a 2dp outline, a label beside the edge shows the width in dp (with "min" / "max" at a bound), and touch gives a short vibration. Double-tap (double-click) the edge to go back to the default width (184dp). The width is 120dp and up (at most 60% of the window on wide, 85% on compact, and 560dp) and is shared by wide and compact
- compact: the sidebar is a drawer over the content and starts hidden. The content behind it is dimmed; tapping it closes the drawer. Picking a tab or pressing "+ New tab" closes it too. The back / forward / full-screen buttons are hidden for room beside the address; back and forward lead the menu ⋮ (the back gesture also goes back), full screen is in the menu
- The sidebar's visibility is remembered separately for wide and compact
- A tab with nothing open is "Home" (stars, resume a session, tips)

### Tabs

- Tabs are a **vertical list** in the sidebar, with search (magnifier) at its top. It scrolls to keep the active tab in view
- **New tab row**: the list ends with a "+ New tab" row (icon only on the icon rail), as tall as the tab rows, that opens a new tab at the end like Ctrl+T; it is the list's only + button. It is not a tab: it cannot be dragged, swiped or grouped with, and a tab dropped on it moves to the end. It sits outside the tab rows' container (`tabListEnd`) so drag and drop still maps one child per row.
- **Move**: long-press a tab and drag it up or down (touch or mouse). A blue line shows where it will land, and the list scrolls at its edges. Releasing without moving opens the tab menu (right-click opens it directly)
- **Swipe to close**: drag a tab to the left (touch or mouse) and it slides over a red trash. Once the trash is fully shown (40% of the row, or the whole trash on the icon rail) it lights up with a tick, and releasing closes the tab (Ctrl+Shift+T reopens it); released earlier, the row springs back. Tab rows have no ×, so this, Ctrl+W and the tab menu's Close are how tabs close. Only a drag that first moves mostly left swipes, so scrolling the list and long-press dragging work as before. Pinned tabs are not swiped (`TabSwipe`)
- **Tab menu**: pin / unpin, add to group (new or existing) / remove from group, tab display, close
- **Pinned tabs** stay at the top of the list, always show their icon and have no × (Ctrl+W still closes them). They are never grouped, can be reordered among themselves but not mixed with the others; new tabs never land among them. Pinning is saved with the tab in the session
- **Tab display** (the tab menu → "Tab display"): icon and title (default) / title only / icon only. Icon only narrows the list to a 48dp rail of icons without × (and without resizing). Saved per session (`tabDisplay`), so each workspace can look different
- **Icons** are the favicon each tab's own page sent (`TabFavicon`), so tabs on the same host can show different icons. The last icon seen for a host is also cached in `cacheDir/favicons/<host>.png` (`FaviconStore`) as the fallback for restored, not-yet-loaded and new tabs; it never replaces a tab's own icon. Without one, the host's first letter is shown (⌂ for Home)
- **Tooltips** show the title and URL, since icon-only tabs hide the title
- **Search tabs** (the magnifier at the top of the tab list or Ctrl+Shift+A): every word must appear in the title or URL, ignoring case. Enter opens the first match. It only lists open tabs, each with its favicon, its group's color bar and "Switch to tab" (read out as "Open tab: …"); past pages are found from the address bar
- **Address bar suggestions**: typing in the address bar shows a list under it (`Omnibox`): first a row that opens what was typed (the address, or a web search), then matching open tabs, then matching pages from the browsing history. Every row is just a title and a URL; a 20dp icon at its start tells the kind: a magnifier (search) or an arrow (address) for the typed row, a browser tab (`ic_tab`) for an open tab (plus its group's color bar), a clock (`ic_history`) for history. Every word must appear in the title or URL; one row per URL, none for a history page already open in a tab or for the shown tab, at most 8 rows. Rows whose address (without `https://www.`) or title starts with the typed text come first; history pages are then ranked by visits weighted by age (today 4, this week 2, this month 1, older 0.5), then by the latest visit
  - ↓ / ↑ and Tab / Shift+Tab move the highlight, Enter picks it (the first row by default, so Enter alone opens what was typed), Esc closes the list; tapping or clicking a row picks it
  - Picking a tab switches to it instead of opening the page again; picking a history page loads it in the current tab
  - Screen readers hear the kind in words, since the icons are not read: "Go to …" / "Search the web for …", "Open tab: …", "History: …, visited …"
  - The history is searched on the history thread, never while typing on the main thread; the list shows the newest lookup only if the text has not changed since

### Tab groups

- A **group** is a named, collapsible set of adjacent tabs, drawn as a header as tall as a tab row (a vector chevron in the text color, 20dp, or 16dp on the icon rail, pointing down when expanded and right when collapsed; a dot of the group's color, the name, and the tab count in a circle at its right end that stays visible when a long name is cut short) with its tabs indented under it, each with a thin bar of the group's color at its start edge. Groups are saved per session (`groups`)
- **Colors**: a new group gets the first color of a fixed palette (Chrome's dark-theme group colors: blue, red, yellow, green, pink, purple, cyan, orange, grey) that no other group has, and the least used one once all are taken (`GroupColors`). Groups saved without a color get one on load. The header's menu has Color: a swatch per color, or Auto to pick an automatic one again
- **Drag and drop** decides grouping (`TabGroups.drop`). While dragging, the list shows the result before release (`TabGroups.effect`): a filled blue box around the tab or header it groups with, otherwise a blue line that is indented when the tab ends up in a group and full width when it does not. A label at the right end says what happens: Move / New group / Add to <group> / Remove from <group> (no label on the icon rail). Dropping onto a tab of its own group is just a move, so it shows a line:
  - onto the middle of a tab: joins its group, or makes a new group "Group N" with it
  - onto the lower half of a group's header: becomes the group's first tab
  - between two tabs of the same group: joins it; anywhere else (including the upper half of a header): leaves its group
- The tabs of a group always stay together: a tab opened from a grouped tab (links, `target=_blank`, background tabs) joins its group, and any tab inserted inside a group joins it (`TabGroups.groupForInsert`). Removing a tab from the middle of a group moves it after the group
- Tap a header to collapse / expand. A collapsed group shows only its header and hides all its tabs, the shown one included: the page stays in the web area, the header is highlighted in its place, and keys (J / K, Ctrl+Tab) can still switch to hidden tabs (`TabGroups.rows`, `TabGroups.rowShowing`). Long-press or right-click a header for New tab (with an add icon; a blank tab at the end of the group, made active; a collapsed group expands), rename, collapse / expand, color, ungroup and close group (`TabGroups.newTabIndex`)
- **Move a group**: long-press its header and drag it (touch or mouse); releasing without moving opens the group menu instead. A blue line shows where the whole group lands, keeping its tabs' order. It never lands among the pinned tabs, and a drop inside another group moves to that group's nearer edge (`TabGroups.gapAt`, `TabGroups.moveGroup`)
- Groups without tabs are removed. Sessions saved with broken groups (unknown ids, split groups) are repaired on load (`TabGroups.normalize`)

### Back / forward history

- Long-press (or right-click) ← / → to list the tab's pages behind / ahead of the current one, nearest first (up to 20, `History`); picking one jumps straight there with `goBackOrForward`
- On compact, where those buttons are hidden, the menu ⋮ starts with one-tap Back / Forward (greyed out with nowhere to go), each followed by its list as "Back to…" / "Forward to…" when more than one page is that way (`History.offersList`)

### Browsing history

- Every web page (http / https) a tab shows is recorded with its URL, title and time; Home, `about:`, `data:` and other non-web pages are not. SPA navigations (`pushState`) count, since they arrive through `doUpdateVisitedHistory`. The title is filled in when the page reports it
- A reload of a tab's last page updates that visit (and moves it to the top) instead of adding one, and a page replaced by another page of the same tab within 1.5 s (a redirect) is replaced by it (`BrowsingHistory.record`). The newest 10,000 visits are kept at most
- **Kept for 60 days** by default; Settings → "Keep history for" picks 7 / 30 / 60 / 90 days or forever. Older visits are deleted on every start, before each write and right after a shorter period is picked
- **History page** (`wsapp://history`: menu ⋮ → History, or Ctrl+H): the visits by day (Today / Yesterday / date), newest first, each with its site's favicon (or first letter), its time and URL, and a search box (every word must appear in the title or URL). Up to 200 rows are drawn; search to reach the rest. Tap a row to open it in this tab (like Chrome's history); long-press (right-click) for Open / Open in new tab / Copy link / Delete
- **Clear history…** (on the History page and in Settings): the last hour, the last 24 hours or all time (asks first)
- Ctrl+H is VS Code's Replace on github.dev; ws takes it like Chrome does, and it can be reassigned
- The address bar suggests history pages while typing (see Tabs)
- The history stays on the device; nothing is sent anywhere

### App pages

- Settings, the browsing history and the user scripts are **pages of their own** that open in a tab, like Chrome's `chrome://settings`, instead of nested menus and dialogs (`InternalPage`)

  | Page | Address | Opens from | Has |
  | --- | --- | --- | --- |
  | Settings | `wsapp://settings` | menu ⋮ → Settings, Ctrl+, | Display (full screen, desktop site, browser bar Top / Bottom), Open Termux at, Keep history for / Show history / Clear history, Manage user scripts, Keyboard shortcuts (the table), Backup (Export / Import data), About (version info, Copy) |
  | History | `wsapp://history` | menu ⋮ → History, Ctrl+H | See [Browsing history](#browsing-history) |
  | User scripts | `wsapp://userscripts` | menu ⋮ → User scripts, Settings | See [User scripts](#user-scripts) |

- Opening a page switches to the tab that already shows it; otherwise it opens in the Home tab being shown, or in a new tab after the current one (`InternalPages.target`). Typing the address in the address bar does the same; an unknown `wsapp://` address only shows a toast
- The address shows in the address bar, the tab has the page's icon and name, and the tab is saved in the session like any other, so a restored session shows the page again. Picking a page from History loads it in that tab, which then becomes an ordinary web tab
- Pages are native views drawn over the web area (like Home), at most 760dp wide so they stay readable on DeX. They have **no WebView**, so nothing on them is reachable from JavaScript
- **Web pages cannot reach them**: every `wsapp://` URL is refused before a WebView loads it (`shouldOverrideUrlLoading`), never becomes a tab's URL from a page load (`onPageStarted` / `doUpdateVisitedHistory`), has no link menu, is ignored in shared text, and `BrowserTab.page` is only set for tabs without a WebView. The browsing history records only http(s), so the pages are never in it; the address bar suggests them only as open tabs
- The prefix lives in one constant (`InternalPage.PREFIX`). Not `ws://`, which reads as the WebSocket scheme
- **Menu ⋮** now holds only: Reopen closed tab, (on phones) Back / Forward and Back to… / Forward to…, Open in external browser, Copy link, Text size, Sessions, Script commands (only when the page has `GM_registerMenuCommand` commands), Full screen, Desktop site, History, User scripts, Settings. Open Termux is the >_ button; Keep history, Clear history, the user script submenus, Open Termux at, Keyboard shortcuts, Export / Import data and About ws moved to the pages

### Pull to refresh

- On touch, pulling a page down from its top and releasing past the point where the ⟳ indicator turns blue reloads it (like Chrome on Android). Mouse drags on DeX never pull
- The WebView only knows the document's scroll position, so the injected `PullToRefresh.SCRIPT` reports at each touchstart whether the page is really at the top (no scrolled ancestor of the touched element, no `overscroll-behavior-y: none / contain` on the root), and reports when the page handles the drag itself (`preventDefault` on touchmove, as editors like github.dev do). Either one stops the pull, so scrolling back up an inner list never reloads
- Until the page's script has run (before the first `onPageFinished`), pulling does nothing; use ⟳ or Ctrl+R
- The touches still go to the page; ws only watches them (`PullGesture` decides)

### Language

- The UI is in **English by default** and in **Japanese when the device language is Japanese** (`res/values/strings.xml` and `res/values-ja/strings.xml`)
- Every user-facing string lives in the string resources; Kotlin code has no UI text. Add new strings to both files (lint fails on a missing translation)
- `ShortcutAction` holds a string resource ID (`labelRes`); `MainActivity.actionLabel()` turns it into text
- Names ws generates and stores (e.g. "Autosave …" sessions) use the language at the time they are created

### Full screen

- **Full screen by default**: the status and navigation bars are hidden and appear briefly when you swipe from an edge
- On DeX the window starts maximized (`com.samsung.android.dex.launchwidth/launchheight = 0`)
- Toggle with ⛶ in the toolbar, the menu, Settings or F11. The state is remembered

### Keyboard shortcuts

- Every operation is a `ShortcutAction`, and any keys can be assigned to it (Settings → "Keyboard shortcuts")
- An operation can have several keys (e.g. Reload = Ctrl+R / F5)
- Assigning a key that is already used moves it from the other operation (a toast says so)
- To avoid stealing typing from pages, only combinations with Ctrl / Alt / Meta, or F1–F12, are allowed
- Defaults follow Chrome. Keys that clash with github.dev (VS Code), such as Ctrl+/ and F1, are not used by default
- Tooltips and the menu show the keys currently assigned
- Settings → "Keyboard shortcuts" is a two-column table (operation / keys, each key drawn as a keycap, e.g. [Ctrl] [Shift] [T], and read out as "Ctrl+Shift+T"); picking a row adds, removes or resets its keys, and "Reset all shortcuts" is under it. The "Keyboard shortcuts" action opens Settings scrolled to it

| Operation | Default |
| --- | --- |
| New tab / close tab | Ctrl+T / Ctrl+W |
| Reopen closed tab | Ctrl+Shift+T |
| Next / previous tab | Ctrl+Tab / Ctrl+Shift+Tab |
| Tab 1–8 / last tab | Ctrl+1–8 / Ctrl+9 |
| Search tabs | Ctrl+Shift+A (like Chrome) |
| History page | Ctrl+H (like Chrome) |
| Settings page | Ctrl+, (also VS Code's Settings on github.dev; can be reassigned) |
| User scripts page | none |
| Pin / unpin tab | none |
| Address bar | Ctrl+L |
| Reload | Ctrl+R, F5 |
| Back / forward | Alt+← / Alt+→ |
| Larger / smaller text | Ctrl+= (Ctrl++) / Ctrl+- (and numpad + / -) |
| Reset text size | Ctrl+0 |
| Show / hide tabs (the sidebar) | Ctrl+Shift+B |
| Toggle full screen | F11 |
| Save session | Ctrl+Shift+S |
| Stars (★ menu) | none |
| Link hints / open a link in a background tab | none (F / Shift+F on a page through the Vim keys, see below) |
| Open Termux | Ctrl+Alt+T |
| Keyboard shortcuts (Settings at the table) | none |

### Vim keys (built-in user script)

- Vimium-style single keys on pages come from **"ws Vim keys"**, a user script that ships with ws (`assets/userscripts/vim-keys.user.js`) and is on by default. It runs like any other user script, so it can be turned off, or replaced by installing your own copy under another `@name` and turning this one off. Design: [docs/design/vim-keys-user-script.md](design/vim-keys-user-script.md)
- Keys only act in visual mode (no text field has the focus), without Ctrl / Alt / Meta. `?` on a page lists them

| Keys | Action |
| --- | --- |
| `j` / `k`, `h` / `l` | Scroll down / up, left / right |
| `d` / `u` | Half a page down / up |
| `gg` / `G` | Top / bottom |
| `f` / `F` | Link hints / open the picked link in a background tab |
| `gi` | Focus the first visible text field |
| `i` | Insert mode: every key goes to the page until Esc |
| `/`, `n` / `N` | Find on page (Enter keeps the matches, Shift+Enter goes back, Esc clears), next / previous match |
| `yy` | Copy the page's URL |
| `H` / `L` | Back / forward |
| `r` | Reload |
| `J` or `gT` / `K` or `gt` | Previous / next tab |
| `x` / `X` | Close the tab / reopen a closed tab |
| `t` / `o` / `T` | New tab / address bar / search tabs |
| `?` | List the keys |
| Esc | Leave a text field or insert mode, close the help, clear the find matches, cancel hints |

- **Scrolling** moves the scrollable box around the focus or the last click, else the page, else the largest visible scrollable box (apps such as chat UIs scroll an inner box)
- **Find** draws matches with the CSS Custom Highlight API, so the page's DOM is not changed; it is case-insensitive unless the text has a capital letter
- **Conflicts with a page's own single-key shortcuts** (GitHub's `j` / `k`, `t`, `?` …): the script only takes the keys it binds, and only in visual mode. `i` lets everything through until Esc; menu ⋮ → "Script commands" → "Turn off Vim keys on <host>" turns the script off on that site for good (kept with `GM_setValue`, the page reloads; the User scripts page → the script → "Stored values" can delete it again). github.dev and Codespaces (`*.github.dev`) are excluded by default, since VS Code has its own keys
- Keys and labels follow the device language (English / Japanese) through `navigator.language`
- The script reaches the app only through two **`WS.*` APIs**, which a script must name in `@grant` (a script without any `@grant` does not get them, unlike the GM_* APIs); any script may grant them:
  - `WS.setMode(mode)`: reports visual / insert / hint for the mode display
  - `WS.run(action)`: the tab commands, limited to exactly the actions its keys need (next / previous / close / reopen / new tab, address bar, search tabs) and only within 1.5 s of a key press in the visible tab
  - The rest uses the standard APIs: `GM_openInTab` (Shift+F), `GM_setClipboard` / `GM_notification` (`yy`), `GM_getValue` / `GM_setValue` / `GM_registerMenuCommand` (turning it off per site)

### Input modes

- A page is in one of three modes, as the Vim keys script reports it:
  - **VISUAL**: keys are the script's commands (see the table above)
  - **INSERT**: keys go to the page for typing. On while a text field (or an iframe) has the focus, or after `i`; Esc goes back to visual (Esc the page did not use itself also leaves the text field, like Vimium)
  - **HINT**: link hint labels are shown; typing a label picks it, Esc cancels
- **Mode display**: only while a hardware keyboard is attached (the modes only matter for keys; on a phone with the soft keyboard nothing is shown), a 26dp pill at the bottom right of the page shows a colored dot, the mode and how to switch: VISUAL grey, INSERT blue, HINT in the hint labels' yellow. Hidden on home and not clickable
- Plugging a keyboard in grows the pill out of the bottom-right corner, and unplugging folds it back (250ms)
- A keyboard counts when Android lists a non-virtual input device with an alphabetic keyboard (`InputManager`, followed live with `InputDeviceListener`; also checked again on configuration changes). The always-present virtual keyboard and volume / power / pen buttons do not count
- `i` in visual mode is for sites with their own single-key shortcuts: it lets every key through until Esc
- The script decides the mode (HINT while its labels are up) and reports it through `WS.setMode()`; `BrowserTab.inputMode` keeps it per tab (not saved). A new page starts with no mode, and **without a reported mode the pill is hidden**: the script is off, the site is turned off or excluded, or the page is not http(s). Turning the script off takes effect from the next page load

### Link hints

- Like Vimium: **F** on a page puts a label on every visible link and control; typing the label clicks it (text fields get the focus instead). **Shift+F** opens the picked link in a background tab
- Esc, scrolling, a click or a key outside the labels cancels; Backspace takes back the last letter
- F is only caught when the focus is not in a text field (input, textarea, contenteditable), so typing is never stolen. This is the one exception to "shortcuts need a modifier": the page's script decides, not the keymap. The script ignores key events the page makes up (`isTrusted`)
- Labels use Vimium's characters `sadfjklewcmpgh` and none is a prefix of another, so a hint fires as soon as it is typed
- When the WebView does not have the focus (e.g. after a toolbar button) and no text field has it, a printable key without Ctrl / Alt / Meta is handed to the WebView while the page is in visual mode, so all the Vim keys work from there. The keymap also has "Link hints" actions (no default) for starting them from anywhere: the app fires a `ws:command` event on the page (`hints` / `hints-new-tab`), and a toast says so if no script handled it
- Links inside iframes are not labeled

### Backup export / import

- Settings → Backup → "Export data…" asks which sections to include (all by default) and saves them as one JSON file (`ws-backup-YYYYMMDD-HHMM.json`) with the system file picker (SAF), so it can go to Google Drive, Downloads or any other document provider without a Google API or sign-in
- File: `{"format": "ws-settings", "version": 3, "exportedAt", "appVersion" (all four required), "settings", "keymap", "stars", "sessions": {"current", "named"}, "userScripts": [{"script", "values"}], "history"}`; each section is optional. Sections are shaped like the stored data (see [Stored data](#stored-data-sharedpreferences-ws)) but defined on their own (see [Backup file versions and validation](#backup-file-versions-and-validation)); `settings` is `{"desktopMode", "fullscreen", "sidebarVisible", "sidebarVisibleCompact", "sidebarWidth", "historyRetention", "termuxPlacement", "barPosition"}` (sidebar values the user never changed are left out). Tab groups and colors, text sizes and pins travel inside sessions; the built-in Vim keys' on / off and per-site settings inside user scripts
- Not exported: cookies and site data, page snapshots, favicons, closed tabs
- Settings → Backup → "Import data…" reads a file (at most 32 MB, off the main thread) and lists its sections with counts, the export date and app version. Each can be ticked off; stars, sessions, user scripts and history can be merged (default) or replaced, while settings and shortcuts replace. Any replace asks for confirmation
- Merge: stars add those the device has by neither id nor URL; sessions keep the newer of each name, and an unnamed open session becomes "Imported tabs <time>"; user scripts take the newer code and the file's on / off, union of approved hosts, values with the file winning per key (built-in scripts keep the app's code; ones the app does not ship are skipped); history adds visits not already there (same URL and time) and is capped and pruned as usual. Replace deletes the device's other items (never built-in scripts). The open tabs are never touched
- The file is checked completely before anything is imported (see below). If anything is wrong, nothing is imported and a dialog lists the problems with their place in the file (e.g. `stars[2].url: not an http(s) address`); a file from a newer ws says to update ws
- Export leaves out what import would refuse (pages that are not web pages, keys the app could not assign, duplicates, items over the limits), so an export always imports

### Backup file versions and validation

The backup feature is new, so no older formats are kept: version 2 is the oldest one read (`BackupMigrations.OLDEST_READABLE`). Version 3 added `settings.barPosition` (`TOP` / `BOTTOM`); a version 2 file is upgraded by only changing its number, and importing it leaves the bar where it is.

- **Format definition**: the file's shape is defined only by the DTOs in `BackupFormat.kt` (`SettingsDto`, `KeymapDto`, `StarDto`, `SessionsDto` / `SessionDto` / `TabDto` / `GroupDto`, `ScriptDto`, `VisitDto`) and their mappers; enum values are spelled through explicit, exhaustive tables. The stores' own JSON (`Keymap.encode`, `Session.toJson`, `UserScript.toJson` …) is never used for the file, so changing how the app stores something does not change backups
- **One version number, any change bumps it**: `Backup.VERSION` is both what the app writes and the newest it reads. Every change to what export writes, additive or not, bumps it. A reader refuses a file whose `version` is higher than its own, as a whole, with "made by a newer ws (format vN), update ws". Why not a separate `minReaderVersion` for additive changes: readers reject unknown fields (below), and an older app cannot know what a new field means, so letting it import part of a newer file would silently lose data
- **Older versions**: a file with a lower `version` (but at least `OLDEST_READABLE`) is upgraded by the chain of pure `JSONObject → JSONObject` steps in `BackupMigrations`, one version at a time, then validated as the current version
- **Strict validation, all or nothing** (`StrictObject` / `StrictArray`): `format`, `version`, `exportedAt`, `appVersion` are required; in every object, required fields must be present and every field must have the right JSON type (integers must be integers); enum values must be known; unknown fields and unknown sections are errors; lists have limits (stars 1,000, sessions 500, tabs and groups per session 1,000, user scripts 200, visits 10,000, keys per action 16); star, visit and tab addresses must be http(s) (tabs may be empty for the home screen); ids (stars, visits, groups in a session), session names and user scripts (by name + namespace) must be unique; text size, sidebar width and the active tab must be in range; keys must be `"<key code>:<modifier bits>"` and usable as shortcuts; a script's source must have a `==UserScript==` block. Every problem is collected (up to 100) with its path, and any problem rejects the whole file; only then are DTOs turned into models. The whole file must be at most 32 MB
- **Regression guards** (`BackupFormatTest`, run by CI's required `build` job through `testReleaseUnitTest`; files in `app/src/test/resources/testdata/backup/`):
  - `v<N>.json` is the golden file of each readable version. Today's export must equal `v<VERSION>.json`, and it must import to the expected models
  - `v<N>-vocabulary.json` lists every enum value version N may hold (shortcut actions, history retentions, Termux placements, bar positions, tab displays, group colors); `BackupVocabulary` must equal the current one and each is frozen by hash in `FROZEN_VOCABULARIES`, so adding a shortcut action or color also needs a new version (an older app would refuse it as unknown)
  - Each golden file is frozen by its SHA-256 in `FROZEN_FIXTURES`, which must list exactly the readable versions. Editing a golden file fails, so a change to export forces a new version, a new golden file and hash, and a migration step (checked: every older readable version has a step and its golden file still imports)
  - `invalid/` holds files that must be refused with exactly the listed problems: newer and older versions, not JSON, not a backup, wrong types, missing fields, unknown enum values, unknown fields and sections, out-of-range numbers, non-web addresses, duplicates, unusable keys, a source without a metadata block, a list over its limit
- **When changing the format**: bump `Backup.VERSION`, add `v<N>.json` (an export from the new code), `v<N>-vocabulary.json` and their hashes, add the `N-1 → N` migration, keep the older golden files, and add `invalid/` cases for any new rule

### User scripts

- ws runs **user scripts** (Greasemonkey / Tampermonkey `.user.js` files) natively, without an extension
- **Install**: open a link to a `*.user.js` file (e.g. Greasy Fork's install button, or type its URL in the address bar), or the User scripts page → "Install from URL…" / "Install from file…". ws downloads the script with its `@require` and `@resource` files and shows its name, version, pages it runs on, permissions and `@connect` hosts before installing. Installing a script with the same `@name` and `@namespace` again updates it, keeping its on / off state, allowed hosts and stored values
- **Manage** (the User scripts page, `wsapp://userscripts`): each script shows a code icon, its version, how many values it stored and where it runs, a "built in" badge for the scripts that come with ws, and an on / off switch that also shows whether it runs (no "off" text). Pick one to turn it on / off, see its details, see its stored values (pick one to delete it, or delete all; e.g. the sites the Vim keys are off on), check for an update (from `@downloadURL`, else where it was installed from) or delete it (with its values). "Find scripts on Greasy Fork" opens greasyfork.org
- **Built-in scripts** (`assets/userscripts`, now only the Vim keys): installed and turned on at the first start, also for people updating from a version without them. Each start brings them up to the app's copy when it changed, keeping on / off and stored values (a script turned off stays off). They cannot be deleted or checked for updates; "Reset to default" puts the app's copy back. Installing a script with the same `@name` and `@namespace` over a built-in one makes it the user's: the app leaves it alone until it is reset
- `GM_openInTab` in the background shows the "Opened in a background tab" toast
- **Where it runs**: `@match` (Chrome match patterns), `@include` / `@exclude` (globs or `/regex/`) and `@exclude-match`, on http(s) pages only. Without `@match` or `@include` it runs everywhere, like Greasemonkey. Top frame only (no iframes). It runs once per document, like Tampermonkey: SPA navigations (`pushState`) do not run it again
- **When**: `@run-at document-start` and `document-end` run at `onPageCommitVisible` (`document-end` waits for DOMContentLoaded if the page is still loading); `document-idle` (the default) runs at `onPageFinished`. A WebView cannot run code before the page's own scripts, so `document-start` runs later than in Tampermonkey
- **APIs**: `GM_info`, `unsafeWindow`, `GM_getValue` / `GM_setValue` / `GM_deleteValue` / `GM_listValues`, `GM_addStyle`, `GM_addElement`, `GM_xmlhttpRequest`, `GM_openInTab`, `GM_setClipboard`, `GM_notification` (a toast), `GM_registerMenuCommand` / `GM_unregisterMenuCommand` (in menu ⋮ → "Script commands" while the page is open), `GM_getResourceText` / `GM_getResourceURL`, `GM_log`, and the promise-based `GM.*` versions. Not supported: `GM_addValueChangeListener`, `GM_download`, `GM_cookie`, `GM_getTab(s)` and `FormData` / `Blob` request bodies
- **Permissions**: privileged APIs (values, requests, tabs, clipboard, notifications, menu commands) need a matching `@grant`; `@grant none` gets none, and a script without any `@grant` gets them all (Greasemonkey 3 behavior) except ws's own `WS.*`, which must always be named. `GM_xmlhttpRequest` sends the WebView's cookies (unless `anonymous`) and may reach the page's own host and the hosts in `@connect` (`*`, `self`, a domain and its subdomains); for any other host ws asks once ("Allow" remembers it for that script). Redirects are checked the same way

### About

- Settings → "About ws" shows the version name and code, the app ID (tells release and preview apart), the system WebView version and the Android version; "Copy version info" puts them on the clipboard for bug reports

### Stars

- The pages used often are **stars** (a `Star` is a name, a URL and "open in external browser")
- **★ at the top right** is filled while the shown page is one of the stars (outlined otherwise, `Star.isStarred`), and lists the stars (↗ marks external ones) and has "Star this page" and "Edit stars" (edit, move, delete, add). Home lists them too, with their favicons; long-press or right-click one there to edit it
- Defaults: GitHub notifications, GitHub pull requests, GitHub, github.dev, Codespaces
- "Open in external browser" stars open in a window next to ws on DeX (for sites that need Google sign-in, which a WebView blocks)
- If a tab for the star is open, ws switches to it instead of creating one. A tab belongs to the most specific star covering its URL (`Star.ownerOf`), so github.com/pulls/… belongs to Pull requests, not GitHub
- The `sites` saved by older versions are moved to `stars` once on load: the old Claude / Gemini defaults are dropped and the new defaults are added at the top (`Star.migrateFromSites`)
- Sites that misbehave in a WebView are fixed by injecting CSS (`PageFixes`). For now only GitHub's code view: a transparent `<textarea>` (`#read-only-cursor-text-area`) over the code turns a drag into a text selection so the code cannot scroll, so `pointer-events: none` lets touches through to the code lines underneath (code can still be selected with a long-press or a mouse drag)

### Home screen widget

- A page can be shown on a home screen widget: on the page, turn on ⋮ → "Home screen widget" (a checkable item with the widgets icon). Turning it off deletes the page's saved content
- Each time the page loads in ws (visit, reload, SPA navigation onto it), ws reads it 1.5 s and 5 s after loading, and once more when the app goes to the background, and saves what it found. The widget shows that content and when it was saved. There is no background fetching and no token: only what the page showed while the user had it open
- Content is drawn with ordinary widget parts (a title, the save time and a list), never a picture of the page. Board columns show as a heading with the column's counter, followed by its cards
- Extractors (`PageExtractor`) read the DOM with a script and return JSON that Kotlin validates and bounds (`PageDigest.bounded`: one line per text, at most 160 characters, 50 items per section, 20 sections, 200 items). `GitHubProjectExtractor` reads GitHub Projects boards (columns, counters, card titles); a page it cannot read (table view, changed DOM) falls back to `GenericExtractor` (title, headings, list items and table rows of the main content)
- Several widgets can be placed; each picks one widget page when added (and again with the launcher's reconfigure on Android 12+). Tapping a widget opens ws on that page: it switches to a tab already showing it (ignoring a trailing slash and the fragment), otherwise opens it in a new tab

### Opening links in a new tab

| Action | Result |
| --- | --- |
| Long-press / right-click → menu | Open in new tab, background tab or external browser; copy link |
| Ctrl+click / middle-click | Open in a background tab (a toast says so) |
| Ctrl+Shift+click | Open in a new tab and switch to it |
| `target=_blank` / `window.open` | Open in a new tab and switch to it |

- These are also explained in the Tips on the home screen
- A WebView simply follows Ctrl+click / middle-click, so injected JS catches them and hands the link to the app through the `wsLinks` interface (`LinkClicks`). To stop pages from opening tabs on their own, only http(s) links from the visible tab within 1.5 seconds of a real click / touch are accepted

### Sessions

- Open tabs are always saved and restored at launch (only the tab shown is loaded)
- When Android has ended ws (or a page's renderer) in the background, the tab shown comes back with a **snapshot** of what was on screen while the page loads again behind it; the snapshot goes away once the live page is drawn, or at the first touch, wheel or key. Snapshots are taken in `onStop` for the tab shown, kept for 14 days (at most 20), and skipped when the page area is now a different size (e.g. phone vs DeX)
- A session saved under a name keeps receiving later changes automatically (= a workspace)
- Switching away from unsaved tabs keeps them as "Autosave …" so no work is lost. An autosave unused for 90 days is deleted at launch (`Session.pruneAutosaves`); the one open is kept, and saving or renaming it makes it an ordinary session that never expires. Autosaves from before this rule have no `autosave` flag and stay until deleted by hand
- Sessions are in the menu ⋮ → "Sessions": the current one is checked (an unsaved one shows as "Unsaved · N tabs"; picking it saves it), pick another to switch, plus "Save session", "New session" and "Manage sessions…" (open, add its tabs, rename, delete). Home also lists sessions to resume
- Text size is per tab and saved with the tab in the session (it comes back on restore, when switching sessions and when reopening a closed tab)

### Text size

- `WebSettings.textZoom` enlarges or shrinks only the text (the layout width stays)
- Steps: 50 / 67 / 75 / 80 / 90 / 100 / 110 / 125 / 150 / 175 / 200 / 250 / 300% (the same as Chrome's zoom levels)
- Change it with the shortcuts or menu → "Text size: N%", by pinching the page (touch screen or touchpad; one step each time the fingers spread or close by 25%, `PinchSteps`), or with Ctrl + mouse wheel. A toast shows the new value
- A pinch never zooms the page itself: from the second finger on, ws takes the touch and the page sees it cancelled. Pages with their own pinch (maps, image viewers) therefore do not get it
- Tabs opened from a page (a link's "Open in new tab", `target=_blank`, background tabs) inherit the opener's text size. A new tab from Ctrl+T is 100%

### Look

- A VS Code-like dark theme (`Palette`)
- **Show, don't tell**: things are marked by icons where an icon is clearer than words, and text stays where an icon would be ambiguous
  - Toolbar buttons are 24dp Material vector icons (`ic_menu`, `ic_back`, `ic_forward`, `ic_refresh`, `ic_star` / `ic_star_border`, `ic_fullscreen` / `ic_fullscreen_exit`, `ic_terminal`, `ic_more`) instead of the characters ☰ ← → ⟳ ★ ⛶ >_ ⋮, so they render the same in every font. Each still has a tooltip (hover or long-press) and a screen reader label with its shortcut. ⛶ shows whether full screen is on (exit icon while it is), ★ whether the page is starred
  - Every item of the menu ⋮ has an icon before its label (`PopupMenu.setForceShowIcon`); labels stay, since several actions have no well-known icon
  - Action rows on the app pages (Show / Clear history, Manage user scripts, Reset all shortcuts, Export / Import data, Copy version info, the install rows) and Home's session rows have a 20dp icon (`kindIcon`); the Settings switches have one before their label. History rows and Home's stars show the site's favicon (`siteIcon`, the same as tab rows)
  - Kept as text: section headings, the mode pill's key help, toasts, dialog messages, the Home tips, history retention and Termux placement choices, group names. These explain something an icon cannot, or are read once
- The menu ⋮ leaves out tab operations the tab list already has (new tab, search, pin / unpin, groups, tab display); their shortcuts still work. Only "Reopen closed tab" stays, as it has no button. Settings, history and user scripts are managed on their own pages (see [App pages](#app-pages)), so the menu stays one short list

### Accessibility

- Everything tappable is at least **48dp × 48dp** (`TOUCH_TARGET_DP`): toolbar buttons, the tab list's search and +, list rows, text fields. The address bar is 48dp tall with its pill drawn smaller inside; on the icon rail the rows fill the full 48dp width
- **Exception: the tab list** is dense so many tabs fit: tab rows and group headers are 40dp on phones (`TAB_ROW_TOUCH_DP`) and 32dp on wide windows (`TAB_ROW_POINTER_DP`, DeX with a mouse or trackpad; `tabRowDp()`). Both are well above WCAG 2.5.8's 24px minimum target. `AccessibilityTest` holds only the rows inside the tab list (`R.id.tab_list`) to those sizes and everything else to 48dp
- Tab rows have no × (closing is by swiping left, Ctrl+W / `x` in the Vim keys, or the tab menu's Close). Every tab row offers screen readers a **"Close tab" action** (TalkBack's actions menu), and the tab menu has Close
- Text has at least **4.5:1 contrast** on its background; `Palette.MUTED` is the dimmest grey that meets it on every panel color
- Every control has a label for screen readers (icon buttons, the drawer's dim area: "Hide the tab list"), with no two controls sharing one (the ★ button is "Stars menu", the Home heading "Stars"). Section labels are headings
- While the phone drawer is open, the page behind it is hidden from screen readers
- Checked on every PR (see [Accessibility checks](#accessibility-checks))

## Architecture

### Principles

- **No dependencies.** Built only on the Android framework's `Activity` / View / `WebView`. The UI is built in code; the resources are the manifest, icons and strings
  - Why: to stay small and hard to break with builds and updates, and to keep JVM unit tests easy
- Persistence is JSON (`org.json`) in `SharedPreferences` (`ws`)
- Logic that does not depend on the Android framework (URL parsing, JSON conversion, keymaps) is kept separate and checked with JVM unit tests
- Screen behavior that must not regress is pinned by Robolectric tests that drive `MainActivity` on the JVM, e.g. `TabFaviconScreenTest` sends page icons through `WebChromeClient.onReceivedIcon` and checks the icon each tab row draws. All of them run in CI's `build` job (`testReleaseUnitTest`), so a failing test fails the PR

### Accessibility checks

- **Android Lint** fails the build on its accessibility checks (`ClickableViewAccessibility`, `ContentDescription`, `GetContentDescriptionOverride`, `KeyboardInaccessibleWidget`, `LabelFor`, `SmallSp`, `SpUsage`; see `lint` in `app/build.gradle.kts`)
- **`AccessibilityTest`** runs Google's Accessibility Test Framework (ATF, latest preset) on the JVM with Robolectric: it launches `MainActivity` with a seeded session (pinned tab, Home, an open and a collapsed group) and checks the wide window (each tab display, English and Japanese), the phone with the drawer open and with Home, the tab search dialog, and the app pages (History on DeX and the phone, Settings on DeX and on a Japanese phone, User scripts). Contrast is judged on a real rendering (`@GraphicsMode(NATIVE)`), and ATF warnings (contrast, duplicate labels) fail like errors
- Intended exceptions are listed in `AccessibilityTest.isIntended` with the reason (the user-sized sidebar's fixed width; the dimmed page behind the open drawer)
- `AccessibilityCheckerTest` makes sure the checks really catch low contrast, small targets, missing and duplicate labels under Robolectric
- Test-only dependencies: Robolectric and ATF (they need `android.useAndroidX=true`; the app itself still has no dependencies). Robolectric runs SDK 35 (`src/test/resources/robolectric.properties`) because SDK 36 needs Java 21 and the build uses 17
- They run in CI's `build` job (`testReleaseUnitTest lintRelease`), which is the required check for `preview-release` and `main`

### Files

| File | Role |
| --- | --- |
| `MainActivity.kt` | The whole screen: tabs and WebViews, the vertical tab list / home, star and session menus, dialogs, running shortcuts, full screen, other apps |
| `BrowserTab.kt` | One tab (URL, title, text size, pinned, group, lazily created WebView) |
| `Tabs.kt` | `TabDisplay` (tab list look), `TabOrder` (pinned-tab rules), `TabSearch`, `Favicons`, `TabFavicon` (a tab's own favicon) / `FaviconStore` (per-host fallback cache) |
| `TabGroups.kt` | `TabGroup`, `GroupColor` and `GroupColors` (automatic colors), and `TabGroups`: the rows of the tab list, drop targets and where a dropped tab lands, keeping groups together |
| `Star.kt` | `Star` and `StarStore`, the default stars, migration from the old `sites` |
| `PageSnapshots.kt` | `PageSnapshots` (snapshot keys, age and size rules, pruning) and `PageSnapshotStore` (JPEGs in the cache directory, written off the main thread) |
| `Session.kt` | `TabState` / `Session` (tabs, active tab, tab display) and `SessionStore` (the current session + named sessions), `TextZoom` (text size steps) |
| `Shortcuts.kt` | `KeyBinding` / `ShortcutAction` / `Keymap` and `KeymapStore` |
| `TabSwipe.kt` | `TabSwipe`: decides when a drag on a tab row swipes it left and when releasing closes the tab |
| `PullToRefresh.kt` | `PullToRefresh` (injected script that says whether a touch may pull) and `PullGesture` (decides when a pull reloads) |
| `HardwareKeyboard.kt` | `HardwareKeyboard` (is a hardware keyboard attached, from the input devices) and `KeyboardWatcher` (follows keyboards being plugged in and out) |
| `InputMode.kt` | `InputMode` (visual / insert / hint), as the Vim keys script reports it |
| `BuiltinScripts.kt` | `BuiltinScripts`: installs the scripts shipped in `assets/userscripts`, keeps them in step with the app, resets them |
| `assets/userscripts/vim-keys.user.js` | The built-in Vim keys user script (link hints, scrolling, find, tab keys, modes) |
| `Backup.kt` | `Backup` (the export file, its sections and validation), `BackupSection`, `ImportMode`, `AppSettings`, `SessionsBackup`, `ScriptBackup` and `BackupMerge` (how each section merges or replaces) |
| `BackupFormat.kt` | The backup file's DTOs and mappers (the only code that knows its field names), strict reading (`StrictObject`, `StrictArray`, `BackupProblem`, `BackupRejectedException`) and `BackupMigrations` (older versions → current) |
| `History.kt` | `History`: the back / forward lists shown on long-pressing ← / → |
| `InternalPages.kt` | `InternalPage` (the app's own pages and their `wsapp://` addresses) and `InternalPages.target` (which tab a page opens in) |
| `BrowsingHistory.kt` | `Visit`, `HistoryRetention` (how long visits are kept, 60 days by default), `BrowsingHistory` (what is recorded, merging reloads and redirects, pruning, search, grouping by day) and `HistoryStore` (the history file, read and written on its own thread) |
| `Omnibox.kt` | `Suggestion` and `Omnibox`: the address bar's suggestions (what was typed, open tabs, history pages) and their ranking |
| `ZoomGestures.kt` | `PinchSteps` (pinch → text size steps) and `WheelZoom` (Ctrl + wheel → steps) |
| `UserScript.kt` | `UserScriptMeta` (the `==UserScript==` block), `RunAt`, `GmApi` (grants, including the explicit-only `WS.*`), `UrlPatterns` (`@match` / `@include`), `UserScript` (an installed script with its requires and resources, `@connect` checks) |
| `UserScriptStore.kt` | `UserScriptRepository`, `UserScriptStore` (scripts and values as files) and `UserScriptInstaller` (downloads a script with its `@require` / `@resource`) |
| `UserScriptHttp.kt` | `HttpFetcher` / `UrlConnectionFetcher` (requests outside the page, with the WebView's cookies through `CookieJar`), `XhrRequest` (a `GM_xmlhttpRequest` call and its answer) |
| `UserScriptBridge.kt` | `UserScriptBridge` (one tab's scripts: what to inject per document, the `wsUserScripts` interface and its checks, `WS.run`'s allowed actions), `UserScriptHost` (what it needs from the app), `UserScriptRuntime` (the injected GM_* and `WS.*` APIs) |
| `Web.kt` | `UrlInput` (address bar input → URL), `UserAgent` (desktop UA), `LinkClicks` (Ctrl+click / middle-click), `PageFixes` (per-site CSS fixes), constants |
| `TermuxPlacement.kt` | `WindowBounds` and `TermuxPlacement` (the "Open Termux at" setting and the launch bounds it gives in a DeX window) |
| `BarPosition.kt` | `BarPosition` (the "Browser bar" setting: the order of the toolbar, progress bar and content, and where the address bar suggestions open) |
| `PageDigest.kt` | `PageDigest` / `DigestSection` / `DigestKind` (a page's content as widget text, with the size limits) and `WidgetSnapshot` (the saved form with page and time, strict decoding) |
| `PageExtractors.kt` | `PageExtractor` (script + parser), `GenericExtractor`, `GitHubProjectExtractor`, `PageExtractors.DEFAULT` and `DigestCapture` (tries a page's extractors in turn) |
| `WidgetPages.kt` | `WidgetPage` / `WidgetPages` (which URLs can be widget pages, matching, the stored list), `WidgetRouting` (switch to the tab or open a new one on a tap), `WidgetPageStore` (pages and widget bindings) and `WidgetSnapshotStore` (saved content files) |
| `PageWidget.kt` | `PageWidgetProvider`, `PageWidgets` (draws a widget with `RemoteViews`, the tap intents), `PageWidgetService` / `PageWidgetRowsFactory` (the list rows) and `WidgetRows` (digest → rows) |
| `WidgetConfigActivity.kt` | Picks the widget page a newly placed widget shows |
| `res/layout/widget_*.xml`, `res/xml/page_widget_info.xml` | The widget's layouts and provider info (RemoteViews need XML layouts) |
| `Ui.kt` | Colors (`Palette`) and `dp()`, `SidebarWidth` (sidebar width range and which bound a width has reached), `SidebarEdge` (the strip that grabs the edge) |
| `res/values/strings.xml` / `res/values-ja/strings.xml` | UI text in English (default) / Japanese |

### Stored data (SharedPreferences `ws`)

| Key | Contents |
| --- | --- |
| `stars` | Array of `Star`. When absent, migrated from the old `sites` key (then removed), or the defaults |
| `session.current` | The session restored at launch: `{"name", "active", "savedAt", "tabDisplay", "groups", "tabs"}`. Tabs are `{"url", "title", "textZoom", "pinned", "group"}` (`textZoom` is omitted at 100%, `pinned` when false, `group` when ungrouped; a missing `tabDisplay` means icon and title). Groups are `{"id", "name", "collapsed", "color"}` (`groups` is omitted when empty, `collapsed` when false; `color` is a palette key such as `"blue"`, and a missing or unknown one is replaced with an automatic color on load). `"autosave": true` marks a session ws named itself (omitted otherwise) |
| `session.named` | Array of named sessions (newest first) |
| `keymap` | Only the shortcuts changed from the defaults (`{"ACTION": ["keyCode:modifiers", …]}`), so new actions get their defaults |
| `desktop_mode` / `fullscreen` | Display settings |
| `sidebar_visible` / `sidebar_visible_compact` | Sidebar visibility for wide / compact |
| `sidebar_width` | Sidebar width (dp). Fitted to the window with `SidebarWidth.clamp` when shown |
| `history_retention` | How long the browsing history is kept: a `HistoryRetention` name (`WEEK`, `MONTH`, `TWO_MONTHS`, `THREE_MONTHS`, `FOREVER`). Missing means `TWO_MONTHS` (60 days) |
| `termux_placement` | Where Termux opens in a DeX window: a `TermuxPlacement` name (`RIGHT`, `BOTTOM`). Missing means `RIGHT` |
| `bar_position` | Where the browser bar sits: a `BarPosition` name (`TOP`, `BOTTOM`). Missing means `BOTTOM` |
| `widget_pages` | Array of widget pages `{"url", "title"}`, newest first, at most 50 |
| `widget_bindings` | Which page each placed widget shows: `{"<appWidgetId>": "<url>"}` |

Favicons are not in SharedPreferences: they are PNGs in `cacheDir/favicons/` (one per host), which Android may clear at any time; they come back on the next visit.
Page snapshots are JPEGs in `cacheDir/snapshots/`, named by the SHA-256 of the URL; the file time is the capture time.

Widget page contents are `filesDir/widgets/<SHA-256 of the URL without fragment and trailing slash>.json`: `{"version": 1, "url", "savedAt", "title", "kind": "OUTLINE" | "BOARD", "sections": [{"heading", "items": [text…], "count"}]}` (`count` only when the page showed one). Written to a `.tmp` and renamed; decoded strictly and bounded again on read.

The browsing history is `filesDir/history.json`: an array of visits `{"id", "url", "title", "time"}`, newest first. It is read on first use and written on its own thread 3 s after a change (at once when the app goes to the background), to a `.tmp` that is then renamed.

User scripts are not in SharedPreferences either, since they and their `@require`s can be large: `filesDir/userscripts/<id>.json` holds a script (`{"format": "ws-userscript", "version": 1, "source", "requires": [code…], "resources": {name: {"url", "mimeType", "base64"}}, "sourceUrl", "enabled", "approvedHosts", "installedAt", "updatedAt", "builtin"}`; `builtin` is missing in older files and then false) and `<id>.values.json` its `GM_setValue` values. The id is a name-based UUID of `@namespace` + `@name`. Files are written to a `.tmp` and renamed.

### Main flows

- **Tabs**: `tabs`, `activeIndex` and `groups`. New tabs go through `insertTab` (keeps pinned tabs first and groups together, shifts `activeIndex`) and reordering through `reorderTabs` (keeps the same tab active); group changes from `TabGroups` come back as a list of `Placed` that `applyPlacement` applies. The tab list is drawn from `TabGroups.rows` (headers and tabs), and `renderedRows` maps each child view back to its row. Dragging uses the framework's drag and drop: the long-press of a tab or a group's header starts it (`dragTab` / `dragGroup`), `HoldDrag` decides whether it moved past the touch slop or was released in place (which opens the menu), `TabDragListener` on the list's scroll view shows the drop indicator from `TabGroups.dropAt` on each location event (skipped until the redrawn list is laid out) and moves the tab on `ACTION_DROP`. A tab's WebView is created the first time it is shown. Hidden tabs are `GONE` to keep their state. `target=_blank` / `window.open` become new tabs in `onCreateWindow`
- **Auto-save**: `persist()` → `SessionStore.saveCurrent()` on `doUpdateVisitedHistory` (catches SPA pushState too), title changes, tab operations and `onStop`
- **Shortcuts**: `dispatchKeyEvent` → `KeyBinding.of(event)` → `Keymap.actionFor()` → `perform(action)`, before the WebView sees the key, so they work whether the Vim keys script is on or off. Otherwise `forwardToPage` hands a plain printable key to the WebView when the focus is outside it (see Link hints), and everything else goes to the focused view. While the settings dialog is open keys go to the dialog, so nothing fires
- **Window size**: `configChanges` prevents recreation; `onConfigurationChanged` reruns `applyWindowSize()` (compact / wide) and `applyFullscreen()`
- **Page injection**: on `onPageFinished` and `doUpdateVisitedHistory` (SPA navigation), `evaluateJavascript` runs `LinkClicks.SCRIPT`, `PullToRefresh.SCRIPT` and `PageFixes.scriptFor(url)`. They do nothing the second time on the same page (checked with `window.__wsLinkClicks`, `window.__wsPull` and `<style id="ws-page-fixes">`)
- **User scripts**: each WebView gets a `UserScriptBridge` (`BrowserTab.userScripts`) as the `wsUserScripts` interface. `onPageStarted` calls `newPage()`, which revokes the previous document's tokens, menu commands and requests. `onPageCommitVisible` / `onPageFinished` ask it for `injections(url, phases)`: the enabled scripts for that URL and `@run-at` that have not run on this document, each wrapped by `UserScriptRuntime` with a fresh random token. Every bridge call carries the token and is checked against the script's grants (and `@connect`), since WebView has no isolated world and the page can see the interface too. `GM_xmlhttpRequest` runs on a 4-thread pool through `UrlConnectionFetcher` (redirects followed by hand so each hop is checked) and answers through `window.__wsGMxhr[id]`; menu commands are called through `window.__wsGMmenu[scriptId]`. Links to `*.user.js` are caught in `shouldOverrideUrlLoading` and `navigate()`
- **Built-in scripts**: `onCreate` reads `assets/userscripts/*.user.js` and `BuiltinScripts.sync()` installs or updates them in `UserScriptStore` before the session is restored
- **Vim keys**: the built-in script (`@run-at document-start`) adds a capture-phase `keydown` listener on `window`, draws hints, the find bar and the help in closed shadow roots (so page CSS does not touch them) and reports the mode through `WS.setMode` → `UserScriptBridge.setMode` → `TabScriptHost.setMode` → `BrowserTab.inputMode` and the pill. Tab keys call `WS.run` → `UserScriptBridge.run`, which checks the grant and the allowed actions, then `TabScriptHost.isUserTyping()` (visible tab, key pressed within 1.5 s) before `perform(action)`
- **Sidebar**: `body` (a FrameLayout) stacks the content, the scrim (compact only) and the sidebar. On wide the content's left margin is the sidebar width. The margin is applied by reassigning the LayoutParams (only mutating `marginStart` is not re-resolved after the first layout, which left a blank strip when the sidebar was hidden)
- **App pages**: `activate` shows `pageScroll` (over the web area, like `home`) for a tab whose `BrowserTab.page` is set and draws it with `renderPage`; such a tab never gets a WebView. `refreshPage` redraws the shown page after its data changes (shortcuts, scripts, history cleared), keeping the scroll position
- **Home screen widgets**: `onPageFinished` / `doUpdateVisitedHistory` → `scheduleWidgetCapture` posts captures (token: the tab, so a new load replaces pending ones) when the URL is a widget page; `captureWidget` runs `DigestCapture` through `evaluateJavascript`, then saves the `WidgetSnapshot` on `snapshotIo` and calls `PageWidgets.refresh`, which redraws the bound widgets and notifies their lists. A widget's tap opens `MainActivity` with `PageWidgets.ACTION_OPEN_PAGE` and the URL as data; `handleIntent` → `openWidgetPage` checks it is http(s) and follows `WidgetRouting.target`
- **Renderer crash**: `onRenderProcessGone` destroys that tab's WebView and recreates it when the tab is shown again
- **Page snapshots**: `onStop` → `saveSnapshot()` draws the shown WebView (shifted by its scroll position) into a bitmap that `PageSnapshotStore` writes on a background thread. When `activate` creates a WebView, `coverWithSnapshot` puts the stored picture in an `ImageView` above it (`BrowserTab.snapshot`); `onPageFinished` → `postVisualStateCallback` removes it once the new page is drawn
- **Other apps**: the external browser and Termux open in an adjacent window with `FLAG_ACTIVITY_LAUNCH_ADJACENT`. When ws is a freeform window (DeX; detected from the configuration's windowing mode or Samsung's `semDesktopModeEnabled`) and the menu's "Open Termux at" is "Bottom half", Termux instead opens with `ActivityOptions.setLaunchBounds` over the bottom half of ws's window (`TermuxPlacement.launchBounds`); ws's own window is not resized, since apps cannot resize their freeform window. Phone split screen ignores the setting: Android picks the side. `intent://` URLs lose their component / selector and are limited to BROWSABLE

### Build and distribution

- AGP 8.11 / Kotlin 2.2 / compileSdk and targetSdk 36 / minSdk 29
- Two build types that install side by side as separate apps (with separate data)

  | Build | App ID | Name / icon | Use |
  | --- | --- | --- | --- |
  | release | `xyz.amasuda.ws` | ws / blue | Everyday use. Distributed from main as a GitHub Release |
  | debug | `xyz.amasuda.ws.preview` | ws preview / orange | Checking what is on `preview-release` (or a single PR). Debuggable, so WebView DevTools work |

- Version: `versionName` = `<ws.versionBase>.<CI run number>` (`ws.versionBase` is in `gradle.properties`), `versionCode` = the run number. Preview builds get `-preview` (from `preview-release`) or `-pr<number>` (a PR's artifact)
- Release and preview have separate signing keys. The release key (`WS_KEYSTORE_*`) is in the GitHub Environment `release`, which only `main` can deploy to; the preview key (`WS_PREVIEW_KEYSTORE_*`) is in the repository Secrets. Without a key the debug key is used (it changes every run, so the app cannot be updated in place)

## Releases and testing on a device

### Flow

Release train: work lands on `preview-release` through auto-merged PRs, and the owner releases it to `main` in one reviewed PR.

```
Agent PR ──▶ base preview-release ──▶ CI: test, lint, build (required) ──▶ auto-merge (merge commit)
                                                                              │
push to preview-release ──▶ CI ──▶ pre-release v0.1.<run>-preview (ws-preview-….apk; newest 5 kept)
                              │        Termux: scripts/install.sh preview / Obtainium ──▶ ws preview updated
                              └──▶ standing PR "Release: preview-release → main" (by github-actions[bot]) body regenerated
                                                                              │ owner approves and merges
merge to main ──▶ CI ──▶ GitHub Release v0.1.<run> (ws-0.1.<run>.apk) ──▶ Termux: scripts/install.sh release ──▶ ws updated
                   └──▶ sync-preview-release.yml: fast-forward preview-release to main (or merge main into it through a PR)
```

- **Agents open PRs against `preview-release` and turn on auto-merge** (`gh pr merge --auto --merge`); they never push to, approve or merge into `main`. GitHub cannot tell agents from the owner (they use the same account), so this rule lives in CLAUDE.md
- `preview-release` is protected by the ruleset `preview-release`: no deletion (this also keeps "delete head branches on merge" from deleting it when the release PR merges), no force pushes, and every pushed commit needs a passing `build` check, so auto-merge waits for CI and nothing unchecked is pushed directly
- Every push to `preview-release` publishes a pre-release `v<version>-preview` (`publish-preview` job), keeping the newest 5. Pre-releases are never marked Latest, so `install.sh release` and Obtainium's ws entry ignore them. PRs no longer publish pre-releases; their APK stays in the `ws-preview` artifact
- The `release-pr` job (`scripts/release-pr.sh`) keeps one PR "Release: preview-release → main" open, opened by github-actions[bot] so the owner can approve it. `scripts/release_pr_body.py` builds its body from the PRs merged since the last release: grouped into Features / Fixes / Internal with a line from each PR's Summary / What / Why, plus a "Check on a device" list from each PR's "Device check" section and unchecked test items. The summary between the `summary` markers at the top is kept across updates; every agent whose PR lands on `preview-release` rewrites it (in English, 3–6 bullets for the whole release), so the owner always sees a written summary
- main is protected by the repository ruleset `main`: changes land only through PRs with a passing `build` check and 1 approval, merge commits only (no bypass, so admins included; no force pushes or deletions), so only reviewed code reaches the `release` environment
- After main's CI succeeds, `sync-preview-release.yml` fast-forwards `preview-release` to main. If that is not possible (new merges arrived meanwhile, or the push changes workflows, which `GITHUB_TOKEN` may not do), it opens "Sync main into preview-release" with auto-merge; if that cannot merge either, an agent merges it
- `publish-preview` has a write token but never checks out code; it only uploads the APK `build` produced
- `workflow_dispatch` runs CI on any branch by hand (artifacts only, no Release)
- The `release` job fails if the release key is missing or the APK is not signed by the certificate in `WS_RELEASE_CERT_SHA256`, so an APK that cannot update ws is never released. `scripts/verify-apk-cert.sh` does the check, and PR CI runs it on the preview APK too (`WS_PREVIEW_CERT_SHA256`), so a broken check shows up before merge
- Actions are pinned to commit SHAs, checkouts that do not push do not keep the token (`persist-credentials: false`), and the `release` job does not use the Gradle cache, so code from PRs and third parties has fewer ways into the job that holds the release key

### Preparing the device (first time only)

**Everything is done on the Galaxy, without a PC.** Beginner-friendly steps are in [SETUP-GALAXY.md](SETUP-GALAXY.md) (Termux, GitHub sign-in, creating and registering the signing key).

### Usage

```sh
scripts/install.sh preview      # install the newest preview-release build as ws preview
scripts/install.sh preview 12   # install the build of PR #12's latest commit as ws preview
scripts/install.sh release      # install the latest GitHub Release as ws
```

- `preview <PR>` installs **only when CI succeeded on the PR's latest commit** (never an old build). If CI is running or failed, it prints the URL and stops
- By default the APK is handed to Android's installer (`termux-open`, one tap to confirm). No developer options or adb needed
- `WS_INSTALLER=adb` installs with adb without confirmation, even when switching PRs lowers versionCode (preview is debuggable, so downgrades are allowed). The normal installer cannot downgrade, so in that case uninstall ws preview and install again
- PRs from forks cannot use Secrets and get the debug key, so they need one uninstall

## TODO

### Check on a device

- [ ] Does ws start maximized on DeX (`dex.launchwidth/launchheight = 0`)?
- [ ] How does full screen (hidden system bars) behave in a DeX window, and with the taskbar?
- [ ] Do tabs avoid reloading when switching between phone and DeX?
- [ ] Galaxy: after ws was ended in the background, does reopening it show the snapshot at once and swap to the live page without a flash? (checked on a Quest 3)
- [ ] List the keys DeX / One UI take before the app (Ctrl+Tab, Ctrl+Alt+T, …)
- [ ] Do the character icons (⛶ etc.) render in the device font?
- [ ] Do github.dev / Codespaces work properly in a WebView with a desktop UA?
- [ ] Can GitHub's code view be scrolled by dragging, and selected / copied with a long-press or the mouse? (It stops working if GitHub's DOM changes)
- [ ] Do Ctrl+click, middle-click and right-click on links work with a DeX mouse? (Not before the page finishes loading)
- [ ] Do the text size shortcuts work on a JIS keyboard (Ctrl+Shift+; is assigned as Ctrl++)? Is it a problem that ws takes Ctrl+0 (focus sidebar in VS Code) on github.dev?
- [ ] Sidebar resizing: can the edge be grabbed with a DeX mouse, and is it easy with touch on a phone (the grab area is 12dp)?
- [ ] Tab dragging: does a long-press drag work with touch and the DeX mouse, and does releasing without moving open the menu? Does the list scroll at its edges? Are the "onto" (middle half) and "between" (edges) zones easy to hit?
- [ ] Swipe to close: does a left swipe on a tab close it with touch, the DeX mouse and on a Quest, without getting in the way of scrolling the list, long-press dragging or resizing the sidebar?
- [ ] Is the vertical tab list comfortable on a phone, where it is a drawer that starts hidden?
- [ ] Does DeX / One UI take Ctrl+Shift+A (search tabs) before the app?
- [ ] Do favicons show up for GitHub and github.dev (WebView sends `onReceivedIcon`)?
- [ ] Does a DeX touchpad pinch arrive as a two-finger touch or as Ctrl + wheel, and does either change the text size? Is one step per 25% comfortable?
- [ ] Pull to refresh: does it reload on GitHub, and never while scrolling back up in github.dev's editor or file tree, or inner lists?
- [ ] Link hints: do F / Shift+F work on GitHub without stealing typing in search boxes and comment fields? Are labels placed well and not hidden behind sticky headers?
- [ ] Input modes: does the indicator follow focus changes (address bar, iframes)? Does taking `i` clash with GitHub's `g i`?
- [ ] Vim keys: do all keys work on the phone with a Bluetooth keyboard, on DeX and on a Quest? Does a key typed while a toolbar button has the focus reach the page (`forwardToPage`)? Does `j` / `k` scroll the right box on GitHub, Claude and Gmail? Does find (`/`) highlight in the WebView version on the device? Is Esc delivered to the page (not turned into Back) on each device?
- [ ] Vim keys migration: after updating from a release without it, is "ws Vim keys" installed and on? Does turning it off survive an app update, and does "Reset to default" work?
- [ ] Mode display: does it appear / disappear with the animation when a Bluetooth keyboard connects / disconnects, on the phone, on DeX (including the DeX keyboard cover or a PC keyboard with DeX for PC) and on a Quest? Does any keyboard-less setup still show it (a device that lists a built-in or receiver as an alphabetic keyboard)?
- [ ] Backup export / import: does the file picker save to and open from Drive and Downloads? Does a full backup with a large history import in reasonable time, and does each merge / replace do what the dialog says?
- [ ] User scripts: does installing from Greasy Fork and from raw GitHub links work? Do popular scripts (e.g. ones using `GM_xmlhttpRequest`, `@require` jQuery, menu commands) behave as in Tampermonkey? Is `document-start` early enough for the scripts that use it?
- [ ] Does the UI switch between English and Japanese with the device language, and does any text overflow in either language?
- [ ] Open Termux at "Bottom half" on DeX: does Termux open over the bottom half of ws, including when Termux is already running (launch bounds may only apply to a new task)? Does "Right" still open as before?
- [ ] Browser bar at the bottom (the default) and at the top, on the phone and on DeX: does the keyboard push a bottom bar up without hiding the address field? Do the suggestions open above a bottom bar with every row reachable, and do the ⋮, ★ and back / forward history menus open fully on screen? Does pull to refresh, the mode display and the phone drawer still work? Does switching in Settings move the bar at once?
- [ ] App pages: do Settings, History and User scripts read well on the phone and on DeX (switches, radio buttons, the shortcut table)? Does Ctrl+, reach ws on DeX, and is losing VS Code's Settings key on github.dev acceptable?
- [ ] Browsing history: are GitHub's SPA navigations and sign-in redirects recorded once each, with the right titles? Does Ctrl+H reach ws on DeX, and is losing VS Code's Replace (Ctrl+H) on github.dev acceptable?

- [ ] Home screen widget: on a GitHub Projects board, do the columns and card titles show (the DOM selectors are guesses until checked; boards draw only the cards on screen, so long columns may list fewer cards than the counter)? Does a widget on a phone launcher and on DeX update after visiting the page, and does tapping it switch to the open tab or open a new one? Does the configure screen appear when placing it?

### DeX / app usability

- [ ] A dedicated shortcut settings screen (search, per-action descriptions, list of conflicts)
- [ ] Command palette (like Ctrl+Shift+P: search tabs, stars, sessions and operations together)
- [ ] Middle-click a tab to close it
- [ ] Hold the pointer still at the tab list's edge to keep scrolling while dragging (today it scrolls only while the pointer moves)
- [ ] Open image links (avatars etc.) in a new tab from the long-press menu (only text links today)
- [ ] Suggest stars in the address bar too
- [ ] Switching tabs on compact (swipe or a tab overview)
- [ ] Home screen widget: include widget pages in the backup (needs a backup version bump); board columns side by side on wide widgets; offer "Add to home screen" (`requestPinAppWidget`) when turning a page on
- [ ] Find in page (Ctrl+F clashes with github.dev; needs thought)
- [ ] Mouse back / forward buttons

### User scripts

- [ ] Check for updates automatically (e.g. once a day, from `@updateURL`)
- [ ] Run scripts in iframes (needs a per-frame injection the WebView does not offer without AndroidX)
- [ ] `GM_addValueChangeListener`, `FormData` / `Blob` request bodies, `GM_download`
- [ ] Edit a script's code in ws

### Sessions

- [ ] Also restore WebView back history and scroll position (the snapshot shows the old scroll position, then the page reloads at the top)
- [ ] A note per session (what the work is)

### Integration

- [ ] Start commands / dev servers with Termux's RUN_COMMAND
- [ ] Detect localhost dev servers automatically

### Releases and testing on a device

- [ ] UI tests on a CI emulator (launch, tabs, session restore, shortcuts)
- [ ] Walk through SETUP-GALAXY.md on a real device (does `termux-open` open the installer?)
- [ ] Pick and install a preview build from inside ws preview (list the public `v*-preview` pre-releases; no token needed)
- [ ] Show "PR #… / commit" inside the preview app

### Android developer verification in 2027 (sideloading restrictions)

From 2027, worldwide, Google-certified devices (including Galaxy) **can no longer newly install apps from unregistered developers**. This covers direct APK installs, F-Droid and Obtainium alike (starting early, from 2026-09-30, in Brazil, Indonesia, Singapore and Thailand). Ways around it: installs via adb are exempt, a one-time "advanced flow" setting allows unregistered apps (with a 24-hour wait), and there are free "limited distribution" accounts with no identity check for up to 20 devices.

- [ ] Check the latest status in early 2027 (when it starts in Japan, and what F-Droid, Termux and Obtainium do)
- [ ] Create a limited distribution account (free) and register `xyz.amasuda.ws` and `xyz.amasuda.ws.preview` with the signing key (the steps are not confirmed yet)
- [ ] Check the backup of the registered signing key (`ws.jks`) (losing it means you can no longer update as the registered developer)
- [ ] If Termux is not registered, add the one-time advanced flow steps to SETUP-GALAXY.md
- [ ] As a fallback, confirm that the `WS_INSTALLER=adb` steps work (adb is exempt)

References: [Android Developers FAQ](https://developer.android.com/developer-verification/guides/faq) / [Google Help](https://support.google.com/android-developer-console/answer/16561738?hl=en) / [F-Droid's open letter](https://f-droid.org/2026/02/24/open-letter-opposing-developer-verification.html)

### Quality

- [ ] More UI tests with Robolectric (behavior, not only accessibility): tab drag, session restore, shortcuts
- [ ] Accessibility checks for the other dialogs (sessions, stars, the user script and backup dialogs) and the swipe / drag states
- [ ] Split tab management, sidebar and dialogs out of `MainActivity` as it grows

### Done

- [x] Browser bar at the top or bottom (Settings → Display, bottom by default), applied at once and carried in backups (format version 3)
- [x] Show, don't tell: vector icons on the toolbar (with full screen and starred states), icons in the menu ⋮ and on page action rows, favicons on history and Home star rows, keycaps in the shortcut table, a "built in" badge and no "off" text on user script rows (replaces "Replace the character icons with vector icons")
- [x] Settings, History and User scripts as pages in a tab (`wsapp://settings`, `wsapp://history`, `wsapp://userscripts`), with the menu ⋮ cut down to one short list; Ctrl+, opens Settings
- [x] Choose where Termux opens on DeX: right (as before) or the bottom half of ws's window (menu ⋮ → Open Termux at)
- [x] Address bar suggestions: what was typed, open tabs and history pages, each kind with its own icon and spoken label; the tab search lists open tabs only again
- [x] Browsing history: every visited page kept on the device for 60 days by default (configurable), a History dialog (Ctrl+H) grouped by day with search, open / open in new tab / delete, and Clear history
- [x] Accessibility checks on every PR (Android Lint + ATF under Robolectric) and the fixes they found: 48dp touch targets, contrast of muted text, labels for × and the drawer scrim, a distinct ★ label, headings, hiding the page behind the phone drawer

- [x] New tab in a group's header menu opens a tab inside that group
- [x] A larger, clearer collapse chevron on group headers
- [x] Drag a group's header to move the whole group
- [x] Collapsing a group hides all its tabs, including the shown one
- [x] The Vimium-style keys moved into a built-in user script ("ws Vim keys", on by default, can be turned off or reset), with scrolling, find, history, copy URL and tab keys added; it reaches the app through two explicitly granted `WS.*` APIs

- [x] The mode display (VISUAL / INSERT / HINT) shows only while a hardware keyboard is attached, with an animation when it is plugged in or out
- [x] Swipe a tab to the left to close it, over a red trash that lights up once releasing closes it
- [x] Sidebar resizing shows feedback: a visible grip, a lit edge on hover, and while dragging a tinted, outlined sidebar with its width; double-tap resets the width
- [x] Reopening ws after Android ended it shows a snapshot of the page at once while the page reloads
- [x] Group colors (like Chrome): automatic, and changeable from the header's menu
- [x] A group's tab count in a circle at the right end of its header
- [x] The drag indicator says whether a drop moves the tab or groups it
- [x] New tab and tab display removed from the menu ⋮ (the tab list has them)
- [x] Run user scripts (Tampermonkey-compatible `.user.js`): install from links, URLs or files, manage them, GM_* APIs with grants and `@connect` checks
- [x] Larger toolbar icons, a magnifier for search tabs, search / pin removed from the menu ⋮
- [x] Long-press back / forward to jump several pages at once
- [x] Version information in the menu (About ws)
- [x] Vertical tabs in the sidebar; tab groups made by drag and drop, collapsible; stars in a ★ menu at the top right; sessions in the menu ⋮
- [x] Pull a page down from its top to reload it
- [x] Move tabs by long-press dragging; pin tabs; per-session tab display (icon and title / title / icon); search tabs (Ctrl+Shift+A)
- [x] Stars replace sites; GitHub notifications / pulls at the top by default, Claude / Gemini removed
- [x] Publish PR builds as pre-releases for Obtainium; protect main
- [x] Release train: PRs auto-merge into `preview-release`, which publishes ws preview; a bot PR with a generated summary releases it to main
- [x] Separate release and preview signing keys; the release key is only available to main through the `release` environment
- [x] Register the Secrets (`WS_KEYSTORE_*`); CI on main fails without them
- [x] English UI by default, Japanese when the device language is Japanese; docs, CLAUDE.md and PRs in English
- [x] Everything written to the repository or GitHub is in English (PR bodies including the release PR summary, commits, comments, release notes, docs); only localized UI text is Japanese
- [x] Open links in a new tab with Ctrl+click / middle-click; explain the ways to do it in the home Tips
- [x] Change text size (per tab, saved in the session)
- [x] Fix the blank strip left of the content after hiding the sidebar
- [x] Resize the sidebar by dragging
- [x] On compact, tap outside the drawer to close it
- [x] Work around GitHub's code view turning drags into text selection (with CSS)
- [x] Site registration (defaults: GitHub / Claude / Gemini / github.dev / Codespaces)
- [x] Session auto-save and named sessions
- [x] Termux integration
- [x] Full screen by default
- [x] Customizable keyboard shortcuts
- [x] Keyboard shortcut settings as a table
- [x] Export / import settings (shortcuts and stars)
- [x] Export / import everything (history, sessions, shortcuts, stars, user scripts, settings) with per-section merge / replace
- [x] Vimium-style link hints (F / Shift+F)
- [ ] Link hints inside iframes
- [x] compact (phone width) layout: drawer sidebar, trimmed toolbar
- [x] Preview app for testing (separate app ID) and the PR build install script
- [x] GitHub Releases only on merges to main

## Decision log

| Date | Decision | Why |
| --- | --- | --- |
| 2026-10-24 | Change the scope from a Docker image to an Android app | To make DeX a development environment |
| 2026-10-24 | Leave the terminal to Termux | Building one is costly, and Termux is enough |
| 2026-10-24 | No dependencies; the UI is built in code | To stay small and hard to break |
| 2026-10-24 | Gemini opens in the external browser by default | Google blocks sign-in inside a WebView |
| 2026-10-24 | Full screen by default; wide / compact split at 600dp | To work well both on DeX and as an ordinary app |
| 2026-10-24 | Shortcuts need a modifier key (F-keys excepted) | So they never steal typing from pages |
| 2026-10-24 | Test on a device with a preview app (debug build) under a separate app ID, installing the PR's CI artifact with adb from Termux | To keep everyday data safe and test without leaving DeX |
| 2026-10-24 | GitHub Releases only on pushes to main; version is `<base>.<run number>` | To limit releases to the state of main and number them automatically |
| 2026-10-24 | Claude does the development; testing on a device uses the Galaxy's Termux, no PC. Installing goes through Android's installer by default rather than adb | One command + one tap, with no developer options or pairing, so even a beginner can do it |
| 2026-10-24 | Handle the 2027 developer verification with a free limited distribution account (fallbacks: advanced flow and adb) | Only my own devices use it, so the 20-device limit is enough and the install flow stays the same |
| 2026-10-24 | App ID and package name `xyz.amasuda.ws` (preview: `xyz.amasuda.ws.preview`) | Using my own domain amasuda.xyz avoids clashes and makes it easy to register as my ID for the 2027 developer verification. Nothing is lost by changing it now, before it is distributed to anyone |
| 2026-11-03 | Fix misbehaving sites by injecting CSS with `PageFixes`. Resize the sidebar by dragging its right edge; one width shared by wide and compact | Small, targeted fixes without building browser extensions. Width is a matter of taste, so one value is enough |
| 2026-11-03 | Text size is per tab via `textZoom` and saved in the session. Default keys follow Chrome: Ctrl+= / Ctrl+- / Ctrl+0 | Readability differs by site and task, so reopening a session should look the same. Text only, not whole-page zoom, so the wide DeX layout is not broken |
| 2026-11-04 | Catch Ctrl+click / middle-click with JS and hand them to the app via `addJavascriptInterface`, accepting only http(s) links from the visible tab right after a click | A WebView does not open these in new tabs. No dependency needed, and pages cannot spawn tabs on their own |
| 2026-11-04 | English is the repository's default language (docs, CLAUDE.md, PRs, the app UI). The app shows Japanese when the device language is Japanese, via Android string resources | To make the repository readable to anyone, while the app stays comfortable in Japanese on my own device |
| 2026-11-04 | Fail CI on main when the signing Secrets are missing | Releases v0.1.11 and v0.1.16 were signed with each runner's throwaway debug key, so Obtainium could not update between them |
| 2026-11-05 | Separate signing keys: the release key lives in the `release` environment (main only), the preview key in the repository Secrets. Pin Actions to SHAs; no Gradle cache in the release job | PR and branch CI runs code from PRs and third-party actions, and a leaked release key could sign an update that reads ws's data, including sign-in cookies |
| 2026-11-05 | Key aliases are plain values in the workflow, not Secrets | GitHub masks every occurrence of a Secret's value in logs, and the alias `ws` hid most of the log |
| 2026-11-05 | Publish each same-repo PR's preview APK as a pre-release `v<version>-pr<N>` from a job that never runs PR code; delete them when the PR closes. Protect main | Obtainium can only follow Releases, and Actions artifacts need a GitHub login. The tag matches the preview's versionName. Branch protection closes the gap where a direct push to main could use the `release` environment |
| 2026-11-05 | Call the often-used pages "stars"; defaults start with GitHub notifications and pulls, without Claude / Gemini. Old `sites` are migrated once | GitHub notifications and PRs are what I open most, and Claude / Gemini are not needed in ws. Migrating keeps the stars already added |
| 2026-11-06 | `persist-credentials: false` on every checkout; main protection lives only in the ruleset `main` (required check `build` added there, classic branch protection removed) | No job pushes, so the token need not stay on disk for later steps. One place for the rules, matching GuitarMR |
| 2026-11-08 | Tabs move by long-press dragging with the framework's drag and drop; releasing without moving opens the tab menu. Pinned tabs work like Chrome's (first, icon only, no ×). Tab display is saved per session; favicons are cached per host in the cache directory. Search tabs uses Chrome's Ctrl+Shift+A | Long-press is the only gesture that works the same with touch and the DeX mouse while leaving taps and scrolling alone. Each workspace may want a different density. Favicons are rebuildable, so they do not belong in the session JSON |
| 2026-11-09 | Pull to refresh is our own `PullGesture` watching the WebView's touches, gated by an injected script that reports whether the page is at its top and whether it handles the drag | No dependencies (no SwipeRefreshLayout). The WebView's scroll position alone misses inner scrollers, which would reload github.dev while scrolling up |
| 2026-11-10 | Tabs move from the horizontal strip into the sidebar as a vertical list with groups; stars go to a ★ menu at the top right and sessions into the menu ⋮. Grouping is by drag and drop: the middle of a tab means "onto", its edges "between". Dragging now moves the tab on drop (with an indicator) instead of live | A vertical list fits many long titles and a hierarchy, and DeX has width to spare. Moving live cannot tell "onto" from "past", so the result is shown first and applied on release. Keeping a group's tabs adjacent lets the list stay a flat `tabs` list with a group id per tab |
| 2026-11-10 | Link hints are caught by an injected script on plain F / Shift+F, not by the keymap, and only when no text field has the focus. Labels come from Kotlin through a synchronous `@JavascriptInterface` call | Only the page knows whether the user is typing, so this keeps the "never steal typing" rule. Generating labels in Kotlin keeps one, unit-tested implementation without a JS test setup |
| 2026-11-10 | Settings export covers shortcuts and stars only, as a JSON file through the system file picker (SAF) | Those are what takes effort to set up again; sessions and display settings are per device. SAF needs no storage permission |
| 2026-11-10 | Visual / insert modes like Vimium, with an always-on semi-transparent indicator drawn by the app (not the page) at the bottom right; `i` enters insert mode, Esc leaves it | The indicator shows when F works and how to switch. Drawing it natively keeps page CSS from hiding or restyling it, and it is not clickable so it never blocks the page |
| 2026-11-13 | Back / forward history lists open from a long-press (right-click) on ← / →, and from the menu on compact | Same as desktop browsers; phones have no buttons to long-press |
| 2026-11-14 | The menu ⋮ has no tab search / pin items | The tab list has them (magnifier, tab menu), so the menu only repeated them |
| 2026-11-17 | The menu ⋮ has no new tab / tab display items either | They belong to the tab list (+ and the tab's long-press menu), so the menu only repeated them |
| 2026-11-23 | Pinch and Ctrl + wheel change the text size (`textZoom`), and pinching no longer zooms the page | Page zoom on a desktop-UA page shrinks the wide layout instead of making it readable, and only the text size is saved per tab. Pages' own pinch gestures are given up for this |
| 2026-11-23 | Autosave sessions expire 90 days after they were last used; user-named sessions never do | Every switch away from unsaved tabs adds one, so `session.named` would grow forever. ws keeps no browsing history of its own (back / forward lives in each WebView's memory), so autosaves are the only thing that piles up |
| 2026-12-07 | Show a snapshot (screenshot) of the page while a tab reloads after Android ended ws in the background, instead of serving pages from the HTTP cache or a saved web archive | The reload comes from the process being killed, so in-memory pages are gone. Cached HTML (`LOAD_CACHE_ELSE_NETWORK`) would be stale and interactive, with old CSRF tokens and data; an archive needs file access. A picture is instant, cannot be acted on by mistake, and is replaced by the live page as soon as it is drawn |
| 2026-11-30 | A group's tab count is a circled badge at the header's right end, and the name is cut short before it | Next to the name the count read as part of it, and a long name pushed it out of view |
| 2026-11-30 | While dragging a tab, a label (Move / New group / Add to / Remove from) and the line's indent show what the drop does to its group; a box only when it really groups | Inside a group a box and a line looked alike, and nothing showed whether a line at a group's edge kept the tab in the group. Text is unambiguous, and the indent matches how grouped tabs are drawn |
| 2026-11-15 | Run user scripts natively: metadata, matching, storage and the GM_* runtime are our own code; scripts are injected with `evaluateJavascript` and privileged calls go through a per-tab `@JavascriptInterface` that checks a per-document token, the `@grant`s and `@connect` (asking once for other hosts) | Tampermonkey is not available for a WebView, and AndroidX WebKit (`addDocumentStartJavaScript`, per-frame injection) would be the first dependency. A WebView has no isolated world, so the checks keep a page from using more than what a script running on it was granted |
| 2026-12-08 | While the sidebar's edge is dragged, tint and outline the whole sidebar and show its width beside the edge; a grip and hover highlight hint at the edge beforehand; double-tap resets | A 1dp line turning blue under a finger gave no sign that resizing had started, and a 3dp line with a faint tint was still too subtle on a device. Marking the whole sidebar shows what is being resized, the number shows how far, and "min" / "max" explains why it stopped. Double-click to reset follows VS Code's sashes |
| 2026-12-08 | Show the mode display only while a hardware keyboard is attached (non-virtual alphabetic `InputDevice`s, followed live), as a pill with a colored dot that grows out of / folds into the corner; link hints report a HINT mode. A touch "dash panel" for keyboard-only actions was mocked up and dropped | Without a keyboard the modes and their key help mean nothing and only cover the page; a phone should show the soft keyboard only for typing, so touch users need no keyboard commands. Asking `InputManager` instead of `Configuration.keyboard` lets the listener drive the animation and ignores the virtual keyboard |
| 2026-12-10 | Groups get a color automatically (the first one no other group has, then the least used) and can be recolored from the header's menu; the color shows as a dot on the header and a thin bar on the group's tabs. Auto re-picks a color rather than being a stored mode | Neighboring groups should differ at a glance without any setup. Marks instead of colored backgrounds keep the light text readable on every color. A stored "auto" mode would need re-coloring rules on every change, while re-picking once gives the same result with no extra state |
| 2026-12-10 | Close a tab by swiping it left over a red trash; it closes only once the trash is fully shown and the swipe is released, and pinned tabs are not swiped | Swipe to dismiss is the familiar mobile gesture and spares hitting the small ×. Showing the trash first and closing on release gives a chance to back out; deciding by the first move's direction keeps vertical scrolling and long-press dragging as they were |
| 2026-12-12 | The Vim keys are a built-in user script (`assets/userscripts/vim-keys.user.js`) instead of a script built into the app: installed and on by default, kept in step with the app's copy unless the user installed their own over it, can be turned off or reset but not deleted. Hint labels are made in the script now (replaces the 2026-11-10 decision to make them in Kotlin) | Page keys become something the user can turn off or swap like any user script, and the script needs nothing from the app to make labels. Not deletable, so the start-up sync never has to tell "deleted" from "never installed" |
| 2026-12-12 | Keep the bridge minimal and Vimium-first: only `WS.setMode` and `WS.run`, and `WS.run` allows exactly the actions the Vim keys use (next / previous / close / reopen / new tab, address bar, search tabs). They need an explicit `@grant` (not implied by having no `@grant`), any script may grant them, and `WS.run` only works within 1.5 s of a key press in the visible tab. The keymap's "Link hints" actions reach the script through a `ws:command` DOM event instead of a `WS.registerCommand` API, and there is no help-text override for the mode display | Tampermonkey-like, but nothing a script can do beyond what the Vim keys need. Limiting by grant instead of by "is built-in" keeps replacing the script possible (a built-in's id can be copied, so it would not be a real boundary anyway). The key-press window keeps a page that got hold of a token from closing tabs on its own. A DOM event needs no new API, and a page firing it only shows hints, which it cannot pick since the script ignores untrusted keys |
| 2026-12-12 | The mode display is hidden while no script has reported a mode on the page (`BrowserTab.inputMode` is null), and plain keys are only handed to the page from outside the WebView while it is in visual mode | When the Vim keys are off (or excluded on the site) a "VISUAL · f link hints" pill would be wrong, and keys should not be redirected to a page that does not use them |
| 2026-12-12 | Release train: agents' PRs auto-merge into the long-lived `preview-release`, each merge publishes ws preview as `v<version>-preview`, and github-actions[bot] keeps a "Release: preview-release → main" PR whose body summarizes the merged PRs; the owner approves and merges it (1 approval, merge commits only), then main is synced back. Per-PR pre-releases are dropped | The owner wants to check only the release to main, not every PR. One ws preview app cannot follow both per-PR builds and a branch without versionCode going back and forth. A bot-authored PR is one the owner can approve, while agents share the owner's account and are kept off main by CLAUDE.md |
| 2026-12-12 | Everything written to the repository or GitHub is in English, including the release PR summary; only deliberately localized UI text (`values-ja`, the built-in user script's Japanese labels) is Japanese | Both ws and GuitarMR are public, so anyone reading them should be able to follow along |
| 2026-12-12 | A group's header long-press starts a framework drag like a tab's, and a release without moving opens the group menu (right-click still opens it directly). A dropped group snaps out of other groups and the pinned tabs | Group headers only had a menu on long-press, so a drag never started. Reusing the tab drag keeps one gesture and the same drop line; snapping keeps groups adjacent without a separate drop mode |
| 2026-12-12 | A collapsed group hides all its tabs, the shown one too (not Chrome's "keep the active tab visible"); its header is highlighted instead and the list scrolls to it | The owner wants a collapsed group to tidy the list away completely. Highlighting the header still tells where the shown page lives |
| 2026-12-12 | Group headers use a vector chevron (`ic_chevron`, tinted with the text color, rotated for collapsed) instead of the ▾ / ▸ glyphs, and are at least 48dp tall | The 12sp glyphs were too small to read; a drawable renders the same on every device font, and since the whole header toggles the group, its height is the touch target |
| 2026-12-12 | Check accessibility on every PR with Android Lint (accessibility issues as errors) and Google's ATF run by Robolectric on the JVM over real screens, failing on ATF warnings too; fix to 48dp touch targets everywhere, DeX included | No emulator in CI, and the UI is built in code, so lint alone sees little. ATF on a rendered window covers touch targets, contrast and labels like Lighthouse does for the web. Tab rows grow from 36dp to 48dp (like the group headers) since the same list is used by touch on DeX and phones |
| 2026-12-12 | The tab list is dense again on wide windows: 32dp tab rows, × and group headers (36dp rows before #39, 48dp after it); phones keep 48dp. ATF checks wide windows against 32dp | The owner found the 48dp list too spread out on DeX. Wide windows are used with a pointer, where 32dp is well above WCAG 2.5.8's 24px minimum; touch-first phones keep the full 48dp |
| 2026-12-12 | The sidebar's resize strip straddles its edge (12dp inside, 8dp past it on wide windows and 24dp on phones) and is a sibling above the sidebar instead of a strip inside it | The strip used to lie only inside the sidebar, so presses on or just past the visible line (where people aim) fell on the page or the drawer's dim area and did nothing; next to the 48dp tab rows of #39 the edge felt harder to catch |
| 2026-12-12 | Phone tab rows and group headers are 40dp (48dp before) and have no ×; a "Close tab" accessibility action on every row keeps closing reachable for screen readers. ATF holds only the tab list to 40dp / 32dp | The owner found 48dp rows too big on the phone too, and swiping left already closes tabs there, so × only took width from the title. 40dp stays well above WCAG 2.5.8's 24px; the rest of the screen keeps 48dp |
| 2026-12-13 | No × on tab rows on DeX either | The owner closes tabs with Ctrl+W (or `x`), the right-click menu or a swipe, so × only took width from the title. The "Close tab" accessibility action and the menu's Close keep closing reachable |
| 2026-12-13 | Browsing history as one JSON file in `filesDir`, read and written on a single background thread with writes batched 3 s, kept 60 days by default (7 / 30 / 60 / 90 days or forever) and capped at 10,000 visits; reloads and redirects within 1.5 s merge into the tab's last visit. Ctrl+H opens it, like Chrome | No dependencies (no Room) and the same "file written aside and renamed" pattern as user scripts; at this size a whole-file rewrite is cheap and simple. Merging per tab keeps sign-in redirect chains and reload-heavy work from flooding the list. Ctrl+H clashes with VS Code's Replace on github.dev, but the owner asked for it and it can be reassigned |
| 2026-12-13 | Add a "+ New tab" row after the last tab and keep the header's + | Like Chrome's and Arc's vertical tabs, the place to add a tab is where it will appear. The header + stays reachable when the end of a long list is scrolled away |
| 2026-12-13 | Remove the + from the tab list's header; the "+ New tab" row at the end of the list and Ctrl+T open new tabs (replaces keeping the header +) | The owner found the header + easy to miss next to the end row, so it only duplicated it |
| 2026-12-13 | The tab search also searches the browsing history, below the open tabs: only once something is typed, one row per URL, not for pages already open, at most 8 rows with "Search all history…" for the rest. History rows get a clock icon, a dimmer title, the visit time and a "History:" screen reader label; tab rows keep their favicon and group bar with "Switch to tab" | One search box finds a page whether it is open or was open before, while switching to an open tab stays the first result. The owner wanted the two kinds clearly apart, so each differs by icon, text and spoken label, not only by section |
| 2026-12-13 | "Open Termux at" Right / Bottom half (default Right). Bottom half uses `setLaunchBounds` over the bottom half of ws's window, only in freeform (DeX) windows; Right and phone split screen keep `FLAG_ACTIVITY_LAUNCH_ADJACENT` | The owner wanted Termux below ws on DeX. Apps cannot resize their own freeform window, so Termux overlaps ws's lower half rather than ws shrinking. Launch bounds on a phone could open a pop-up window instead of the split, and in split screen Android picks the side, so the setting only applies to DeX. Right keeps today's behaviour so nothing changes for the default |
| 2026-12-13 | Past pages are found from the address bar instead (replaces the history section of the tab search): typing shows the typed address or search, then open tabs, then history pages, at most 8 rows, in a non-focusable popup under the bar. Tabs switch instead of opening twice; history pages ranked by prefix match, then visits weighted by age, then recency; looked up on the history thread | The owner wants the tab search to stay about open tabs and the address bar to be the one place to reach any page, like Chrome's omnibox. A non-focusable popup keeps typing and the soft keyboard in the bar; an age-weighted visit count is a simple frecency that needs no stored scores |
| 2026-12-13 | Backup covers history, sessions, shortcuts, stars, user scripts and app settings in one JSON file (same `ws-settings` format, version 2), still through SAF; import picks sections and merges or replaces each (replaces 2026-11-10 "shortcuts and stars only") | The owner wanted everything movable to Drive. SAF reaches Drive with no API key or OAuth. One file with optional top-level sections keeps version 1 files readable and lets newer files skip unknown parts. Merge is the default where both sides can hold different items; settings and shortcuts are single values, so they replace |
| 2026-12-14 | Backup files are written and read through backup-only DTOs with explicit mappers and enum spellings, older versions are upgraded by a chain of pure JSON migrations, and golden files pin v1 / v2 imports and today's export | The file outlives the app version that wrote it, so internal model changes must not reach it unnoticed. Additive changes need no bump because readers ignore unknown fields; breaking ones bump the version with a migration. Golden files make any format change a conscious fixture and version decision. No JSON Schema: the DTOs and fixtures already pin the shape without a dependency |
| 2026-12-14 | Backups are validated strictly and imported all or nothing; files from a newer version are refused as a whole; any change to export bumps the single `version` (no `minReaderVersion`); version 1 support is dropped; golden files are frozen by hash and invalid files must be refused (replaces skipping unknown sections and dropping bad items) | The owner wants no regressions and no partial or silent imports. The feature is new, so there is nothing old to stay compatible with. Unknown fields are errors, so an additive change cannot be read safely by an older app anyway, which makes one version number the simplest airtight rule. Freezing golden files by hash turns any format change into a deliberate version bump |
| 2026-12-14 | Settings, History and User scripts become native pages opened in a tab at `wsapp://settings` / `wsapp://history` / `wsapp://userscripts` (one constant, `InternalPage.PREFIX`), reused like Chrome's; the menu ⋮ keeps only page actions, sessions, a few toggles and links to the pages. Settings gets Ctrl+, | The owner found the nested menus too complex. A page has room for every setting, the shortcut table and backup at once. Native views without a WebView keep the pages out of reach of JavaScript, and refusing `wsapp://` before any WebView loads it keeps web pages from opening them. `ws://` was rejected because it reads as WebSocket. Ctrl+, is the usual settings key, though it is VS Code's on github.dev (like Ctrl+H) |
| 2026-12-14 | Address bar suggestions show their kind only with a 20dp leading icon (search / arrow, browser tab, clock) and drop the visible "Switch to tab", "Search the web" and visit-time labels; open tabs show the tab icon instead of their favicon. The kind stays in the spoken label | The owner found the explanatory text hard to read; one icon per kind in a fixed slot is scanned faster, and a favicon could not tell an open tab from a history page anyway. Screen readers do not see the icons, so they keep the words |
| 2026-12-20 | Show, don't tell: Material vector icons replace the toolbar characters (and show full screen and starred states), menu items and page action rows get an icon before their label, history and star rows show favicons, shortcuts are drawn as keycaps, and user script rows lose the "off" text the switch already shows. Labels stay next to icons in menus and rows; section headings, the mode pill help, toasts, dialogs and tips stay text | The owner asked for clearer, more compact UI that shows instead of explains, but not everywhere. Icons alone work only where they are well known (toolbar, with tooltips and screen reader labels); for rarer actions an unlabeled icon would be a guess, so the icon only speeds up scanning. Vector drawables look the same in every device font, unlike the characters |
| 2026-12-25 | The group menu gets "New tab" first, with a Material add icon: a blank tab after the group's last tab, active, with the group expanded so it shows | Opening a tab and dragging it into a group took two steps. The end of the group matches where a new tab goes in Chrome. The icon (like the ⋮ menu's) lets the label stay short; the other group items keep text only |
| 2026-12-25 | Each tab keeps the favicon its own page sent (`TabFavicon`, not saved); the per-host cache is only a fallback for tabs without one. A tab keeps its icon while navigating within a host until the new page sends one, and drops it on leaving the host | Reading every tab's icon from the per-host cache made one tab's new icon replace every other tab's on that host. Keeping the icon within a host avoids a letter-badge flash on each page load |
| 2026-12-25 | Pin per-tab favicons with a Robolectric test from `onReceivedIcon` to the tab rows (`TabFaviconScreenTest`), next to the `TabFavicon` unit tests; no instrumented test | A helper-only test would still pass if `tabIcon()` went back to the per-host cache; driving the real activity catches that (checked by reverting it locally). CI already runs `testReleaseUnitTest` on every PR, and there is no emulator in CI, so a JVM test is the one that actually guards PRs |
| 2026-12-25 | The browser bar can sit at the top or the bottom (Settings → Display → "Browser bar", radio buttons with icons on one row), bottom by default; the toolbar and progress bar move around the content without re-creating it, and the backup format goes to version 3 for `settings.barPosition` | The owner asked for a bottom bar by default; it is in thumb reach on a phone and next to the keyboard. Moving only the bar keeps the WebViews attached so pages are not disturbed. Suggestions are placed by hand (`BarPosition.suggestionPlacement`) because `showAsDropDown` alone would squeeze a long list above a bottom bar. Any export change bumps the version (see 2026-12-14) |
| 2026-12-25 | On phones, Back and Forward lead the menu ⋮ as one-tap items (greyed out with nowhere to go); "Back to…" / "Forward to…" follow only when more than one page is that way. The toolbar keeps ← / → hidden | The phone toolbar had no ← / →, and the menu offered only the two-level "Back to…" / "Forward to…" lists, so going back or forward was easy to miss, and forward had no gesture. Two more 48dp buttons would leave the address only ~60dp on a 360dp phone, so the menu (as in Chrome) is the compact place |
| 2026-12-27 | A home screen widget shows a chosen page's content as native widget parts, saved only when the page loads in ws (no background fetching, no tokens). Pages are turned on per URL from ⋮ (checkable item with an icon); extractors (script reading the DOM + Kotlin parser that validates and bounds the result) sit behind `PageExtractor`, with a GitHub Projects board extractor and a generic fallback. Widgets use `RemoteViews` with a `RemoteViewsService` list (XML layouts, the only XML UI in the app); a tap switches to an open tab or opens a new one | The owner wants a project kanban visible on the home screen without giving ws credentials. Reading what the user already sees keeps it token-free; text parts stay readable at any widget size, unlike a screenshot. Glance would add dependencies, and `RemoteCollectionItems` needs API 31 (minSdk 29), so the classic service is used. Parsing and limits live in Kotlin so they are unit-tested and a hostile page cannot overfill storage |
