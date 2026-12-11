package com.al.jmsearcher.tools.device.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import java.util.UUID

/**
 * 单台设备的 GATT 会话：连接、发现服务、读写、订阅通知。
 *
 * 两条硬约束决定了这里的写法：
 *
 * 1. **同一时刻只能有一个未完成的 GATT 操作**，否则后续请求会被系统直接丢弃并返回 false。
 *    所以所有操作都进队列，等回调到达才放行下一条。
 * 2. **无响应写入（WRITE_NO_RESPONSE）不一定回调**，等它会把队列卡死；
 *    这类写入发出后即视为完成，只记录本地确认。
 *
 * 连接断开后再次使用本对象不会重连，ViewModel 会重建一个新的会话。
 */
@Suppress("DEPRECATION")
internal class BleConnection(
    private val context: Context,
    private val device: BluetoothDevice,
    private val listener: Listener,
) {

    interface Listener {
        fun onStateChanged(state: BleConnectionState)
        fun onServicesDiscovered(services: List<BleService>)
        fun onValue(kind: BleLogKind, label: String, bytes: ByteArray)
        fun onInfo(message: String)
        fun onMtuChanged(mtu: Int)
        fun onFailure(message: String)
    }

    private sealed interface GattOp {
        class Read(val characteristic: BluetoothGattCharacteristic) : GattOp

        class Write(
            val characteristic: BluetoothGattCharacteristic,
            val value: ByteArray,
            val withResponse: Boolean,
        ) : GattOp

        class Notify(
            val characteristic: BluetoothGattCharacteristic,
            val enable: Boolean,
        ) : GattOp

        class Mtu(val mtu: Int) : GattOp
    }

    private enum class OpResult { STARTED, DONE, FAILED }

    private var gatt: BluetoothGatt? = null
    private var closed = false

    private val queue = ArrayDeque<GattOp>()
    private var running: GattOp? = null

    var state: BleConnectionState = BleConnectionState.IDLE
        private set

    /** 发起连接。已连接或正在连接时重复调用会被忽略。 */
    @SuppressLint("MissingPermission")
    fun connect() {
        if (gatt != null) return
        closed = false
        updateState(BleConnectionState.CONNECTING)
        val created = runCatching {
            device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        }.getOrElse { error ->
            listener.onFailure(
                if (error is SecurityException) {
                    "缺少蓝牙连接权限，请重新授权。"
                } else {
                    "发起连接失败：${error.message ?: error.javaClass.simpleName}"
                },
            )
            null
        }
        if (created == null) {
            updateState(BleConnectionState.IDLE)
            return
        }
        gatt = created
    }

    /** 主动断开；之后所有回调都被忽略。 */
    @SuppressLint("MissingPermission")
    fun disconnect() {
        val active = gatt
        queue.clear()
        running = null
        if (active != null) runCatching { active.disconnect() }
        release()
        updateState(BleConnectionState.DISCONNECTED)
    }

    fun read(serviceUuid: String, characteristicUuid: String) {
        val characteristic = find(serviceUuid, characteristicUuid) ?: return
        post(GattOp.Read(characteristic))
    }

    fun write(
        serviceUuid: String,
        characteristicUuid: String,
        value: ByteArray,
        withResponse: Boolean,
    ) {
        val characteristic = find(serviceUuid, characteristicUuid) ?: return
        if (value.isEmpty()) {
            listener.onFailure("写入内容为空。")
            return
        }
        post(GattOp.Write(characteristic, value, withResponse))
    }

    fun setNotify(serviceUuid: String, characteristicUuid: String, enable: Boolean) {
        val characteristic = find(serviceUuid, characteristicUuid) ?: return
        if (enable && !GattProperty.canNotify(characteristic.properties)) {
            listener.onFailure("该特征值不支持通知。")
            return
        }
        post(GattOp.Notify(characteristic, enable))
    }

    fun requestMtu(mtu: Int) {
        post(GattOp.Mtu(mtu.coerceIn(23, 517)))
    }

    private fun find(
        serviceUuid: String,
        characteristicUuid: String,
    ): BluetoothGattCharacteristic? {
        val active = gatt ?: run {
            listener.onFailure("尚未连接设备。")
            return null
        }
        val service = runCatching {
            active.getService(UUID.fromString(serviceUuid))
        }.getOrNull() ?: run {
            listener.onFailure("找不到该服务。")
            return null
        }
        val characteristic = runCatching {
            service.getCharacteristic(UUID.fromString(characteristicUuid))
        }.getOrNull() ?: run {
            listener.onFailure("找不到该特征值。")
            return null
        }
        return characteristic
    }

    private fun post(op: GattOp) {
        queue.addLast(op)
        pump()
    }

    private fun pump() {
        if (closed || running != null) return
        val active = gatt ?: return
        val next = queue.removeFirstOrNull() ?: return
        running = next
        var failureHint: String? = null
        val result = runCatching { execute(active, next) }.getOrElse { error ->
            failureHint = if (error is SecurityException) {
                "蓝牙权限已被撤销，请重新授权。"
            } else {
                "指令执行失败：${error.message ?: error.javaClass.simpleName}"
            }
            OpResult.FAILED
        }
        when (result) {
            OpResult.STARTED -> Unit
            OpResult.DONE -> {
                running = null
                pump()
            }
            OpResult.FAILED -> {
                running = null
                queue.clear()
                listener.onFailure(failureHint ?: "指令发送失败，连接可能已断开。")
            }
        }
    }

    /** 当前操作结束，放行下一条。 */
    private fun finish() {
        running = null
        pump()
    }

    @SuppressLint("MissingPermission")
    private fun execute(active: BluetoothGatt, op: GattOp): OpResult = when (op) {
        is GattOp.Read -> {
            if (active.readCharacteristic(op.characteristic)) OpResult.STARTED else OpResult.FAILED
        }

        is GattOp.Write -> executeWrite(active, op)
        is GattOp.Notify -> executeNotify(active, op)
        is GattOp.Mtu -> {
            if (active.requestMtu(op.mtu)) OpResult.STARTED else OpResult.FAILED
        }
    }

    @SuppressLint("MissingPermission")
    private fun executeWrite(active: BluetoothGatt, op: GattOp.Write): OpResult {
        val type = if (op.withResponse) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }
        val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            active.writeCharacteristic(op.characteristic, op.value, type) ==
                BluetoothGatt.GATT_SUCCESS
        } else {
            op.characteristic.value = op.value
            op.characteristic.writeType = type
            active.writeCharacteristic(op.characteristic)
        }
        if (!started) {
            listener.onValue(BleLogKind.ERROR, labelOf(op.characteristic), op.value)
            return OpResult.FAILED
        }
        if (op.withResponse) return OpResult.STARTED

        // 无响应写入没有可靠的完成回调，发出即记一条，避免队列空等。
        listener.onValue(BleLogKind.WRITE, labelOf(op.characteristic), op.value)
        return OpResult.DONE
    }

    @SuppressLint("MissingPermission")
    private fun executeNotify(active: BluetoothGatt, op: GattOp.Notify): OpResult {
        val characteristic = op.characteristic
        if (!active.setCharacteristicNotification(characteristic, op.enable)) {
            listener.onFailure("无法切换本地通知开关。")
            return OpResult.FAILED
        }
        val cccd = runCatching {
            characteristic.getDescriptor(UUID.fromString(GattUuids.CCCD))
        }.getOrNull()
        if (cccd == null) {
            // 少数特征值没有 CCCD，只能依赖本地开关；设备若主动推送仍能收到。
            listener.onInfo(
                if (op.enable) "已打开本地通知（该特征值没有 CCCD，能否收到取决于设备）"
                else "已关闭本地通知",
            )
            return OpResult.DONE
        }
        val payload = when {
            !op.enable -> BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
            characteristic.properties and GattProperty.INDICATE != 0 ->
                BluetoothGattDescriptor.ENABLE_INDICATION_VALUE

            else -> BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        }
        val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            active.writeDescriptor(cccd, payload) == BluetoothGatt.GATT_SUCCESS
        } else {
            cccd.value = payload
            active.writeDescriptor(cccd)
        }
        return if (started) OpResult.STARTED else OpResult.FAILED
    }

    private val callback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (closed) return
            when {
                newState == BluetoothProfile.STATE_CONNECTED &&
                    status == BluetoothGatt.GATT_SUCCESS -> {
                    updateState(BleConnectionState.CONNECTED)
                    listener.onInfo("已连接 ${device.address}")
                    val discovering = runCatching { gatt.discoverServices() }.getOrDefault(false)
                    if (discovering) {
                        updateState(BleConnectionState.DISCOVERING)
                    } else {
                        listener.onFailure("无法开始发现服务，设备可能需要重新连接。")
                    }
                }

                newState == BluetoothProfile.STATE_DISCONNECTED -> {
                    release()
                    updateState(BleConnectionState.DISCONNECTED)
                    listener.onInfo(
                        if (status == BluetoothGatt.GATT_SUCCESS) "设备已断开"
                        else "设备已断开（状态码 $status）",
                    )
                }

                status != BluetoothGatt.GATT_SUCCESS -> {
                    listener.onFailure(connectionFailureText(status))
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (closed) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                listener.onFailure("发现服务失败（状态码 $status），可尝试重新连接。")
                return
            }
            val services = gatt.services.map { service ->
                val serviceUuid = service.uuid.toString()
                BleService(
                    uuid = serviceUuid,
                    name = GattUuids.serviceLabel(serviceUuid),
                    characteristics = service.characteristics.map { characteristic ->
                        val uuid = characteristic.uuid.toString()
                        BleCharacteristic(
                            uuid = uuid,
                            name = GattUuids.characteristicLabel(uuid),
                            properties = characteristic.properties,
                            descriptors = characteristic.descriptors.map { descriptor ->
                                val descriptorUuid = descriptor.uuid.toString()
                                BleDescriptor(
                                    uuid = descriptorUuid,
                                    name = GattUuids.descriptorLabel(descriptorUuid),
                                )
                            },
                        )
                    },
                )
            }
            listener.onServicesDiscovered(services)
            listener.onInfo("发现 ${services.size} 个服务、${services.sumOf { it.characteristics.size }} 个特征值")
            updateState(BleConnectionState.READY)
            finish()
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int,
        ) {
            if (closed) return
            handleRead(characteristic, value, status)
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            if (closed) return
            handleRead(characteristic, characteristic.value ?: ByteArray(0), status)
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            if (closed) return
            // 无响应写入已经在发出时记录过，这里只处理带响应写入的回调，避免重复两条。
            val op = running as? GattOp.Write
            if (op != null && op.withResponse) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    listener.onFailure("写入失败（状态码 $status）")
                } else {
                    listener.onValue(BleLogKind.WRITE, labelOf(characteristic), op.value)
                }
            }
            finish()
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            if (closed) return
            // 通知是持续推送的，不占用队列。
            listener.onValue(BleLogKind.NOTIFY, labelOf(characteristic), value)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            if (closed) return
            listener.onValue(
                BleLogKind.NOTIFY,
                labelOf(characteristic),
                characteristic.value ?: ByteArray(0),
            )
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            if (closed) return
            handleDescriptorWrite(descriptor, status)
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            if (closed) return
            if (status == BluetoothGatt.GATT_SUCCESS) {
                listener.onMtuChanged(mtu)
                listener.onInfo("MTU 已协商为 $mtu 字节")
            } else {
                listener.onFailure("MTU 协商失败（状态码 $status），部分设备只接受默认值。")
            }
            finish()
        }
    }

    private fun handleRead(
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray?,
        status: Int,
    ) {
        if (status != BluetoothGatt.GATT_SUCCESS) {
            listener.onFailure("读取失败（状态码 $status）")
        } else {
            listener.onValue(BleLogKind.READ, labelOf(characteristic), value ?: ByteArray(0))
        }
        finish()
    }

    private fun handleDescriptorWrite(descriptor: BluetoothGattDescriptor, status: Int) {
        val op = running
        if (status != BluetoothGatt.GATT_SUCCESS) {
            listener.onFailure("订阅设置失败（状态码 $status）")
        } else if (op is GattOp.Notify) {
            listener.onInfo(
                if (op.enable) {
                    "已订阅「${labelOf(op.characteristic)}」，等待设备推送"
                } else {
                    "已取消订阅「${labelOf(op.characteristic)}」"
                },
            )
        }
        finish()
    }

    /** 释放底层连接。关闭后所有回调都会被忽略，避免重复通知界面。 */
    @SuppressLint("MissingPermission")
    private fun release() {
        closed = true
        val active = gatt
        gatt = null
        queue.clear()
        running = null
        if (active != null) runCatching { active.close() }
    }

    private fun updateState(next: BleConnectionState) {
        state = next
        listener.onStateChanged(next)
    }

    private fun labelOf(characteristic: BluetoothGattCharacteristic): String {
        val uuid = characteristic.uuid.toString()
        val name = GattUuids.characteristicLabel(uuid)
        val code = GattUuids.shortCode(uuid)?.uppercase()
        return if (code != null) "$name 0x$code" else name
    }

    private fun connectionFailureText(status: Int): String = when (status) {
        133 -> "连接失败（133）：信号弱、设备已被其他主机占用，或需要重新上电后重试。"
        257 -> "连接失败（257）：设备未完成配对或服务不可用。"
        else -> "连接异常（状态码 $status）。"
    }
}
