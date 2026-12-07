package com.al.jmsearcher.tools.database.mysql

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.sql.Statement

/**
 * MySQL 浏览器与 SQL 命令行的状态。
 *
 * 连接、读取表列表、分页和写入都在 IO 线程执行。SQL 命令行默认只读；
 * 开启写入后每条写语句仍需单独确认，行级编辑仅针对有主键的普通表。
 * 连接历史写入 DataStore；密码默认只留在内存中，只有用户开启「记住密码」
 * 时才会用 Android Keystore 加密后随历史记录保存。
 */
internal class MySqlBrowserViewModel(application: Application) : AndroidViewModel(application) {

    var host by mutableStateOf("")
        private set
    var port by mutableStateOf(DEFAULT_PORT)
        private set
    var database by mutableStateOf("")
        private set
    var user by mutableStateOf("")
        private set
    var password by mutableStateOf("")
        private set
    var useSsl by mutableStateOf(true)
        private set
    var rememberPassword by mutableStateOf(false)
        private set

    var history by mutableStateOf<List<MySqlConnectionHistory>>(emptyList())
        private set

    /** 选择没有保存密码的历史记录后，请求界面把焦点移到密码框。 */
    var passwordFocusRequest by mutableStateOf(0)
        private set

    var connecting by mutableStateOf(false)
        private set
    var connectionError by mutableStateOf<String?>(null)
        private set
    var serverInfo by mutableStateOf<MySqlServerInfo?>(null)
        private set

    var tables by mutableStateOf<List<MySqlTable>>(emptyList())
        private set
    var loadingTables by mutableStateOf(false)
        private set
    var tablesError by mutableStateOf<String?>(null)
        private set
    var tableFilter by mutableStateOf("")
        private set

    var selectedTable by mutableStateOf<MySqlTable?>(null)
        private set
    var page by mutableStateOf<MySqlPage?>(null)
        private set
    var pageLoading by mutableStateOf(false)
        private set
    var pageError by mutableStateOf<String?>(null)
        private set
    var pageSize by mutableStateOf(DEFAULT_PAGE_SIZE)
        private set

    /** true 时表卡片显示字段结构而不是数据。 */
    var schemaOpen by mutableStateOf(false)
        private set
    var schema by mutableStateOf<List<MySqlSchemaColumn>>(emptyList())
        private set
    var schemaLoading by mutableStateOf(false)
        private set
    var schemaError by mutableStateOf<String?>(null)
        private set

    /** SQL 命令行。 */
    var sqlConsoleOpen by mutableStateOf(false)
        private set
    var sqlText by mutableStateOf("")
        private set
    var sqlRunning by mutableStateOf(false)
        private set
    var sqlError by mutableStateOf<String?>(null)
        private set

    /** 终端里按执行顺序显示的命令与输出，最多保留 [MAX_SQL_CONSOLE_ENTRIES] 条。 */
    var sqlTranscript by mutableStateOf<List<MySqlConsoleEntry>>(emptyList())
        private set

    /** SQL 命令行写入；默认关闭，关闭命令行或断开连接时自动复位。 */
    var sqlWriteEnabled by mutableStateOf(false)
        private set
    var pendingSqlWrite by mutableStateOf<MySqlPendingWrite?>(null)
        private set

    /** 表数据页行级编辑。 */
    var rowEditingEnabled by mutableStateOf(false)
        private set
    var rowEditLoading by mutableStateOf(false)
        private set
    var rowEditError by mutableStateOf<String?>(null)
        private set
    var rowEditor by mutableStateOf<MySqlRowEditorState?>(null)
        private set
    var rowEditorLoading by mutableStateOf(false)
        private set
    var rowEditorError by mutableStateOf<String?>(null)
        private set
    var rowSaving by mutableStateOf(false)
        private set
    var pendingDeleteKeys by mutableStateOf<List<MySqlRowKey>?>(null)
        private set
    var pendingDeleteLabel by mutableStateOf("")
        private set
    var rowWriteMessage by mutableStateOf<String?>(null)
        private set

    private var currentConfig: MySqlConnectionConfig? = null
    private var connectJob: Job? = null
    private var tablesJob: Job? = null
    private var pageJob: Job? = null
    private var pageRequestId = 0
    private var schemaJob: Job? = null
    private var schemaRequestId = 0
    private var sqlJob: Job? = null
    private var sqlRequestId = 0
    private var sqlEntryCounter = 0L
    private var runningSqlEntryId: Long? = null
    private var rowEditJob: Job? = null
    private var rowEditRequestId = 0
    private var rowWriteJob: Job? = null
    private var rowWriteRequestId = 0

    /** 当前 SQL 执行是否为写语句，用于取消时提示可能的写入结果。 */
    private var sqlWriteInFlight = false

    @Volatile
    private var runningSqlStatement: Statement? = null
    private var sqlCancelRequested = false

    private val historyStore = MySqlHistoryStore(application)

    init {
        viewModelScope.launch {
            historyStore.history.collect { entries -> history = entries }
        }
    }

    val isConnected: Boolean get() = serverInfo != null

    val filteredTables: List<MySqlTable>
        get() {
            val keyword = tableFilter.trim()
            if (keyword.isEmpty()) return tables
            return tables.filter { table ->
                table.name.contains(keyword, ignoreCase = true) ||
                    table.comment?.contains(keyword, ignoreCase = true) == true
            }
        }

    fun updateHost(value: String) {
        if (isConnected || connecting) return
        host = value
        connectionError = null
    }

    fun updatePort(value: String) {
        if (isConnected || connecting) return
        port = value.filter { it.isDigit() }.take(5)
        connectionError = null
    }

    fun updateDatabase(value: String) {
        if (isConnected || connecting) return
        database = value
        connectionError = null
    }

    fun updateUser(value: String) {
        if (isConnected || connecting) return
        user = value
        connectionError = null
    }

    fun updatePassword(value: String) {
        if (isConnected || connecting) return
        password = value
        connectionError = null
    }

    fun updateUseSsl(value: Boolean) {
        if (isConnected || connecting) return
        useSsl = value
        connectionError = null
    }

    fun updateRememberPassword(value: Boolean) {
        if (connecting) return
        rememberPassword = value
    }

    fun connect() {
        if (connecting || isConnected) return
        val config = validatedConfig() ?: return
        connecting = true
        connectionError = null
        connectJob?.cancel()
        connectJob = viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) { MySqlExplorer.test(config) }
                currentConfig = config
                serverInfo = info
                try {
                    saveHistory(config)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    // 历史记录写入失败不影响本次浏览
                }
                fetchTables(config)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                connectionError = error.message ?: "连接失败"
            } finally {
                connecting = false
            }
        }
    }

    fun disconnect() {
        connectJob?.cancel()
        tablesJob?.cancel()
        pageJob?.cancel()
        pageRequestId++
        schemaJob?.cancel()
        schemaRequestId++
        sqlJob?.cancel()
        sqlRequestId++
        rowEditJob?.cancel()
        rowEditRequestId++
        rowWriteJob?.cancel()
        rowWriteRequestId++
        connectJob = null
        tablesJob = null
        pageJob = null
        schemaJob = null
        sqlJob = null
        rowEditJob = null
        rowWriteJob = null
        runningSqlStatement = null
        sqlCancelRequested = false
        sqlWriteInFlight = false
        serverInfo = null
        currentConfig = null
        connecting = false
        connectionError = null
        tables = emptyList()
        loadingTables = false
        tablesError = null
        tableFilter = ""
        selectedTable = null
        page = null
        pageLoading = false
        pageError = null
        schemaOpen = false
        schema = emptyList()
        schemaLoading = false
        schemaError = null
        sqlConsoleOpen = false
        sqlRunning = false
        sqlError = null
        sqlTranscript = emptyList()
        runningSqlEntryId = null
        sqlWriteEnabled = false
        pendingSqlWrite = null
        rowEditingEnabled = false
        rowEditLoading = false
        rowEditError = null
        rowEditor = null
        rowEditorLoading = false
        rowEditorError = null
        rowSaving = false
        pendingDeleteKeys = null
        pendingDeleteLabel = ""
        rowWriteMessage = null
        password = ""
    }

    /** 选择一条历史连接：有已保存密码就直接连接，否则填入表单并聚焦密码框。 */
    fun openHistory(entry: MySqlConnectionHistory) {
        if (connecting || isConnected) return
        host = entry.host
        port = entry.port.toString()
        database = entry.database
        user = entry.user
        useSsl = entry.useSsl
        connectionError = null

        val savedPassword = entry.encryptedPassword
            ?.let { payload -> runCatching { MySqlPasswordVault.decrypt(payload) }.getOrNull() }
            ?.takeIf { it.isNotEmpty() }
        if (savedPassword != null) {
            password = savedPassword
            rememberPassword = true
            connect()
        } else {
            password = ""
            rememberPassword = false
            if (entry.encryptedPassword != null) {
                connectionError = "已保存的密码无法解密，请重新输入"
            }
            passwordFocusRequest++
        }
    }

    fun removeHistory(entry: MySqlConnectionHistory) {
        viewModelScope.launch { historyStore.remove(entry) }
    }

    fun clearHistory() {
        viewModelScope.launch { historyStore.clear() }
    }

    private suspend fun saveHistory(config: MySqlConnectionConfig) {
        val encrypted = if (rememberPassword && config.password.isNotEmpty()) {
            withContext(Dispatchers.IO) { MySqlPasswordVault.encrypt(config.password) }
        } else {
            null
        }
        historyStore.upsert(
            MySqlConnectionHistory(
                host = config.host,
                port = config.port,
                database = config.database,
                user = config.user,
                useSsl = config.useSsl,
                encryptedPassword = encrypted,
                lastConnectedAt = System.currentTimeMillis(),
            ),
        )
    }

    fun refreshTables() {
        val config = currentConfig ?: return
        if (loadingTables) return
        tablesJob?.cancel()
        tablesJob = viewModelScope.launch { fetchTables(config) }
    }

    fun updateTableFilter(value: String) {
        tableFilter = value
    }

    fun openTable(table: MySqlTable) {
        if (rowSaving || rowEditLoading || rowEditorLoading) return
        if (pageLoading) pageJob?.cancel()
        pageRequestId++
        resetRowEditingState()
        selectedTable = table
        page = null
        pageError = null
        schemaOpen = false
        schema = emptyList()
        schemaLoading = false
        schemaError = null
        loadPage(0)
    }

    fun closeTable() {
        if (rowSaving || rowEditLoading || rowEditorLoading) return
        pageRequestId++
        pageJob?.cancel()
        pageJob = null
        schemaJob?.cancel()
        schemaJob = null
        schemaRequestId++
        resetRowEditingState()
        selectedTable = null
        page = null
        pageLoading = false
        pageError = null
        schemaOpen = false
        schema = emptyList()
        schemaLoading = false
        schemaError = null
    }

    /** 在「数据」和「结构」之间切换；首次切到结构时读取 information_schema。 */
    fun toggleSchema() {
        if (rowSaving || rowEditorLoading || rowEditLoading) return
        if (schemaOpen) {
            closeSchema()
            return
        }
        schemaOpen = true
        loadSchema()
    }

    fun closeSchema() {
        schemaRequestId++
        schemaJob?.cancel()
        schemaJob = null
        schemaOpen = false
        schema = emptyList()
        schemaLoading = false
        schemaError = null
    }

    fun retrySchema() {
        if (schemaLoading) return
        loadSchema()
    }

    private fun loadSchema() {
        val config = currentConfig ?: return
        val table = selectedTable ?: return
        val requestId = ++schemaRequestId
        schemaLoading = true
        schemaError = null
        schemaJob?.cancel()
        schemaJob = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    MySqlExplorer.loadSchema(config, table.name)
                }
                if (requestId == schemaRequestId) schema = result
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (requestId == schemaRequestId) {
                    schemaError = error.message ?: "读取表结构失败"
                }
            } finally {
                if (requestId == schemaRequestId) schemaLoading = false
            }
        }
    }

    fun updatePageSize(value: Int) {
        if (rowSaving || rowEditorLoading || rowEditLoading) return
        val safe = value.coerceIn(1, 200)
        if (safe == pageSize) return
        pageSize = safe
        if (selectedTable != null) loadPage(0)
    }

    fun toggleSqlConsole() {
        if (sqlConsoleOpen) closeSqlConsole() else openSqlConsole()
    }

    fun openSqlConsole() {
        if (!isConnected) return
        sqlConsoleOpen = true
        sqlError = null
    }

    fun closeSqlConsole() {
        // 写入执行中必须先用「停止」，让用户看到可能的结果提示，避免直接关闭后
        // 不知道事务是否已经提交。
        if (sqlRunning) return
        sqlConsoleOpen = false
        sqlWriteEnabled = false
        pendingSqlWrite = null
        // 终端历史里可能有密码等敏感 SQL，关闭时一并清掉。
        sqlTranscript = emptyList()
        sqlText = ""
        sqlError = null
    }

    fun updateSqlText(value: String) {
        if (sqlRunning) return
        sqlText = value
        sqlError = null
    }

    /** 清屏：同时清掉输入、历史输出和待确认的写语句。 */
    fun clearSql() {
        if (sqlRunning) return
        sqlText = ""
        sqlError = null
        sqlTranscript = emptyList()
        pendingSqlWrite = null
    }

    fun runSql() {
        if (sqlRunning) return
        when (val check = checkSql(sqlText, allowWrite = sqlWriteEnabled)) {
            SqlCheck.Empty -> {
                sqlError = "请输入要执行的 SQL"
                return
            }

            is SqlCheck.Rejected -> {
                // 被拒绝的语句也按“命令 → ERROR”的顺序写进终端。
                sqlError = null
                val id = appendSqlEntry(sqlText.trim())
                updateSqlEntry(id) {
                    it.copy(state = MySqlConsoleEntryState.Error, error = check.reason)
                }
                sqlText = ""
            }

            is SqlCheck.Allowed -> {
                if (check.isWrite) {
                    val kind = check.writeKind ?: return
                    sqlError = null
                    pendingSqlWrite = MySqlPendingWrite(
                        sql = check.sql,
                        kind = kind,
                        missingWhere = check.missingWhere,
                    )
                } else {
                    sqlError = null
                    sqlText = ""
                    val id = appendSqlEntry(check.sql)
                    executeReadSql(check.sql, id)
                }
            }
        }
    }

    /** 用户在确认框里确认后才真正执行写语句。 */
    fun confirmSqlWrite() {
        val pending = pendingSqlWrite ?: return
        if (sqlRunning) return
        pendingSqlWrite = null
        val config = currentConfig ?: return
        if (isSystemSchema(config.database)) {
            sqlError = "当前连接的是系统库，已拒绝执行写入"
            return
        }
        val requestId = ++sqlRequestId
        sqlRunning = true
        sqlWriteInFlight = true
        sqlCancelRequested = false
        sqlError = null
        val entryId = appendSqlEntry(pending.sql)
        runningSqlEntryId = entryId
        sqlText = ""
        sqlJob?.cancel()
        sqlJob = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    MySqlExplorer.executeWriteQuery(config, pending.sql) { statement ->
                        runningSqlStatement = statement
                    }
                }
                if (requestId == sqlRequestId) {
                    updateSqlEntry(entryId) {
                        it.copy(state = MySqlConsoleEntryState.Success, writeResult = result)
                    }
                    refreshTablesQuietly(config)
                    selectedTable?.let { loadPage(page?.offset ?: 0) }
                }
            } catch (error: CancellationException) {
                if (requestId == sqlRequestId && sqlCancelRequested) {
                    updateSqlEntry(entryId) {
                        it.copy(
                            state = MySqlConsoleEntryState.Error,
                            error = "已取消执行；写入是否生效请刷新后确认",
                            canceled = true,
                        )
                    }
                } else {
                    throw error
                }
            } catch (error: Exception) {
                if (requestId == sqlRequestId) {
                    updateSqlEntry(entryId) {
                        it.copy(
                            state = MySqlConsoleEntryState.Error,
                            error = if (sqlCancelRequested) {
                                "已取消执行；写入是否生效请刷新后确认"
                            } else {
                                error.message ?: "执行写入失败"
                            },
                            canceled = sqlCancelRequested,
                        )
                    }
                }
            } finally {
                if (requestId == sqlRequestId) {
                    sqlRunning = false
                    sqlWriteInFlight = false
                    runningSqlStatement = null
                    runningSqlEntryId = null
                    sqlJob = null
                }
            }
        }
    }

    fun cancelSqlWrite() {
        if (sqlRunning) return
        pendingSqlWrite = null
        sqlError = null
    }

    fun updateSqlWriteEnabled(enabled: Boolean) {
        if (sqlRunning) return
        if (enabled && currentConfig?.let { isSystemSchema(it.database) } == true) {
            sqlWriteEnabled = false
            pendingSqlWrite = null
            sqlError = "当前连接的是系统库，只允许只读浏览；请断开后连接业务数据库再开启写入"
            return
        }
        sqlWriteEnabled = enabled
        if (!enabled) pendingSqlWrite = null
        sqlError = null
    }

    /** 把一条命令追加到终端历史，返回编号用于稍后更新它的执行结果。 */
    private fun appendSqlEntry(sql: String): Long {
        val entry = MySqlConsoleEntry(id = ++sqlEntryCounter, sql = sql)
        sqlTranscript = (sqlTranscript + entry).takeLast(MAX_SQL_CONSOLE_ENTRIES)
        return entry.id
    }

    private fun updateSqlEntry(id: Long, transform: (MySqlConsoleEntry) -> MySqlConsoleEntry) {
        sqlTranscript = sqlTranscript.map { entry ->
            if (entry.id == id) transform(entry) else entry
        }
    }

    private fun executeReadSql(sql: String, entryId: Long) {
        val config = currentConfig ?: return
        val requestId = ++sqlRequestId
        sqlRunning = true
        sqlWriteInFlight = false
        sqlCancelRequested = false
        runningSqlEntryId = entryId
        sqlJob?.cancel()
        sqlJob = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    MySqlExplorer.runReadOnlyQuery(config, sql) { statement ->
                        runningSqlStatement = statement
                    }
                }
                if (requestId == sqlRequestId) {
                    updateSqlEntry(entryId) {
                        it.copy(state = MySqlConsoleEntryState.Success, result = result)
                    }
                }
            } catch (error: CancellationException) {
                if (requestId == sqlRequestId && sqlCancelRequested) {
                    updateSqlEntry(entryId) {
                        it.copy(
                            state = MySqlConsoleEntryState.Error,
                            error = "已取消执行",
                            canceled = true,
                        )
                    }
                } else {
                    throw error
                }
            } catch (error: Exception) {
                if (requestId == sqlRequestId) {
                    updateSqlEntry(entryId) {
                        it.copy(
                            state = MySqlConsoleEntryState.Error,
                            error = if (sqlCancelRequested) {
                                "已取消执行"
                            } else {
                                error.message ?: "执行 SQL 失败"
                            },
                            canceled = sqlCancelRequested,
                        )
                    }
                }
            } finally {
                if (requestId == sqlRequestId) {
                    sqlRunning = false
                    sqlWriteInFlight = false
                    runningSqlStatement = null
                    runningSqlEntryId = null
                    sqlJob = null
                }
            }
        }
    }

    fun stopSql() {
        if (!sqlRunning) return
        val wasWrite = sqlWriteInFlight
        val entryId = runningSqlEntryId
        sqlCancelRequested = true
        sqlRequestId++
        runCatching { runningSqlStatement?.cancel() }
        sqlJob?.cancel()
        sqlJob = null
        runningSqlStatement = null
        runningSqlEntryId = null
        sqlRunning = false
        sqlWriteInFlight = false
        pendingSqlWrite = null
        sqlError = null
        if (entryId != null) {
            updateSqlEntry(entryId) {
                it.copy(
                    state = MySqlConsoleEntryState.Error,
                    error = if (wasWrite) {
                        "已取消执行；写入是否生效请刷新后确认"
                    } else {
                        "已取消执行"
                    },
                    canceled = true,
                )
            }
        }
    }

    fun retryPage() {
        if (pageLoading || rowSaving || rowEditorLoading || rowEditLoading) return
        loadPage(page?.offset ?: 0)
    }

    fun nextPage() {
        val current = page ?: return
        if (!current.hasMore || pageLoading || rowSaving || rowEditorLoading || rowEditLoading) return
        loadPage(current.offset + current.pageSize)
    }

    fun previousPage() {
        val current = page ?: return
        if (current.offset <= 0 || pageLoading || rowSaving || rowEditorLoading || rowEditLoading) return
        loadPage((current.offset - current.pageSize).coerceAtLeast(0))
    }

    /** 开启行级编辑：必须是普通表、有主键，且主键可以安全用于 WHERE。 */
    fun enableRowEditing() {
        if (rowEditingEnabled || rowEditLoading || rowSaving) return
        val config = currentConfig ?: return
        val table = selectedTable ?: return
        if (isSystemSchema(config.database)) {
            rowEditError = "系统库的表不支持行级编辑"
            return
        }
        if (table.isView) {
            rowEditError = "视图不支持行级编辑"
            return
        }
        val requestId = ++rowEditRequestId
        rowEditLoading = true
        rowEditError = null
        rowWriteMessage = null
        rowEditJob?.cancel()
        rowEditJob = viewModelScope.launch {
            try {
                val columns = withContext(Dispatchers.IO) {
                    MySqlExplorer.loadSchema(config, table.name)
                }
                if (requestId != rowEditRequestId) return@launch
                val primaryKeys = columns.filter { it.isPrimaryKey }
                when {
                    primaryKeys.isEmpty() -> {
                        rowEditError = "该表没有主键，无法安全定位单行，已拒绝行编辑"
                    }

                    primaryKeys.any { it.isBinaryType } -> {
                        rowEditError = "主键包含二进制类型，已拒绝行编辑"
                    }

                    else -> {
                        schema = columns
                        rowEditingEnabled = true
                        rowEditError = null
                        rowWriteMessage = null
                        loadPage(page?.offset ?: 0)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (requestId == rowEditRequestId) {
                    rowEditError = error.message ?: "读取表结构失败，无法开启行编辑"
                }
            } finally {
                if (requestId == rowEditRequestId) {
                    rowEditLoading = false
                    rowEditJob = null
                }
            }
        }
    }

    fun disableRowEditing() {
        if (rowSaving) return
        resetRowEditingState()
    }

    private fun resetRowEditingState() {
        rowEditJob?.cancel()
        rowEditJob = null
        rowEditRequestId++
        rowWriteJob?.cancel()
        rowWriteJob = null
        rowWriteRequestId++
        rowEditingEnabled = false
        rowEditLoading = false
        rowEditError = null
        rowEditor = null
        rowEditorLoading = false
        rowEditorError = null
        rowSaving = false
        pendingDeleteKeys = null
        pendingDeleteLabel = ""
        rowWriteMessage = null
    }

    /** 新增行：表单字段来自 information_schema，自动列和二进制列不参与编辑。 */
    fun openInsertRow() {
        if (!rowEditingEnabled || rowSaving || rowEditorLoading) return
        val table = selectedTable ?: return
        if (table.isView) {
            rowEditError = "视图不支持新增"
            return
        }
        val columns = editableColumns()
        if (columns.isEmpty()) {
            rowEditError = "该表没有可编辑的字段"
            return
        }
        rowEditorError = null
        rowWriteMessage = null
        rowEditor = MySqlRowEditorState(
            mode = MySqlRowEditMode.Insert,
            tableName = table.name,
            fields = columns.map { column ->
                MySqlFormField(
                    name = column.name,
                    typeName = column.typeName,
                    nullable = column.nullable,
                    defaultValue = column.defaultValue,
                )
            },
            note = buildRowEditorNote(columns),
        )
    }

    /** 编辑行：先从数据库读取完整字段值，不使用界面上的截断预览。 */
    fun openEditRow(index: Int) {
        if (!rowEditingEnabled || rowSaving || rowEditorLoading || rowEditLoading) return
        val config = currentConfig ?: return
        val table = selectedTable ?: return
        val currentPage = page ?: return
        val keys = currentPage.rowKeys.getOrNull(index).orEmpty()
        if (keys.isEmpty()) {
            rowEditError = "该行缺少可用的主键值，无法安全编辑"
            return
        }
        val columns = editableColumns()
        if (columns.isEmpty()) {
            rowEditError = "该表没有可编辑的字段"
            return
        }
        val requestId = ++rowEditRequestId
        rowEditorLoading = true
        rowEditError = null
        rowEditorError = null
        rowWriteMessage = null
        rowEditJob?.cancel()
        rowEditJob = viewModelScope.launch {
            try {
                val values = withContext(Dispatchers.IO) {
                    MySqlExplorer.loadRowValues(config, table.name, columns, keys)
                }
                if (requestId == rowEditRequestId) {
                    rowEditor = MySqlRowEditorState(
                        mode = MySqlRowEditMode.Edit,
                        tableName = table.name,
                        fields = columns.map { column ->
                            val value = values[column.name]
                            MySqlFormField(
                                name = column.name,
                                typeName = column.typeName,
                                nullable = column.nullable,
                                defaultValue = column.defaultValue,
                                value = value.orEmpty(),
                                isNull = value == null,
                                originalValue = value.orEmpty(),
                                originalIsNull = value == null,
                            )
                        },
                        keys = keys,
                        note = buildRowEditorNote(columns),
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (requestId == rowEditRequestId) {
                    rowEditError = error.message ?: "读取行数据失败"
                }
            } finally {
                if (requestId == rowEditRequestId) {
                    rowEditorLoading = false
                    rowEditJob = null
                }
            }
        }
    }

    fun updateRowField(index: Int, value: String) {
        val editor = rowEditor ?: return
        if (rowSaving || index !in editor.fields.indices) return
        val fields = editor.fields.toMutableList()
        fields[index] = fields[index].copy(value = value, isNull = false)
        rowEditor = editor.copy(fields = fields)
        rowEditorError = null
    }

    fun toggleRowFieldNull(index: Int, isNull: Boolean) {
        val editor = rowEditor ?: return
        if (rowSaving || index !in editor.fields.indices) return
        val fields = editor.fields.toMutableList()
        fields[index] = fields[index].copy(isNull = isNull)
        rowEditor = editor.copy(fields = fields)
        rowEditorError = null
    }

    fun closeRowEditor() {
        if (rowSaving) return
        rowEditor = null
        rowEditorError = null
    }

    /** 提交新增/修改：只发送真正变化过的字段，更新和删除必须恰好影响 1 行。 */
    fun submitRowEditor() {
        if (rowSaving) return
        val editor = rowEditor ?: return
        val config = currentConfig ?: return
        val table = selectedTable ?: return
        if (editor.tableName != table.name) {
            rowEditorError = "当前表已切换，请重新打开表单"
            return
        }
        val payload = try {
            if (editor.mode == MySqlRowEditMode.Insert) {
                buildInsertPayload(editor)
            } else {
                buildUpdatePayload(editor)
            }
        } catch (error: MySqlException) {
            rowEditorError = error.message
            return
        }
        val requestId = ++rowWriteRequestId
        rowSaving = true
        rowEditorError = null
        rowWriteMessage = null
        rowWriteJob?.cancel()
        rowWriteJob = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    if (editor.mode == MySqlRowEditMode.Insert) {
                        MySqlExplorer.insertRow(
                            config = config,
                            tableName = editor.tableName,
                            columns = payload.first,
                            values = payload.second,
                        )
                    } else {
                        MySqlExplorer.updateRow(
                            config = config,
                            tableName = editor.tableName,
                            assignments = payload.second,
                            columns = payload.first,
                            keys = editor.keys,
                        )
                    }
                }
                if (requestId == rowWriteRequestId) {
                    rowEditor = null
                    rowWriteMessage = describeRowWrite(editor.mode, result)
                    loadPage(page?.offset ?: 0)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (requestId == rowWriteRequestId) {
                    rowEditorError = error.message ?: "保存失败"
                }
            } finally {
                if (requestId == rowWriteRequestId) {
                    rowSaving = false
                    rowWriteJob = null
                }
            }
        }
    }

    fun requestDeleteRow(index: Int) {
        if (!rowEditingEnabled || rowSaving || rowEditorLoading || rowEditLoading) return
        val currentPage = page ?: return
        val keys = currentPage.rowKeys.getOrNull(index).orEmpty()
        if (keys.isEmpty()) {
            rowEditError = "该行缺少可用的主键值，无法安全删除"
            return
        }
        pendingDeleteKeys = keys
        pendingDeleteLabel = keys.joinToString("，") {
            "${it.column}=${it.value.take(40)}"
        }
        rowEditError = null
        rowWriteMessage = null
    }

    fun cancelDeleteRow() {
        if (rowSaving) return
        pendingDeleteKeys = null
        pendingDeleteLabel = ""
    }

    fun confirmDeleteRow() {
        val keys = pendingDeleteKeys ?: return
        if (rowSaving) return
        val config = currentConfig ?: return
        val table = selectedTable ?: return
        val requestId = ++rowWriteRequestId
        rowSaving = true
        rowEditError = null
        rowWriteMessage = null
        rowWriteJob?.cancel()
        rowWriteJob = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    MySqlExplorer.deleteRow(config, table.name, keys)
                }
                if (requestId == rowWriteRequestId) {
                    pendingDeleteKeys = null
                    pendingDeleteLabel = ""
                    rowWriteMessage = "删除成功，影响 ${result.affectedRows} 行，耗时 ${result.elapsedMs} ms"
                    val current = page
                    val targetOffset = if (current != null && current.rows.size <= 1 && current.offset > 0) {
                        (current.offset - current.pageSize).coerceAtLeast(0)
                    } else {
                        current?.offset ?: 0
                    }
                    loadPage(targetOffset)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (requestId == rowWriteRequestId) {
                    pendingDeleteKeys = null
                    pendingDeleteLabel = ""
                    rowEditError = error.message ?: "删除失败"
                }
            } finally {
                if (requestId == rowWriteRequestId) {
                    rowSaving = false
                    rowWriteJob = null
                }
            }
        }
    }

    fun clearRowWriteMessage() {
        rowWriteMessage = null
    }

    private fun editableColumns(): List<MySqlSchemaColumn> = schema.filter {
        !it.isAutoIncrement && !it.isGenerated && !it.hasOnUpdateClause && !it.isBinaryType
    }

    private fun buildRowEditorNote(columns: List<MySqlSchemaColumn>): String? {
        val editableNames = columns.map { it.name }.toSet()
        val excluded = schema.filter { column ->
            column.name !in editableNames &&
                (column.isAutoIncrement || column.isGenerated ||
                    column.hasOnUpdateClause || column.isBinaryType)
        }
        if (excluded.isEmpty()) return null
        return "以下字段由数据库维护或为二进制类型，未放入表单：" +
            excluded.joinToString("、") { it.name }
    }

    private fun buildInsertPayload(
        editor: MySqlRowEditorState,
    ): Pair<List<String>, List<MySqlWriteValue>> {
        val columns = mutableListOf<String>()
        val values = mutableListOf<MySqlWriteValue>()
        editor.fields.forEach { field ->
            if (field.value.length > MY_SQL_MAX_EDIT_TEXT_LENGTH) {
                throw MySqlException("字段 ${field.name} 内容过长，请使用 SQL 命令行")
            }
            when {
                field.isNull -> {
                    if (!field.nullable) {
                        throw MySqlException("字段 ${field.name} 不允许为空")
                    }
                    columns += field.name
                    values += MySqlWriteValue(null, field.typeName)
                }

                // 留空且有数据库默认值：不发送该列，交给数据库处理。
                field.value.isBlank() && field.defaultValue != null -> Unit

                else -> {
                    columns += field.name
                    values += MySqlWriteValue(field.value, field.typeName)
                }
            }
        }
        if (columns.isEmpty()) {
            throw MySqlException("请至少填写一个字段；留空且带默认值的字段会交给数据库处理")
        }
        return columns to values
    }

    private fun buildUpdatePayload(
        editor: MySqlRowEditorState,
    ): Pair<List<String>, List<MySqlWriteValue>> {
        val columns = mutableListOf<String>()
        val values = mutableListOf<MySqlWriteValue>()
        editor.fields.forEach { field ->
            val changed = field.isNull != field.originalIsNull ||
                (!field.isNull && field.value != field.originalValue)
            if (!changed) return@forEach
            if (field.value.length > MY_SQL_MAX_EDIT_TEXT_LENGTH) {
                throw MySqlException("字段 ${field.name} 内容过长，请使用 SQL 命令行")
            }
            if (field.isNull && !field.nullable) {
                throw MySqlException("字段 ${field.name} 不允许为空")
            }
            columns += field.name
            values += MySqlWriteValue(if (field.isNull) null else field.value, field.typeName)
        }
        if (columns.isEmpty()) throw MySqlException("没有修改任何字段")
        return columns to values
    }

    private fun describeRowWrite(
        mode: MySqlRowEditMode,
        result: MySqlWriteResult,
    ): String = buildString {
        append(if (mode == MySqlRowEditMode.Insert) "新增成功" else "修改成功")
        append("，影响 ${result.affectedRows} 行")
        if (result.generatedKeys.isNotEmpty()) {
            append("，生成主键：")
            append(result.generatedKeys.joinToString(", "))
        }
        append("，耗时 ${result.elapsedMs} ms")
    }

    private fun loadPage(offset: Int) {
        val config = currentConfig ?: return
        val table = selectedTable ?: return
        val requestId = ++pageRequestId
        pageLoading = true
        pageError = null
        pageJob?.cancel()
        pageJob = viewModelScope.launch {
            try {
                val keyColumns = if (rowEditingEnabled) {
                    schema.filter { it.isPrimaryKey }.map { it.name }
                } else {
                    emptyList()
                }
                val result = withContext(Dispatchers.IO) {
                    MySqlExplorer.loadPage(
                        config = config,
                        tableName = table.name,
                        offset = offset.coerceAtLeast(0),
                        pageSize = pageSize,
                        keyColumns = keyColumns,
                    )
                }
                if (requestId == pageRequestId) page = result
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (requestId == pageRequestId) {
                    pageError = error.message ?: "读取表数据失败"
                }
            } finally {
                if (requestId == pageRequestId) pageLoading = false
            }
        }
    }

    /** 写入成功后刷新表列表；失败不打扰用户，不覆盖已有的成功结果。 */
    private fun refreshTablesQuietly(config: MySqlConnectionConfig) {
        tablesJob?.cancel()
        tablesJob = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { MySqlExplorer.listTables(config) }
                if (currentConfig == config) {
                    tables = result
                    tablesError = null
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // 表列表刷新失败不影响已经执行的写入结果
            }
        }
    }

    private suspend fun fetchTables(config: MySqlConnectionConfig) {
        loadingTables = true
        tablesError = null
        try {
            tables = withContext(Dispatchers.IO) { MySqlExplorer.listTables(config) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            tables = emptyList()
            tablesError = error.message ?: "读取表列表失败"
        } finally {
            loadingTables = false
        }
    }

    private fun validatedConfig(): MySqlConnectionConfig? {
        val hostValue = host.trim()
        if (hostValue.isEmpty()) {
            connectionError = "请输入数据库主机地址"
            return null
        }
        if (hostValue.any { it.isWhitespace() || it in "/?#@" }) {
            connectionError = "主机地址不能包含空格或 / ? # @ 等字符；IPv6 请写成 [::1]"
            return null
        }
        val portValue = port.toIntOrNull()
        if (portValue == null || portValue !in 1..65535) {
            connectionError = "端口需要是 1–65535 之间的数字"
            return null
        }
        if (database.trim().isEmpty()) {
            connectionError = "请输入要浏览的数据库名"
            return null
        }
        if (user.trim().isEmpty()) {
            connectionError = "请输入数据库账号"
            return null
        }
        return MySqlConnectionConfig(
            host = hostValue,
            port = portValue,
            database = database.trim(),
            user = user.trim(),
            password = password,
            useSsl = useSsl,
        )
    }

    private companion object {
        const val DEFAULT_PORT = "3306"
        const val DEFAULT_PAGE_SIZE = 30

        /** 终端最多保留的命令条数，避免长会话占用过多内存。 */
        const val MAX_SQL_CONSOLE_ENTRIES = 20
    }
}