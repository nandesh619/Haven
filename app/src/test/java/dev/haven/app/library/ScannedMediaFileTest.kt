package dev.haven.app.library

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScannedMediaFileTest {
    @Test
    fun recognisesCommonVideoExtensionsCaseInsensitively() {
        assertTrue(LibraryScanResult.isVideoExtension("Film.1080P.MKV"))
        assertTrue(LibraryScanResult.isVideoExtension("episode.mp4"))
        assertTrue(LibraryScanResult.isVideoExtension("recording.ts"))
        assertFalse(LibraryScanResult.isVideoExtension("poster.jpg"))
        assertFalse(LibraryScanResult.isVideoExtension("subtitles.srt"))
        assertFalse(LibraryScanResult.isVideoExtension("movie"))
    }
}
