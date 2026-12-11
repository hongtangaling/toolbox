package com.al.jmsearcher.tools.device.ble

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** BLE 工具中不依赖 Android 运行时的纯逻辑：十六进制、UUID 命名、信号分档与权限分支。 */
class BleModelsTest {

    @Test
    fun `十六进制解析支持空格与 0x 前缀`() {
        val bytes = parseHex("AA 0x1F ff")
        assertArrayEquals(byteArrayOf(0xAA.toByte(), 0x1F, 0xFF.toByte()), bytes)
    }

    @Test
    fun `十六进制解析允许逗号冒号与换行分隔`() {
        val bytes = parseHex("01,02:03\n04")
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), bytes)
    }

    @Test
    fun `十六进制长度为奇数时整体拒绝`() {
        assertNull(parseHex("ABC"))
        assertNull(parseHex("0x1"))
    }

    @Test
    fun `空白与非法字符返回 null`() {
        assertNull(parseHex(""))
        assertNull(parseHex("   "))
        assertNull(parseHex("zz"))
    }

    @Test
    fun `字节转十六进制为大写空格分隔`() {
        assertEquals("0A FF 00", byteArrayOf(0x0A, 0xFF.toByte(), 0x00).toHex())
        assertEquals("", ByteArray(0).toHex())
    }

    @Test
    fun `十六进制与解析可以往返`() {
        val source = byteArrayOf(0x00, 0x7F, 0x80.toByte(), 0xFF.toByte())
        assertArrayEquals(source, parseHex(source.toHex()))
    }

    @Test
    fun `ASCII 预览把不可打印字节替换为点`() {
        val bytes = byteArrayOf('O'.code.toByte(), 'K'.code.toByte(), 0x00, 0x1F)
        assertEquals("OK..", bytes.toAscii())
    }

    @Test
    fun `标准 UUID 能取出 16 位短码`() {
        assertEquals("180f", GattUuids.shortCode("0000180F-0000-1000-8000-00805F9B34FB"))
        assertEquals("2a19", GattUuids.shortCode("00002a19-0000-1000-8000-00805f9b34fb"))
    }

    @Test
    fun `自定义 128 位 UUID 没有短码`() {
        assertNull(GattUuids.shortCode("6e400001-b5a3-f393-e0a9-e50e24dcca9e"))
        assertNull(GattUuids.shortCode("FFE0"))
    }

    @Test
    fun `已知服务与特征值有中文名`() {
        assertEquals("电池", GattUuids.serviceLabel("0000180f-0000-1000-8000-00805f9b34fb"))
        assertEquals("电量", GattUuids.characteristicLabel("00002a19-0000-1000-8000-00805f9b34fb"))
    }

    @Test
    fun `未收录的 UUID 归为自定义`() {
        assertEquals("自定义服务", GattUuids.serviceLabel("0000ffe0-0000-1000-8000-00805f9b34fb"))
        assertEquals("自定义特征", GattUuids.characteristicLabel("0000ffe1-0000-1000-8000-00805f9b34fb"))
    }

    @Test
    fun `CCCD 描述符单独命名`() {
        assertEquals("客户端配置", GattUuids.descriptorLabel(GattUuids.CCCD))
        assertEquals("描述符", GattUuids.descriptorLabel("00002901-0000-1000-8000-00805f9b34fb"))
    }

    @Test
    fun `属性位映射成中文标签`() {
        val properties = GattProperty.READ or GattProperty.WRITE or GattProperty.NOTIFY
        assertEquals(listOf("读", "写", "通知"), GattProperty.labels(properties))
        assertTrue(GattProperty.canRead(properties))
        assertTrue(GattProperty.canWrite(properties))
        assertTrue(GattProperty.canNotify(properties))
        assertTrue(GattProperty.writeType(properties))
    }

    @Test
    fun `只有通知属性时不可读写`() {
        val properties = GattProperty.NOTIFY
        assertFalse(GattProperty.canRead(properties))
        assertFalse(GattProperty.canWrite(properties))
        assertFalse(GattProperty.writeType(properties))
    }

    @Test
    fun `无响应写入的没有带响应写属性`() {
        val properties = GattProperty.WRITE_NO_RESPONSE
        assertTrue(GattProperty.canWrite(properties))
        assertFalse(GattProperty.writeType(properties))
    }

    @Test
    fun `信号格数按阈值分档`() {
        assertEquals(4, signalBars(-40))
        assertEquals(3, signalBars(-60))
        assertEquals(2, signalBars(-75))
        assertEquals(1, signalBars(-85))
        assertEquals(0, signalBars(-95))
    }

    @Test
    fun `信号文案随档位变化`() {
        assertEquals("极强", signalLabel(-50))
        assertEquals("很弱", signalLabel(-100))
    }

    @Test
    fun `设备按信号从强到弱排序`() {
        val devices = listOf(
            device("C", -90),
            device("A", -40),
            device("B", -70),
        )
        assertEquals(listOf("A", "B", "C"), sortDevices(devices).map { it.address })
    }

    @Test
    fun `没有广播名称时给出占位文案`() {
        assertEquals("未命名设备", device("AA", -50).copy(name = null).displayName)
        assertEquals("未命名设备", device("AA", -50).copy(name = " ").displayName)
        assertEquals("手环", device("AA", -50).copy(name = "手环").displayName)
    }

    @Test
    fun `Android 12 起只需要附近的设备权限`() {
        val modern = BlePermissions.requiredPermissions(31)
        assertTrue(modern.contains(android.Manifest.permission.BLUETOOTH_SCAN))
        assertTrue(modern.contains(android.Manifest.permission.BLUETOOTH_CONNECT))
        assertFalse(modern.contains(android.Manifest.permission.ACCESS_FINE_LOCATION))
    }

    @Test
    fun `Android 11 及以下扫描需要定位权限`() {
        val legacy = BlePermissions.requiredPermissions(30)
        assertEquals(
            listOf(android.Manifest.permission.ACCESS_FINE_LOCATION),
            legacy,
        )
    }

    private fun device(address: String, rssi: Int) = BleDevice(
        address = address,
        name = address,
        rssi = rssi,
        serviceUuids = emptyList(),
        connectable = true,
        lastSeenAt = 0L,
    )
}
