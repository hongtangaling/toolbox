package com.al.jmsearcher.tools.network.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class CaptureResourceTest {

    @Test
    fun `按响应 Content-Type 分类`() {
        assertEquals(CaptureResource.IMAGE, classify("image/png"))
        assertEquals(CaptureResource.CSS, classify("text/css; charset=utf-8"))
        assertEquals(CaptureResource.JS, classify("application/javascript"))
        assertEquals(CaptureResource.FONT, classify("font/woff2"))
        assertEquals(CaptureResource.MEDIA, classify("video/mp4"))
        assertEquals(CaptureResource.MANIFEST, classify("application/manifest+json"))
        assertEquals(CaptureResource.WASM, classify("application/wasm"))
        assertEquals(CaptureResource.DOCUMENT, classify("text/html; charset=UTF-8"))
        assertEquals(CaptureResource.FETCH, classify("application/json; charset=UTF-8"))
        assertEquals(CaptureResource.FETCH, classify("application/xml"))
    }

    @Test
    fun `Content-Type 缺失时按扩展名兜底`() {
        assertEquals(CaptureResource.IMAGE, classify("", "/img/logo.PNG?x=1"))
        assertEquals(CaptureResource.JS, classify("", "/static/app.mjs"))
        assertEquals(CaptureResource.CSS, classify("", "/static/site.css"))
        assertEquals(CaptureResource.FONT, classify("", "/font/icon.woff2"))
        assertEquals(CaptureResource.DOCUMENT, classify("", "/index.html"))
        assertEquals(CaptureResource.FETCH, classify("", "/api/list.json"))
        assertEquals(CaptureResource.OTHER, classify("", "/api/data"))
    }

    @Test
    fun `WebSocket 握手优先于其他类型`() {
        assertEquals(CaptureResource.WEBSOCKET, classify("application/json", "/ws", true))
    }

    private fun classify(contentType: String, target: String = "/", webSocket: Boolean = false) =
        CaptureResource.classify(contentType, target, webSocket)
}