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

/**
 * MySQL 只读浏览器的状态。
 *
 * 连接、读取表列表和分页都在 IO 线程执行。连接历史写入 DataStore；
 * 密码默认只留在内存中，只有用户开启「记住密码」时才会用 Android Keystore
 * 加密后随历史记录保存。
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

    private var currentConfig: MySqlConnectionConfig? = null
    private var connectJob: Job? = null
    private var tablesJob: Job? = null
    private var pageJob: Job? = null
    private var pageRequestId = 0
    private var schemaJob: Job? = null
    private var schemaRequestId = 0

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
        connectJob = null
        tablesJob = null
        pageJob = null
        schemaJob = null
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
        if (pageLoading) pageJob?.cancel()
        pageRequestId++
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
        pageRequestId++
        pageJob?.cancel()
        pageJob = null
        schemaJob?.cancel()
        schemaJob = null
        schemaRequestId++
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
        val safe = value.coerceIn(1, 200)
        if (safe == pageSize) return
        pageSize = safe
        if (selectedTable != null) loadPage(0)
    }

    fun retryPage() {
        if (pageLoading) return
        loadPage(page?.offset ?: 0)
    }

    fun nextPage() {
        val current = page ?: return
        if (!current.hasMore || pageLoading) return
        loadPage(current.offset + current.pageSize)
    }

    fun previousPage() {
        val current = page ?: return
        if (current.offset <= 0 || pageLoading) return
        loadPage((current.offset - current.pageSize).coerceAtLeast(0))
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
                val result = withContext(Dispatchers.IO) {
                    MySqlExplorer.loadPage(config, table.name, offset.coerceAtLeast(0), pageSize)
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
    }
}