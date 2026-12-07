package com.al.jmsearcher.tools.server.ssh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SshMetricsTest {

    private val firstSample = """
        __JMSSH_METRICS_V1__
        __HOST__
        web01
        __UNAME__
        Linux 5.15.0-91-generic x86_64
        __CPUINFO__
        model name	: Intel(R) Xeon(R) CPU E5-2680 v4 @ 2.40GHz
        __NPROC__
        8
        __UPTIME__
        93784.52 745123.10
        __STAT__
        cpu  1000 20 300 8000 100 5 10 0 0 0
        __MEM__
        MemTotal:       16384000 kB
        MemFree:         2048000 kB
        MemAvailable:    8192000 kB
        Buffers:          100000 kB
        Cached:          3000000 kB
        SwapTotal:       2048000 kB
        SwapFree:        1024000 kB
        __LOAD__
        0.42 0.35 0.30 2/512 9876
        __DISK__
        Filesystem     1024-blocks     Used Available Capacity Mounted on
        /dev/sda1        103212320 45123456  52821120      47% /
        tmpfs              8151040        0   8151040       0% /dev/shm
        overlay          103212320 45123456  52821120      47% /var/lib/docker/overlay2/x
        __NET__
        Inter-|   Receive                                                |  Transmit
         face |bytes    packets errs drop fifo frame compressed multicast|bytes    packets errs drop fifo colls carrier compressed
            lo: 5000 50 0 0 0 0 0 0 5000 50 0 0 0 0 0 0
          eth0: 1000000 1000 0 0 0 0 0 0 2000000 2000 0 0 0 0 0 0
        __END__
    """.trimIndent()

    @Test
    fun `first sample parses host memory disk and network totals`() {
        val reading = parseSshMetrics(firstSample, previous = null, nowMs = 1_000L)
        val snapshot = reading.snapshot

        assertTrue(snapshot.hasData)
        assertEquals("web01", snapshot.hostName)
        assertEquals("Linux 5.15.0-91-generic x86_64", snapshot.uname)
        assertEquals("Intel(R) Xeon(R) CPU E5-2680 v4 @ 2.40GHz", snapshot.cpuModel)
        assertEquals(8, snapshot.cpuCores)
        assertEquals(93_784.52, snapshot.uptimeSeconds ?: 0.0, 0.01)

        // 第一次采样没有上一次计数器，CPU 与网速应为空。
        assertNull(snapshot.cpuPercent)
        assertNull(snapshot.netRxBytesPerSec)
        assertNull(snapshot.netTxBytesPerSec)

        assertEquals(16_384_000L * 1024, snapshot.memTotalBytes)
        assertEquals(8_192_000L * 1024, snapshot.memUsedBytes)
        assertEquals(50f, snapshot.memPercent ?: 0f, 0.01f)
        assertEquals(2_048_000L * 1024, snapshot.swapTotalBytes)
        assertEquals(1_024_000L * 1024, snapshot.swapUsedBytes)

        assertEquals(0.42f, snapshot.load1 ?: 0f, 0.001f)
        assertEquals(0.35f, snapshot.load5 ?: 0f, 0.001f)
        assertEquals(0.30f, snapshot.load15 ?: 0f, 0.001f)

        // tmpfs 与 overlay 被过滤，只保留真实磁盘。
        assertEquals(1, snapshot.disks.size)
        assertEquals("/", snapshot.disks.first().mountPoint)
        assertEquals(103_212_320L * 1024, snapshot.disks.first().totalBytes)

        // 回环接口不参与统计。
        assertEquals(1_000_000L, snapshot.netRxTotalBytes)
        assertEquals(2_000_000L, snapshot.netTxTotalBytes)
    }

    @Test
    fun `second sample computes cpu percent and network rates`() {
        val first = parseSshMetrics(firstSample, previous = null, nowMs = 1_000L)

        val secondSample = firstSample
            .replace("cpu  1000 20 300 8000 100 5 10 0 0 0", "cpu  1300 20 400 8500 100 5 10 0 0 0")
            .replace(
                "eth0: 1000000 1000 0 0 0 0 0 0 2000000 2000 0 0 0 0 0 0",
                "eth0: 1200000 1200 0 0 0 0 0 0 2600000 2600 0 0 0 0 0 0",
            )

        val second = parseSshMetrics(secondSample, previous = first.raw, nowMs = 3_000L)

        assertEquals(44.44f, second.snapshot.cpuPercent ?: 0f, 0.01f)
        assertEquals(100_000f, second.snapshot.netRxBytesPerSec ?: 0f, 0.01f)
        assertEquals(300_000f, second.snapshot.netTxBytesPerSec ?: 0f, 0.01f)
    }

    @Test
    fun `memory falls back to free buffers and cached without MemAvailable`() {
        val sample = """
            __JMSSH_METRICS_V1__
            __MEM__
            MemTotal:        1000 kB
            MemFree:          100 kB
            Buffers:           50 kB
            Cached:           150 kB
            __END__
        """.trimIndent()

        val snapshot = parseSshMetrics(sample, previous = null, nowMs = 1L).snapshot

        assertEquals(1000L * 1024, snapshot.memTotalBytes)
        assertEquals(700L * 1024, snapshot.memUsedBytes)
        assertEquals(70f, snapshot.memPercent ?: 0f, 0.01f)
    }

    @Test
    fun `empty output reports no data`() {
        val snapshot = parseSshMetrics("", previous = null, nowMs = 1L).snapshot

        assertFalse(snapshot.hasData)
        assertNull(snapshot.memPercent)
        assertTrue(snapshot.disks.isEmpty())
    }

    @Test
    fun `formatters use readable units`() {
        assertEquals("512 B", formatSshBytes(512L))
        assertEquals("1.5 KB", formatSshBytes(1536L))
        assertEquals("15.0 GB", formatSshBytes(15L * 1024 * 1024 * 1024))
        assertEquals("1.0 MB/s", formatSshRate(1024f * 1024f))
        assertEquals("--", formatSshRate(null))
        assertEquals("44%", formatSshPercent(44.4f))
        assertEquals("--", formatSshPercent(null))
        assertEquals("1 天 2 小时 3 分", formatSshUptime(93_784.0))
        assertEquals("5 分", formatSshUptime(300.0))
        assertEquals("0.42", formatSshLoad(0.423f))
        assertEquals("--", formatSshLoad(null))
    }
}