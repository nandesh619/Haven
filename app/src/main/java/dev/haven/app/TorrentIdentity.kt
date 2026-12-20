package dev.haven.app

/**
 * Pure-Kotlin info-hash identity and deduplication logic for v1, v2 and hybrid torrents.
 * Kept separate from jlibtorrent so it can be unit tested on the JVM.
 */
object TorrentIdentity {
    fun canonicalId(v1: String, v2: String): String =
        if (v1.isNotBlank()) "v1:${v1.trim().lowercase()}" else "v2:${v2.trim().lowercase()}"

    fun matches(
        existingV1: String,
        existingV2: String,
        candidateV1: String,
        candidateV2: String
    ): Boolean {
        val v1Match = existingV1.isNotBlank() && candidateV1.isNotBlank() &&
            existingV1.trim().equals(candidateV1.trim(), ignoreCase = true)
        val v2Match = existingV2.isNotBlank() && candidateV2.isNotBlank() &&
            existingV2.trim().equals(candidateV2.trim(), ignoreCase = true)
        return v1Match || v2Match
    }

    /** Extracts a 40-char SHA-1 (v1) or 64-char SHA-256 (v2) btih/btmh hex hash from a magnet URI, if present. */
    fun extractMagnetHash(magnetUrl: String): String? {
        val btih = Regex("(?i)[?&]xt=urn:btih:([a-f0-9]{40}|[a-z2-7]{32})").find(magnetUrl)
            ?.groupValues?.get(1)?.lowercase()
        if (btih != null) return btih
        return Regex("(?i)[?&]xt=urn:btmh:1220([a-f0-9]{64})").find(magnetUrl)
            ?.groupValues?.get(1)?.lowercase()
    }
}
