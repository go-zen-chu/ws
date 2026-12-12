# Design: Vim keys as a built-in user script

- Status: implemented (this document records the design and the owner's decisions)
- Builds on: user scripts (#19) and the mode display shown only with a hardware keyboard (#27)

## Goal

Move the Vimium-style keys out of the app into a Tampermonkey-style user script that ships with ws and is on by
default, so it can be turned off or replaced like any other user script. Add the Vimium keys that were still
missing (scrolling, find, history, tabs) at the same time. Design for Vimium first: scripts get only the app access
the Vim keys need.

## Before

| Where | What |
| --- | --- |
| `LinkHints.SCRIPT` (Kotlin string, injected on `onPageFinished`) | `f` / `F` hints, `i` insert mode, Esc, mode reporting |
| `HintBridge` (`wsHints` interface) | `labels(n)` (sync), `mode(name)`, `openInNewTab(url)` (key-press gated) |
| `MainActivity.showHintsOutsidePage` | `f` / `F` when the focus is outside the WebView |
| `BrowserTab.inputMode` (`VISUAL` by default) | Drove the mode display |

Only `f`, `F`, `i` and Esc existed; there were no scrolling or tab keys.

## After

```mermaid
flowchart LR
  subgraph Page["WebView"]
    VS["vim-keys.user.js<br/>(built-in user script)"]
    RT["UserScriptRuntime<br/>GM_* + WS.*"]
    VS --> RT
  end
  subgraph App["Kotlin"]
    BR["UserScriptBridge<br/>token + @grant + allowlist"]
    HOST["TabScriptHost (MainActivity)"]
    PILL["Mode display"]
    KM["dispatchKeyEvent / Keymap"]
  end
  RT -- "WS.setMode / WS.run / GM_openInTab ..." --> BR --> HOST --> PILL
  KM -- "ws:command DOM event (link hint shortcuts)" --> VS
```

### What lives where

| In the script | In the app |
| --- | --- |
| Key dispatch, VISUAL / INSERT / HINT state, link hints and their labels, scrolling, find, help, per-site off switch | Tab operations, the address bar, the mode display, the keymap (Ctrl / Alt / Meta shortcuts), handing keys to the WebView when it lacks focus |

### Keys

| Keys | Action | How |
| --- | --- | --- |
| `j` `k` `h` `l` / `d` `u` / `gg` `G` | Scroll / half page / top, bottom | DOM |
| `f` / `F` | Link hints / background tab | DOM / `GM_openInTab` |
| `gi`, `i`, Esc | First text field, insert mode, leave | DOM |
| `/` `n` `N` | Find, next, previous | DOM (CSS Custom Highlight API) |
| `yy` | Copy URL | `GM_setClipboard` + `GM_notification` |
| `H` `L` `r` | Back, forward, reload | `history` / `location` |
| `J` `gT` / `K` `gt` / `x` / `X` / `t` / `o` / `T` | Previous / next / close / reopen / new tab, address bar, search tabs | `WS.run` |
| `?` | Key list | DOM |

### Bridge: two calls

| Call | Grant | Kotlin checks |
| --- | --- | --- |
| `WS.setMode(mode)` | `WS.setMode` | Token; updates that tab's `inputMode` only |
| `WS.run(action)` | `WS.run` | Token; `action` in `RUNNABLE` (`NEXT_TAB PREV_TAB CLOSE_TAB REOPEN_TAB NEW_TAB FOCUS_ADDRESS SEARCH_TABS`); visible tab and a key pressed within 1.5 s |

- `WS.*` must be named in `@grant`. A script with no `@grant` gets every GM_* API (Greasemonkey 3) but not `WS.*`
- Any script may grant them, so a replacement script works the same. There is no "built-in only" check: a script's id is derived from its name and namespace, so it could be copied anyway
- Dropped on purpose: a `WS.registerCommand` API (the keymap uses a `ws:command` DOM event instead), help-text overrides for the pill, and any action that no key uses

### Mode display

- `BrowserTab.inputMode` is `InputMode?` and starts as `null` on every page
- `null` hides the pill: the script is off, the site is turned off or excluded, or the page is not http(s)
- Plain keys are only handed to the WebView from outside it when the mode is `VISUAL`, so nothing is redirected when the script is off

### Built-in and on by default

- File: `app/src/main/assets/userscripts/vim-keys.user.js` (`@name ws Vim keys`, `@namespace xyz.amasuda.ws`, `@run-at document-start`, `@exclude-match *://*.github.dev/*`)
- `UserScript.builtin` (stored as `"builtin"`; missing in older files means false)
- `BuiltinScripts.sync()` on every start:

| State | Result |
| --- | --- |
| Not installed (new user, or updating from a version without it) | Installed, on, `builtin` |
| Built-in, source differs from the app's copy | Replaced by the app's copy; on / off and values kept |
| Installed by the user under the same name and namespace (`builtin` false) | Left alone |
| Turned off | Stays off |

- Manage dialog: built-in scripts show "built in", and can be turned on / off, show their details and be reset to default. They cannot be deleted and have no update check. A user copy installed over a built-in one can be deleted (the next start reinstalls the app's copy) or reset

### Key order

```
hardware key → MainActivity.dispatchKeyEvent
  1. Keymap (needs Ctrl / Alt / Meta, or an F-key) → perform()      works with the script on or off
  2. focus outside the WebView, not in an EditText, mode == VISUAL, printable key without modifiers
       → webView.requestFocus(); webView.dispatchKeyEvent(event)
  3. focused view → WebView → page
       window capture keydown: Vim keys (ignores untrusted events, IME composition, modifiers, text fields)
       → the page's own handlers
```

- Text fields, contenteditable and iframes mean insert mode, so the script does nothing
- Page shortcuts: the script takes only the keys it binds. `i` passes everything through until Esc; "Turn off Vim keys on <host>" (a menu command, stored with `GM_setValue`) turns the script off on that site; github.dev is excluded
- Keys typed into the find bar stop at the window, so the page's shortcuts do not fire while you type a search

## Tests

- JVM: `BuiltinScriptsTest` (install, update, keep off, leave the user's copy alone, reset), `UserScriptBridgeTest` (`WS.*` need explicit grants, allowlist, key-press gate), `UserScriptTest` (`builtin` stored, explicit-only grants), `BundledScriptTest` (the shipped script parses, runs early, skips github.dev, every `WS.run` action it uses is allowed), `InputModeTest`
- Script behavior was checked in headless Chrome with trusted key events (Chrome DevTools Protocol): scrolling, hints, background tab, insert mode, tab commands, `yy`, find and highlights, help, `ws:command`
- On devices (preview APK): phone with and without a Bluetooth keyboard, DeX, Quest; updating from the previous release

## Risks

| Risk | Mitigation |
| --- | --- |
| A page wraps `window.wsUserScripts` before injection and steals a token | `WS.run` needs a recent key press in the visible tab and allows only tab commands |
| `forwardToPage` may behave differently by device | Checked on devices (TODO in PROJECT.md) |
| Excluded or non-http(s) pages have no Vim keys | As intended; the pill hides there |
| `WS` is not in Tampermonkey | The script checks `typeof WS` and keeps working without the mode display and tab keys |
