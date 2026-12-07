package com.al.jmsearcher.tools.database.mysql

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MySqlHistoryTest {

    private fun entry(
        host: String = "10.0.2.2",
        port: Int = 3307,
        database: String = "toolbox_demo",
        user: String = "toolbox",
        useSsl: Boolean = true,
        encryptedPassword: String? = "iv:cipher",
        lastConnectedAt: Long = 1_000L,
    ) = MySqlConnectionHistory(
        host = host,
        port = port,
        database = database,
        user = user,
        useSsl = useSsl,
        encryptedPassword = encryptedPassword,
        lastConnectedAt = lastConnectedAt,
    )

    @Test
    fun `history round trips through json`() {
        val source = listOf(
            entry(),
            entry(
                host = "db.example.com",
                port = 3306,
                database = "orders",
                user = "reader",
                useSsl = false,
                encryptedPassword = null,
                lastConnectedAt = 2_000L,
            ),
        )

        val decoded = decodeHistory(encodeHistory(source))

        assertEquals(source, decoded)
    }

    @Test
    fun `malformed json decodes to empty list`() {
        assertTrue(decodeHistory("not json").isEmpty())
        assertTrue(decodeHistory("[{").isEmpty())
        assertTrue(decodeHistory(null).isEmpty())
        assertTrue(decodeHistory("").isEmpty())
    }

    @Test
    fun `entries missing required fields are skipped`() {
        val raw = """
            [
              {"host": "db.local", "port": 3306, "database": "app", "user": "reader"},
              {"host": "", "port": 3306, "database": "app", "user": "reader"},
              {"host": "db.local", "port": 0, "database": "app", "user": "reader"},
              {"host": "db.local", "port": 3306, "database": "", "user": "reader"},
              {"host": "db.local", "port": 3306, "database": "app", "user": ""}
            ]
        """.trimIndent()

        val decoded = decodeHistory(raw)

        assertEquals(1, decoded.size)
        assertEquals("db.local", decoded.first().host)
        assertTrue(decoded.first().useSsl)
    }

    @Test
    fun `merge replaces same identity and keeps newest first`() {
        val old = entry(lastConnectedAt = 10L)
        val other = entry(database = "other", lastConnectedAt = 20L)
        val updated = entry(host = "10.0.2.2", lastConnectedAt = 30L, encryptedPassword = null)

        val merged = mergeHistory(listOf(old, other), updated, maxEntries = 8)

        assertEquals(2, merged.size)
        assertEquals(updated, merged.first())
        assertEquals(other, merged[1])
    }

    @Test
    fun `merge treats host case as same connection`() {
        val old = entry(host = "DB.Example.com", lastConnectedAt = 10L)
        val updated = entry(host = "db.example.com", lastConnectedAt = 20L)

        val merged = mergeHistory(listOf(old), updated)

        assertEquals(1, merged.size)
        assertEquals("db.example.com", merged.first().host)
    }

    @Test
    fun `merge caps history size`() {
        val current = (1..5).map { index ->
            entry(database = "db$index", lastConnectedAt = index.toLong())
        }
        val newest = entry(database = "new", lastConnectedAt = 100L)

        val merged = mergeHistory(current, newest, maxEntries = 3)

        assertEquals(3, merged.size)
        assertEquals("new", merged.first().database)
        assertEquals("db5", merged[1].database)
        assertEquals("db4", merged[2].database)
    }
}