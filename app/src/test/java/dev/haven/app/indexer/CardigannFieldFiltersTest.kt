package dev.haven.app.indexer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CardigannFieldFiltersTest {
    @Test fun appliesSplitPrependAppendAndCaseFilters() {
        val filters = listOf(
            mapOf("name" to "split", "args" to listOf("|", -1)),
            mapOf("name" to "trim"),
            mapOf("name" to "prepend", "args" to listOf("ID:")),
            mapOf("name" to "append", "args" to listOf("!")),
            mapOf("name" to "upper")
        )
        assertEquals("ID:ABC!", CardigannFieldFilters.apply("foo | bar |  abc ", filters))
    }

    @Test fun supportsCardigannReReplaceKeywordFilter() {
        val filters = listOf(
            mapOf("name" to "re_replace", "args" to listOf("[^a-zA-Z0-9]+", "*"))
        )
        assertEquals("The*Matrix*1999", CardigannFieldFilters.apply("The Matrix: 1999", filters))
    }

    @Test fun rejectsNestedQuantifierRegex() {
        val filters = listOf(mapOf("name" to "replace", "args" to listOf("(a+)+", "b")))
        assertThrows(IllegalArgumentException::class.java) {
            CardigannFieldFilters.apply("aaaa", filters)
        }
    }

    @Test fun jsonResultParserAppliesFieldFilters() {
        val definition = CardigannDefinition(
            id = "json-filter",
            name = "JSON Filter",
            description = "",
            type = "public",
            language = "en",
            links = listOf("https://example.org"),
            searchPaths = listOf("/api"),
            searchInputs = emptyMap(),
            rowSelector = "$.results[*]",
            fields = mapOf(
                "title" to mapOf(
                    "selector" to "name",
                    "filters" to listOf(mapOf("name" to "trim"), mapOf("name" to "replace", "args" to listOf("_", " ")))
                )
            ),
            downloadSelectors = emptyList(),
            responseTypes = listOf("json")
        )
        val result = CardigannJsonResultParser()
            .parse("""{"results":[{"name":"  Open_Source_Movie  "}]}""", "https://example.org", definition)
            .single()
        assertEquals("Open Source Movie", result.title)
    }
}
