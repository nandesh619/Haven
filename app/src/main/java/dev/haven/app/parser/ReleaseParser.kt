package dev.haven.app.parser

enum class ReleaseKind { MOVIE, EPISODE, SEASON, UNKNOWN }

data class ParsedRelease(
    val original: String,
    val title: String,
    val kind: ReleaseKind,
    val year: Int? = null,
    val season: Int? = null,
    val episodes: List<Int> = emptyList(),
    val quality: String? = null,
    val source: String? = null,
    val codec: String? = null,
    val releaseGroup: String? = null
)

/** Deterministic first-pass parser for common scene-style release names. */
class ReleaseParser {
    private val episodePattern = Regex("""(?i)S(\d{1,2})E(\d{1,3}(?:E\d{1,3})*)""")
    private val seasonPattern = Regex("""(?i)S(\d{1,2})(?![A-Za-z0-9])""")
    private val yearPattern = Regex("""\b(19\d{2}|20\d{2})\b""")
    private val qualityPattern = Regex("""(?i)(4320p|2160p|1080p|720p|576p|480p)""")
    private val sourcePattern = Regex("""(?i)(BluRay|Blu-Ray|BDRip|WEB-DL|WEBRip|HDTV|DVDRip|DVD|Remux)""")
    private val codecPattern = Regex("""(?i)(x265|x264|H\.265|H\.264|HEVC|AV1|XviD)""")
    private val groupPattern = Regex("""-([A-Za-z0-9][A-Za-z0-9._-]*)$""")

    fun parse(input: String): ParsedRelease {
        val original = input.trim()
        if (original.isEmpty()) return ParsedRelease(input, "", ReleaseKind.UNKNOWN)
        val withoutExtension = original.replace(
            Regex("""(?i)\.(mkv|mp4|avi|mov|wmv|m4v|ts|m2ts)$"""), ""
        )
        val hasMetadataMarker = listOf(
            episodePattern, seasonPattern, yearPattern, qualityPattern, sourcePattern, codecPattern
        ).any { it.containsMatchIn(withoutExtension) }
        // Match only the final hyphen-delimited suffix. Regex.find() can otherwise
        // start at the hyphen inside WEB-DL and swallow the remaining metadata.
        val finalHyphen = withoutExtension.lastIndexOf('-')
        val candidateGroupMatch = if (hasMetadataMarker && finalHyphen > 0) {
            groupPattern.matchAt(withoutExtension, finalHyphen)
        } else null
        val candidateGroup = candidateGroupMatch?.groupValues?.get(1)
        val prefixBeforeGroup = candidateGroupMatch?.let { withoutExtension.substring(0, it.range.first) }.orEmpty()
        val isCompoundSourceSuffix =
            (candidateGroup?.equals("DL", ignoreCase = true) == true && prefixBeforeGroup.endsWith("WEB", ignoreCase = true)) ||
            (candidateGroup?.equals("Ray", ignoreCase = true) == true && prefixBeforeGroup.endsWith("Blu", ignoreCase = true))
        val groupMatch = candidateGroupMatch.takeUnless { isCompoundSourceSuffix }
        val group = groupMatch?.groupValues?.get(1)
        val body = if (groupMatch != null) withoutExtension.substring(0, groupMatch.range.first) else withoutExtension

        val episode = episodePattern.find(body)
        val season = seasonPattern.find(body)
        val year = yearPattern.find(body)
        val kind: ReleaseKind
        val titleEnd: Int
        var seasonNumber: Int? = null
        var episodes: List<Int> = emptyList()
        var releaseYear: Int? = null

        when {
            episode != null -> {
                kind = ReleaseKind.EPISODE
                titleEnd = episode.range.first
                seasonNumber = episode.groupValues[1].toIntOrNull()
                episodes = episode.groupValues[2].split('E').mapNotNull { it.toIntOrNull() }
            }
            season != null -> {
                kind = ReleaseKind.SEASON
                titleEnd = season.range.first
                seasonNumber = season.groupValues[1].toIntOrNull()
            }
            year != null -> {
                kind = ReleaseKind.MOVIE
                titleEnd = year.range.first
                releaseYear = year.groupValues[1].toIntOrNull()
            }
            else -> {
                kind = ReleaseKind.UNKNOWN
                titleEnd = firstTechnicalToken(body) ?: body.length
            }
        }

        return ParsedRelease(
            original = original,
            title = normaliseTitle(body.substring(0, titleEnd)),
            kind = kind,
            year = releaseYear,
            season = seasonNumber,
            episodes = episodes,
            quality = qualityPattern.find(body)?.value?.uppercase(),
            source = sourcePattern.find(body)?.value?.uppercase(),
            codec = codecPattern.find(body)?.value?.uppercase(),
            releaseGroup = group
        )
    }

    private fun firstTechnicalToken(value: String): Int? =
        listOf(qualityPattern, sourcePattern, codecPattern)
            .mapNotNull { it.find(value)?.range?.first }.minOrNull()

    private fun normaliseTitle(value: String): String =
        value.replace(Regex("""[._]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
}
