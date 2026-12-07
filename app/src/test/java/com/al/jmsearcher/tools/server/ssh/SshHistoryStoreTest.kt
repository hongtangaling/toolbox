package com.al.jmsearcher.tools.server.ssh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SshHistoryStoreTest {

    @Test
    fun `history json round trips encrypted fields`() {
        val entries = listOf(
            SshConnectionHistory(
                host = "Example.COM",
                port = 22,
                user = "Deploy",
                authMode = SshAuthMode.PrivateKey,
                privateKeyName = "id_ed25519",
                encryptedPrivateKey = "iv:cipher",
                encryptedKeyPassphrase = "iv2:cipher2",
                lastConnectedAt = 123L,
            ),
            SshConnectionHistory(
                host = "10.0.0.2",
                port = 2222,
                user = "tester",
                authMode = SshAuthMode.Password,
                encryptedPassword = "iv3:cipher3",
                lastConnectedAt = 456L,
            ),
        )

        assertEquals(entries, decodeSshHistory(encodeSshHistory(entries)))
        assertTrue(entries.first().hasSavedSecret)
        assertFalse(
            SshConnectionHistory("h", 22, "u", SshAuthMode.Password).hasSavedSecret,
        )
    }

    @Test
    fun `history decode skips invalid entries and defaults auth mode`() {
        assertEquals(emptyList<SshConnectionHistory>(), decodeSshHistory("not-json"))
        assertEquals(emptyList<SshConnectionHistory>(), decodeSshHistory(null))

        val decoded = decodeSshHistory(
            """[
                {"host":"","port":22,"user":"u"},
                {"host":"h","port":0,"user":"u"},
                {"host":"h","port":22,"user":""},
                {"host":"keep.example","port":22,"user":"u","authMode":"unknown","lastConnectedAt":9}
            ]""",
        )

        assertEquals(1, decoded.size)
        assertEquals("keep.example", decoded.first().host)
        assertEquals(SshAuthMode.Password, decoded.first().authMode)
        assertEquals(9L, decoded.first().lastConnectedAt)
    }

    @Test
    fun `merge deduplicates by host port and user`() {
        val older = SshConnectionHistory(
            host = "Example.COM",
            port = 22,
            user = "deploy",
            authMode = SshAuthMode.Password,
            lastConnectedAt = 10L,
        )
        val newer = older.copy(
            host = "example.com",
            authMode = SshAuthMode.PrivateKey,
            lastConnectedAt = 20L,
        )
        val other = SshConnectionHistory(
            host = "example.com",
            port = 22,
            user = "other",
            authMode = SshAuthMode.Password,
            lastConnectedAt = 15L,
        )

        val merged = mergeSshHistory(listOf(older, other), newer)

        assertEquals(2, merged.size)
        assertEquals(newer, merged.first())
        assertEquals(other, merged.last())
    }

    @Test
    fun `merge keeps newest entries up to limit`() {
        val entries = (1..10).map { index ->
            SshConnectionHistory(
                host = "host$index",
                port = 22,
                user = "u",
                authMode = SshAuthMode.Password,
                lastConnectedAt = index.toLong(),
            )
        }

        val merged = mergeSshHistory(entries.dropLast(1), entries.last(), maxEntries = 3)

        assertEquals(3, merged.size)
        assertEquals(listOf("host10", "host9", "host8"), merged.map { it.host })
    }
}