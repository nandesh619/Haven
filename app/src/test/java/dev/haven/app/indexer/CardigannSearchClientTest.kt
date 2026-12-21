package dev.haven.app.indexer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CardigannSearchClientTest {
    @Test fun buildsTemplatedSearchUrlAndRejectsLoginDefinitions() {
        val parsed = CardigannDefinitionParser().parse("""
            id: demo-public
            name: Demo Public
            type: public
            links: [https://example.org]
            search:
              paths:
                - path: "search/{{ .Today.Year }}"
              inputs:
                q: "{{ .Keywords | lower }}"
              rows:
                selector: "table tr"
              fields:
                title:
                  selector: "a.title"
        """.trimIndent())
        assertTrue(parsed.isDirectSearchSupported)
        val url = CardigannSearchClient(parsed, todayYearProvider = { 2026 }).buildSearchUrl("Big Buck Bunny")
        assertEquals("https://example.org/search/2026?q=big+buck+bunny", url)

        val blocked = CardigannDefinitionParser().parse("""
            id: demo-private
            name: Demo Private
            type: private
            links: [https://example.org]
            login:
              path: login
            search:
              paths:
                - path: search
              rows:
                selector: "tr"
              fields:
                title:
                  selector: "a"
        """.trimIndent())
        assertFalse(blocked.isDirectSearchSupported)
        assertThrows(IllegalStateException::class.java) {
            CardigannSearchClient(blocked).buildSearchUrl("test")
        }
    }

    @Test fun executesHtmlAndJsonSearchesAgainstLocalServer() {
        LocalHttpFixture { req ->
            when {
                req.path.startsWith("/html") -> FixtureResponse(
                    status = 200,
                    body = """<table class="r"><tr><td><a class="t" href="/d/1">Ubuntu.24.04.1080p</a><a class="dl" href="/get/1">dl</a><span class="s">2 GiB</span><span class="se">9</span></td></tr></table>""",
                    headers = mapOf("Content-Type" to "text/html; charset=utf-8")
                )
                req.path.startsWith("/api") -> FixtureResponse(
                    status = 200,
                    body = """{"items":[{"title":"Big.Buck.Bunny.2008.1080p.WEB-DL","download":"/dl/2","size":"1.2 GiB","seeders":15}]}""",
                    headers = mapOf("Content-Type" to "application/json")
                )
                else -> FixtureResponse(404)
            }
        }.use { server ->
            val base = server.baseUrl
            val htmlDef = CardigannDefinitionParser().parse("""
                id: local-html
                name: Local HTML
                links: [$base]
                search:
                  paths: [{ path: html }]
                  inputs: { q: "{{ .Keywords }}" }
                  rows: { selector: "table.r tr" }
                  fields:
                    title: { selector: "a.t" }
                    download: { selector: "a.dl", attribute: href }
                    size: { selector: ".s" }
                    seeders: { selector: ".se" }
            """.trimIndent())
            val htmlResults = CardigannSearchClient(htmlDef).search("ubuntu")
            assertEquals(1, htmlResults.size)
            assertEquals("$base/get/1", htmlResults[0].downloadUrl)
            assertEquals(9, htmlResults[0].seeders)

            val jsonDef = CardigannDefinitionParser().parse("""
                id: local-json
                name: Local JSON
                links: [$base]
                search:
                  paths:
                    - path: api
                      response: { type: json }
                  inputs: { q: "{{ .Keywords }}" }
                  rows: { selector: "$.items[*]" }
                  fields:
                    title: { selector: title }
                    download: { selector: download, attribute: href }
                    size: { selector: size }
                    seeders: { selector: seeders }
            """.trimIndent())
            val jsonResults = CardigannSearchClient(jsonDef).search("bunny")
            assertEquals(1, jsonResults.size)
            assertEquals("Big.Buck.Bunny.2008.1080p.WEB-DL", jsonResults[0].title)
            assertEquals("$base/dl/2", jsonResults[0].downloadUrl)
            assertEquals(15, jsonResults[0].seeders)
        }
    }
}
