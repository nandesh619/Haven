package dev.haven.app.indexer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class CardigannHtmlResultParserTest {
    private val parser = CardigannHtmlResultParser()
    private val definition = CardigannDefinition(
        id = "fixture", name = "Fixture Indexer", description = "", type = "public",
        language = "en", links = listOf("https://example.org"), searchPaths = listOf("/search"),
        searchInputs = emptyMap(), rowSelector = "table.results tr",
        fields = mapOf(
            "title" to mapOf("selector" to "a.title"),
            "download" to mapOf("selector" to "a.download", "attribute" to "href"),
            "details" to mapOf("selector" to "a.title", "attribute" to "href"),
            "size" to mapOf("selector" to ".size"), "seeders" to mapOf("selector" to ".seeders"),
            "leechers" to mapOf("selector" to ".leechers"), "date" to mapOf("selector" to ".date")
        ), downloadSelectors = emptyList()
    )

    @Test fun extractsAndNormalizesHtmlRows() {
        val html = """<table class="results"><tr><td><a class="title" href="/details/42">Open Source Release</a></td><td><a class="download" href="/get/42">Download</a></td><td class="size">1.5 GiB</td><td class="seeders">12</td><td class="leechers">3</td><td class="date">Today</td></tr></table>"""
        val result = parser.parse(html, "https://example.org", definition).single()
        assertEquals("Open Source Release", result.title)
        assertEquals("https://example.org/get/42", result.downloadUrl)
        assertEquals("https://example.org/details/42", result.infoUrl)
        assertEquals(1610612736L, result.sizeBytes)
        assertEquals(12, result.seeders)
        assertEquals(3, result.leechers)
        assertNull(result.magnetUrl)
    }

    @Test fun recognizesMagnetLinks() {
        val html = """<table class="results"><tr><td><a class="title">Test</a><a class="download" href="magnet:?xt=urn:btih:abc">Magnet</a></td></tr></table>"""
        assertEquals("magnet:?xt=urn:btih:abc", parser.parse(html, "https://example.org", definition).single().magnetUrl)
    }

    @Test fun appliesBoundedCardigannFieldFilters() {
        val filtered = definition.copy(fields = definition.fields + ("title" to mapOf(
            "selector" to "a.title",
            "filters" to listOf(mapOf("name" to "trim"), mapOf("name" to "replace", "args" to listOf("\\s+", " ")), mapOf("name" to "uppercase"))
        )))
        val html = """<table class="results"><tr><td><a class="title">  Open   Source  </a></td></tr></table>"""
        assertEquals("OPEN SOURCE", parser.parse(html, "https://example.org", filtered).single().title)
    }

    @Test fun rejectsUnsupportedFieldFilter() {
        val filtered = definition.copy(fields = definition.fields + ("title" to mapOf(
            "selector" to "a.title", "filters" to listOf(mapOf("name" to "execute"))
        )))
        val html = """<table class="results"><tr><td><a class="title">Test</a></td></tr></table>"""
        assertThrows(IllegalArgumentException::class.java) { parser.parse(html, "https://example.org", filtered) }
    }

    @Test fun rejectsInvalidRowSelector() {
        val invalid = definition.copy(rowSelector = "div:has(")
        assertThrows(IllegalArgumentException::class.java) { parser.parse("<div/>", "https://example.org", invalid) }
    }

    @Test fun rejectsOversizedHtml() {
        assertThrows(IllegalArgumentException::class.java) {
            parser.parse("x".repeat(CardigannHtmlResultParser.MAX_HTML_BYTES + 1), "https://example.org", definition)
        }
    }

    @Test fun skipsRowsWithoutTitles() {
        val html = """<table class="results"><tr><td>no title</td></tr></table>"""
        assertEquals(0, parser.parse(html, "https://example.org", definition).size)
    }
}
