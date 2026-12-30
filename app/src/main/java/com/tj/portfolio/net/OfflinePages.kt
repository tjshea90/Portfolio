package com.tj.portfolio.net

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * SAVING A WEB PAGE FOR OFFLINE READING (2026-10-27).
 *
 * Tj: "The app may save websites for offline viewing." A live page is 1-3 MB of scripts,
 * trackers and images that cannot run offline anyway. What is worth keeping is the ARTICLE TEXT,
 * so a saved page is the readable core only: scripts, styles, frames, forms, navigation, images
 * and every attribute but `href` are dropped, then the text is gzip-packed (~4:1). A typical
 * article lands at 10-40 KB, so the 50 MB budget holds hundreds of them.
 *
 * Pure string work — no Android types — so it is covered by plain JVM unit tests.
 */
object OfflinePages {

    /** Visible-text floor. Below this the page was a consent wall, a JS shell or a redirect stub. */
    const val MIN_TEXT_CHARS = 350

    /** Hard ceiling on one saved page's readable HTML, before gzip. */
    const val MAX_HTML_CHARS = 200_000

    /** Hosts whose links are JS redirect stubs that never yield an article to a plain GET. */
    private val UNFETCHABLE_HOSTS = listOf("news.google.com", "consent.yahoo.com", "t.co", "bit.ly")

    /** Google News links are redirects; [GoogleNewsLink] resolves them to the publisher first. */
    fun needsResolving(url: String) = GoogleNewsLink.isGoogleNews(url)

    fun worthFetching(url: String): Boolean {
        val u = url.trim()
        if (!u.startsWith("http://") && !u.startsWith("https://")) return false
        // Without a user name or a port, or "news.google.com:443" is not recognised (F21).
        val authority = u.substringAfter("://").takeWhile { it != '/' && it != '?' && it != '#' }
        val host = authority.substringAfterLast('@').substringBefore(':').lowercase()
        if (host.isEmpty()) return false
        if (UNFETCHABLE_HOSTS.any { host == it || host.endsWith(".$it") }) return false
        val path = u.substringAfter("://").drop(authority.length).lowercase().substringBefore('?').substringBefore('#')
        if (path.endsWith(".pdf") || path.endsWith(".jpg") || path.endsWith(".png") ||
            path.endsWith(".mp4") || path.endsWith(".zip")
        ) return false
        return true
    }

    /** The most of one page that is worked on. A real article is far below it. */
    private const val MAX_RAW_CHARS = 1_500_000

    private val BLOCKS = listOf(
        "script", "style", "noscript", "iframe", "svg", "form", "nav", "header", "footer",
        "aside", "template", "picture", "video", "audio", "canvas", "object", "embed", "button",
        "select", "dialog"
    )

    // ---- FOUND BY HAND, NOT BY PATTERN (F32). "<script\b[^>]*>.*?</script>" runs to the end of the
    // page from every opening tag that is never closed: a broken page of a megabyte took minutes.
    // Each search below stops for good at the first tag that has no end after it.

    private fun wordChar(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_'

    /** Where the next "<name" at or after [from] begins, or -1. */
    private fun openAt(h: String, name: String, from: Int): Int {
        var i = h.indexOf('<', from)
        while (i >= 0) {
            val end = i + 1 + name.length
            if (h.regionMatches(i + 1, name, 0, name.length, ignoreCase = true) &&
                (end >= h.length || !wordChar(h[end]))
            ) return i
            i = h.indexOf('<', i + 1)
        }
        return -1
    }

    /** The next "</name>" at or after [from] as start and end (past the '>'), or null. */
    private fun closeAt(h: String, name: String, from: Int): Pair<Int, Int>? {
        var i = h.indexOf("</", from)
        while (i >= 0) {
            if (h.regionMatches(i + 2, name, 0, name.length, ignoreCase = true)) {
                var e = i + 2 + name.length
                while (e < h.length && h[e].isWhitespace()) e++
                if (e < h.length && h[e] == '>') return i to e + 1
            }
            i = h.indexOf("</", i + 2)
        }
        return null
    }

    private fun dropBlocks(h: String, name: String): String {
        var open = openAt(h, name, 0)
        if (open < 0) return h
        val sb = StringBuilder(h.length)
        var done = 0
        while (open >= 0) {
            val gt = h.indexOf('>', open)
            val close = (if (gt < 0) null else closeAt(h, name, gt + 1)) ?: break
            sb.append(h, done, open)
            done = close.second
            open = openAt(h, name, done)
        }
        return sb.append(h, done, h.length).toString()
    }

    private fun dropComments(h: String): String {
        var open = h.indexOf("<!--")
        if (open < 0) return h
        val sb = StringBuilder(h.length)
        var done = 0
        while (open >= 0) {
            val end = h.indexOf("-->", open + 4)
            if (end < 0) break
            sb.append(h, done, open)
            done = end + 3
            open = h.indexOf("<!--", done)
        }
        return sb.append(h, done, h.length).toString()
    }

    /** What stands between the first <name> and the LAST </name> after it, or null. */
    private fun inside(h: String, name: String): String? {
        val open = openAt(h, name, 0)
        val gt = if (open < 0) -1 else h.indexOf('>', open)
        if (gt < 0) return null
        var from = h.length
        while (true) {
            val i = h.lastIndexOf("</$name", from, ignoreCase = true)
            if (i <= gt) return null
            if (closeAt(h, name, i)?.first == i) return h.substring(gt + 1, i)
            from = i - 1
        }
    }

    /** [tag] replaced up to the last '>' only: after it no tag ends, and looking for one there is what is slow. */
    private inline fun tags(h: String, work: (String) -> String): String {
        val end = h.lastIndexOf('>') + 1
        return work(h.substring(0, end)) + h.substring(end)
    }

    private val TAG = Regex("<(/?)([a-zA-Z][a-zA-Z0-9]*)([^>]*)>")
    private val HREF = Regex("href\\s*=\\s*([\"'])(.*?)\\1", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val KEEP = setOf(
        "p", "h1", "h2", "h3", "h4", "ul", "ol", "li", "blockquote", "a", "b", "strong", "i", "em",
        "br", "table", "thead", "tbody", "tr", "td", "th", "pre", "code", "figcaption", "time", "span", "div"
    )
    private val TEXT_STRIP = Regex("<[^>]*>")
    private val WS = Regex("\\s+")

    /** The page's `<title>`, unescaped and trimmed; blank if none. */
    fun titleOf(html: String): String =
        openAt(html, "title", 0).takeIf { it >= 0 }?.let { html.indexOf('>', it) }?.takeIf { it >= 0 }
            ?.let { gt -> closeAt(html, "title", gt + 1)?.let { html.substring(gt + 1, it.first) } }
            ?.let { unescape(it.replace(WS, " ")).trim() }.orEmpty()

    /** Visible characters left once tags are gone. */
    fun textLength(html: String): Int = unescape(tags(html) { it.replace(TEXT_STRIP, " ") }).replace(WS, " ").trim().length

    /**
     * The readable core of [page] as small, attribute-free HTML, or null when the page has too
     * little real text to be worth a row (a paywall stub, a JS shell, an error page).
     */
    fun sanitize(page: String): String? {
        val raw = page.take(MAX_RAW_CHARS)
        var h = dropComments(raw)
        for (name in BLOCKS) h = dropBlocks(h, name)
        // The article element is the cleanest cut; fall back to the body, then to everything.
        val core = inside(h, "article")?.takeIf { textLength(it) >= MIN_TEXT_CHARS }
            ?: inside(h, "body")
            ?: h
        val cleaned = tags(core) { TAG.replace(it) { m ->
            val closing = m.groupValues[1] == "/"
            val name = m.groupValues[2].lowercase()
            when {
                name !in KEEP -> ""
                closing -> "</$name>"
                name == "a" -> {
                    val href = HREF.find(m.groupValues[3])?.groupValues?.get(2).orEmpty()
                    if (href.startsWith("http")) "<a href=\"${href.replace("\"", "&quot;")}\">" else "<a>"
                }
                // span/div/time carry no meaning once styling is gone; keep paragraphs only.
                name == "span" || name == "div" || name == "time" -> ""
                else -> "<$name>"
            }
        } }.replace(WS, " ").trim()
        if (textLength(cleaned) < MIN_TEXT_CHARS) {
            // A JavaScript-rendered page often still ships its text in JSON-LD or <meta>.
            return structured(raw)
        }
        return if (cleaned.length > MAX_HTML_CHARS) cleaned.substring(0, MAX_HTML_CHARS) else cleaned
    }

    private val BODY_FIELD = Regex("\"articleBody\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"", RegexOption.DOT_MATCHES_ALL)
    private val META_DESC = listOf(
        Regex("<meta[^>]+(?:property|name)=[\"'](?:og:description|description|twitter:description)[\"'][^>]*content=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE),
        Regex("<meta[^>]+content=[\"']([^\"']*)[\"'][^>]*(?:property|name)=[\"'](?:og:description|description|twitter:description)[\"']", RegexOption.IGNORE_CASE)
    )

    /** The page's own description (og/meta), unescaped; blank if none. */
    fun metaDescription(html: String): String =
        html.take(MAX_RAW_CHARS / 3).let { it.substring(0, it.lastIndexOf('>') + 1) }.let { head -> META_DESC.firstNotNullOfOrNull { it.find(head)?.groupValues?.get(1) } }?.let { unescape(it).trim() }.orEmpty()

    /** Article text from JSON-LD `articleBody`, as paragraphs, or null if absent/too short. */
    internal fun structured(raw: String): String? {
        var open = openAt(raw, "script", 0)
        while (open >= 0) {
            val gt = raw.indexOf('>', open)
            if (gt < 0) return null
            val close = closeAt(raw, "script", gt + 1) ?: return null
            val isData = raw.substring(open, gt).contains("application/ld+json", ignoreCase = true)
            open = openAt(raw, "script", close.second)
            if (!isData) continue
            val f = BODY_FIELD.find(raw.substring(gt + 1, close.first)) ?: continue
            val txt = runCatching { org.json.JSONObject("{\"v\":\"" + f.groupValues[1] + "\"}").getString("v") }.getOrNull()
                ?: continue
            val plain = unescape(txt.replace(TEXT_STRIP, " ")).replace(WS, " ").trim()
            if (plain.length < MIN_TEXT_CHARS) continue
            val html = plain.split(Regex("(?<=[.!?])\\s{1,}(?=[A-Z])")).chunked(3)
                .joinToString("") { "<p>" + escape(it.joinToString(" ")) + "</p>" }
            if (html.length <= MAX_HTML_CHARS) return html
            val end = html.lastIndexOf("</p>", MAX_HTML_CHARS - 4)
            return if (end > 0) html.substring(0, end + 4) else html.substring(0, MAX_HTML_CHARS)
        }
        return null
    }

    /** The complete document shown in the reader: viewport, readable CSS, source line, body. */
    fun wrap(title: String, sourceUrl: String, savedAt: Long, body: String): String {
        val t = escape(title.ifBlank { sourceUrl })
        val src = escape(sourceUrl)
        val date = java.text.SimpleDateFormat("MMM d, yyyy h:mm a", java.util.Locale.US).format(java.util.Date(savedAt))
        return "<!doctype html><html><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<title>$t</title><style>" +
            "body{font-family:sans-serif;line-height:1.55;font-size:17px;max-width:46em;margin:0 auto;padding:14px 16px;color:#1b1b1b;background:#fff}" +
            "@media(prefers-color-scheme:dark){body{background:#121212;color:#e6e6e6}a{color:#8ab4f8}}" +
            "h1,h2,h3{line-height:1.25}.src{font-size:13px;opacity:.7;margin-bottom:14px;word-break:break-all}" +
            "table{border-collapse:collapse;max-width:100%}td,th{border:1px solid #8886;padding:3px 6px}" +
            "</style></head><body><h2>$t</h2><div class=\"src\">Saved copy &middot; $date<br>$src</div>$body</body></html>"
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun unescape(s: String) = s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
        .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")

    /**
     * A page built from what the feed itself delivered - headline, source, summary - for stories
     * whose full page cannot be saved (paywall, JavaScript shell, blocked fetch). A tap still
     * opens something offline instead of an error. Null when the feed gave no summary at all.
     */
    fun card(title: String, source: String, summary: String, published: Long, url: String = ""): String {
        val sum = summary.trim().takeUnless { it.length < 20 || it.equals(title.trim(), true) }.orEmpty()
        val when_ = if (published > 0)
            java.text.SimpleDateFormat("MMM d, yyyy", java.util.Locale.US).format(java.util.Date(published)) else ""
        return "<p><b>${escape(source)}</b>${if (when_.isNotEmpty()) " &middot; $when_" else ""}</p>" +
            (if (sum.isNotEmpty()) "<p>${escape(sum)}</p>" else "<p>${escape(title)}</p>") +
            "<p><i>Summary only - the full article could not be saved. Open it when you are online.</i></p>"
    }

    fun pack(html: String): ByteArray {
        val out = ByteArrayOutputStream(html.length / 3 + 64)
        GZIPOutputStream(out).use { it.write(html.toByteArray(Charsets.UTF_8)) }
        return out.toByteArray()
    }

    fun unpack(bytes: ByteArray): String =
        GZIPInputStream(ByteArrayInputStream(bytes)).use { String(it.readBytes(), Charsets.UTF_8) }
}
