package dev.haven.app.indexer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeSearchAggregatorTest {
    private val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567"

    @Test fun aggregatesDeduplicatesAndIsolatesFailures() {
        val aggregator = NativeSearchAggregator(maxConcurrency = 2, perIndexerTimeoutSeconds = 5)
        val response = aggregator.search(
            query = "demo",
            tasks = listOf(
                IndexerSearchTask("A") {
                    listOf(
                        IndexerSearchResult("1", "Movie 1080p", "A", 1000L, 10, 1, magnet, null, null, null),
                        IndexerSearchResult("2", "Unique 720p", "A", 500L, 3, 1, null, "https://a.invalid/2.torrent", null, null)
                    )
                },
                IndexerSearchTask("Broken") { throw IllegalStateException("HTTP 503") },
                IndexerSearchTask("B") {
                    listOf(
                        IndexerSearchResult("3", "Movie 1080p mirror", "B", 1000L, 42, 2, magnet.uppercase(), null, null, null)
                    )
                }
            )
        )
        assertEquals(3, response.searchedCount)
        assertEquals(2, response.results.size)
        val merged = response.results.first { it.magnetUrl != null }
        assertEquals(42, merged.seeders)
        assertTrue(response.errors.containsKey("Broken"))
    }
}
