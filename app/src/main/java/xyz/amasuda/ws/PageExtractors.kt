package xyz.amasuda.ws

import org.json.JSONObject

/**
 * Reads what a page shows for its home screen widget. The [script] runs in the page and only reads the DOM; its
 * result comes back as JSON (as `evaluateJavascript` returns it) and [parse] turns it into a bounded digest.
 */
interface PageExtractor {
    /** Whether this extractor knows how pages at [url] are laid out. */
    fun handles(url: String): Boolean

    /** JavaScript that evaluates to a plain object describing the page, without changing it. */
    val script: String

    /** The digest in [raw], the script's JSON result; null when the page showed nothing this extractor understands. */
    fun parse(raw: String?): PageDigest?
}

/** Any web page: its title, then headings with the list items and table rows under them in the main content. */
object GenericExtractor : PageExtractor {
    override fun handles(url: String): Boolean = WidgetPages.isEligible(url)

    override fun parse(raw: String?): PageDigest? {
        val o = rawObject(raw) ?: return null
        val sections = o.optJSONArray("sections")?.objects().orEmpty().map { s ->
            DigestSection(s.optString("heading"), s.optJSONArray("items")?.strings().orEmpty())
        }
        return PageDigest.bounded(o.optString("title"), DigestKind.OUTLINE, sections)
    }

    override val script: String = """
        (function () {
          var MAX_NODES = 600, MAX_ITEMS = 400, MAX_TEXT = 300;
          function firstLine(el) {
            var lines = (el.innerText || el.textContent || '').split('\n');
            for (var i = 0; i < lines.length; i++) { var s = lines[i].trim(); if (s) return s.slice(0, MAX_TEXT); }
            return '';
          }
          var root = document.querySelector('main, [role="main"], article') || document.body;
          if (!root) return null;
          var skip = 'nav, footer, header, aside, [role="navigation"], [role="banner"], [role="contentinfo"], [aria-hidden="true"]';
          var sections = [], current = { heading: '', items: [] }, count = 0;
          var nodes = root.querySelectorAll('h1, h2, h3, h4, li, tr');
          for (var i = 0; i < nodes.length && i < MAX_NODES && count < MAX_ITEMS; i++) {
            var el = nodes[i], outside = el.closest(skip);
            if (outside && outside !== root && root.contains(outside)) continue;
            if (!el.getClientRects().length) continue;
            var tag = el.tagName;
            if (/^H[1-4]$/.test(tag)) {
              if (current.heading || current.items.length) sections.push(current);
              current = { heading: firstLine(el), items: [] };
            } else if (tag === 'TR') {
              var cells = [];
              for (var c = 0; c < el.cells.length; c++) { var t = firstLine(el.cells[c]); if (t) cells.push(t); }
              if (cells.length) { current.items.push(cells.join(' · ')); count++; }
            } else {
              var line = firstLine(el);
              if (line) { current.items.push(line); count++; }
            }
          }
          if (current.heading || current.items.length) sections.push(current);
          if (!sections.some(function (s) { return s.items.length; })) {
            var paragraphs = root.querySelectorAll('p'), items = [];
            for (var p = 0; p < paragraphs.length && items.length < 20; p++) { var x = firstLine(paragraphs[p]); if (x) items.push(x); }
            if (items.length) sections.push({ heading: '', items: items });
          }
          return { title: document.title, sections: sections };
        })()
    """.trimIndent()
}

/**
 * A GitHub Projects board (`github.com/orgs|users/<owner>/projects/<n>`): each column's name, its item counter and
 * the titles of the cards on screen. Read from the DOM only, so no token is needed; a page without board columns
 * (a table view, or a changed DOM) gives null and falls back to [GenericExtractor].
 */
object GitHubProjectExtractor : PageExtractor {
    private val PROJECT_URL = Regex("^https://github\\.com/(orgs|users)/[^/?#]+/projects/\\d+([/?#].*)?$")

    override fun handles(url: String): Boolean = PROJECT_URL.matches(url)

    override fun parse(raw: String?): PageDigest? {
        val o = rawObject(raw) ?: return null
        val columns = o.optJSONArray("columns")?.objects().orEmpty().map { c ->
            DigestSection(
                c.optString("name"),
                c.optJSONArray("cards")?.strings().orEmpty(),
                c.optInt("count", -1).takeIf { c.opt("count") is Number && it >= 0 },
            )
        }
        if (columns.isEmpty()) return null
        return PageDigest.bounded(o.optString("title").removeSuffix(" · GitHub"), DigestKind.BOARD, columns)
    }

    // GitHub does not document its DOM, so each part is looked up through a few selectors, most specific first.
    override val script: String = """
        (function () {
          var MAX_TEXT = 300, MAX_CARDS = 60;
          function firstLine(el) {
            var lines = (el.innerText || el.textContent || '').split('\n');
            for (var i = 0; i < lines.length; i++) { var s = lines[i].trim(); if (s) return s.slice(0, MAX_TEXT); }
            return '';
          }
          function firstOf(root, selectors) {
            for (var i = 0; i < selectors.length; i++) {
              var el = root.querySelector(selectors[i]);
              if (el && firstLine(el)) return el;
            }
            return null;
          }
          function outermost(list, selector) {
            var out = [];
            for (var i = 0; i < list.length; i++) {
              var parent = list[i].parentElement;
              if (!parent || !parent.closest(selector)) out.push(list[i]);
            }
            return out;
          }
          var columnSel = '[data-testid="board-view-column"], [data-board-column]';
          var cardSel = '[data-testid="board-view-column-card"], [data-board-card-id], [data-testid="board-card"]';
          var columns = outermost(document.querySelectorAll(columnSel), columnSel), out = [];
          for (var i = 0; i < columns.length; i++) {
            var col = columns[i];
            var header = firstOf(col, ['[data-testid="column-name"]', '[data-testid="board-view-column-title"]', 'h2', 'h3', '[role="heading"]']);
            var name = header ? firstLine(header) : (col.getAttribute('aria-label') || '');
            var counter = firstOf(col, ['[data-testid="column-items-counter"]', '[class*="Counter"]', '.Counter']);
            var count = counter ? parseInt(firstLine(counter).replace(/[^0-9]/g, ''), 10) : NaN;
            var cards = outermost(col.querySelectorAll(cardSel), cardSel);
            if (!cards.length) cards = col.querySelectorAll('[role="listitem"]');
            var titles = [];
            for (var j = 0; j < cards.length && titles.length < MAX_CARDS; j++) {
              var t = firstOf(cards[j], ['[data-testid="card-title"]', '[data-testid="board-card-title"]', 'a[href*="/issues/"]', 'a[href*="/pull/"]', 'h3', 'a']);
              var s = t ? firstLine(t) : firstLine(cards[j]);
              if (s) titles.push(s);
            }
            out.push({ name: name, count: isNaN(count) ? null : count, cards: titles });
          }
          return { title: document.title, columns: out };
        })()
    """.trimIndent()
}

/** The extractors ws knows, most specific first; [GenericExtractor] last takes any page. */
object PageExtractors {
    val DEFAULT: List<PageExtractor> = listOf(GitHubProjectExtractor, GenericExtractor)
}

/** Runs a page's extractors in turn until one finds content. */
class DigestCapture(private val extractors: List<PageExtractor>) {
    /**
     * Reads the page at [url] through [evaluate] (which runs a script in the page and hands back its JSON result)
     * and gives the first digest found, or null when no extractor found anything, to [done].
     */
    fun capture(url: String, evaluate: (script: String, result: (String?) -> Unit) -> Unit, done: (PageDigest?) -> Unit) {
        tryFrom(extractors.filter { it.handles(url) }, 0, evaluate, done)
    }

    private fun tryFrom(
        candidates: List<PageExtractor>,
        index: Int,
        evaluate: (String, (String?) -> Unit) -> Unit,
        done: (PageDigest?) -> Unit,
    ) {
        val extractor = candidates.getOrNull(index) ?: return done(null)
        evaluate(extractor.script) { raw ->
            val digest = extractor.parse(raw)
            if (digest != null) done(digest) else tryFrom(candidates, index + 1, evaluate, done)
        }
    }
}

/** The object a script returned, or null for `null`, other values and malformed JSON. */
private fun rawObject(raw: String?): JSONObject? {
    if (raw == null || raw.length > MAX_RAW_CHARS) return null
    return runCatching { JSONObject(raw) }.getOrNull()
}

/** Script results larger than this are refused before parsing; a page's digest needs far less. */
private const val MAX_RAW_CHARS = 1 shl 20
