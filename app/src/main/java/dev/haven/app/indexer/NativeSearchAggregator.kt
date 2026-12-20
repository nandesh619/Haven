package dev.haven.app.indexer

import dev.haven.app.TorrentIdentity
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

data class IndexerSearchTask(
    val name: String,
    val execute: (query: String) -> List<IndexerSearchResult>
)

data class AggregateSearchResponse(
    val results: List<IndexerSearchResult>,
    val errors: Map<String, String>,
    val searchedCount: Int
)

/**
 * Runs bounded concurrent searches across Torznab and native Cardigann indexers,
 * isolates per-indexer failures, and deduplicates results by info hash / URL / title+size.
 */
class NativeSearchAggregator(
    private val maxConcurrency: Int = DEFAULT_MAX_CONCURRENCY,
    private val perIndexerTimeoutSeconds: Long = DEFAULT_TIMEOUT_SECONDS
) {
    init {
        require(maxConcurrency in 1..8) { "maxConcurrency must be between 1 and 8." }
        require(perIndexerTimeoutSeconds > 0L) { "Timeout must be positive." }
    }

    fun search(query: String, tasks: List<IndexerSearchTask>): AggregateSearchResponse {
        val trimmed = query.trim()
        require(trimmed.isNotBlank()) { "Search query cannot be blank." }
        if (tasks.isEmpty()) return AggregateSearchResponse(emptyList(), emptyMap(), 0)

        val pool = Executors.newFixedThreadPool(minOf(maxConcurrency, tasks.size))
        val combined = mutableListOf<IndexerSearchResult>()
        val errors = linkedMapOf<String, String>()
        try {
            val futures: List<Pair<String, Future<List<IndexerSearchResult>>>> = tasks.map { task ->
                task.name to pool.submit(Callable { task.execute(trimmed) })
            }
            val deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(perIndexerTimeoutSeconds)
            for ((name, future) in futures) {
                val remainingMs = TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime()).coerceAtLeast(1L)
                try {
                    combined += future.get(remainingMs, TimeUnit.MILLISECONDS)
                } catch (error: Throwable) {
                    future.cancel(true)
                    val cause = error.cause ?: error
                    errors[name] = cause.message ?: cause.javaClass.simpleName
                }
            }
        } finally {
            pool.shutdownNow()
        }
        return AggregateSearchResponse(
            results = deduplicate(combined),
            errors = errors,
            searchedCount = tasks.size
        )
    }

    private fun deduplicate(items: List<IndexerSearchResult>): List<IndexerSearchResult> {
        val seen = linkedMapOf<String, IndexerSearchResult>()
        for (item in items) {
            val key = dedupeKey(item)
            val existing = seen[key]
            if (existing == null || (item.seeders ?: -1) > (existing.seeders ?: -1)) {
                seen[key] = item
            }
        }
        return seen.values.toList()
    }

    private fun dedupeKey(item: IndexerSearchResult): String {
        item.magnetUrl?.let { magnet ->
            TorrentIdentity.extractMagnetHash(magnet)?.let { return "hash:$it" }
        }
        item.downloadUrl?.takeIf(String::isNotBlank)?.let { url ->
            return "dl:${url.trim().lowercase(Locale.ROOT)}"
        }
        val title = item.title.trim().lowercase(Locale.ROOT).replace(Regex("""\s+"""), " ")
        return "title:$title|size:${item.sizeBytes ?: -1}"
    }

    companion object {
        const val DEFAULT_MAX_CONCURRENCY = 4
        const val DEFAULT_TIMEOUT_SECONDS = 25L
    }
}
