package com.al.jmsearcher.tools.network.jm

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JmQueryTest {

    // 由 Python 端用 jmcomic 相同算法生成，ts = 1700000000
    private val ts = 1700000000L
    private val cipher =
        "6MmN4ylz51HU0/EJFZV1t5F3xIyzypzWPnqHUPPLHUKmSxiDFif7Y4DoAtGqG3raIGZ0qQA99PAV" +
            "NyAz2WCN6JGWEUg/DRF5+jzJBdX0YSzytqP4xr9mzcVpJJXe5CIxYuLJI5c+Pk3g3e3G7TwDUtXfm6" +
            "KxrQgwA94CnZjVrxR7B8HVnlkdmeX18Z8jSLS0/RppfarOsl95Nkcm1Djr+GWtO7hptLTpJONIdnIVB" +
            "XkOR3bb+R0FG9rzInrm5NDVan76AhltyNEEWNJrlpQCzk6hu4FcYEeur/wq8IEghVCRpQkappsHJDSNu" +
            "GQ9y+RvqrUH2gCSvOmn8BKWpntwOUx503cdRYYiqDXvS32HMGTGd3Eg7YVPyzGtzcVTSJgUBHg0ffHAI" +
            "VMmratNZZxQUB1pnkMFLVwuhYvV0N6fTrw="

    @Test
    fun `解析纯数字 JM 号`() {
        assertEquals("638635", parseJmId("638635"))
        assertEquals("638635", parseJmId("  638635  "))
    }

    @Test
    fun `解析带前缀的 JM 号`() {
        assertEquals("638635", parseJmId("JM638635"))
        assertEquals("638635", parseJmId("jm638635"))
        assertEquals("638635", parseJmId("jm 638635"))
    }

    @Test
    fun `解析链接中的 JM 号`() {
        assertEquals("638635", parseJmId("https://18comic.vip/album/638635"))
        assertEquals("412038", parseJmId("https://18comic.vip/photo/412038"))
        assertEquals("638635", parseJmId("https://18comic.vip/?id=638635"))
    }

    @Test
    fun `无法识别的输入返回 null`() {
        assertNull(parseJmId(""))
        assertNull(parseJmId("abc"))
        assertNull(parseJmId("https://18comic.vip/"))
        assertNull(parseJmId("6386356386350"))
    }

    @Test
    fun `token 与 tokenparam 与 jmcomic 一致`() {
        assertEquals("1c6fa345eea2e10d5a30880ec2a7e0b3", JmQueryApi.jmToken(ts))
        assertEquals("1700000000,2.0.6", JmQueryApi.jmTokenParam(ts))
    }

    @Test
    fun `解密官方域名服务器响应`() {
        // 2026-12-02 从 rup4a04-c01.../newsvr-2025.txt 抓取的固定样本
        val payload =
            "X+bnzYIcwF6C7Rd3T7njPFBvkT4H81EH0c3oUaI+VfY/xrJrbyXX15mkjAS40zqWOl/veJpMfpo3" +
                "0gU8Jw+GyZdefWqj1sPEggG0hWo9ZzphaCAD4gcjiQ64Sj8jSDXMUG+RPgfzUQfRzehRoj5V9j/Gs" +
                "mtvJdfXmaSMBLjTOpY6X+94mkx+mjfSBTwnD4bJl159aqPWw8SCAbSFaj1nOuFOOHvn5SpItImdhUq" +
                "qPcROFSZZNmyYxKo/7jsWXih4cqQkFJ51CCQ2d2n0c5HmQbnHiWVbocBIrFlJXESb3baxEzIPMTjF/" +
                "wUMn+yhaGhE28TZfAuel4Qh4D2fOFNEmI2Yw2TzqLIMBOWgjTz2HFsOW/ZBhCU1QTr+X1OryKDEDPT" +
                "1PdGAM73RiEQZ6qi4Hwu1r6XYYyoHVJw1D5Zpn7Iw9QWEIlXFwvO5gPn8jcJs"

        val json = JSONObject(JmQueryApi.jmDecryptDomainServer(payload))
        val servers = json.getJSONArray("Server")
        assertTrue(servers.length() > 0)
        assertEquals("www.cdnutc.club", servers.getString(0))
    }

    @Test
    fun `解密并解析专辑响应`() {
        val plain = JmQueryApi.jmDecrypt(cipher, ts)
        val album = parseJmAlbum(
            decryptedJson = plain,
            coverBaseUrl = "https://cdn.example",
            fallbackId = "638635",
        )

        assertEquals("638635", album.id)
        assertEquals("Test Album", album.name)
        assertEquals(listOf("AuthorA"), album.authors)
        assertEquals(listOf("full-color"), album.tags)
        assertEquals("desc", album.description)
        assertEquals("1.2K", album.views)
        assertEquals("345", album.likes)
        assertEquals("6", album.commentCount)
        assertEquals("https://cdn.example/media/albums/638635.jpg", album.coverUrl)

        // 接口返回顺序是 2、1，解析后应按 sort 升序
        assertEquals(2, album.chapters.size)
        assertEquals("700001", album.chapters[0].id)
        assertEquals("Chapter 1", album.chapters[0].name)
        assertEquals("700002", album.chapters[1].id)
    }

    @Test
    fun `没有章节时用专辑自身作为单章`() {
        val album = parseJmAlbum(
            decryptedJson = """{"id": 1, "name": "单话本", "series": []}""",
            coverBaseUrl = "https://cdn.example",
            fallbackId = "1",
        )

        assertEquals(1, album.chapters.size)
        assertEquals("1", album.chapters[0].id)
        assertEquals("单话本", album.chapters[0].name)
    }
}