package com.al.jmsearcher.tools.database.mysql

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MySqlSqlGuardTest {

    private fun allowed(sql: String): String {
        val check = checkReadOnlySql(sql)
        assertTrue("应该放行：$sql -> $check", check is SqlCheck.Allowed)
        return (check as SqlCheck.Allowed).sql
    }

    private fun rejected(sql: String, reasonPart: String) {
        val check = checkReadOnlySql(sql)
        assertTrue("应该拒绝：$sql", check is SqlCheck.Rejected)
        assertTrue(
            "拒绝原因应包含「$reasonPart」，实际：$check",
            (check as SqlCheck.Rejected).reason.contains(reasonPart),
        )
    }

    @Test
    fun `select and multi table queries are allowed`() {
        allowed("SELECT * FROM users")
        allowed(
            "SELECT u.name, o.total FROM users u " +
                "JOIN orders o ON o.user_id = u.id WHERE o.total > 10",
        )
        allowed("SELECT COUNT(*) FROM (SELECT * FROM users) t")
    }

    @Test
    fun `show describe and explain are allowed`() {
        allowed("SHOW CREATE TABLE users")
        allowed("DESCRIBE users")
        allowed("DESC users")
        allowed("EXPLAIN SELECT * FROM users")
    }

    @Test
    fun `keywords inside strings and comments do not trigger rejection`() {
        allowed("SELECT 'update delete drop' AS words")
        allowed("SELECT REPLACE(name, 'a', 'b') FROM users")
        allowed("SELECT 1 -- delete from users")
        allowed("/* delete from users */ SELECT 1")
        allowed("SELECT `update` FROM users")
    }

    @Test
    fun `write statements are rejected`() {
        rejected("UPDATE users SET name = 'x'", "只读查询")
        rejected("DELETE FROM users", "只读查询")
        rejected("DROP TABLE users", "只读查询")
        rejected("INSERT INTO users(name) VALUES ('x')", "只读查询")
        rejected("WITH t AS (SELECT 1) UPDATE users SET name = 'x'", "只读查询")
    }

    @Test
    fun `multiple statements are rejected`() {
        rejected("SELECT 1; DELETE FROM users", "只能执行一条")
        rejected("SELECT 1;SELECT 2", "只能执行一条")
    }

    @Test
    fun `file output and locking queries are rejected`() {
        rejected("SELECT * FROM users INTO OUTFILE '/tmp/users.txt'", "OUTFILE")
        rejected("SELECT * FROM users INTO DUMPFILE '/tmp/users.bin'", "DUMPFILE")
        rejected("SELECT * FROM users FOR UPDATE", "加锁查询")
        rejected("SELECT * FROM users FOR SHARE", "加锁查询")
        rejected("SELECT * FROM users LOCK IN SHARE MODE", "加锁查询")
    }

    @Test
    fun `executable comments and explain analyze are rejected`() {
        rejected("/*!50000 UPDATE users SET name = 'x' */", "可执行注释")
        rejected("SELECT 1 /*!50000 UNION SELECT password FROM users */", "可执行注释")
        rejected("EXPLAIN ANALYZE SELECT * FROM users", "EXPLAIN ANALYZE")
    }

    @Test
    fun `empty input returns Empty`() {
        assertEquals(SqlCheck.Empty, checkReadOnlySql(""))
        assertEquals(SqlCheck.Empty, checkReadOnlySql("   \n\t "))
    }

    @Test
    fun `trailing semicolon is stripped`() {
        assertEquals("SELECT 1", allowed("SELECT 1;"))
        assertEquals("SELECT 1", allowed("  SELECT 1 ;  "))
    }

    private fun allowedWrite(sql: String): SqlCheck.Allowed {
        val check = checkSql(sql, allowWrite = true)
        assertTrue("应该放行：$sql -> $check", check is SqlCheck.Allowed)
        return check as SqlCheck.Allowed
    }

    private fun rejectedWrite(sql: String, reasonPart: String) {
        val check = checkSql(sql, allowWrite = true)
        assertTrue("应该拒绝：$sql -> $check", check is SqlCheck.Rejected)
        assertTrue(
            "拒绝原因应包含「$reasonPart」，实际：$check",
            (check as SqlCheck.Rejected).reason.contains(reasonPart),
        )
    }

    @Test
    fun `write statements need explicit write mode`() {
        rejected("INSERT INTO users(name) VALUES ('x')", "允许写入")
        rejected("UPDATE users SET name = 'x' WHERE id = 1", "允许写入")
        rejected("DELETE FROM users WHERE id = 1", "允许写入")
    }

    @Test
    fun `single write statements are allowed in write mode`() {
        val insert = allowedWrite("INSERT INTO users (name) VALUES ('x')")
        assertEquals(SqlWriteKind.Insert, insert.writeKind)
        assertTrue(insert.isWrite)

        val update = allowedWrite("UPDATE users SET name = 'x' WHERE id = 1")
        assertEquals(SqlWriteKind.Update, update.writeKind)
        assertTrue(update.isWrite)
        assertTrue(!update.missingWhere)

        val delete = allowedWrite("DELETE FROM users WHERE id = 1")
        assertEquals(SqlWriteKind.Delete, delete.writeKind)
        assertTrue(delete.isWrite)
        assertTrue(!delete.missingWhere)
    }

    @Test
    fun `missing where is flagged only at the top level`() {
        assertTrue(allowedWrite("UPDATE users SET name = 'x'").missingWhere)
        assertTrue(allowedWrite("DELETE FROM users").missingWhere)

        // 子查询里的 WHERE 不能当作外层更新条件。
        assertTrue(
            allowedWrite("UPDATE users SET name = (SELECT name FROM other WHERE id = 1)")
                .missingWhere,
        )
        assertTrue(!allowedWrite("UPDATE users SET name='x' WHERE id IN (SELECT id FROM other)").missingWhere)
        assertTrue(!allowedWrite("DELETE FROM users WHERE id IN (SELECT id FROM other)").missingWhere)
    }

    @Test
    fun `unsafe write variants are rejected`() {
        rejectedWrite("INSERT IGNORE INTO users(name) VALUES ('x')", "IGNORE")
        rejectedWrite("UPDATE IGNORE users SET name='x' WHERE id=1", "IGNORE")
        rejectedWrite("DELETE IGNORE FROM users WHERE id=1", "IGNORE")
        rejectedWrite(
            "INSERT INTO users(name) VALUES ('x') ON DUPLICATE KEY UPDATE name='y'",
            "ON DUPLICATE",
        )
        rejectedWrite("DROP TABLE users", "只读查询")
        rejectedWrite("ALTER TABLE users ADD COLUMN x INT", "只读查询")
        rejectedWrite("TRUNCATE TABLE users", "只读查询")
        rejectedWrite("UPDATE users SET name='x' WHERE id=1; DELETE FROM users", "只能执行一条")
        rejectedWrite("UPDATE users SET name='x' WHERE id=1 FOR UPDATE", "加锁查询")
        rejectedWrite(
            "UPDATE users SET name='x' WHERE id=1 INTO OUTFILE '/tmp/x'",
            "OUTFILE",
        )
        rejectedWrite(
            "UPDATE users SET name='x' WHERE id=1 /*!50000 OR 1=1 */",
            "可执行注释",
        )
    }

    @Test
    fun `system schemas are rejected even with backticks`() {
        rejectedWrite("UPDATE mysql.user SET host='%' WHERE user='root'", "系统库")
        rejectedWrite("DELETE FROM information_schema.tables WHERE 1=1", "系统库")
        rejectedWrite("UPDATE `mysql`.`user` SET host='%' WHERE user='root'", "系统库")
        rejectedWrite("UPDATE mysql . user SET host='%' WHERE user='root'", "系统库")
    }

    @Test
    fun `system schema detection covers aliases case and backticks`() {
        assertTrue(isSystemSchema("mysql"))
        assertTrue(isSystemSchema("MySQL"))
        assertTrue(isSystemSchema("`mysql`"))
        assertTrue(isSystemSchema("information_schema"))
        assertTrue(isSystemSchema("performance_schema"))
        assertTrue(isSystemSchema("sys"))
        assertTrue(!isSystemSchema("toolbox_demo"))
        assertTrue(!isSystemSchema("syslog"))
    }

    @Test
    fun `backticked identifiers do not break write analysis`() {
        val update = allowedWrite("UPDATE `users` SET `name` = 'x' WHERE `id` = 1")
        assertEquals(SqlWriteKind.Update, update.writeKind)
        assertTrue(!update.missingWhere)

        val allowed = allowedWrite(
            "UPDATE users SET note = 'ON DUPLICATE KEY UPDATE' WHERE id = 1",
        )
        assertEquals(SqlWriteKind.Update, allowed.writeKind)
    }
}