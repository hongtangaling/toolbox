package com.al.jmsearcher.tools.database.mysql

import java.math.BigDecimal
import java.sql.Date
import java.sql.PreparedStatement
import java.sql.Timestamp

/** 生成参数化的 INSERT，列名来自数据库元数据，不是用户输入。 */
internal fun buildInsertSql(tableName: String, columns: List<String>): String {
    require(columns.isNotEmpty()) { "没有可写入的字段" }
    val columnList = columns.joinToString(", ") { quoteIdentifier(it) }
    val placeholders = columns.joinToString(", ") { "?" }
    return "INSERT INTO ${quoteIdentifier(tableName)} ($columnList) VALUES ($placeholders)"
}

/** 生成按主键定位的 UPDATE。 */
internal fun buildUpdateSql(
    tableName: String,
    assignments: List<String>,
    keyColumns: List<String>,
): String {
    require(assignments.isNotEmpty()) { "没有要修改的字段" }
    require(keyColumns.isNotEmpty()) { "缺少主键条件，拒绝更新" }
    val setClause = assignments.joinToString(", ") { "${quoteIdentifier(it)} = ?" }
    val whereClause = keyColumns.joinToString(" AND ") { "${quoteIdentifier(it)} = ?" }
    return "UPDATE ${quoteIdentifier(tableName)} SET $setClause WHERE $whereClause"
}

/** 生成按主键定位的 DELETE。 */
internal fun buildDeleteSql(tableName: String, keyColumns: List<String>): String {
    require(keyColumns.isNotEmpty()) { "缺少主键条件，拒绝删除" }
    val whereClause = keyColumns.joinToString(" AND ") { "${quoteIdentifier(it)} = ?" }
    return "DELETE FROM ${quoteIdentifier(tableName)} WHERE $whereClause"
}

/** 生成读取单行完整值的 SELECT。 */
internal fun buildSelectRowSql(
    tableName: String,
    columns: List<String>,
    keyColumns: List<String>,
): String {
    require(columns.isNotEmpty()) { "没有可读取的字段" }
    require(keyColumns.isNotEmpty()) { "缺少主键条件" }
    val selectList = columns.joinToString(", ") { quoteIdentifier(it) }
    val whereClause = keyColumns.joinToString(" AND ") { "${quoteIdentifier(it)} = ?" }
    return "SELECT $selectList FROM ${quoteIdentifier(tableName)} WHERE $whereClause LIMIT 1"
}

/**
 * 按数据库类型绑定参数。
 *
 * 数字和日期先在客户端校验并转换成对应 JDBC 类型；日期时间最后仍以字符串
 * 发送，避免 JVM 与服务器时区不同导致时间偏移。
 */
internal fun setMySqlParameter(
    statement: PreparedStatement,
    index: Int,
    columnName: String,
    value: MySqlWriteValue,
) {
    val text = value.text
    if (text == null) {
        statement.setObject(index, null)
        return
    }
    val baseType = normalizeTypeName(value.typeName)
    if (baseType in WRITE_BINARY_TYPES) {
        throw MySqlException("字段 $columnName 是二进制类型，表单不支持写入")
    }
    when (baseType) {
        in INTEGER_TYPES -> {
            val number = text.trim().toLongOrNull()
                ?: throw MySqlException("字段 $columnName 需要整数，当前值「$text」无效")
            statement.setLong(index, number)
        }

        "decimal", "numeric" -> {
            val number = runCatching { BigDecimal(text.trim()) }.getOrNull()
                ?: throw MySqlException("字段 $columnName 需要数字，当前值「$text」无效")
            statement.setBigDecimal(index, number)
        }

        "float", "double", "real" -> {
            val number = text.trim().toDoubleOrNull()
                ?: throw MySqlException("字段 $columnName 需要数字，当前值「$text」无效")
            statement.setDouble(index, number)
        }

        "date" -> {
            runCatching { Date.valueOf(text.trim()) }
                .getOrElse {
                    throw MySqlException("字段 $columnName 需要日期，格式为 yyyy-MM-dd")
                }
            statement.setString(index, text.trim())
        }

        "datetime", "timestamp" -> {
            runCatching { Timestamp.valueOf(text.trim()) }
                .getOrElse {
                    throw MySqlException("字段 $columnName 需要时间，格式为 yyyy-MM-dd HH:mm:ss")
                }
            statement.setString(index, text.trim())
        }

        // TIME 允许负数或超过 24 小时，交给 MySQL 自己校验。
        else -> statement.setString(index, text)
    }
}

/** 把 `decimal(10,2) unsigned` 之类归一化为 `decimal`。 */
internal fun normalizeTypeName(typeName: String): String =
    typeName.substringBefore('(').substringBefore(' ').lowercase()

private val INTEGER_TYPES = setOf(
    "tinyint",
    "smallint",
    "mediumint",
    "int",
    "integer",
    "bigint",
    "year",
)

private val WRITE_BINARY_TYPES = setOf(
    "binary",
    "varbinary",
    "tinyblob",
    "blob",
    "mediumblob",
    "longblob",
    "bit",
    "geometry",
    "point",
    "linestring",
    "polygon",
    "multipoint",
    "multilinestring",
    "multipolygon",
    "geometrycollection",
)