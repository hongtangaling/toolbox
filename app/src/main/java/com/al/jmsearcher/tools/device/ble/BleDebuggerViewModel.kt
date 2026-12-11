package com.al.jmsearcher.tools.device.ble

import android.app.Application
import android.bluetooth.BluetoothDevice
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel

/** 订阅状态按「服务 UUID + 特征值 UUID」记录，UI 用它决定按钮是「订阅」还是「取消」。 */
internal fun characteristicKey(serviceUuid: String, characteristicUuid: String): String =
    "$serviceUuid|$characteristicUuid"

/** 界面上的默认 MTU；连接后可以协商到更大值。 */
internal const val DEFAULT_MTU = 23

/** 聊天式日志上限，超过后丢最早的条目，避免长时间订阅把内存占满。 */
private const val LOG_LIMIT = 200

/**
 * BLE 调试器的状态持有者。
 *
 * 扫描到的设备按地址去重合并，连接后由 [BleConnection] 把回调推回这里；
 * 所有对界面可见的状态都是 Compose State，直接读即可。
 */
internal class BleDebuggerViewModel(application: Application) : AndroidViewModel(application) {

    private val central = BleCentral(application)
    private val found = LinkedHashMap<String, BleDevice>()
    private var connection: BleConnection? = null
    private var logSeq = 0L

    var devices by mutableStateOf<List<BleDevice>>(emptyList())
        private set

    var scanning by mutableStateOf(false)
        private set

    var bluetoothSupported by mutableStateOf(true)
        private set

    var bluetoothEnabled by mutableStateOf(false)
        private set

    var connectionState by mutableStateOf(BleConnectionState.IDLE)
        private set

    var connectedDevice by mutableStateOf<BleDevice?>(null)
        private set

    var services by mutableStateOf<List<BleService>>(emptyList())
        private set

    var mtu by mutableIntStateOf(DEFAULT_MTU)
        private set

    var logs by mutableStateOf<List<BleLogEntry>>(emptyList())
        private set

    var notified by mutableStateOf<Set<String>>(emptySet())
        private set

    /** 最近一次操作提示，展示在页面顶部，可手动关闭。 */
    var message by mutableStateOf<String?>(null)
        private set

    init {
        refreshAdapter()
    }

    /** 重新读取蓝牙开关状态；从系统设置返回时需要再调一次。 */
    fun refreshAdapter() {
        bluetoothSupported = central.supported
        bluetoothEnabled = central.enabled
        if (scanning && !bluetoothEnabled) stopScan()
    }

    fun startScan() {
        if (scanning) return
        refreshAdapter()
        if (!bluetoothSupported) {
            message = "本机没有可用的蓝牙适配器。"
            return
        }
        if (!bluetoothEnabled) {
            message = "请先打开蓝牙再扫描。"
            return
        }
        message = null
        found.clear()
        devices = emptyList()
        central.startScan(
            onDevice = { device ->
                found[device.address] = device
                devices = sortDevices(found.values)
            },
            onFailure = { reason ->
                message = reason
                scanning = false
                refreshAdapter()
            },
        )
        scanning = central.scanning
    }

    fun stopScan() {
        central.stopScan()
        scanning = false
    }

    fun connect(device: BleDevice) {
        refreshAdapter()
        if (!bluetoothEnabled) {
            message = "请先打开蓝牙。"
            return
        }
        val adapter = central.adapter ?: return
        val remote = runCatching { adapter.getRemoteDevice(device.address) }.getOrElse {
            message = "无法解析设备地址 ${device.address}"
            return
        }
        stopScan()
        connection?.disconnect()

        connectedDevice = device
        services = emptyList()
        notified = emptySet()
        mtu = DEFAULT_MTU
        logs = emptyList()
        logSeq = 0L
        message = null

        connection = BleConnection(getApplication(), remote, listener).also { it.connect() }
    }

    fun disconnect() {
        connection?.disconnect()
        connection = null
        connectedDevice = null
        services = emptyList()
        notified = emptySet()
        connectionState = BleConnectionState.IDLE
    }

    fun read(serviceUuid: String, characteristicUuid: String) {
        val active = connection
        if (active == null) {
            message = "尚未连接设备。"
            return
        }
        active.read(serviceUuid, characteristicUuid)
    }

    fun write(
        serviceUuid: String,
        characteristicUuid: String,
        value: ByteArray,
        withResponse: Boolean,
    ) {
        val active = connection
        if (active == null) {
            message = "尚未连接设备。"
            return
        }
        active.write(serviceUuid, characteristicUuid, value, withResponse)
    }

    fun toggleNotify(serviceUuid: String, characteristicUuid: String, enable: Boolean) {
        val active = connection
        if (active == null) {
            message = "尚未连接设备。"
            return
        }
        val key = characteristicKey(serviceUuid, characteristicUuid)
        notified = if (enable) notified + key else notified - key
        active.setNotify(serviceUuid, characteristicUuid, enable)
    }

    fun requestMtu(value: Int) {
        val active = connection
        if (active == null) {
            message = "尚未连接设备。"
            return
        }
        active.requestMtu(value)
    }

    fun clearLogs() {
        logs = emptyList()
    }

    fun dismissMessage() {
        message = null
    }

    override fun onCleared() {
        central.stopScan()
        connection?.disconnect()
        connection = null
    }

    private val listener = object : BleConnection.Listener {

        override fun onStateChanged(state: BleConnectionState) {
            connectionState = state
            if (state == BleConnectionState.DISCONNECTED) {
                services = emptyList()
                notified = emptySet()
            }
        }

        override fun onServicesDiscovered(services: List<BleService>) {
            this@BleDebuggerViewModel.services = services
        }

        override fun onValue(kind: BleLogKind, label: String, bytes: ByteArray) {
            append(
                BleLogEntry(
                    id = ++logSeq,
                    timeMillis = System.currentTimeMillis(),
                    kind = kind,
                    label = label,
                    payload = bytes.toHex(),
                    ascii = bytes.toAscii(),
                    byteCount = bytes.size,
                ),
            )
        }

        override fun onInfo(message: String) {
            append(
                BleLogEntry(
                    id = ++logSeq,
                    timeMillis = System.currentTimeMillis(),
                    kind = BleLogKind.INFO,
                    label = "系统",
                    payload = message,
                ),
            )
        }

        override fun onMtuChanged(mtu: Int) {
            this@BleDebuggerViewModel.mtu = mtu
        }

        override fun onFailure(message: String) {
            this@BleDebuggerViewModel.message = message
            append(
                BleLogEntry(
                    id = ++logSeq,
                    timeMillis = System.currentTimeMillis(),
                    kind = BleLogKind.ERROR,
                    label = "系统",
                    payload = message,
                ),
            )
        }
    }

    private fun append(entry: BleLogEntry) {
        logs = (logs + entry).takeLast(LOG_LIMIT)
    }
}
