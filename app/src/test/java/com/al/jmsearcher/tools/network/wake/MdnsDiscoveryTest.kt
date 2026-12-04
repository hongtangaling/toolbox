package com.al.jmsearcher.tools.network.wake

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class MdnsDiscoveryTest {

    @Test
    fun `解析 PTR SRV A TXT 并聚合为设备`() {
        val instance = "客厅._googlecast._tcp.local"
        val packet = message(
            record(
                name = "_googlecast._tcp.local",
                type = 12,
                rdata = dnsName(instance),
            ),
            record(
                name = instance,
                type = 33,
                rdata = byteArrayOf(
                    0, 0, // priority
                    0, 0, // weight
                    0x1F, 0x49.toByte(), // port 8009
                ) + dnsName("tv.local"),
            ),
            record(
                name = "tv.local",
                type = 1,
                rdata = byteArrayOf(192.toByte(), 168.toByte(), 1, 50),
            ),
            record(
                name = instance,
                type = 16,
                rdata = txt("fn=客厅电视"),
            ),
        )

        val records = parseMdnsMessage(packet, 0, packet.size)
        assertNotNull(records)
        assertEquals(1, records!!.ptrs.size)
        assertEquals(1, records.srvs.size)
        assertEquals(1, records.addresses.size)
        assertEquals("客厅电视", records.txts.first().values["fn"])

        val devices = assembleMdnsDevices(records)
        assertEquals(1, devices.size)
        assertEquals("192.168.1.50", devices[0].address)
        assertEquals("客厅电视", devices[0].name)
        assertTrue(devices[0].detail.contains("Chromecast"))
        assertTrue(devices[0].detail.contains("8009"))
    }

    @Test
    fun `没有 SRV 时不生成无法定位的设备`() {
        val packet = message(
            record(
                name = "_http._tcp.local",
                type = 12,
                rdata = dnsName("printer._http._tcp.local"),
            ),
        )
        val records = parseMdnsMessage(packet, 0, packet.size)!!
        assertTrue(assembleMdnsDevices(records).isEmpty())
    }

    @Test
    fun `同名多服务按地址合并`() {
        val devices = listOf(
            LanDevice("192.168.1.60", "书房音箱", "mDNS", "AirPlay · 端口 7000"),
            LanDevice("192.168.1.60", "书房音箱", "mDNS", "AirPlay 音频 · 端口 5000"),
        )
        val merged = mergeSameAddress(devices)
        assertEquals(1, merged.size)
        assertTrue(merged[0].detail.contains("AirPlay"))
        assertTrue(merged[0].detail.contains("5000"))
    }

    private fun message(vararg records: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        writeU16(out, 0)
        writeU16(out, 0x8400)
        writeU16(out, 0)
        writeU16(out, records.size)
        writeU16(out, 0)
        writeU16(out, 0)
        records.forEach(out::write)
        return out.toByteArray()
    }

    private fun record(name: String, type: Int, rdata: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(dnsName(name))
        writeU16(out, type)
        writeU16(out, 1)
        writeU32(out, 120)
        writeU16(out, rdata.size)
        out.write(rdata)
        return out.toByteArray()
    }

    private fun dnsName(name: String): ByteArray {
        val out = ByteArrayOutputStream()
        name.split('.').filter { it.isNotEmpty() }.forEach { label ->
            val bytes = label.toByteArray(Charsets.UTF_8)
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0)
        return out.toByteArray()
    }

    private fun txt(value: String): ByteArray {
        val bytes = value.toByteArray(Charsets.UTF_8)
        return byteArrayOf(bytes.size.toByte()) + bytes
    }

    private fun writeU16(out: ByteArrayOutputStream, value: Int) {
        out.write((value shr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    private fun writeU32(out: ByteArrayOutputStream, value: Long) {
        out.write(((value shr 24) and 0xFF).toInt())
        out.write(((value shr 16) and 0xFF).toInt())
        out.write(((value shr 8) and 0xFF).toInt())
        out.write((value and 0xFF).toInt())
    }
}