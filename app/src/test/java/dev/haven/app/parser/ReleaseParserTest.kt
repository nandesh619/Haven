package dev.haven.app.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseParserTest {
    private val parser = ReleaseParser()

    @Test fun parsesMovieRelease() {
        val result = parser.parse("Example.Movie.2024.1080p.BluRay.x264-GROUP.mkv")
        assertEquals("Example Movie", result.title)
        assertEquals(ReleaseKind.MOVIE, result.kind)
        assertEquals(2024, result.year)
        assertEquals("1080P", result.quality)
        assertEquals("BLURAY", result.source)
        assertEquals("X264", result.codec)
        assertEquals("GROUP", result.releaseGroup)
    }

    @Test fun parsesSingleEpisode() {
        val result = parser.parse("Example.Show.S02E05.1080p.WEB-DL.x265-GROUP")
        assertEquals("Example Show", result.title)
        assertEquals(ReleaseKind.EPISODE, result.kind)
        assertEquals(2, result.season)
        assertEquals(listOf(5), result.episodes)
        assertEquals("1080P", result.quality)
        assertEquals("WEB-DL", result.source)
    }

    @Test fun parsesMultiEpisodeRelease() {
        val result = parser.parse("Example.Show.S02E05E06.720p.WEBRip")
        assertEquals(ReleaseKind.EPISODE, result.kind)
        assertEquals(listOf(5, 6), result.episodes)
        assertEquals("720P", result.quality)
    }

    @Test fun preservesWebDlSourceWhenThereIsNoReleaseGroup() {
        val result = parser.parse("Example.Show.S02E05.1080p.WEB-DL")
        assertEquals("WEB-DL", result.source)
        assertNull(result.releaseGroup)
    }

    @Test fun parsesSeasonPack() {
        val result = parser.parse("Example.Show.S03.1080p.WEB-DL")
        assertEquals(ReleaseKind.SEASON, result.kind)
        assertEquals(3, result.season)
        assertEquals("Example Show", result.title)
    }

    @Test fun unknownReleaseDoesNotInventMetadata() {
        val result = parser.parse("Some.Unclassified.Release")
        assertEquals(ReleaseKind.UNKNOWN, result.kind)
        assertNull(result.year)
        assertNull(result.quality)
    }

    @Test fun doesNotTreatBareHyphenatedTitleAsReleaseGroup() {
        val result = parser.parse("Spider-Man")
        assertEquals("Spider-Man", result.title)
        assertNull(result.releaseGroup)
        assertEquals(ReleaseKind.UNKNOWN, result.kind)
    }

    @Test fun handlesEmptyInput() {
        val result = parser.parse("  ")
        assertEquals("", result.title)
        assertEquals(ReleaseKind.UNKNOWN, result.kind)
    }
}
