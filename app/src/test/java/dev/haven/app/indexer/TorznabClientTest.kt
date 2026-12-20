package dev.haven.app.indexer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TorznabClientTest {
    private val client = TorznabClient(TorznabIndexer("Fixture", "https://example.invalid/api"))

    @Test
    fun parsesTorrentFieldsAndMagnetLink() {
        val xml = """
            <rss xmlns:torznab="http://torznab.com/schemas/2015/feed">
              <channel><item>
                <title>Example.Movie.2024.1080p.WEB-DL</title>
                <guid>release-123</guid>
                <link>https://indexer.invalid/download/123</link>
                <comments>https://indexer.invalid/details/123</comments>
                <enclosure url="https://indexer.invalid/download/123.torrent" length="734003200" />
                <torznab:attr name="seeders" value="42" />
                <torznab:attr name="peers" value="7" />
                <torznab:attr name="size" value="734003200" />
                <torznab:attr name="magneturl" value="magnet:?xt=urn:btih:abcdef" />
              </item></channel>
            </rss>
        """.trimIndent().toByteArray()

        val result = client.parseSearchResponse(xml).single()
        assertEquals("release-123", result.id)
        assertEquals("Example.Movie.2024.1080p.WEB-DL", result.title)
        assertEquals(734003200L, result.sizeBytes)
        assertEquals(42, result.seeders)
        assertEquals(7, result.leechers)
        assertEquals("magnet:?xt=urn:btih:abcdef", result.magnetUrl)
        assertEquals("https://indexer.invalid/download/123", result.downloadUrl)
        assertEquals("https://indexer.invalid/details/123", result.infoUrl)
    }

    @Test
    fun toleratesMissingOptionalFields() {
        val xml = """<rss><channel><item><title>Minimal result</title></item></channel></rss>""".toByteArray()
        val result = client.parseSearchResponse(xml).single()
        assertEquals("Minimal result", result.title)
        assertNull(result.sizeBytes)
        assertNull(result.seeders)
        assertNull(result.magnetUrl)
        assertTrue(result.id.contains("Minimal result"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOversizedResponse() {
        client.parseSearchResponse(ByteArray(TorznabClient.MAX_RESPONSE_BYTES + 1))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidIndexerUrl() {
        TorznabClient(TorznabIndexer("Bad", "ftp://example.invalid"))
    }
}
