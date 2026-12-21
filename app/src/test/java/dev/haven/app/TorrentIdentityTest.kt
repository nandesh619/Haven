package dev.haven.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentIdentityTest {
    @Test fun canonicalIdPrefersV1AndNormalizesCase() {
        assertEquals("v1:abc123", TorrentIdentity.canonicalId(" ABC123 ", "def456"))
        assertEquals("v2:def456", TorrentIdentity.canonicalId("", " DEF456 "))
    }

    @Test fun matchesV1V2AndHybridTorrents() {
        assertTrue(TorrentIdentity.matches("aaa", "", "AAA", ""))
        assertTrue(TorrentIdentity.matches("", "bbb", "", "BBB"))
        assertTrue(TorrentIdentity.matches("aaa", "bbb", "ccc", "bbb"))
        assertFalse(TorrentIdentity.matches("aaa", "bbb", "ccc", "ddd"))
        assertFalse(TorrentIdentity.matches("", "", "", ""))
    }

    @Test fun extractsBtihAndBtmhMagnetHashes() {
        val v1Hex = "0123456789abcdef0123456789abcdef01234567"
        assertEquals(v1Hex, TorrentIdentity.extractMagnetHash("magnet:?xt=urn:btih:${v1Hex.uppercase()}&dn=Test"))
        val v1Base32 = "MFRGGZDFMZTWQ2LKNNWG23TPOBYXE43U"
        assertEquals(v1Base32.lowercase(), TorrentIdentity.extractMagnetHash("magnet:?xt=urn:btih:$v1Base32"))
        val v2Hex = "0123456789abcdef".repeat(4)
        assertEquals(v2Hex, TorrentIdentity.extractMagnetHash("magnet:?xt=urn:btmh:1220$v2Hex&dn=Hybrid"))
        assertNull(TorrentIdentity.extractMagnetHash("https://example.org/file.torrent"))
    }
}
