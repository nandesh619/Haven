package dev.haven.app.indexer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class CardigannDefinitionParserTest {
    private val parser = CardigannDefinitionParser()

    @Test
    fun parsesBasicCardigannV11Definition() {
        val parsed = parser.parse("""
            id: sample-public
            name: Sample Public
            description: A test indexer
            type: public
            language: en-US
            links:
              - https://example.org/
            search:
              paths:
                - path: search
              inputs:
                q: "{{ .Keywords }}"
              rows:
                selector: "table.results > tr"
              fields:
                title:
                  selector: "a.title"
                details:
                  selector: "a.title"
                  attribute: href
        """.trimIndent())

        assertEquals("sample-public", parsed.id)
        assertEquals("Sample Public", parsed.name)
        assertEquals(listOf("https://example.org/"), parsed.links)
        assertEquals(listOf("search"), parsed.searchPaths)
        assertEquals("table.results > tr", parsed.rowSelector)
        assertEquals("a.title", parsed.fields["title"]?.get("selector"))
        assertFalse(parsed.unsupportedFeatures.isEmpty())
    }

    @Test
    fun rejectsMissingSearchPaths() {
        assertThrows(IllegalArgumentException::class.java) {
            parser.parse("id: bad\nname: Bad\nsearch: {}")
        }
    }

    @Test
    fun rejectsOversizedDefinitions() {
        assertThrows(IllegalArgumentException::class.java) {
            parser.parse("x".repeat(CardigannDefinitionParser.MAX_DEFINITION_BYTES + 1))
        }
    }

    @Test
    fun rejectsInvalidDefinitionId() {
        assertThrows(IllegalArgumentException::class.java) {
            parser.parse("id: '../bad'\nname: Bad\nsearch:\n  paths:\n    - path: search")
        }
    }
}
