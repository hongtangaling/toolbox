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
}

internal data class MySqlPage(
    val columns: List<MySqlColumn>,
    val rows: List<List<MySqlCell>>,
    val offset: Int,
    val pageSize: Int,
    val hasMore: Boolean,
)

internal class MySqlException(message: String) : Exception(message)