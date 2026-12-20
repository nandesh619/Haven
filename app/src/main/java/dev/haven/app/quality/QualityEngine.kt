package dev.haven.app.quality

data class QualityDefinition(
    val name: String,
    val rank: Int,
    val minimumMiBPerMinute: Double? = null,
    val maximumMiBPerMinute: Double? = null
)

data class QualityProfile(
    val name: String,
    val allowedQualities: Set<String>,
    val minimumRank: Int,
    val cutoffRank: Int
)

data class ReleaseForEvaluation(
    val qualityName: String?,
    val sizeBytes: Long? = null,
    val runtimeMinutes: Int? = null
)

enum class RejectionReason {
    UNKNOWN_QUALITY,
    QUALITY_NOT_ALLOWED,
    BELOW_PROFILE_MINIMUM,
    BELOW_SIZE_LIMIT,
    ABOVE_SIZE_LIMIT
}

data class QualityAssessment(
    val accepted: Boolean,
    val qualityRank: Int?,
    val score: Int,
    val cutoffReached: Boolean,
    val rejectionReasons: List<RejectionReason>
)

/**
 * Evaluates quality eligibility and size constraints separately from parsing.
 * Ranking is deterministic and intentionally explainable.
 */
class QualityEngine(definitions: Collection<QualityDefinition>) {
    private val definitionsByName = definitions.associateBy { normalise(it.name) }

    fun evaluate(release: ReleaseForEvaluation, profile: QualityProfile): QualityAssessment {
        val definition = release.qualityName?.let { definitionsByName[normalise(it)] }
            ?: return rejected(RejectionReason.UNKNOWN_QUALITY)

        val reasons = mutableListOf<RejectionReason>()
        if (normalise(definition.name) !in profile.allowedQualities.map(::normalise).toSet()) {
            reasons += RejectionReason.QUALITY_NOT_ALLOWED
        }
        if (definition.rank < profile.minimumRank) {
            reasons += RejectionReason.BELOW_PROFILE_MINIMUM
        }

        val size = release.sizeBytes
        val runtime = release.runtimeMinutes
        if (size != null && size >= 0 && runtime != null && runtime > 0) {
            val mibPerMinute = size.toDouble() / (1024.0 * 1024.0) / runtime
            if (definition.minimumMiBPerMinute != null &&
                mibPerMinute < definition.minimumMiBPerMinute) {
                reasons += RejectionReason.BELOW_SIZE_LIMIT
            }
            if (definition.maximumMiBPerMinute != null &&
                mibPerMinute > definition.maximumMiBPerMinute) {
                reasons += RejectionReason.ABOVE_SIZE_LIMIT
            }
        }

        val accepted = reasons.isEmpty()
        return QualityAssessment(
            accepted = accepted,
            qualityRank = definition.rank,
            score = if (accepted) definition.rank else 0,
            cutoffReached = accepted && definition.rank >= profile.cutoffRank,
            rejectionReasons = reasons
        )
    }

    private fun rejected(reason: RejectionReason) = QualityAssessment(
        accepted = false,
        qualityRank = null,
        score = 0,
        cutoffReached = false,
        rejectionReasons = listOf(reason)
    )

    private fun normalise(value: String) = value.trim().uppercase()
}
