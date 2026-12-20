package dev.haven.app.indexer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
    fun readsJsonApiRowsHeadersSettingsAndLoginFromRealV11Shape() {
        val parsed = parser.parse("""
            id: sample-api
            name: Sample API
            description: UNIT3D-like API fixture
            type: private
            language: en-US
            links: [https://example.org/]
            settings:
              - name: apikey
                type: text
                label: API key
            login:
              path: api/torrents
              method: get
            search:
              paths:
                - path: api/torrents/filter
                  response:
                    type: json
              headers:
                Authorization: ["Bearer {{ .Config.apikey }}"]
              inputs:
                name: "{{ .Keywords }}"
              rows:
                selector: data
                attribute: attributes
              fields:
                title:
                  selector: name
                filename:
                  selector: "files[0].name"
        """.trimIndent())

        assertEquals(listOf("json"), parsed.responseTypes)
        assertEquals("data", parsed.rowSelector)
        assertEquals("attributes", parsed.rowAttribute)
        assertEquals(listOf("Authorization"), parsed.searchHeaderNames)
        assertEquals(listOf("apikey"), parsed.settingNames)
        assertTrue(parsed.requiresLogin)
        assertTrue(parsed.unsupportedFeatures.contains("login flow"))
        assertTrue(parsed.unsupportedFeatures.contains("custom search headers"))
        assertTrue(parsed.unsupportedFeatures.contains("nested JSON/array field selectors"))
    }

    @Test
    fun readsMultipleHtmlPathsAndDoesNotInventResponseTypes() {
        val parsed = parser.parse("""
            id: sample-html
            name: Sample HTML
            search:
              paths:
                - path: search
                - path: browse
              rows:
                selector: "table tr"
              fields:
                title:
                  selector: a
        """.trimIndent())

        assertEquals(listOf("search", "browse"), parsed.searchPaths)
        assertTrue(parsed.responseTypes.isEmpty())
        assertFalse(parsed.requiresLogin)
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
