package dev.haven.app.quality

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseEnricherTest {
    private val enricher = ReleaseEnricher()

    @Test fun formatsBadgesAndEvaluatesQualityProfile() {
        val enriched = enricher.enrich("Example.Show.S01E02.1080p.WEB-DL.x265-GRP.mkv", 2_000_000_000L)
        assertTrue(enriched.assessment.accepted)
        assertTrue(enriched.assessment.cutoffReached)
        assertTrue(enriched.badgeLine.contains("S01E02"))
        assertTrue(enriched.badgeLine.contains("1080P"))
        assertTrue(enriched.badgeLine.contains("WEB-DL"))
        assertTrue(enriched.badgeLine.contains("X265"))
        assertTrue(enriched.badgeLine.contains("-GRP"))

        val rejected = enricher.enrich("Example.Movie.2024.480p.DVDRip", 700_000_000L)
        assertFalse(rejected.assessment.accepted)
        assertTrue(rejected.qualitySummary.contains("Filtered:"))
    }

    @Test fun sortsAcceptedHigherRankAndSeedersFirst() {
        data class Item(val title: String, val seeders: Int)
        val ranked = enricher.sortByQualityAndSeeders(
            items = listOf(
                Item("Movie.2024.480p.DVDRip", 999),
                Item("Movie.2024.720p.WEBRip", 50),
                Item("Movie.2024.1080p.WEB-DL", 10),
                Item("Movie.2024.1080p.BluRay", 80)
            ),
            titleSelector = { it.title },
            sizeSelector = { null },
            seedersSelector = { it.seeders }
        )
        assertEquals(
            listOf(
                "Movie.2024.1080p.BluRay",
                "Movie.2024.1080p.WEB-DL",
                "Movie.2024.720p.WEBRip",
                "Movie.2024.480p.DVDRip"
            ),
            ranked.map { it.first.title }
        )
    }
}
