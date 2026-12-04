package com.al.jmsearcher.tools.network.wake

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SsdpDiscoveryTest {

    @Test
    fun `解析 SSDP 应答头`() {
        val response = parseSsdpResponse(
            "HTTP/1.1 200 OK\r\n" +
                "CACHE-CONTROL: max-age=1800\r\n" +
                "LOCATION: http://192.168.1.1:1900/desc.xml\r\n" +
                "SERVER: Linux/3.14 UPnP/1.0 MiniDLNA/1.1\r\n" +
                "ST: urn:schemas-upnp-org:device:MediaServer:1\r\n" +
                "USN: uuid:abc::urn:schemas-upnp-org:device:MediaServer:1\r\n" +
                "\r\n",
            "192.168.1.1",
        )

        assertEquals("192.168.1.1", response!!.address)
        assertEquals("http://192.168.1.1:1900/desc.xml", response.location)
        assertEquals("uuid:abc::urn:schemas-upnp-org:device:MediaServer:1", response.usn)
        assertTrue(response.server!!.startsWith("Linux/3.14"))
    }

    @Test
    fun `非 200 应答被忽略`() {
        assertNull(parseSsdpResponse("HTTP/1.1 404 Not Found\r\n\r\n", "192.168.1.1"))
        assertNull(parseSsdpResponse("", null))
    }

    @Test
    fun `从描述文件提取名称并解码实体`() {
        val xml = """
            <root>
              <device>
                <friendlyName>客厅 &amp; 书房 NAS</friendlyName>
                <modelName>DS220+</modelName>
              </device>
            </root>
        """.trimIndent()
        assertEquals("客厅 & 书房 NAS", decodeXmlEntities(xmlTag(xml, "friendlyName")!!))
        assertEquals("DS220+", xmlTag(xml, "modelName"))
    }

    @Test
    fun `只允许 http 描述地址`() {
        assertEquals("192.168.1.1", locationHost("http://192.168.1.1:1900/desc.xml"))
        assertNull(locationHost("https://example.com/desc.xml"))
        assertNull(locationHost("not a url"))
    }

    @Test
    fun `识别私有网段`() {
        assertTrue(isPrivateIpv4("192.168.1.1"))
        assertTrue(isPrivateIpv4("10.0.0.8"))
        assertTrue(isPrivateIpv4("172.20.1.1"))
        assertTrue(isPrivateIpv4("169.254.1.1"))
        assertTrue(!isPrivateIpv4("8.8.8.8"))
        assertTrue(!isPrivateIpv4("172.32.1.1"))
    }
}