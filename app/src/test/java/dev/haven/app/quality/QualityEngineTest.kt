package dev.haven.app.quality

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QualityEngineTest {
    private val engine = QualityEngine(
        listOf(
            QualityDefinition("720P", rank = 1, minimumMiBPerMinute = 2.0, maximumMiBPerMinute = 100.0),
            QualityDefinition("1080P", rank = 2, minimumMiBPerMinute = 4.0, maximumMiBPerMinute = 180.0),
            QualityDefinition("2160P", rank = 3, minimumMiBPerMinute = 12.0, maximumMiBPerMinute = 500.0)
        )
    )
    private val profile = QualityProfile(
        name = "HD and above",
        allowedQualities = setOf("1080P", "2160P"),
        minimumRank = 2,
        cutoffRank = 3
    )

    @Test fun acceptsAllowedQualityAndReportsCutoff() {
        val result = engine.evaluate(ReleaseForEvaluation("2160p"), profile)
        assertTrue(result.accepted)
        assertTrue(result.cutoffReached)
        assertEquals(3, result.qualityRank)
    }

    @Test fun rejectsQualityNotAllowed() {
        val result = engine.evaluate(ReleaseForEvaluation("720P"), profile)
        assertFalse(result.accepted)
        assertTrue(result.rejectionReasons.contains(RejectionReason.QUALITY_NOT_ALLOWED))
        assertTrue(result.rejectionReasons.contains(RejectionReason.BELOW_PROFILE_MINIMUM))
    }

    @Test fun rejectsUnknownQualityWithoutInventingRank() {
        val result = engine.evaluate(ReleaseForEvaluation("UNKNOWN"), profile)
        assertFalse(result.accepted)
        assertEquals(null, result.qualityRank)
        assertEquals(listOf(RejectionReason.UNKNOWN_QUALITY), result.rejectionReasons)
    }

    @Test fun rejectsReleaseBelowConfiguredSizeRate() {
        val result = engine.evaluate(
            ReleaseForEvaluation("1080P", sizeBytes = 10L * 1024 * 1024, runtimeMinutes = 60),
            profile
        )
        assertFalse(result.accepted)
        assertTrue(result.rejectionReasons.contains(RejectionReason.BELOW_SIZE_LIMIT))
    }

    @Test fun missingRuntimeDoesNotInventSizeFailure() {
        val result = engine.evaluate(
            ReleaseForEvaluation("1080P", sizeBytes = 100L * 1024 * 1024),
            profile
        )
        assertTrue(result.accepted)
    }
}
