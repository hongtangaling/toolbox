package com.al.jmsearcher.tools.database.mysql

import java.util.Locale

/** SQL 命令行的写入类型。 */
internal enum class SqlWriteKind { Insert, Update, Delete }

/** SQL 命令行的校验结果。 */
internal sealed interface SqlCheck {
    data class Allowed(
        val sql: String,
        val isWrite: Boolean = false,
        val writeKind: SqlWriteKind? = null,
        /** UPDATE / DELETE 没有检测到 WHERE，执行前需要额外确认。 */
        val missingWhere: Boolean = false,
    ) : SqlCheck

    data object Empty : SqlCheck
    data class Rejected(val reason: String) : SqlCheck
}

/** 等待用户确认的 SQL 写语句。 */
internal data class MySqlPendingWrite(
    val sql: String,
    val kind: SqlWriteKind,
    val missingWhere: Boolean,
)

/**
 * 校验用户手写的 SQL。
 *
 * 只读模式只放行 SELECT / SHOW / DESCRIBE / EXPLAIN；写入模式额外放行
 * 单条 INSERT / UPDATE / DELETE。无论哪种模式都会拒绝多语句、DDL、
 * 可执行注释、INTO OUTFILE 和加锁查询。
 *
 * 这不是数据库权限边界，仍应使用最小权限账号。
 */
internal fun checkSql(input: String, allowWrite: Boolean = false): SqlCheck {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return SqlCheck.Empty

    val sanitized = sanitizeSql(trimmed)
    if (sanitized.hasExecutableComment) {
        return SqlCheck.Rejected("不支持 MySQL 可执行注释 /*! ... */，请改用普通注释")
    }

    val text = sanitized.text
    val firstWord = FIRST_WORD.find(text)?.value?.uppercase(Locale.ROOT)
        ?: return SqlCheck.Rejected("没有识别到 SQL 关键字")

    val writeKind = when (firstWord) {
        "INSERT" -> SqlWriteKind.Insert
        "UPDATE" -> SqlWriteKind.Update
        "DELETE" -> SqlWriteKind.Delete
        else -> null
    }

    if (writeKind == null && firstWord !in READ_KEYWORDS) {
        return SqlCheck.Rejected("只支持只读查询与 INSERT / UPDATE / DELETE")
    }
    if (writeKind != null && !allowWrite) {
        return SqlCheck.Rejected("只读查询模式不支持写入；写入语句需要先开启「允许写入」并确认")
    }

    val semicolon = text.indexOf(';')
    if (semicolon >= 0 && text.substring(semicolon + 1).isNotBlank()) {
        return SqlCheck.Rejected("一次只能执行一条 SQL 语句")
    }

    val normalized = text.uppercase(Locale.ROOT).replace(WHITESPACE, " ")
    if (normalized.contains(" INTO OUTFILE") || normalized.contains(" INTO DUMPFILE")) {
        return SqlCheck.Rejected("不允许把查询结果写入服务器文件（INTO OUTFILE / DUMPFILE）")
    }
    if (firstWord != "SHOW" && firstWord != "DESCRIBE" && firstWord != "DESC") {
        when {
            normalized.contains(" FOR UPDATE") || normalized.contains(" FOR SHARE") ->
                return SqlCheck.Rejected("不允许使用加锁查询（FOR UPDATE / FOR SHARE）")

            normalized.contains(" LOCK IN SHARE MODE") ->
                return SqlCheck.Rejected("不允许使用加锁查询（LOCK IN SHARE MODE）")
        }
    }
    if (firstWord == "EXPLAIN" && normalized.contains("EXPLAIN ANALYZE")) {
        return SqlCheck.Rejected("EXPLAIN ANALYZE 会实际执行语句，已拒绝")
    }

    if (writeKind != null) {
        if (normalized.contains("INSERT IGNORE") ||
            normalized.contains("UPDATE IGNORE") ||
            normalized.contains("DELETE IGNORE")
        ) {
            return SqlCheck.Rejected("写入模式不允许使用 IGNORE，避免忽略数据库错误")
        }
        if (normalized.contains("ON DUPLICATE KEY UPDATE")) {
            return SqlCheck.Rejected("写入模式不允许 ON DUPLICATE KEY UPDATE，请先查询再更新")
        }
        // 反引号标识符在关键字分析里被抹掉，但系统库检查必须保留其内容，
        // 否则 `mysql`.`user` 这样的写法会绕过限制。
        val compactIdentifiers = sanitized.identifierText
            .uppercase(Locale.ROOT)
            .filterNot { it.isWhitespace() }
        if (SYSTEM_SCHEMA_PATTERNS.any { compactIdentifiers.contains(it) }) {
            return SqlCheck.Rejected("不允许写入系统库（mysql / information_schema / performance_schema / sys）")
        }
    }

    val missingWhere = if (writeKind == SqlWriteKind.Update || writeKind == SqlWriteKind.Delete) {
        !hasTopLevelWhere(normalized)
    } else {
        false
    }

    // 去掉末尾分号，避免驱动追加 LIMIT 时拼出非法语句。
    val executable = trimmed.trimEnd().removeSuffix(";").trimEnd()
    return SqlCheck.Allowed(
        sql = executable,
        isWrite = writeKind != null,
        writeKind = writeKind,
        missingWhere = missingWhere,
    )
}

/** 兼容旧调用：默认按只读模式校验。 */
internal fun checkReadOnlySql(input: String): SqlCheck = checkSql(input, allowWrite = false)

/**
 * 当前连接的数据库是否是 MySQL 自带的系统库。
 *
 * 直连系统库时，写语句可以不带库名前缀，单靠 SQL 文本检查拦不住；
 * 因此在这类连接上直接禁止开启写入与行级编辑，只保留只读浏览。
 */
internal fun isSystemSchema(database: String): Boolean =
    database.trim().trim('`').lowercase(Locale.ROOT) in SYSTEM_SCHEMAS

private data class SanitizedSql(
    val text: String,
    val hasExecutableComment: Boolean,
    /** 保留普通文本与反引号标识符内容，用于检查系统库限定名。 */
    val identifierText: String,
)

/**
 * 把字符串字面量、反引号标识符和注释替换成空格，只留下可分析的关键字。
 * 这样列名或字符串里的 “update” 不会误触发规则。
 */
private fun sanitizeSql(sql: String): SanitizedSql {
    val output = StringBuilder(sql.length)
    val identifierOutput = StringBuilder(sql.length)
    var index = 0
    var executableComment = false

    while (index < sql.length) {
        val character = sql[index]
        when {
            character == '\'' || character == '"' -> {
                index = skipQuoted(sql, index, character)
                output.append(' ')
                identifierOutput.append(' ')
            }

            character == '`' -> {
                val end = skipQuoted(sql, index, '`')
                val contentEnd = if (end > index + 1 && sql[end - 1] == '`') end - 1 else end
                identifierOutput.append(sql, index + 1, contentEnd)
                identifierOutput.append(' ')
                index = end
                output.append(' ')
            }

            character == '#' -> {
                index = skipToLineEnd(sql, index)
                output.append(' ')
                identifierOutput.append(' ')
            }

            character == '-' && index + 1 < sql.length && sql[index + 1] == '-' &&
                (index + 2 >= sql.length || sql[index + 2].isWhitespace()) -> {
                index = skipToLineEnd(sql, index)
                output.append(' ')
                identifierOutput.append(' ')
            }

            character == '/' && index + 1 < sql.length && sql[index + 1] == '*' -> {
                if (index + 2 < sql.length && sql[index + 2] == '!') {
                    executableComment = true
                }
                index = skipBlockComment(sql, index)
                output.append(' ')
                identifierOutput.append(' ')
            }

            else -> {
                output.append(character)
                identifierOutput.append(character)
                index++
            }
        }
    }

    return SanitizedSql(
        text = output.toString(),
        hasExecutableComment = executableComment,
        identifierText = identifierOutput.toString(),
    )
}

/** 只统计括号外层的 WHERE，子查询里的 WHERE 不能当作更新/删除条件。 */
private fun hasTopLevelWhere(text: String): Boolean {
    var depth = 0
    var index = 0
    while (index < text.length) {
        when (text[index]) {
            '(' -> depth++
            ')' -> if (depth > 0) depth--
            else -> {
                if (depth == 0 && text.regionMatches(index, "WHERE", 0, 5, ignoreCase = true)) {
                    val before = text.getOrNull(index - 1)
                    val after = text.getOrNull(index + 5)
                    if (!before.isSqlWordChar() && !after.isSqlWordChar()) return true
                }
            }
        }
        index++
    }
    return false
}

private fun Char?.isSqlWordChar(): Boolean =
    this != null && (isLetterOrDigit() || this == '_')

private fun skipQuoted(sql: String, start: Int, quote: Char): Int {
    var index = start + 1
    while (index < sql.length) {
        val character = sql[index]
        if (character == '\\' && quote != '`' && index + 1 < sql.length) {
            index += 2
            continue
        }
        if (character == quote) {
            if (index + 1 < sql.length && sql[index + 1] == quote) {
                index += 2
                continue
            }
            return index + 1
        }
        index++
    }
    return sql.length
}

private fun skipToLineEnd(sql: String, start: Int): Int {
    var index = start
    while (index < sql.length && sql[index] != '\n') index++
    return index
}

private fun skipBlockComment(sql: String, start: Int): Int {
    var index = start + 2
    while (index + 1 < sql.length) {
        if (sql[index] == '*' && sql[index + 1] == '/') return index + 2
        index++
    }
    return sql.length
}

private val FIRST_WORD = Regex("[A-Za-z]+")
private val WHITESPACE = Regex("\\s+")
private val READ_KEYWORDS = setOf("SELECT", "SHOW", "DESCRIBE", "DESC", "EXPLAIN")
private val SYSTEM_SCHEMAS = setOf(
    "mysql",
    "information_schema",
    "performance_schema",
    "sys",
)

private val SYSTEM_SCHEMA_PATTERNS = listOf(
    "MYSQL.",
    "INFORMATION_SCHEMA.",
    "PERFORMANCE_SCHEMA.",
    "SYS.",
)