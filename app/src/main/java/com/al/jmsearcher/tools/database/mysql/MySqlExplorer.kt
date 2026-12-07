package com.al.jmsearcher.tools.database.mysql

import java.io.InputStream
import java.io.Reader
import java.net.URLEncoder
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.sql.SQLException
import java.sql.Types
import java.util.Properties

/**
 * MySQL / MariaDB 只读访问层。
 *
 * 每次操作新建并关闭连接，不做连接池；所有 SQL 都由应用生成，
 * 用户不能输入任意语句，因此不会执行 INSERT / UPDATE / DELETE。
 */
internal object MySqlExplorer {

    private const val DRIVER_CLASS = "com.mysql.jdbc.Driver"
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val SOCKET_TIMEOUT_MS = 20_000
    private const val QUERY_TIMEOUT_SECONDS = 15
    private const val MAX_TEXT_LENGTH = 200
    private const val BINARY_PREVIEW_BYTES = 64

    @Volatile
    private var driverReady = false

    /** 连接并读取服务器版本、当前数据库与登录账号。 */
    fun test(config: MySqlConnectionConfig): MySqlServerInfo = withConnection(config) { connection ->
        connection.createStatement().use { statement ->
            statement.queryTimeout = QUERY_TIMEOUT_SECONDS
            val version: String
            val database: String
            val user: String
            statement.executeQuery("SELECT VERSION(), DATABASE(), CURRENT_USER()").use { result ->
                if (!result.next()) throw MySqlException("数据库没有返回版本信息")
                version = result.getString(1).orEmpty()
                database = result.getString(2) ?: config.database
                user = result.getString(3).orEmpty()
            }
            val sslCipher = runCatching {
                statement.executeQuery("SHOW SESSION STATUS LIKE 'Ssl_cipher'").use { result ->
                    if (result.next()) result.getString(2).orEmpty() else ""
                }
            }.getOrDefault("")
            MySqlServerInfo(
                version = version,
                database = database,
                user = user,
                usesSsl = sslCipher.isNotBlank(),
            )
        }
    }

    /** 读取当前数据库中的表与视图。 */
    fun listTables(config: MySqlConnectionConfig): List<MySqlTable> =
        withConnection(config) { connection ->
            connection.prepareStatement(LIST_TABLES_SQL).use { statement ->
                statement.queryTimeout = QUERY_TIMEOUT_SECONDS
                statement.setString(1, config.database.trim())
                statement.executeQuery().use { result ->
                    buildList {
                        while (result.next()) {
                            val name = result.getString(1)?.takeIf { it.isNotBlank() } ?: continue
                            val isView = result.getString(3).orEmpty().equals("VIEW", ignoreCase = true)
                            // 视图的 TABLE_ROWS 恒为 0，且 TABLE_COMMENT 在 MySQL 里就是 "VIEW"，都不展示
                            val rows = if (isView) {
                                null
                            } else {
                                result.getLong(2).takeUnless { result.wasNull() }
                            }
                            val comment = result.getString(4)?.trim()
                                ?.takeIf { it.isNotEmpty() && !(isView && it.equals("VIEW", ignoreCase = true)) }
                            add(
                                MySqlTable(
                                    name = name,
                                    estimatedRows = rows,
                                    comment = comment,
                                    isView = isView,
                                ),
                            )
                        }
                    }
                }
            }
        }

    /** 读取表的字段定义（表与视图都适用）。 */
    fun loadSchema(
        config: MySqlConnectionConfig,
        tableName: String,
    ): List<MySqlSchemaColumn> = withConnection(config) { connection ->
        connection.prepareStatement(LOAD_SCHEMA_SQL).use { statement ->
            statement.queryTimeout = QUERY_TIMEOUT_SECONDS
            statement.setString(1, config.database.trim())
            statement.setString(2, tableName)
            statement.executeQuery().use { result ->
                buildList {
                    while (result.next()) {
                        val name = result.getString(1)?.takeIf { it.isNotBlank() } ?: continue
                        add(
                            MySqlSchemaColumn(
                                name = name,
                                typeName = result.getString(2).orEmpty(),
                                nullable = result.getString(3).orEmpty()
                                    .equals("YES", ignoreCase = true),
                                key = result.getString(4).orEmpty(),
                                defaultValue = result.getString(5),
                                extra = result.getString(6)?.trim()?.takeIf { it.isNotEmpty() },
                                comment = result.getString(7)?.trim()?.takeIf { it.isNotEmpty() },
                            ),
                        )
                    }
                }
            }
        }
    }

    /**
     * 读取一页数据。多取一行用来判断是否还有下一页，不依赖 COUNT(*)，
     * 避免在大表上做全表统计。
     */
    fun loadPage(
        config: MySqlConnectionConfig,
        tableName: String,
        offset: Int,
        pageSize: Int,
    ): MySqlPage = withConnection(config) { connection ->
        val safePageSize = pageSize.coerceIn(1, 200)
        val safeOffset = offset.coerceAtLeast(0)
        val sql = "SELECT * FROM ${quoteIdentifier(tableName)} LIMIT ${safePageSize + 1} OFFSET $safeOffset"
        connection.createStatement().use { statement ->
            statement.queryTimeout = QUERY_TIMEOUT_SECONDS
            statement.maxRows = safePageSize + 1
            statement.executeQuery(sql).use { result ->
                val metaData = result.metaData
                val columns = (1..metaData.columnCount).map { index ->
                    MySqlColumn(
                        name = metaData.getColumnLabel(index).orEmpty(),
                        typeName = metaData.getColumnTypeName(index).orEmpty(),
                    )
                }
                val rows = mutableListOf<List<MySqlCell>>()
                while (result.next() && rows.size <= safePageSize) {
                    rows += columns.indices.map { index ->
                        readCell(result, index + 1, metaData.getColumnType(index + 1))
                    }
                }
                val hasMore = rows.size > safePageSize
                MySqlPage(
                    columns = columns,
                    rows = if (hasMore) rows.take(safePageSize) else rows,
                    offset = safeOffset,
                    pageSize = safePageSize,
                    hasMore = hasMore,
                )
            }
        }
    }

    private fun <T> withConnection(config: MySqlConnectionConfig, block: (Connection) -> T): T {
        ensureDriver()
        return try {
            DriverManager.getConnection(buildMySqlUrl(config), connectionProperties(config)).use(block)
        } catch (error: SQLException) {
            throw MySqlException(describeMySqlError(error))
        } catch (error: LinkageError) {
            // 驱动引用了 Android 上不存在的 java.sql 类时，避免直接崩溃
            throw MySqlException("MySQL JDBC 驱动与当前系统不兼容：${error.message ?: "加载失败"}")
        } catch (error: RuntimeException) {
            throw MySqlException(error.message ?: "连接数据库时发生未知错误")
        }
    }

    private fun ensureDriver() {
        if (driverReady) return
        synchronized(this) {
            if (driverReady) return
            try {
                Class.forName(DRIVER_CLASS)
                driverReady = true
            } catch (error: ClassNotFoundException) {
                throw MySqlException("未找到 MySQL JDBC 驱动，无法连接数据库")
            } catch (error: LinkageError) {
                throw MySqlException("MySQL JDBC 驱动与当前系统不兼容：${error.message ?: "加载失败"}")
            }
        }
    }

    private fun connectionProperties(config: MySqlConnectionConfig): Properties = Properties().apply {
        setProperty("user", config.user)
        setProperty("password", config.password)
        setProperty("connectTimeout", CONNECT_TIMEOUT_MS.toString())
        setProperty("socketTimeout", SOCKET_TIMEOUT_MS.toString())
        setProperty("useUnicode", "true")
        setProperty("characterEncoding", "UTF-8")
        setProperty("connectionCollation", "utf8mb4_unicode_ci")
        // MySQL 8 的 caching_sha2_password 在非 SSL 连接下需要取服务器公钥。
        setProperty("allowPublicKeyRetrieval", "true")
        // Connector/J 5.1 用 useSSL + verifyServerCertificate 控制加密。
        // 这里只保证传输加密，不校验证书链，避免自签名证书导致无法连接。
        setProperty("useSSL", config.useSsl.toString())
        setProperty("verifyServerCertificate", "false")
        setProperty("serverTimezone", "Asia/Shanghai")
        setProperty("zeroDateTimeBehavior", "convertToNull")
        // 关闭把 TINYINT(1) 映射成 BIT 的行为，保持数字原样显示。
        setProperty("tinyInt1isBit", "false")
    }

    private fun readCell(result: ResultSet, index: Int, sqlType: Int): MySqlCell = when (sqlType) {
        Types.NULL -> MySqlCell("NULL", isNull = true)
        Types.BLOB -> readBlob(result, index)
        Types.BINARY, Types.VARBINARY, Types.LONGVARBINARY -> readBinary(result, index)
        Types.CLOB, Types.NCLOB, Types.LONGVARCHAR, Types.LONGNVARCHAR -> readLongText(result, index)
        else -> {
            val value = try {
                result.getString(index)
            } catch (error: SQLException) {
                runCatching { result.getObject(index)?.toString() }.getOrNull()
            }
            if (value == null) MySqlCell("NULL", isNull = true) else normalizeText(value)
        }
    }

    private fun readBlob(result: ResultSet, index: Int): MySqlCell {
        val blob = result.getBlob(index) ?: return MySqlCell("NULL", isNull = true)
        return try {
            val length = runCatching { blob.length() }.getOrNull()
            val sizeText = if (length != null) formatByteCount(length) else "未知大小"
            MySqlCell("‹二进制 $sizeText›", isBinary = true)
        } finally {
            runCatching { blob.free() }
        }
    }

    private fun readBinary(result: ResultSet, index: Int): MySqlCell {
        val stream = result.getBinaryStream(index) ?: return MySqlCell("NULL", isNull = true)
        val preview = stream.use { readAtMost(it, BINARY_PREVIEW_BYTES) }
        val sizeText = if (preview.size < BINARY_PREVIEW_BYTES) {
            formatByteCount(preview.size.toLong())
        } else {
            "≥${formatByteCount(BINARY_PREVIEW_BYTES.toLong())}"
        }
        return MySqlCell("‹二进制 $sizeText›", isBinary = true)
    }

    private fun readLongText(result: ResultSet, index: Int): MySqlCell {
        val reader: Reader = result.getCharacterStream(index)
            ?: return MySqlCell("NULL", isNull = true)
        val text = reader.use { readAtMost(it, MAX_TEXT_LENGTH + 1) }
        return normalizeText(text, forcedTruncated = text.length > MAX_TEXT_LENGTH)
    }

    private fun readAtMost(input: InputStream, limit: Int): ByteArray {
        val buffer = ByteArray(minOf(limit, 4096).coerceAtLeast(1))
        val output = java.io.ByteArrayOutputStream(minOf(limit, 4096))
        var remaining = limit
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size, remaining))
            if (read < 0) break
            output.write(buffer, 0, read)
            remaining -= read
        }
        return output.toByteArray()
    }

    private fun readAtMost(input: Reader, limit: Int): String {
        val buffer = CharArray(minOf(limit, 4096).coerceAtLeast(1))
        val output = StringBuilder(minOf(limit, 4096))
        var remaining = limit
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size, remaining))
            if (read < 0) break
            output.append(buffer, 0, read)
            remaining -= read
        }
        return output.toString()
    }

    /** 把换行、制表符和不可见控制字符变成可读的单行预览。 */
    private fun normalizeText(value: String, forcedTruncated: Boolean = false): MySqlCell {
        val builder = StringBuilder(minOf(value.length, MAX_TEXT_LENGTH))
        var truncated = forcedTruncated
        var index = 0
        while (index < value.length) {
            if (builder.length >= MAX_TEXT_LENGTH) {
                truncated = true
                break
            }
            val character = value[index]
            when (character) {
                '\n' -> {
                    builder.append('⏎')
                    index++
                    while (index < value.length && value[index] == '\r') index++
                    continue
                }

                '\r' -> builder.append('⏎')
                '\t' -> builder.append('⇥')
                else -> if (!character.isISOControl()) builder.append(character)
            }
            index++
        }
        return MySqlCell(
            text = if (truncated) "$builder…" else builder.toString(),
            truncated = truncated,
        )
    }

    private fun formatByteCount(bytes: Long): String = when {
        bytes < 1024 -> "$bytes 字节"
        bytes < 1024 * 1024 -> String.format(java.util.Locale.ROOT, "%.1f KB", bytes / 1024.0)
        else -> String.format(java.util.Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
    }
}

/** 生成 JDBC URL；密码放在 Properties 里，不进入 URL 或日志。 */
internal fun buildMySqlUrl(config: MySqlConnectionConfig): String {
    val host = config.host.trim()
    val database = URLEncoder.encode(config.database.trim(), "UTF-8").replace("+", "%20")
    return "jdbc:mysql://$host:${config.port}/$database"
}

/** 用反引号包裹表名，并转义表名里本身的反引号。 */
internal fun quoteIdentifier(name: String): String = "`" + name.replace("`", "``") + "`"

/** 把 SQLException 的常见错误码翻译成可操作的中文提示。 */
internal fun describeMySqlError(error: SQLException): String {
    var current: SQLException? = error
    var last: SQLException = error
    val visited = HashSet<SQLException>()
    while (current != null && visited.add(current)) {
        last = current
        current = current.nextException ?: (current.cause as? SQLException)
    }
    val code = last.errorCode
    val state = last.sqlState.orEmpty()
    val friendly = when {
        code == 1045 -> "账号或密码不正确，或该账号不允许从当前地址登录"
        code == 1044 -> "当前账号没有访问该数据库的权限"
        code == 1049 -> "数据库不存在，请检查库名"
        code == 2003 -> "无法连接数据库，请检查主机、端口和防火墙"
        code == 2013 -> "查询过程中连接断开，可能是网络不稳定或查询超时"
        state == "28000" -> "账号认证失败"
        state.startsWith("08") -> "数据库连接失败"
        else -> last.message?.takeIf { it.isNotBlank() } ?: "数据库操作失败"
    }
    return if (code != 0 && !friendly.contains(code.toString())) "$friendly（错误码 $code）" else friendly
}

private val LIST_TABLES_SQL = """
    SELECT TABLE_NAME, TABLE_ROWS, TABLE_TYPE, TABLE_COMMENT
    FROM information_schema.TABLES
    WHERE TABLE_SCHEMA = ?
    ORDER BY TABLE_NAME
""".trimIndent()

private val LOAD_SCHEMA_SQL = """
    SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_KEY,
           COLUMN_DEFAULT, EXTRA, COLUMN_COMMENT
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ?
    ORDER BY ORDINAL_POSITION
""".trimIndent()