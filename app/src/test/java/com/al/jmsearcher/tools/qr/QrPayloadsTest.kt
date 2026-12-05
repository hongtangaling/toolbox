package com.al.jmsearcher.tools.qr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrPayloadsTest {

    @Test
    fun wifiPayloadEscapesReservedCharacters() {
        val payload = buildWifiPayload(
            ssid = "My;Net:work",
            password = "pa,ss\\word\"",
            security = WifiSecurity.WPA,
            hidden = false,
        )
        assertEquals("WIFI:T:WPA;S:My\\;Net\\:work;P:pa\\,ss\\\\word\\\";;", payload)
    }

    @Test
    fun wifiPayloadOpenNetworkOmitsPassword() {
        val payload = buildWifiPayload("Home", "", WifiSecurity.OPEN, hidden = false)
        assertEquals("WIFI:T:nopass;S:Home;;", payload)
    }

    @Test
    fun wifiPayloadHiddenAddsFlag() {
        val payload = buildWifiPayload("Home", "secret", WifiSecurity.WPA, hidden = true)
        assertEquals("WIFI:T:WPA;S:Home;P:secret;H:true;;", payload)
    }

    @Test
    fun wifiPayloadRequiresSsid() {
        assertNull(buildWifiPayload("   ", "x", WifiSecurity.WPA, hidden = false))
    }

    @Test
    fun wifiPayloadRoundTrips() {
        val payload = buildWifiPayload(
            ssid = "My;Net:work",
            password = "pa,ss\\word\"",
            security = WifiSecurity.WPA,
            hidden = true,
        )
        val parsed = parseQrContent(payload!!) as QrScanResult.Wifi
        assertEquals("My;Net:work", parsed.ssid)
        assertEquals("pa,ss\\word\"", parsed.password)
        assertEquals("WPA", parsed.security)
        assertTrue(parsed.hidden)
    }

    @Test
    fun contactPayloadEscapesValues() {
        val payload = buildContactPayload(
            name = "张;三",
            phone = "13800000000",
            email = "a@b.com",
            organization = "ACME, Inc",
        )!!
        assertTrue(payload.startsWith("BEGIN:VCARD\r\n"))
        assertTrue(payload.contains("N:张\\;三;;;;"))
        assertTrue(payload.contains("FN:张\\;三"))
        assertTrue(payload.contains("ORG:ACME\\, Inc"))
        assertTrue(payload.contains("TEL;TYPE=CELL:13800000000"))
        assertTrue(payload.contains("EMAIL:a@b.com"))
    }

    @Test
    fun contactPayloadRoundTrips() {
        val payload = buildContactPayload(
            name = "张;三",
            phone = "13800000000",
            email = "a@b.com",
            organization = "ACME, Inc",
        )!!
        val parsed = parseQrContent(payload) as QrScanResult.Contact
        assertEquals("张;三", parsed.name)
        assertEquals("13800000000", parsed.phone)
        assertEquals("a@b.com", parsed.email)
        assertEquals("ACME, Inc", parsed.organization)
    }

    @Test
    fun contactPayloadRequiresAtLeastOneField() {
        assertNull(buildContactPayload("", " ", "", ""))
    }

    @Test
    fun vCardWithoutFnFallsBackToN() {
        val text = "BEGIN:VCARD\nVERSION:3.0\nN:Doe;John;;;\nTEL:123\nEND:VCARD"
        val parsed = parseQrContent(text) as QrScanResult.Contact
        assertEquals("Doe John", parsed.name)
        assertEquals("123", parsed.phone)
    }

    @Test
    fun normalizeUrlAddsScheme() {
        assertEquals("https://example.com", normalizeUrl("  example.com "))
        assertEquals("https://example.com/a", normalizeUrl("example.com/a"))
        assertEquals("http://example.com", normalizeUrl("http://example.com"))
        assertEquals("HTTPS://example.com", normalizeUrl("HTTPS://example.com"))
        assertNull(normalizeUrl("   "))
    }

    @Test
    fun parseQrContentClassifiesCommonFormats() {
        assertTrue(parseQrContent("https://example.com") is QrScanResult.Link)
        assertTrue(parseQrContent("http://example.com") is QrScanResult.Link)

        val text = parseQrContent("  hello world  ") as QrScanResult.Text
        assertEquals("hello world", text.raw)

        // SSID 为空时不能当成 Wi-Fi，退化为文本。
        assertTrue(parseQrContent("WIFI:T:WPA;S:;P:x;;") is QrScanResult.Text)
    }

    @Test
    fun wifiSecurityLabelMapsCommonTokens() {
        assertEquals("无密码", wifiSecurityLabel("nopass"))
        assertEquals("无密码", wifiSecurityLabel(null))
        assertEquals("WEP", wifiSecurityLabel("WEP"))
        assertEquals("WPA/WPA2", wifiSecurityLabel("WPA2-EAP"))
        assertEquals("WPA3-SAE", wifiSecurityLabel("WPA3-SAE"))
    }
}