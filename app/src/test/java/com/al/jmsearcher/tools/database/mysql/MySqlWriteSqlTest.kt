package com.al.jmsearcher.tools.database.mysql

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MySqlWriteSqlTest {

    @Test
    fun `insert uses quoted identifiers and placeholders`() {
        assertEquals(
            "INSERT INTO `users` (`name`, `age`) VALUES (?, ?)",
            buildInsertSql("users", listOf("name", "age")),
        )
    }

    @Test
    fun `update and delete always include key conditions`() {
        assertEquals(
            "UPDATE `users` SET `name` = ?, `age` = ? WHERE `id` = ?",
            buildUpdateSql("users", listOf("name", "age"), listOf("id")),
        )
        assertEquals(
            "DELETE FROM `users` WHERE `id` = ? AND `tenant` = ?",
            buildDeleteSql("users", listOf("id", "tenant")),
        )
    }

    @Test
    fun `select row uses key conditions and a limit`() {
        assertEquals(
            "SELECT `id`, `name` FROM `users` WHERE `id` = ? LIMIT 1",
            buildSelectRowSql("users", listOf("id", "name"), listOf("id")),
        )
    }

    @Test
    fun `identifiers escape backticks`() {
        assertEquals(
            "INSERT INTO `weird``table` (`a``b`) VALUES (?)",
            buildInsertSql("weird`table", listOf("a`b")),
        )
    }

    @Test
    fun `missing keys are rejected`() {
        assertTrue(
            runCatching { buildUpdateSql("users", listOf("name"), emptyList()) }.isFailure,
        )
        assertTrue(
            runCatching { buildDeleteSql("users", emptyList()) }.isFailure,
        )
        assertTrue(
            runCatching { buildInsertSql("users", emptyList()) }.isFailure,
        )
        assertTrue(
            runCatching { buildSelectRowSql("users", listOf("id"), emptyList()) }.isFailure,
        )
    }

    @Test
    fun `type names are normalized for binding`() {
        assertEquals("decimal", normalizeTypeName("decimal(10,2) unsigned"))
        assertEquals("varchar", normalizeTypeName("varchar(64)"))
        assertEquals("datetime", normalizeTypeName("datetime"))
        assertEquals("tinyint", normalizeTypeName("tinyint(1)"))
    }
}