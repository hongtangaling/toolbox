package com.al.jmsearcher.tools.database.mysql

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.sql.SQLException

class MySqlBrowserTest {

    @Test
    fun `url contains host port and database but not password`() {
        val config = MySqlConnectionConfig(
            host = " 10.0.2.2 ",
            port = 3307,
            database = "toolbox_demo",
            user = "toolbox",
            password = "Secret#2026",
            useSsl = true,
        )

        val url = buildMySqlUrl(config)

        assertEquals("jdbc:mysql://10.0.2.2:3307/toolbox_demo", url)
        assertFalse(url.contains("Secret"))
    }

    @Test
    fun `url encodes spaces and slashes in database name`() {
        val url = buildMySqlUrl(
            MySqlConnectionConfig(
                host = "db.example.com",
                port = 3306,
                database = "my db/测试",
                user = "reader",
                password = "",
                useSsl = false,
            ),
        )

        assertEquals("jdbc:mysql://db.example.com:3306/my%20db%2F%E6%B5%8B%E8%AF%95", url)
        assertFalse(url.contains(' '))
        assertFalse(url.contains("?"))
        assertFalse(url.contains("#"))
    }

    @Test
    fun `identifier is wrapped and backticks are escaped`() {
        assertEquals("`users`", quoteIdentifier("users"))
        assertEquals("`we``ird`", quoteIdentifier("we`ird"))
        assertEquals("`订单`", quoteIdentifier("订单"))
    }

    @Test
    fun `error descriptions map common mysql codes`() {
        val wrongPassword = describeMySqlError(SQLException("Access denied", "28000", 1045))
        assertTrue(wrongPassword.contains("账号或密码"))
        assertTrue(wrongPassword.contains("1045"))

        val missingDatabase = describeMySqlError(SQLException("Unknown database", "42000", 1049))
        assertTrue(missingDatabase.contains("数据库不存在"))

        val refused = describeMySqlError(SQLException("Communications link failure", "08S01", 2003))
        assertTrue(refused.contains("无法连接"))
    }

    @Test
    fun `unknown error falls back to driver message`() {
        val message = describeMySqlError(SQLException("Something odd happened"))
        assertEquals("Something odd happened", message)
    }
}