package com.al.jmsearcher.tools.database.mysql

import java.io.InputStream
import java.io.Reader
import java.net.URLEncoder
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import java.sql.Statement
import java.sql.Types
import java.util.Properties

/** SQL 命令行单次最多返回的行数，避免把大结果全部读进内存。 */
internal const val MY_SQL_QUERY_ROW_LIMIT = 500

/** 所有查询的服务器端超时时间（秒）。 */
internal const val MY_SQL_QUERY_TIMEOUT_SECONDS = 15

/** 表单编辑时允许载入的单个字段最大字符数。 */
internal const val MY_SQL_MAX_EDIT_TEXT_LENGTH = 100_000

/** 主键值最大长度；超过时不允许在表格里直接编辑该行。 */
internal const val MY_SQL_MAX_KEY_LENGTH = 512

/**
 * MySQL / MariaDB 访问层。
 *
 * 每次操作新建并关闭连接，不做连接池；表浏览的 SQL 由应用生成。
 * SQL 命令行默认只读，只有调用方显式开启写入并通过 SQL 校验后才会执行
 * 单条 INSERT / UPDATE / DELETE；写操作统一放在显式事务里，出错回滚。
 * 行级编辑只针对有主键的普通表，使用参数化 SQL 并按完整主键定位。
 */
internal object MySqlExplorer {

    private const val DRIVER_CLASS = "com.mysql.jdbc.Driver"
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val SOCKET_TIMEOUT_MS = 20_000
    private const val MAX_TEXT_LENGTH = 200
    private const val BINARY_PREVIEW_BYTES = 64

    @Volatile
    private var driverReady = false

    /** 连接并读取服务器版本、当前数据库与登录账号。 */
    fun test(config: MySqlConnectionConfig): MySqlServerInfo = withConnection(config) { connection ->
        connection.createStatement().use { statement ->
            statement.queryTimeout = MY_SQL_QUERY_TIMEOUT_SECONDS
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
                statement.queryTimeout = MY_SQL_QUERY_TIMEOUT_SECONDS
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
                                // MySQL 8.0.11 的 information_schema 有缺陷：当存在引用该表的视图时，
                                // TABLE_COMMENT 会误返回 ER_WRONG_OBJECT 的错误文本，这里过滤掉。
                                ?.takeUnless { WRONG_OBJECT_COMMENT.matches(it) }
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
            statement.queryTimeout = MY_SQL_QUERY_TIMEOUT_SECONDS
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
     * 执行 SQL 命令行中的只读查询。
     *
     * 使用流式读取，最多保留 [maxRows] 行；调用方可以通过 [onStatement]
     * 拿到 Statement 并在需要时调用 `cancel()` 中止查询。
     */
    fun runReadOnlyQuery(
        config: MySqlConnectionConfig,
        sql: String,
        maxRows: Int = MY_SQL_QUERY_ROW_LIMIT,
        timeoutSeconds: Int = MY_SQL_QUERY_TIMEOUT_SECONDS,
        onStatement: (Statement) -> Unit = {},
    ): MySqlQueryResult = withConnection(config) { connection ->
        // 额外的兜底：支持该设置的驱动/服务器会拒绝在当前会话里写入。
        runCatching { connection.isReadOnly = true }
        connection.createStatement().use { statement ->
            onStatement(statement)
            statement.queryTimeout = timeoutSeconds
            // Connector/J 5.1 的特殊值：逐行流式读取，避免一次性缓冲大结果。
            statement.fetchSize = Int.MIN_VALUE
            statement.maxRows = maxRows + 1
            val startedAt = System.currentTimeMillis()
            val hasResultSet = statement.execute(sql)
            if (!hasResultSet) {
                throw MySqlException("只支持返回结果集的只读查询")
            }
            val result = statement.resultSet
                ?: throw MySqlException("查询没有返回结果集")
            result.use {
                val metaData = it.metaData
                val columns = (1..metaData.columnCount).map { index ->
                    MySqlColumn(
                        name = metaData.getColumnLabel(index).orEmpty(),
                        typeName = metaData.getColumnTypeName(index).orEmpty(),
                        sourceTable = metaData.getTableName(index)
                            ?.trim()
                            ?.takeIf { table -> table.isNotEmpty() },
                    )
                }
                val rows = mutableListOf<List<MySqlCell>>()
                while (it.next() && rows.size <= maxRows) {
                    rows += columns.indices.map { index ->
                        readCell(it, index + 1, metaData.getColumnType(index + 1))
                    }
                }
                val truncated = rows.size > maxRows
                MySqlQueryResult(
                    columns = columns,
                    rows = if (truncated) rows.take(maxRows) else rows,
                    truncated = truncated,
                    elapsedMs = System.currentTimeMillis() - startedAt,
                )
            }
        }
    }

    /**
     * 执行 SQL 命令行中的写入语句。
     *
     * 只接受调用方已经过校验的单条 INSERT / UPDATE / DELETE。连接使用显式事务，
     * 并开启 MySQL 的 `sql_safe_updates`，没有索引条件的 UPDATE / DELETE 会被
     * 服务器拒绝；出现异常时回滚。
     */
    fun executeWriteQuery(
        config: MySqlConnectionConfig,
        sql: String,
        timeoutSeconds: Int = MY_SQL_QUERY_TIMEOUT_SECONDS,
        onStatement: (Statement) -> Unit = {},
    ): MySqlWriteResult = withWriteConnection(config) { connection ->
        connection.createStatement().use { statement ->
            onStatement(statement)
            statement.queryTimeout = timeoutSeconds
            val startedAt = System.currentTimeMillis()
            val affected = statement.executeUpdate(sql, Statement.RETURN_GENERATED_KEYS)
            MySqlWriteResult(
                affectedRows = affected,
                generatedKeys = readGeneratedKeys(statement),
                elapsedMs = System.currentTimeMillis() - startedAt,
            )
        }
    }

    /** 插入一行；列名与值一一对应，全部使用参数绑定。 */
    fun insertRow(
        config: MySqlConnectionConfig,
        tableName: String,
        columns: List<String>,
        values: List<MySqlWriteValue>,
    ): MySqlWriteResult {
        if (columns.size != values.size) throw MySqlException("插入字段与值数量不一致")
        val sql = buildInsertSql(tableName, columns)
        return withWriteConnection(config) { connection ->
            connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS).use { statement ->
                statement.queryTimeout = MY_SQL_QUERY_TIMEOUT_SECONDS
                values.forEachIndexed { index, value ->
                    setMySqlParameter(statement, index + 1, columns[index], value)
                }
                val startedAt = System.currentTimeMillis()
                val affected = statement.executeUpdate()
                MySqlWriteResult(
                    affectedRows = affected,
                    generatedKeys = readGeneratedKeys(statement),
                    elapsedMs = System.currentTimeMillis() - startedAt,
                )
            }
        }
    }

    /** 按主键更新一行；必须恰好影响 1 行，否则回滚。 */
    fun updateRow(
        config: MySqlConnectionConfig,
        tableName: String,
        assignments: List<MySqlWriteValue>,
        columns: List<String>,
        keys: List<MySqlRowKey>,
    ): MySqlWriteResult {
        if (assignments.size != columns.size) throw MySqlException("更新字段与值数量不一致")
        val sql = buildUpdateSql(tableName, columns, keys.map { it.column })
        return withWriteConnection(config) { connection ->
            connection.prepareStatement(sql).use { statement ->
                statement.queryTimeout = MY_SQL_QUERY_TIMEOUT_SECONDS
                var index = 1
                assignments.forEach { value ->
                    setMySqlParameter(statement, index, columns[index - 1], value)
                    index++
                }
                keys.forEach { key ->
                    setMySqlParameter(
                        statement,
                        index,
                        key.column,
                        MySqlWriteValue(key.value, key.typeName),
                    )
                    index++
                }
                val startedAt = System.currentTimeMillis()
                val affected = statement.executeUpdate()
                if (affected != 1) {
                    throw MySqlException("更新未生效：影响行数为 $affected，目标行可能已被修改或删除")
                }
                MySqlWriteResult(
                    affectedRows = affected,
                    elapsedMs = System.currentTimeMillis() - startedAt,
                )
            }
        }
    }

    /** 按主键删除一行；必须恰好影响 1 行，否则回滚。 */
    fun deleteRow(
        config: MySqlConnectionConfig,
        tableName: String,
        keys: List<MySqlRowKey>,
    ): MySqlWriteResult {
        val sql = buildDeleteSql(tableName, keys.map { it.column })
        return withWriteConnection(config) { connection ->
            connection.prepareStatement(sql).use { statement ->
                statement.queryTimeout = MY_SQL_QUERY_TIMEOUT_SECONDS
                keys.forEachIndexed { index, key ->
                    setMySqlParameter(
                        statement,
                        index + 1,
                        key.column,
                        MySqlWriteValue(key.value, key.typeName),
                    )
                }
                val startedAt = System.currentTimeMillis()
                val affected = statement.executeUpdate()
                if (affected != 1) {
                    throw MySqlException("删除未生效：影响行数为 $affected，目标行可能已被删除")
                }
                MySqlWriteResult(
                    affectedRows = affected,
                    elapsedMs = System.currentTimeMillis() - startedAt,
                )
            }
        }
    }

    /**
     * 读取一行中被允许编辑字段的完整值；界面上的单元格预览可能被截断，
     * 不能拿预览值回写数据库。
     */
    fun loadRowValues(
        config: MySqlConnectionConfig,
        tableName: String,
        columns: List<MySqlSchemaColumn>,
        keys: List<MySqlRowKey>,
    ): Map<String, String?> {
        if (columns.isEmpty()) return emptyMap()
        val sql = buildSelectRowSql(tableName, columns.map { it.name }, keys.map { it.column })
        return withConnection(config) { connection ->
            connection.prepareStatement(sql).use { statement ->
                statement.queryTimeout = MY_SQL_QUERY_TIMEOUT_SECONDS
                keys.forEachIndexed { index, key ->
                    setMySqlParameter(
                        statement,
                        index + 1,
                        key.column,
                        MySqlWriteValue(key.value, key.typeName),
                    )
                }
                statement.executeQuery().use { result ->
                    if (!result.next()) {
                        throw MySqlException("目标行不存在或已被删除，请刷新后重试")
                    }
                    buildMap {
                        columns.forEachIndexed { index, column ->
                            val value = result.getString(index + 1)
                            if (value != null && value.length > MY_SQL_MAX_EDIT_TEXT_LENGTH) {
                                throw MySqlException(
                                    "字段 ${column.name} 内容过长，表单不支持安全编辑，请使用 SQL 命令行",
                                )
                            }
                            put(column.name, value)
                        }
                    }
                }
            }
        }
    }

    /**
     * 读取一页数据。多取一行用来判断是否还有下一页，不依赖 COUNT(*)，
     * 避免在大表上做全表统计。
     *
     * [keyColumns] 非空时额外保存每行的完整主键值，供行级编辑精确定位。
     */
    fun loadPage(
        config: MySqlConnectionConfig,
        tableName: String,
        offset: Int,
        pageSize: Int,
        keyColumns: List<String> = emptyList(),
    ): MySqlPage = withConnection(config) { connection ->
        val safePageSize = pageSize.coerceIn(1, 200)
        val safeOffset = offset.coerceAtLeast(0)
        val sql = "SELECT * FROM ${quoteIdentifier(tableName)} LIMIT ${safePageSize + 1} OFFSET $safeOffset"
        connection.createStatement().use { statement ->
            statement.queryTimeout = MY_SQL_QUERY_TIMEOUT_SECONDS
            statement.maxRows = safePageSize + 1
            statement.executeQuery(sql).use { result ->
                val metaData = result.metaData
                val columns = (1..metaData.columnCount).map { index ->
                    MySqlColumn(
                        name = metaData.getColumnLabel(index).orEmpty(),
                        typeName = metaData.getColumnTypeName(index).orEmpty(),
                    )
                }
                val keyIndexes = if (keyColumns.isEmpty()) {
                    emptyList()
                } else {
                    keyColumns.map { key ->
                        columns.indexOfFirst { column -> column.name.equals(key, ignoreCase = true) }
                    }
                }
                val keysUsable = keyIndexes.isNotEmpty() &&
                    keyIndexes.all { index -> index >= 0 } &&
                    keyIndexes.none { index -> isBinarySqlType(metaData.getColumnType(index + 1)) }
                val rows = mutableListOf<List<MySqlCell>>()
                val rowKeys = mutableListOf<List<MySqlRowKey>>()
                while (result.next() && rows.size <= safePageSize) {
                    rows += columns.indices.map { index ->
                        readCell(result, index + 1, metaData.getColumnType(index + 1))
                    }
                    rowKeys += if (keysUsable) {
                        keyIndexes.mapNotNull { index ->
                            val value = result.getString(index + 1)
                            if (value == null || value.length > MY_SQL_MAX_KEY_LENGTH) {
                                return@mapNotNull null
                            }
                            MySqlRowKey(
                                column = columns[index].name,
                                value = value,
                                typeName = metaData.getColumnTypeName(index + 1).orEmpty(),
                            )
                        }.takeIf { it.size == keyIndexes.size }
                            ?: emptyList()
                    } else {
                        emptyList()
                    }
                }
                val hasMore = rows.size > safePageSize
                MySqlPage(
                    columns = columns,
                    rows = if (hasMore) rows.take(safePageSize) else rows,
                    offset = safeOffset,
                    pageSize = safePageSize,
                    hasMore = hasMore,
                    rowKeys = if (hasMore) rowKeys.take(safePageSize) else rowKeys,
                )
            }
        }
    }

    /**
     * 写入连接：关闭自动提交、开启 sql_safe_updates，并在异常时回滚。
     * 没有索引条件的 UPDATE / DELETE 会被 MySQL 以错误 1175 拒绝。
     */
    private fun <T> withWriteConnection(
        config: MySqlConnectionConfig,
        block: (Connection) -> T,
    ): T = withConnection(config) { connection ->
        connection.isReadOnly = false
        connection.autoCommit = false
        try {
            connection.createStatement().use { statement ->
                statement.queryTimeout = MY_SQL_QUERY_TIMEOUT_SECONDS
                statement.execute("SET SESSION sql_safe_updates = 1")
            }
            val result = block(connection)
            connection.commit()
            result
        } catch (error: Throwable) {
            runCatching { connection.rollback() }
            throw error
        }
    }

    private fun readGeneratedKeys(statement: Statement): List<String> = runCatching {
        statement.generatedKeys?.use { result ->
            buildList {
                while (result.next() && size < 20) {
                    result.getString(1)?.takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
        } ?: emptyList()
    }.getOrDefault(emptyList())

    private fun isBinarySqlType(sqlType: Int): Boolean = when (sqlType) {
        Types.BINARY,
        Types.VARBINARY,
        Types.LONGVARBINARY,
        Types.BLOB,
        Types.NULL,
        -> true

        else -> false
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
        code == 1054 -> "SQL 引用了不存在的字段"
        code == 1062 -> "违反唯一约束：主键或唯一索引已存在"
        code == 1064 -> "SQL 语法错误，请检查语句"
        code == 1142 -> "当前账号没有执行该操作的权限"
        code == 1146 -> "表不存在，请刷新表列表"
        code == 1175 -> "已启用安全更新模式：UPDATE / DELETE 必须使用索引条件；请先用 SELECT 找到主键再操作"
        code == 1205 -> "等待行锁超时，请稍后重试"
        code == 1213 -> "事务发生死锁，数据库已回滚，请重试"
        code == 1264 -> "数值超出字段允许范围"
        code == 1265 -> "数据被截断或格式不正确"
        code == 1292 -> "日期、数字或字符串格式不正确"
        code == 1048 -> "字段不允许为 NULL"
        code == 1406 -> "内容超过字段最大长度"
        code == 1451 -> "该行被其他表的外键引用，不能删除或修改"
        code == 1452 -> "外键约束失败：引用的记录不存在"
        code == 3819 -> "违反 CHECK 约束"
        code == 2003 -> "无法连接数据库，请检查主机、端口和防火墙"
        code == 2013 -> "查询过程中连接断开，可能是网络不稳定或查询超时"
        state == "28000" -> "账号认证失败"
        state.startsWith("08") -> "数据库连接失败"
        else -> last.message?.takeIf { it.isNotBlank() } ?: "数据库操作失败"
    }
    return if (code != 0 && !friendly.contains(code.toString())) "$friendly（错误码 $code）" else friendly
}

/** MySQL 8.0.11 会把这类错误文本误当作表注释返回。 */
private val WRONG_OBJECT_COMMENT = Regex("^'.+' is not BASE TABLE$")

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