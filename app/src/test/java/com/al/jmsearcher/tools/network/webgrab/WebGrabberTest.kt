package com.al.jmsearcher.tools.network.webgrab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebGrabberTest {

    @Test
    fun parsePageUrlAddsHttps() {
        assertEquals("https://example.com/a", parsePageUrl("example.com/a").toString())
        assertEquals("http://example.com/", parsePageUrl("http://example.com").toString())
    }

    @Test(expected = GrabException::class)
    fun parsePageUrlRejectsBlank() {
        parsePageUrl("   ")
    }

    @Test
    fun sanitizeFileNameRemovesIllegalChars() {
        assertEquals("a_b_c", sanitizeFileName("a/b:c"))
        assertEquals("name", sanitizeFileName("  name...  "))
        assertEquals(10, sanitizeFileName("abcdefghijklmn", maxLength = 10).length)
    }

    @Test
    fun extensionForMimeUsesKnownFormats() {
        assertEquals("jpg", extensionForMime("image/jpeg"))
        assertEquals("png", extensionForMime("image/png"))
        assertEquals("webp", extensionForMime("image/webp"))
        assertEquals("gif", extensionForMime("image/gif"))
        assertEquals("jpg", extensionForMime("application/octet-stream"))
    }

    @Test
    fun imageFileNameKeepsReadableBaseAndSniffedExtension() {
        val url = parsePageUrl("https://example.com/photos/photo.jpg")
        assertEquals("photo.png", imageFileName(url, "image/png"))
    }

    @Test
    fun imageFileNameFallsBackWhenUrlSegmentIsGeneric() {
        val numeric = parsePageUrl("https://example.com/img/0")
        assertEquals("封面.png", imageFileName(numeric, "image/png", "封面"))
        assertEquals("0.png", imageFileName(numeric, "image/png"))

        val generic = parsePageUrl("https://example.com/image.jpg")
        assertEquals("猫.jpg", imageFileName(generic, "image/jpeg", "猫"))
        assertEquals("image.jpg", imageFileName(generic, "image/jpeg"))
    }

    @Test
    fun sniffImageDetectsCommonFormats() {
        val jpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(),
            0, 0, 0, 0, 0, 0, 0, 0, 0,
        )
        assertEquals("image/jpeg", sniffImage(jpeg)?.mimeType)

        val png = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0, 0, 0, 0,
        )
        assertEquals("image/png", sniffImage(png)?.mimeType)

        val gif = "GIF89a".toByteArray() + ByteArray(6)
        assertEquals("image/gif", sniffImage(gif)?.mimeType)

        val webp = "RIFF0000WEBP".toByteArray()
        assertEquals("image/webp", sniffImage(webp)?.mimeType)

        assertNull(sniffImage("not an image".toByteArray()))
    }

    @Test
    fun srcsetPicksLargestCandidate() {
        assertEquals("large.jpg", WebPageParser.parseSrcset("small.jpg 1x, large.jpg 2x"))
        assertEquals("800.jpg", WebPageParser.parseSrcset("400.jpg 400w, 800.jpg 800w"))
        assertEquals("only.jpg", WebPageParser.parseSrcset("only.jpg"))
        assertNull(WebPageParser.parseSrcset("data:image/gif;base64,AAAA"))
    }

    @Test
    fun resolveUrlHandlesRelativeAndProtocolRelative() {
        assertEquals(
            "https://example.com/a.png",
            WebPageParser.resolveUrl("https://example.com/dir/page", "/a.png"),
        )
        assertEquals(
            "https://example.com/dir/a.png",
            WebPageParser.resolveUrl("https://example.com/dir/page", "a.png"),
        )
        assertEquals(
            "https://cdn.example.com/a.png",
            WebPageParser.resolveUrl("https://example.com/dir/page", "//cdn.example.com/a.png"),
        )
    }

    @Test
    fun textExtractionKeepsArticleAndDropsChrome() {
        val html = """
            <html><head><title>Demo</title></head><body>
            <nav>menu</nav>
            <article><h1>Hello</h1><p>First paragraph.</p><p>Second paragraph.</p></article>
            <script>alert(1)</script>
            <footer>footer</footer>
            </body></html>
        """.trimIndent()

        val parsed = WebPageParser.parse(html.toByteArray(), "https://example.com/")

        assertEquals("Demo", parsed.title)
        assertTrue(parsed.text.contains("Hello"))
        assertTrue(parsed.text.contains("First paragraph."))
        assertTrue(parsed.text.contains("Second paragraph."))
        assertFalse(parsed.text.contains("menu"))
        assertFalse(parsed.text.contains("footer"))
        assertFalse(parsed.text.contains("alert"))
    }

    @Test
    fun textExtractionPreservesPreBlock() {
        val html = "<html><body><pre>line1\nline2</pre></body></html>"
        val parsed = WebPageParser.parse(html.toByteArray(), "https://example.com/")
        assertTrue(parsed.text.contains("line1\nline2"))
    }

    @Test
    fun imageExtractionResolvesLazyAttrsAndDedupes() {
        val html = """
            <html><body>
            <img src="data:image/gif;base64,AAAA" data-src="/real.png" alt="One">
            <img src="/real.png" alt="Duplicate">
            <img srcset="small.jpg 1x, large.jpg 2x" alt="Responsive">
            <source srcset="//cdn.example.com/pic.webp 1x">
            <img src="javascript:alert(1)">
            </body></html>
        """.trimIndent()

        val parsed = WebPageParser.parse(html.toByteArray(), "https://example.com/page")

        assertEquals(
            listOf(
                "https://example.com/real.png",
                "https://example.com/large.jpg",
                "https://cdn.example.com/pic.webp",
            ),
            parsed.images.map { it.url },
        )
    }

    @Test
    fun robotsAllowsWhenNoRuleMatches() {
        val rules = RobotsTxtParser.parse("User-agent: *\nDisallow: /private")
        assertTrue(rules.isAllowed("/public"))
        assertFalse(rules.isAllowed("/private"))
        assertFalse(rules.isAllowed("/private/page"))
        assertTrue(rules.isAllowed("/public-private"))
    }

    @Test
    fun robotsAllowOverridesDisallowByLongestMatch() {
        val rules = RobotsTxtParser.parse(
            "User-agent: *\nDisallow: /private\nAllow: /private/ok",
        )
        assertFalse(rules.isAllowed("/private/no"))
        assertTrue(rules.isAllowed("/private/ok"))
        assertTrue(rules.isAllowed("/private/ok/page"))
    }

    @Test
    fun robotsSupportsWildcardsAndCrawlDelay() {
        val rules = RobotsTxtParser.parse(
            "User-agent: *\nDisallow: /*.pdf$\nCrawl-delay: 1.5",
        )
        assertFalse(rules.isAllowed("/doc/file.pdf"))
        assertTrue(rules.isAllowed("/doc/file.pdf?x=1"))
        assertEquals(1.5, rules.crawlDelaySeconds ?: 0.0, 0.001)
    }

    @Test
    fun robotsSpecificAgentOverridesStar() {
        val text = """
            User-agent: *
            Disallow: /
            User-agent: ToolBoxCrawler
            Disallow: /secret
        """.trimIndent()

        val rules = RobotsTxtParser.parse(text)

        assertTrue(rules.isAllowed("/article"))
        assertFalse(rules.isAllowed("/secret"))
    }
}