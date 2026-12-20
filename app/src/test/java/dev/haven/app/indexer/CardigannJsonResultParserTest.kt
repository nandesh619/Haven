package dev.haven.app.indexer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class CardigannJsonResultParserTest {
    private val parser = CardigannJsonResultParser()
    private fun definition(rows: String = "$.results[*]") = CardigannDefinition(
        id = "json-fixture", name = "JSON Fixture", description = "", type = "public",
        language = "en", links = listOf("https://example.org"), searchPaths = listOf("/api"),
        searchInputs = emptyMap(), rowSelector = rows,
        fields = mapOf(
            "title" to mapOf("selector" to "name"),
            "download" to mapOf("selector" to "download", "attribute" to "href"),
            "details" to mapOf("selector" to "details", "attribute" to "href"),
            "size" to mapOf("selector" to "size"),
            "seeders" to mapOf("selector" to "stats.seeders"),
            "leechers" to mapOf("selector" to "stats.leechers"),
            "date" to mapOf("selector" to "published")
        ), downloadSelectors = emptyList()
    )

    @Test fun extractsNestedJsonResults() {
        val json = """{"results":[{"name":"Open Source Release","download":"/get/42","details":"/details/42","size":"1.5 GiB","stats":{"seeders":12,"leechers":3},"published":"Today"}]}"""
        val result = parser.parse(json, "https://example.org", definition()).single()
        assertEquals("Open Source Release", result.title)
        assertEquals("https://example.org/get/42", result.downloadUrl)
        assertEquals("https://example.org/details/42", result.infoUrl)
        assertEquals(1610612736L, result.sizeBytes)
        assertEquals(12, result.seeders)
        assertEquals(3, result.leechers)
        assertEquals("Today", result.publishDate)
        assertNull(result.magnetUrl)
    }

    @Test fun recognizesMagnetLinksAndCapsResults() {
        val json = """{"results":[{"name":"One","download":"magnet:?xt=urn:btih:abc"},{"name":"Two"}]}"""
        val results = parser.parse(json, "https://example.org", definition(), maxResults = 1)
        assertEquals(1, results.size)
        assertEquals("magnet:?xt=urn:btih:abc", results.single().magnetUrl)
    }

    @Test fun supportsDirectArrayRoot() {
        val json = """[{"name":"Direct result"}]"""
        val result = parser.parse(json, "https://example.org", definition("$[*]")).single()
        assertEquals("Direct result", result.title)
    }

    @Test fun supportsCardigannJsonRowAttributeEnvelope() {
        val definition = definition("$.data").copy(rowAttribute = "attributes")
        val json = """{"data":{"attributes":[{"name":"Nested API release","download":"/download/9"}]}}"""
        val result = parser.parse(json, "https://example.org", definition).single()
        assertEquals("Nested API release", result.title)
        assertEquals("https://example.org/download/9", result.downloadUrl)
    }

    @Test fun supportsEmptyRowAttributeArray() {
        val definition = definition("$.data").copy(rowAttribute = "attributes")
        val json = """{"data":{"attributes":[]}}"""
        assertEquals(0, parser.parse(json, "https://example.org", definition).size)
    }

    @Test fun supportsObjectValuedRowAttribute() {
        val definition = definition("$.data").copy(rowAttribute = "attributes")
        val json = """{"data":{"attributes":{"name":"Single API release","download":"/download/10"}}}"""
        val result = parser.parse(json, "https://example.org", definition).single()
        assertEquals("Single API release", result.title)
        assertEquals("https://example.org/download/10", result.downloadUrl)
    }

    @Test fun rejectsOversizedJson() {
        assertThrows(IllegalArgumentException::class.java) {
            parser.parse(" ".repeat(CardigannJsonResultParser.MAX_JSON_BYTES + 1), "https://example.org", definition())
        }
    }

    @Test fun skipsRowsWithoutTitle() {
        assertEquals(0, parser.parse("""{"results":[{"id":1}]}""", "https://example.org", definition()).size)
    }
}
