package com.al.jmsearcher.tools.database.mysql

/** 一次连接所需的全部参数；密码只存在于内存中。 */
internal data class MySqlConnectionConfig(
    val host: String,
    val port: Int,
    val database: String,
    val user: String,
    val password: String,
    val useSsl: Boolean,
)

/**
 * 保存到本机的历史连接。
 *
 * [encryptedPassword] 只有在用户开启「记住密码」时才存在，内容是用
 * Android Keystore 里的 AES-GCM 密钥加密后的密文，本类不会保存明文。
 */
internal data class MySqlConnectionHistory(
    val host: String,
    val port: Int,
    val database: String,
    val user: String,
    val useSsl: Boolean,
    val encryptedPassword: String? = null,
    val lastConnectedAt: Long = 0L,
) {
    val identity: String
        get() = "${host.lowercase()}:$port/$database|$user"
}

internal data class MySqlServerInfo(
    val version: String,
    val database: String,
    val user: String,
    /** 服务器实际协商出的 SSL 状态，而不是用户是否勾选了 SSL。 */
    val usesSsl: Boolean,
)

internal data class MySqlTable(
    val name: String,
    /** information_schema 中的估算行数；视图或统计不可用时为 null。 */
    val estimatedRows: Long?,
    val comment: String?,
    val isView: Boolean,
)

internal data class MySqlColumn(
    val name: String,
    val typeName: String,
    /** SQL 命令行查询时的来源表；浏览单表时为 null。 */
    val sourceTable: String? = null,
)

/** SQL 命令行一次查询的结果；最多保留 500 行。 */
internal data class MySqlQueryResult(
    val columns: List<MySqlColumn>,
    val rows: List<List<MySqlCell>>,
    val truncated: Boolean,
    val elapsedMs: Long,
)

/** SQL 命令行写入或表数据页行编辑的执行结果。 */
internal data class MySqlWriteResult(
    val affectedRows: Int,
    val generatedKeys: List<String> = emptyList(),
    val elapsedMs: Long = 0L,
)

internal enum class MySqlConsoleEntryState { Running, Success, Error }

/**
 * SQL 终端里的一条记录：用户输入的命令 + 该命令的执行结果。
 *
 * 命令按执行顺序保留，像终端窗口一样逐条追加，而不是只显示最后一次结果。
 */
internal data class MySqlConsoleEntry(
    val id: Long,
    val sql: String,
    val state: MySqlConsoleEntryState = MySqlConsoleEntryState.Running,
    val result: MySqlQueryResult? = null,
    val writeResult: MySqlWriteResult? = null,
    val error: String? = null,
    val canceled: Boolean = false,
)

/** 一行数据的主键值；用于精确地更新或删除单行。 */
internal data class MySqlRowKey(
    val column: String,
    /** 从数据库读取的完整值，不是界面上的截断预览。 */
    val value: String,
    val typeName: String,
)

internal data class MySqlCell(
    val text: String,
    val isNull: Boolean = false,
    val truncated: Boolean = false,
    /** 二进制列只显示摘要，不能当作文本复制。 */
    val isBinary: Boolean = false,
)

/** information_schema.COLUMNS 中的一列。 */
internal data class MySqlSchemaColumn(
    val name: String,
    /** 完整类型，例如 varchar(64)、decimal(10,2)、datetime。 */
    val typeName: String,
    val nullable: Boolean,
    /** PRI / UNI / MUL，非索引列为空字符串。 */
    val key: String,
    val defaultValue: String?,
    /** auto_increment、DEFAULT_GENERATED 等附加信息。 */
    val extra: String?,
    val comment: String?,
) {
    val isPrimaryKey: Boolean get() = key.equals("PRI", ignoreCase = true)

    /** 去掉长度、unsigned 等修饰后的基础类型。 */
    val baseType: String
        get() = typeName.substringBefore('(').substringBefore(' ').lowercase()

    val isAutoIncrement: Boolean
        get() = extra?.contains("auto_increment", ignoreCase = true) == true

    /** 虚拟列、存储列以及由数据库生成的默认值。 */
    val isGenerated: Boolean
        get() = extra?.contains("generated", ignoreCase = true) == true

    /** UPDATE CURRENT_TIMESTAMP 之类的数据库自动维护字段。 */
    val hasOnUpdateClause: Boolean
        get() = extra?.contains("on update", ignoreCase = true) == true

    val isBinaryType: Boolean
        get() = baseType in BINARY_TYPES
}

internal data class MySqlPage(
    val columns: List<MySqlColumn>,
    val rows: List<List<MySqlCell>>,
    val offset: Int,
    val pageSize: Int,
    val hasMore: Boolean,
    /** 与 [rows] 一一对应的主键值；仅开启行编辑并成功读取时非空。 */
    val rowKeys: List<List<MySqlRowKey>> = emptyList(),
)

internal enum class MySqlRowEditMode { Insert, Edit }

/** 行编辑表单中的一个字段。 */
internal data class MySqlFormField(
    val name: String,
    val typeName: String,
    val nullable: Boolean,
    /** information_schema 中的默认值；新增时留空可让数据库使用默认值。 */
    val defaultValue: String? = null,
    val value: String = "",
    val isNull: Boolean = false,
    /** 打开表单时的值，用于只提交真正修改过的字段。 */
    val originalValue: String = "",
    val originalIsNull: Boolean = false,
)

/** 表数据页当前打开的新增/编辑表单。 */
internal data class MySqlRowEditorState(
    val mode: MySqlRowEditMode,
    val tableName: String,
    val fields: List<MySqlFormField>,
    /** 编辑时用于 WHERE 的主键；新增时为空。 */
    val keys: List<MySqlRowKey> = emptyList(),
    /** 需要提示用户但仍可提交的字段，例如不会出现在表单里的自动列。 */
    val note: String? = null,
)

/** 绑定到 PreparedStatement 的字符串值与对应的数据库类型。 */
internal data class MySqlWriteValue(
    val text: String?,
    val typeName: String,
)

private val BINARY_TYPES = setOf(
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

internal class MySqlException(message: String) : Exception(message)