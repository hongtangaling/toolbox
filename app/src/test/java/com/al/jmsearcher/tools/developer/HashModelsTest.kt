package com.al.jmsearcher.tools.developer

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HashModelsTest {

    private val abcMd5 = "900150983cd24fb0d6963f7d28e17f72"
    private val abcSha1 = "a9993e364706816aba3e25717850c26c9cd0d89d"
    private val abcSha256 = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val abcSha512 = "ddaf35a193617abacc417349ae20413112e6fa4e89a97ea20a9eeee64b55d39a" +
        "2192992a274fc1a836ba3c23a3feebbd454d4423643ce80e2a9ac94fa54ca49f"

    @Test
    fun knownVectorsForAbc() {
        assertEquals(abcMd5, hashText("abc", HashAlgorithm.MD5))
        assertEquals(abcSha1, hashText("abc", HashAlgorithm.SHA1))
        assertEquals(abcSha256, hashText("abc", HashAlgorithm.SHA256))
        assertEquals(abcSha512, hashText("abc", HashAlgorithm.SHA512))
    }

    @Test
    fun emptyTextHashesToEmptyDigest() {
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", hashText("", HashAlgorithm.MD5))
    }

    @Test
    fun allFourDigestsShareOnePass() {
        val values = hashTextAll("abc")

        assertEquals(4, values.size)
        assertEquals(abcMd5, values[HashAlgorithm.MD5])
        assertEquals(abcSha256, values[HashAlgorithm.SHA256])
    }

    @Test
    fun streamMatchesInMemoryHash() {
        val payload = "abc".repeat(5_000).toByteArray(Charsets.UTF_8)
        val streamed = hashStream(ByteArrayInputStream(payload))

        assertEquals(payload.size.toLong(), streamed.byteCount)
        assertEquals(hashBytesAll(payload), streamed.values)
        assertTrue(streamed.elapsedMillis >= 0)
    }

    @Test
    fun emptyStreamCountsZeroBytes() {
        val streamed = hashStream(ByteArrayInputStream(ByteArray(0)))

        assertEquals(0L, streamed.byteCount)
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", streamed.values[HashAlgorithm.MD5])
    }

    @Test
    fun progressReportsGrowingByteCounts() {
        val seen = mutableListOf<Long>()
        hashStream(ByteArrayInputStream(ByteArray(200_000)), onProgress = { seen += it })

        assertTrue(seen.isNotEmpty())
        assertEquals(200_000L, seen.last())
        assertEquals(seen.sorted(), seen)
    }

    @Test
    fun normalizesPastedChecksums() {
        assertEquals("abcd", normalizeHash("  SHA-256: AB CD  "))
        assertEquals(abcMd5, normalizeHash(abcMd5.uppercase()))
    }

    @Test
    fun detectsHexOnly() {
        assertTrue(isHexHash("0123456789abcdef"))
        assertFalse(isHexHash("0123456789abcdeg"))
        assertFalse(isHexHash(""))
    }

    @Test
    fun guessesAlgorithmByLength() {
        assertEquals(HashAlgorithm.MD5, HashAlgorithm.byHexLength(32))
        assertEquals(HashAlgorithm.SHA1, HashAlgorithm.byHexLength(40))
        assertEquals(HashAlgorithm.SHA256, HashAlgorithm.byHexLength(64))
        assertEquals(HashAlgorithm.SHA512, HashAlgorithm.byHexLength(128))
        assertNull(HashAlgorithm.byHexLength(33))
    }

    @Test
    fun matchesExpectedValueCaseInsensitively() {
        val values = hashTextAll("abc")

        assertEquals(HashAlgorithm.SHA256, matchAlgorithm(abcSha256.uppercase(), values))
        assertEquals(HashAlgorithm.MD5, matchAlgorithm(" $abcMd5 ", values))
    }

    @Test
    fun rejectsWrongOrMalformedExpected() {
        val values = hashTextAll("abc")

        assertNull(matchAlgorithm("0".repeat(64), values))
        assertNull(matchAlgorithm("not-a-hash", values))
        assertNull(matchAlgorithm("", values))
    }

    @Test
    fun formatsByteSizes() {
        assertEquals("512 B", formatByteSize(512))
        assertEquals("1.0 KB", formatByteSize(1_000))
        assertEquals("1.5 KB", formatByteSize(1_536))
        // 按 1000 进位，和系统文件管理器显示的大小一致
        assertEquals("48.4 MB", formatByteSize(48_440_000))
    }
}
