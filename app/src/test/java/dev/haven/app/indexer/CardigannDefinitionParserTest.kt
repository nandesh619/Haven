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
    fun parsesOnlyExplicitMoviesTvAndXxxCategoryMetadata() {
        val parsed = parser.parse("""
            id: categorized
            name: Categorized
            type: public
            links: [https://example.org/]
            caps:
              categorymappings:
                - id: 200
                  cat: Movies/HD
                - id: 500
                  cat: XXX
                - id: 600
                  cat: Books
            search:
              paths: [search]
              rows: { selector: "article" }
              fields:
                title: { selector: "a" }
        """.trimIndent())
        assertEquals(listOf("Movies/HD", "XXX", "Books"), parsed.categoryPaths)
        assertTrue(parsed.supportsRequestedMedia)

        val unrelated = parser.parse("""
            id: books-only
            name: Books Only
            type: public
            links: [https://example.org/]
            caps:
              categories: { 600: Books }
            search:
              paths: [search]
              rows: { selector: "article" }
              fields:
                title: { selector: "a" }
        """.trimIndent())
        assertFalse(unrelated.supportsRequestedMedia)
    }

    @Test
    fun upstreamAcgRipDefinitionIsEligibleForDirectTorrentSearch() {
        val definition = parser.parse("""
            id: acgrip
            name: ACG.RIP
            description: A public TV torrent indexer
            language: zh-CN
            type: public
            links: [https://acg.rip/]
            caps:
              categories: { 1: TV }
              modes: { search: [q], tv-search: [q, season, ep] }
            search:
              paths: [{ path: / }]
              inputs: { term: "{{ .Keywords }}" }
              rows: { selector: "tbody tr" }
              fields:
                title: { selector: "td.title > span.title a" }
                details: { selector: "td.title > span.title a", attribute: href }
                download: { selector: "td.action a", attribute: href }
                size: { selector: "td.size" }
                seeders: { text: 1 }
                leechers: { text: 1 }
        """.trimIndent())
        assertTrue(definition.supportsRequestedMedia)
        assertTrue(definition.isDirectSearchSupported)
        assertTrue(definition.blockingFeatures.isEmpty())
        assertEquals("https://acg.rip/", CardigannSearchClient(definition).buildSearchUrl("test"))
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

    @Test
    fun bundledEztvDefinitionUsesOnlySupportedDirectSearchFeatures() {
        val definition = parser.parse(
            """
                id: eztv
                name: EZTV
                type: public
                language: en-US
                links:
                  - https://eztvx.to/
                search:
                  paths:
                    - path: "search/{{ .Keywords | uri }}"
                  rows:
                    selector: "table.forum_header_border tr[name='hover'].forum_header_border:has(a.magnet)"
                  fields:
                    title:
                      selector: "td:nth-child(2) a"
                      attribute: title
                      filters:
                        - name: trim
                    details:
                      selector: "td:nth-child(2) a"
                      attribute: href
                    download:
                      selector: "td:nth-child(3) a.magnet"
                      attribute: href
                    size:
                      selector: "td:nth-child(4)"
                    seeders:
                      selector: "td:nth-child(6)"
            """.trimIndent()
        )

        assertTrue(definition.isDirectSearchSupported)
        assertTrue(definition.blockingFeatures.isEmpty())
        assertEquals(
            "https://eztvx.to/search/Breaking%20Bad",
            CardigannSearchClient(definition).buildSearchUrl("Breaking Bad")
        )
    }

}
