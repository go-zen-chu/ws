// ==UserScript==
// @name          ws Vim keys
// @namespace     xyz.amasuda.ws
// @version       1.0.0
// @description   Vimium-style keys: link hints, scrolling, find and tabs. Built into ws; turn it off, or install your own copy under another @name and turn this one off.
// @match         *://*/*
// @exclude-match *://*.github.dev/*
// @run-at        document-start
// @grant         WS.setMode
// @grant         WS.run
// @grant         GM_openInTab
// @grant         GM_setClipboard
// @grant         GM_notification
// @grant         GM_getValue
// @grant         GM_setValue
// @grant         GM_registerMenuCommand
// @grant         GM_addStyle
// ==/UserScript==

// Keys only act while no text field has the focus (visual mode). `i` passes every key to the page until Esc,
// for sites with their own single-key shortcuts; "Turn off Vim keys on this site" (menu ⋮ → User scripts)
// turns the script off on a host for good. WS.* is ws's bridge: the mode display and tab commands.
(function () {
  'use strict';

  const ws = typeof WS === 'object' && WS ? WS : null;
  const ja = /^ja\b/i.test(navigator.language || '');
  const TEXT = ja ? {
    off: (h) => `${h} で Vim キーをオフ`,
    on: (h) => `${h} で Vim キーをオン`,
    copied: 'URL をコピーしました',
    help: 'Vim キー',
  } : {
    off: (h) => `Turn off Vim keys on ${h}`,
    on: (h) => `Turn on Vim keys on ${h}`,
    copied: 'URL copied',
    help: 'Vim keys',
  };

  const host = location.hostname;
  const disabledSites = () => {
    const list = GM_getValue('disabledSites', []);
    return Array.isArray(list) ? list : [];
  };
  const siteOff = disabledSites().includes(host);
  GM_registerMenuCommand(siteOff ? TEXT.on(host) : TEXT.off(host), () => {
    const list = disabledSites().filter((h) => h !== host);
    GM_setValue('disabledSites', siteOff ? list : list.concat(host));
    location.reload();
  });
  if (siteOff) return;

  // ---- Link hints ---------------------------------------------------------------------------------------

  // Vimium's hint characters: easy to reach and hard to confuse with each other.
  const ALPHABET = 'sadfjklewcmpgh';
  const MAX_HINTS = 2000;
  const SELECTOR = 'a[href],button,input:not([type=hidden]),select,textarea,summary,[role=button],[role=link],' +
    '[role=tab],[role=menuitem],[role=checkbox],[role=radio],[role=option],[role=switch],[onclick],' +
    '[contenteditable=""],[contenteditable=true],[tabindex]:not([tabindex="-1"])';

  /** Labels for `count` targets; none is a prefix of another, so a hint fires as soon as its label is typed. */
  function hintLabels(count) {
    const n = Math.max(0, Math.min(count, MAX_HINTS));
    if (n === 0) return [];
    const nodes = [''];
    let expanded = 0;
    while (nodes.length - expanded < n || nodes.length === 1) {
      const prefix = nodes[expanded++];
      for (const c of ALPHABET) nodes.push(c + prefix);
    }
    // Built back to front and sorted by the last character, so the first characters of the labels are spread
    // over the alphabet instead of piling up on its first letters.
    return nodes.slice(expanded, expanded + n).sort().map((s) => [...s].reverse().join(''));
  }

  function deepActive() {
    let a = document.activeElement;
    while (a && a.shadowRoot && a.shadowRoot.activeElement) a = a.shadowRoot.activeElement;
    return a;
  }

  function editable(el) {
    if (!el) return false;
    if (el.isContentEditable) return true;
    const t = el.tagName;
    if (t === 'TEXTAREA' || t === 'SELECT') return true;
    return t === 'INPUT' && !/^(button|submit|reset|checkbox|radio|image|file|range|color)$/i.test(el.type);
  }

  function allTargets(scope, out) {
    scope.querySelectorAll(SELECTOR).forEach((el) => out.push(el));
    scope.querySelectorAll('*').forEach((el) => { if (el.shadowRoot) allTargets(el.shadowRoot, out); });
    return out;
  }

  /** The top-left corner of the visible, unobscured part of `el`, or null when it cannot be clicked. */
  function spot(el) {
    if (el.disabled) return null;
    for (const r of el.getClientRects()) {
      if (r.width < 1 || r.height < 1) continue;
      const l = Math.max(r.left, 0), t = Math.max(r.top, 0);
      const rr = Math.min(r.right, innerWidth), b = Math.min(r.bottom, innerHeight);
      if (rr <= l || b <= t) continue;
      const hit = el.getRootNode().elementFromPoint((l + rr) / 2, (t + b) / 2);
      if (hit && (hit === el || el.contains(hit))) return { x: l, y: t };
    }
    return null;
  }

  let hintHost = null, hints = [], typed = '', hintNewTab = false;

  function renderHints() {
    hints.forEach((h) => {
      const on = h.label.startsWith(typed);
      h.node.style.display = on ? '' : 'none';
      if (on) {
        h.node.textContent = '';
        h.node.append(Object.assign(document.createElement('b'), { textContent: typed }), h.label.slice(typed.length));
      }
    });
  }

  function hideHints() {
    if (!hintHost) return;
    hintHost.remove();
    hintHost = null;
    hints = [];
    typed = '';
    removeEventListener('scroll', hideHints, true);
    removeEventListener('resize', hideHints, true);
    removeEventListener('mousedown', hideHints, true);
    removeEventListener('touchstart', hideHints, true);
    report();
  }

  function showHints(newTab) {
    hideHints();
    const targets = [];
    allTargets(document, []).forEach((el) => {
      const parent = el.parentElement;
      if (parent && parent.closest('a[href],button')) return;
      const p = spot(el);
      if (p) targets.push({ el, p });
    });
    const labels = hintLabels(targets.length);
    if (!labels.length) return;
    hintNewTab = newTab;
    hintHost = document.createElement('div');
    hintHost.style.cssText = 'position:fixed;inset:0;z-index:2147483647;pointer-events:none';
    const root = hintHost.attachShadow({ mode: 'closed' });
    root.innerHTML = '<style>span{position:fixed;font:bold 12px/1 monospace;padding:2px 3px;color:#302505;' +
      'background:#ffd76e;border:1px solid #c38a22;border-radius:3px;box-shadow:0 1px 3px rgba(0,0,0,.3);' +
      'text-transform:uppercase;white-space:nowrap}b{color:#a57a14}</style>';
    labels.forEach((label, i) => {
      const s = document.createElement('span');
      s.textContent = label;
      s.style.left = targets[i].p.x + 'px';
      s.style.top = targets[i].p.y + 'px';
      root.appendChild(s);
      hints.push({ label, el: targets[i].el, node: s });
    });
    document.documentElement.appendChild(hintHost);
    addEventListener('scroll', hideHints, { capture: true, passive: true });
    addEventListener('resize', hideHints, true);
    addEventListener('mousedown', hideHints, true);
    addEventListener('touchstart', hideHints, { capture: true, passive: true });
    report();
  }

  function activate(el) {
    const newTab = hintNewTab;
    hideHints();
    const a = el.closest('a[href]');
    if (newTab && a && /^https?:/i.test(a.href)) {
      GM_openInTab(a.href, { active: false });
      return;
    }
    el.focus({ preventScroll: true });
    if (!editable(el)) el.click();
  }

  function hintKey(e) {
    if (e.key === 'Escape') {
      hideHints();
    } else if (e.key === 'Backspace') {
      if (typed) {
        typed = typed.slice(0, -1);
        renderHints();
      } else {
        hideHints();
      }
    } else if (e.key.length === 1 && !e.ctrlKey && !e.altKey && !e.metaKey) {
      const next = typed + e.key.toLowerCase();
      if (!hints.some((h) => h.label.startsWith(next))) return true;
      typed = next;
      const hit = hints.find((h) => h.label === typed);
      if (hit) activate(hit.el); else renderHints();
    } else if (e.key !== 'Shift') {
      hideHints();
      return false;
    }
    return true;
  }

  function focusFirstInput() {
    const input = allTargets(document, []).find((el) => editable(el) && spot(el));
    if (input) input.focus();
  }

  // ---- Scrolling ----------------------------------------------------------------------------------------

  const STEP = 60;
  let lastClicked = null;

  function canScroll(el, vertical) {
    const overflow = getComputedStyle(el)[vertical ? 'overflowY' : 'overflowX'];
    if (!/(auto|scroll|overlay)/.test(overflow)) return false;
    return vertical ? el.scrollHeight > el.clientHeight + 1 : el.scrollWidth > el.clientWidth + 1;
  }

  /**
   * What to scroll: the scrollable box around the focus or the last click, else the page, else (for apps that
   * scroll an inner box, like chat UIs) the largest visible scrollable box.
   */
  function scroller(vertical) {
    const root = document.scrollingElement || document.documentElement;
    for (let n = deepActive() !== document.body ? deepActive() : lastClicked; n && n !== root && n !== document.body; n = n.parentElement) {
      if (n.nodeType === 1 && canScroll(n, vertical)) return n;
    }
    if (vertical ? root.scrollHeight > root.clientHeight + 1 : root.scrollWidth > root.clientWidth + 1) return root;
    let best = root, bestArea = 0;
    document.querySelectorAll('body *').forEach((el) => {
      if (el.scrollHeight <= el.clientHeight + 1 && el.scrollWidth <= el.clientWidth + 1) return;
      const area = el.clientWidth * el.clientHeight;
      if (area > bestArea && canScroll(el, vertical)) {
        best = el;
        bestArea = area;
      }
    });
    return best;
  }

  function viewHeight(el) {
    return el === document.scrollingElement || el === document.documentElement ? innerHeight : el.clientHeight;
  }

  function scrollStep(dx, dy) {
    scroller(dy !== 0).scrollBy({ left: dx, top: dy });
  }

  function scrollToEdge(bottom) {
    const el = scroller(true);
    el.scrollTo({ top: bottom ? el.scrollHeight : 0 });
  }

  // ---- Find on page -------------------------------------------------------------------------------------

  const MAX_MATCHES = 1000;
  let finderHost = null, finderInput = null, finderCount = null, query = '', matches = [], current = -1, styled = false;

  function finderFocused() {
    return !!finderHost && finderHost.isConnected && document.activeElement === finderHost;
  }

  function openFind() {
    if (!finderHost) {
      finderHost = document.createElement('div');
      finderHost.style.cssText = 'position:fixed;left:8px;bottom:8px;z-index:2147483647';
      const root = finderHost.attachShadow({ mode: 'closed' });
      root.innerHTML = '<style>div{display:flex;gap:8px;align-items:center;padding:4px 8px;background:#252526;' +
        'border:1px solid #0e639c;border-radius:4px;font:13px/1.4 sans-serif;color:#ccc;box-shadow:0 2px 8px rgba(0,0,0,.4)}' +
        'input{width:16em;background:#3c3c3c;color:#fff;border:0;outline:0;padding:2px 4px;font:inherit}' +
        'span{color:#8b8b8b;min-width:4em}</style><div>/<input type="text" spellcheck="false"><span></span></div>';
      finderInput = root.querySelector('input');
      finderCount = root.querySelector('span');
      finderInput.addEventListener('input', () => search(finderInput.value, true));
    }
    document.documentElement.appendChild(finderHost);
    finderInput.value = query;
    finderInput.focus();
    finderInput.select();
    report();
  }

  function closeFind(clear) {
    if (finderHost) finderHost.remove();
    if (clear) {
      matches = [];
      current = -1;
      paint();
    }
    report();
  }

  function search(q, fromTop) {
    query = q;
    matches = [];
    current = -1;
    if (q) {
      const caseSensitive = q !== q.toLowerCase();
      const needle = caseSensitive ? q : q.toLowerCase();
      const walker = document.createTreeWalker(document.body || document.documentElement, NodeFilter.SHOW_TEXT, {
        acceptNode: (node) => node.parentElement && !/^(SCRIPT|STYLE|NOSCRIPT|TEXTAREA)$/.test(node.parentElement.tagName)
          ? NodeFilter.FILTER_ACCEPT : NodeFilter.FILTER_REJECT,
      });
      for (let node = walker.nextNode(); node && matches.length < MAX_MATCHES; node = walker.nextNode()) {
        const text = caseSensitive ? node.data : node.data.toLowerCase();
        for (let i = text.indexOf(needle); i >= 0 && matches.length < MAX_MATCHES; i = text.indexOf(needle, i + needle.length)) {
          const range = document.createRange();
          range.setStart(node, i);
          range.setEnd(node, i + needle.length);
          if (range.getClientRects().length) matches.push(range);
        }
      }
    }
    if (matches.length) {
      const below = fromTop ? matches.findIndex((r) => r.getBoundingClientRect().top >= 0) : 0;
      go(below < 0 ? 0 : below);
    } else {
      paint();
    }
  }

  function go(index) {
    if (!matches.length) return;
    current = (index + matches.length) % matches.length;
    paint();
    const r = matches[current].getBoundingClientRect();
    if (r.top < 0 || r.bottom > innerHeight || r.left < 0 || r.right > innerWidth) {
      const el = matches[current].startContainer.parentElement;
      if (el) el.scrollIntoView({ block: 'center', inline: 'nearest' });
    }
  }

  /** Highlights the matches with the CSS Custom Highlight API, which leaves the page's DOM untouched. */
  function paint() {
    if (finderCount) finderCount.textContent = query ? `${matches.length ? current + 1 : 0}/${matches.length}` : '';
    if (!window.CSS || !CSS.highlights || typeof Highlight !== 'function') return;
    if (!styled && matches.length) {
      GM_addStyle('::highlight(ws-find){background-color:rgba(255,215,110,.55)}' +
        '::highlight(ws-find-current){background-color:#ff9632;color:#000}');
      styled = true;
    }
    CSS.highlights.set('ws-find', new Highlight(...matches));
    CSS.highlights.set('ws-find-current', current >= 0 ? new Highlight(matches[current]) : new Highlight());
  }

  function findNext(backwards) {
    if (!matches.length && query) search(query, true);
    else go(current + (backwards ? -1 : 1));
  }

  // ---- Help ---------------------------------------------------------------------------------------------

  const HELP = ja ? [
    ['j / k', '下 / 上にスクロール'], ['h / l', '左 / 右にスクロール'], ['d / u', '半ページ下 / 上'],
    ['gg / G', '先頭 / 末尾へ'], ['f', 'リンクヒント'], ['F', 'リンクをバックグラウンドタブで開く'],
    ['gi', '最初の入力欄へ'], ['i', '挿入モード（Esc まで全キーをページへ）'], ['/', 'ページ内検索'],
    ['n / N', '次 / 前の一致'], ['yy', 'URL をコピー'], ['H / L', '戻る / 進む'], ['r', '再読み込み'],
    ['J / gT', '前のタブ'], ['K / gt', '次のタブ'], ['x', 'タブを閉じる'], ['X', '閉じたタブを開き直す'],
    ['t', '新しいタブ'], ['o', 'アドレスバー'], ['T', 'タブを検索'], ['?', 'このヘルプ'], ['Esc', '戻る・閉じる'],
  ] : [
    ['j / k', 'Scroll down / up'], ['h / l', 'Scroll left / right'], ['d / u', 'Half a page down / up'],
    ['gg / G', 'Top / bottom'], ['f', 'Link hints'], ['F', 'Open a link in a background tab'],
    ['gi', 'Focus the first text field'], ['i', 'Insert mode (every key goes to the page until Esc)'],
    ['/', 'Find on page'], ['n / N', 'Next / previous match'], ['yy', 'Copy the URL'], ['H / L', 'Back / forward'],
    ['r', 'Reload'], ['J / gT', 'Previous tab'], ['K / gt', 'Next tab'], ['x', 'Close the tab'],
    ['X', 'Reopen a closed tab'], ['t', 'New tab'], ['o', 'Address bar'], ['T', 'Search tabs'],
    ['?', 'This help'], ['Esc', 'Back / close'],
  ];
  let helpHost = null;

  function toggleHelp() {
    if (helpHost) {
      helpHost.remove();
      helpHost = null;
      return;
    }
    helpHost = document.createElement('div');
    helpHost.style.cssText = 'position:fixed;inset:0;z-index:2147483647;display:flex;align-items:center;justify-content:center;pointer-events:none';
    const root = helpHost.attachShadow({ mode: 'closed' });
    root.innerHTML = '<style>div{pointer-events:auto;max-height:90vh;overflow:auto;padding:12px 16px;background:#252526;' +
      'color:#ccc;border:1px solid #3c3c3c;border-radius:6px;font:13px/1.6 sans-serif;box-shadow:0 4px 16px rgba(0,0,0,.5)}' +
      'h1{font-size:14px;margin:0 0 8px;color:#fff}table{border-collapse:collapse}td{padding:0 8px;vertical-align:top}' +
      'td:first-child{font-family:monospace;color:#ffd76e;white-space:nowrap}</style><div><h1></h1><table></table></div>';
    root.querySelector('h1').textContent = TEXT.help;
    const table = root.querySelector('table');
    HELP.forEach(([keys, what]) => {
      const row = table.insertRow();
      row.insertCell().textContent = keys;
      row.insertCell().textContent = what;
    });
    root.querySelector('div').addEventListener('mousedown', toggleHelp);
    document.documentElement.appendChild(helpHost);
  }

  // ---- Keys ---------------------------------------------------------------------------------------------

  const run = (action) => () => { if (ws) ws.run(action); };
  const COMMANDS = {
    j: () => scrollStep(0, STEP), k: () => scrollStep(0, -STEP),
    h: () => scrollStep(-STEP, 0), l: () => scrollStep(STEP, 0),
    d: () => { const el = scroller(true); el.scrollBy({ top: viewHeight(el) / 2 }); },
    u: () => { const el = scroller(true); el.scrollBy({ top: -viewHeight(el) / 2 }); },
    gg: () => scrollToEdge(false), G: () => scrollToEdge(true),
    f: () => showHints(false), F: () => showHints(true),
    gi: focusFirstInput,
    i: () => { insertLock = true; report(); },
    '/': openFind, n: () => findNext(false), N: () => findNext(true),
    yy: () => { GM_setClipboard(location.href); GM_notification(TEXT.copied); },
    H: () => history.back(), L: () => history.forward(), r: () => location.reload(),
    J: run('PREV_TAB'), gT: run('PREV_TAB'), K: run('NEXT_TAB'), gt: run('NEXT_TAB'),
    x: run('CLOSE_TAB'), X: run('REOPEN_TAB'), t: run('NEW_TAB'), o: run('FOCUS_ADDRESS'), T: run('SEARCH_TABS'),
    '?': toggleHelp,
  };
  const PREFIXES = new Set(Object.keys(COMMANDS).filter((k) => k.length > 1).map((k) => k[0]));
  const REPEATABLE = new Set(['j', 'k', 'h', 'l', 'd', 'u', 'n', 'N']);

  let insertLock = false, pending = '', swallowing = false, mode = '';

  function typing() {
    const a = deepActive();
    return insertLock || finderFocused() || editable(a) || !!(a && (a.tagName === 'IFRAME' || a.tagName === 'FRAME'));
  }

  function report() {
    const m = hintHost ? 'hint' : typing() ? 'insert' : 'visual';
    if (m === mode) return;
    mode = m;
    if (ws) ws.setMode(m);
  }

  function swallow(e) {
    swallowing = true;
    e.preventDefault();
    e.stopImmediatePropagation();
  }

  /** The command for `key` after the pending prefix: a function, 'prefix' to wait for more, or null. */
  function lookup(key) {
    const seq = pending + key;
    pending = '';
    if (COMMANDS[seq]) return COMMANDS[seq];
    if (PREFIXES.has(seq)) {
      pending = seq;
      return 'prefix';
    }
    return seq === key ? null : lookup(key);
  }

  function onKey(e) {
    if (!e.isTrusted || e.isComposing) return;
    if (hintHost) {
      if (hintKey(e)) swallow(e);
      return;
    }
    if (finderFocused()) {
      // Keys typed into the find bar are not the page's shortcuts; typing itself still works.
      e.stopImmediatePropagation();
      if (e.key === 'Escape' || e.key === 'Enter') {
        e.preventDefault();
        if (e.key === 'Enter' && e.shiftKey) findNext(true);
        else closeFind(e.key === 'Escape');
      }
      return;
    }
    if (insertLock) {
      if (e.key === 'Escape') {
        insertLock = false;
        report();
      }
      return;
    }
    if (e.ctrlKey || e.altKey || e.metaKey || typing()) return;
    if (e.key === 'Escape') {
      pending = '';
      if (helpHost) toggleHelp();
      else if (matches.length) closeFind(true);
      else return;
      swallow(e);
      return;
    }
    if (e.key.length !== 1) return;
    const command = lookup(e.key);
    if (!command) return;
    swallow(e);
    if (command !== 'prefix' && (!e.repeat || REPEATABLE.has(e.key))) command();
  }

  // Esc the page did not use itself leaves a text field, like Vimium, so the keys work again without the mouse.
  function onEscape(e) {
    if (e.key !== 'Escape' || e.defaultPrevented || insertLock || finderFocused()) return;
    const a = deepActive();
    if (editable(a)) {
      a.blur();
      report();
    }
  }

  function onOther(e) {
    if (finderFocused()) {
      e.stopImmediatePropagation();
      return;
    }
    if (!swallowing) return;
    e.preventDefault();
    e.stopImmediatePropagation();
    if (e.type === 'keyup') swallowing = false;
  }

  const later = () => setTimeout(report, 0);
  addEventListener('keydown', onKey, true);
  addEventListener('keypress', onOther, true);
  addEventListener('keyup', onOther, true);
  addEventListener('keydown', onEscape);
  addEventListener('focusin', later, true);
  addEventListener('focusout', later, true);
  addEventListener('mousedown', (e) => { lastClicked = e.composedPath()[0] || e.target; }, true);
  // ws's keyboard shortcuts for link hints (no default keys) reach the script this way; cancelling tells ws it was handled.
  addEventListener('ws:command', (e) => {
    if (e.detail !== 'hints' && e.detail !== 'hints-new-tab') return;
    e.preventDefault();
    showHints(e.detail === 'hints-new-tab');
  });
  report();
})();
