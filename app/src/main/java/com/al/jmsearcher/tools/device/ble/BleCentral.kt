package com.al.jmsearcher.tools.device.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build

/**
 * BLE 扫描。只负责发现设备，连接与读写交给 [BleConnection]。
 *
 * 扫描是持续回调而不是一次性的：设备每广播一包都会更新一次 RSSI，
 * 调用方按地址去重合并即可。所有蓝牙调用都可能因权限或适配器状态抛
 * `SecurityException`，这里统一兜住并转成可读错误。
 */
internal class BleCentral(private val context: Context) {

    private val manager: BluetoothManager? =
        context.getSystemService(BluetoothManager::class.java)

    val adapter: BluetoothAdapter? get() = manager?.adapter

    /** 本机是否具备 BLE 硬件。 */
    val supported: Boolean get() = adapter != null

    /** 蓝牙开关当前是否打开（关闭时扫描与连接都无法进行）。 */
    val enabled: Boolean get() = runCatching { adapter?.isEnabled == true }.getOrDefault(false)

    private var scanner: BluetoothLeScanner? = null
    private var callback: ScanCallback? = null

    var scanning: Boolean = false
        private set

    /**
     * 开始扫描。`onDevice` 可能被高频调用，调用方需要自己去重。
     *
     * @param onFailure 无法启动时给出原因，例如蓝牙关闭、缺少权限、系统拒绝。
     */
    @SuppressLint("MissingPermission")
    fun startScan(
        onDevice: (BleDevice) -> Unit,
        onFailure: (String) -> Unit,
    ) {
        if (scanning) return
        val active = adapter
        if (active == null) {
            onFailure("本机不支持蓝牙。")
            return
        }
        if (!enabled) {
            onFailure("请先打开蓝牙再扫描。")
            return
        }
        val leScanner = runCatching { active.bluetoothLeScanner }.getOrNull()
        if (leScanner == null) {
            onFailure("蓝牙未就绪，请关闭再打开蓝牙后重试。")
            return
        }

        val scanCallback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                runCatching { onDevice(result.toBleDevice()) }
            }

            override fun onScanFailed(errorCode: Int) {
                scanning = false
                scanner = null
                callback = null
                onFailure(scanFailureText(errorCode))
            }
        }

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        val started = runCatching {
            leScanner.startScan(emptyList(), settings, scanCallback)
            true
        }.getOrElse { error ->
            onFailure(
                when (error) {
                    is SecurityException -> "缺少蓝牙扫描权限，请重新授权。"
                    else -> "启动扫描失败：${error.message ?: error.javaClass.simpleName}"
                },
            )
            false
        }
        if (!started) return

        scanner = leScanner
        callback = scanCallback
        scanning = true
    }

    /** 停止扫描；重复调用是安全的。 */
    fun stopScan() {
        val activeScanner = scanner
        val activeCallback = callback
        scanner = null
        callback = null
        scanning = false
        if (activeScanner == null || activeCallback == null) return
        runCatching { activeScanner.stopScan(activeCallback) }
    }

    /**
     * 把扫描结果转成模型。
     *
     * 名称优先取广播包里的短名 —— 读取 `BluetoothDevice.name` 在部分设备上会触发
     * 额外的名称查询，扫描阶段能省则省。
     */
    @SuppressLint("MissingPermission")
    private fun ScanResult.toBleDevice(): BleDevice {
        val record = scanRecord
        val address = runCatching { device.address }.getOrNull().orEmpty()
        return BleDevice(
            address = address,
            name = record?.deviceName ?: runCatching { device.name }.getOrNull(),
            rssi = rssi,
            serviceUuids = record?.serviceUuids?.map { it.uuid.toString() }.orEmpty(),
            // API 26 起广播包会带可连接标志，更早的版本只能假定可连。
            connectable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) isConnectable else true,
            lastSeenAt = System.currentTimeMillis(),
        )
    }

    private fun scanFailureText(errorCode: Int): String = when (errorCode) {
        ScanCallback.SCAN_FAILED_ALREADY_STARTED -> "扫描已在进行中。"
        ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED -> "蓝牙栈注册失败，请重启蓝牙后重试。"
        ScanCallback.SCAN_FAILED_INTERNAL_ERROR -> "蓝牙扫描内部错误，请关闭再打开蓝牙。"
        ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED -> "本机不支持所请求的扫描参数。"
        ScanCallback.SCAN_FAILED_OUT_OF_HARDWARE_RESOURCES -> "蓝牙硬件资源不足，请减少同时扫描的应用。"
        ScanCallback.SCAN_FAILED_SCANNING_TOO_FREQUENTLY -> "扫描过于频繁，请稍等片刻再试。"
        else -> "扫描失败（错误码 $errorCode）。"
    }
}
