package dev.haven.app.quality

import dev.haven.app.parser.ParsedRelease
import dev.haven.app.parser.ReleaseKind
import dev.haven.app.parser.ReleaseParser

data class EnrichedRelease(
    val parsed: ParsedRelease,
    val assessment: QualityAssessment,
    val badgeLine: String,
    val qualitySummary: String
)

/**
 * Combines [ReleaseParser] and [QualityEngine] to annotate and rank indexer search results.
 */
class ReleaseEnricher(
    private val parser: ReleaseParser = ReleaseParser(),
    private val qualityEngine: QualityEngine = QualityEngine(DEFAULT_DEFINITIONS),
    private val profile: QualityProfile = DEFAULT_PROFILE
) {
    fun enrich(title: String, sizeBytes: Long? = null): EnrichedRelease {
        val parsed = parser.parse(title)
        val normalizedQuality = when (parsed.quality?.uppercase()) {
            "4K" -> "2160P"
            else -> parsed.quality
        }
        val assessment = qualityEngine.evaluate(
            ReleaseForEvaluation(qualityName = normalizedQuality, sizeBytes = sizeBytes),
            profile
        )
        val badges = buildList {
            when (parsed.kind) {
                ReleaseKind.EPISODE -> {
                    val s = parsed.season?.toString()?.padStart(2, '0') ?: "??"
                    val eps = parsed.episodes.joinToString("E") { it.toString().padStart(2, '0') }
                    add("S${s}E$eps")
                }
                ReleaseKind.SEASON -> parsed.season?.let { add("S${it.toString().padStart(2, '0')}") }
                ReleaseKind.MOVIE -> parsed.year?.let { add(it.toString()) }
                ReleaseKind.UNKNOWN -> Unit
            }
            parsed.quality?.let(::add)
            parsed.source?.let(::add)
            parsed.codec?.let(::add)
            parsed.releaseGroup?.let { add("-$it") }
        }
        val summary = if (assessment.accepted) {
            val cutoff = if (assessment.cutoffReached) " • cutoff" else ""
            "✓ ${profile.name} (rank ${assessment.qualityRank}$cutoff)"
        } else {
            val reasons = assessment.rejectionReasons.joinToString(", ") { reason ->
                when (reason) {
                    RejectionReason.UNKNOWN_QUALITY -> "unknown quality"
                    RejectionReason.QUALITY_NOT_ALLOWED -> "quality not allowed"
                    RejectionReason.BELOW_PROFILE_MINIMUM -> "below minimum"
                    RejectionReason.BELOW_SIZE_LIMIT -> "below size limit"
                    RejectionReason.ABOVE_SIZE_LIMIT -> "above size limit"
                }
            }
            "• Filtered: $reasons"
        }
        return EnrichedRelease(
            parsed = parsed,
            assessment = assessment,
            badgeLine = badges.joinToString(" • "),
            qualitySummary = summary
        )
    }

    /** Ranks accepted and higher-quality releases first, breaking ties by seeder count. */
    fun <T> sortByQualityAndSeeders(
        items: List<T>,
        titleSelector: (T) -> String,
        sizeSelector: (T) -> Long?,
        seedersSelector: (T) -> Int?
    ): List<Pair<T, EnrichedRelease>> =
        items.map { item -> item to enrich(titleSelector(item), sizeSelector(item)) }
            .sortedWith(
                compareByDescending<Pair<T, EnrichedRelease>> { it.second.assessment.accepted }
                    .thenByDescending { it.second.assessment.score }
                    .thenByDescending { seedersSelector(it.first) ?: -1 }
            )

    companion object {
        val DEFAULT_DEFINITIONS = listOf(
            QualityDefinition("480P", rank = 1),
            QualityDefinition("720P", rank = 2),
            QualityDefinition("1080P", rank = 3),
            QualityDefinition("2160P", rank = 4)
        )

        val DEFAULT_PROFILE = QualityProfile(
            name = "Balanced HD",
            allowedQualities = setOf("720P", "1080P", "2160P"),
            minimumRank = 2,
            cutoffRank = 3
        )
    }
}
