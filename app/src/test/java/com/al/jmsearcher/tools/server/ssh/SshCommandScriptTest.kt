package com.al.jmsearcher.tools.server.ssh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64

class SshCommandScriptTest {

    @Test
    fun `script changes directory and prints marker with final cwd`() {
        val script = buildSshScript(
            command = "ls -al",
            cwd = "/var/log",
            marker = "__MARK__",
        )

        assertTrue(script.startsWith("cd '/var/log' || exit 125\n"))
        assertTrue(script.contains("{\nls -al\n} 2>&1\n"))
        assertTrue(script.contains("printf '__MARK__%s\\n' \"\$PWD\""))
        assertTrue(script.contains("exit \$__jm_ssh_status"))
    }

    @Test
    fun `script without cwd does not emit cd`() {
        val script = buildSshScript("pwd", null, "__MARK__")
        assertFalse(script.contains("cd '"))
        assertTrue(script.contains("{\npwd\n} 2>&1\n"))
    }

    @Test
    fun `single quote is escaped for posix shell`() {
        assertEquals("'/tmp/it'\\''s'", shellSingleQuote("/tmp/it's"))
        assertEquals("'plain'", shellSingleQuote("plain"))
    }

    @Test
    fun `parse output removes marker and returns cwd`() {
        val raw = "total 0\ndrwxr-xr-x 2 root root 40\n__MARK__/tmp/test\n"
        val parsed = parseSshOutput(raw, "__MARK__")

        assertEquals("total 0\ndrwxr-xr-x 2 root root 40\n", parsed.output)
        assertEquals("/tmp/test", parsed.cwd)
    }

    @Test
    fun `parse output keeps text when command has no trailing newline`() {
        val parsed = parseSshOutput("hello__MARK__/root", "__MARK__")
        assertEquals("hello", parsed.output)
        assertEquals("/root", parsed.cwd)
    }

    @Test
    fun `parse output without marker returns raw text`() {
        val parsed = parseSshOutput("connection lost", "__MARK__")
        assertEquals("connection lost", parsed.output)
        assertNull(parsed.cwd)
    }

    @Test
    fun `sanitize removes ansi colors and carriage return progress`() {
        val raw = "\u001B[31mred\u001B[0m\n" +
            "progress 10%\rprogress 50%\rprogress 100%\n" +
            "abc\b\bZ\n"
        assertEquals("red\nprogress 100%\naZ", sanitizeSshOutput(raw))
    }

    @Test
    fun `abbreviate keeps tail of long path`() {
        val path = "/home/administrator/very/long/project/path"
        val abbreviated = abbreviateSshPath(path, 20)
        assertEquals(20, abbreviated.length)
        assertTrue(abbreviated.startsWith("…"))
        assertTrue(abbreviated.endsWith("project/path"))
        assertEquals("~", abbreviateSshPath(""))
    }

    @Test
    fun `decode utf8 prefix drops incomplete trailing characters`() {
        assertEquals("", decodeUtf8Prefix(byteArrayOf()))
        assertEquals("abc", decodeUtf8Prefix("abc".toByteArray(Charsets.UTF_8)))

        val chinese = "日志".toByteArray(Charsets.UTF_8)
        // 前 3 字节是完整的「日」，第 4 字节只是下一个字的开头。
        assertEquals("日", decodeUtf8Prefix(chinese.copyOfRange(0, 4)))
        assertEquals("日志", decodeUtf8Prefix(chinese))

        val emoji = "🚀".toByteArray(Charsets.UTF_8)
        assertEquals("", decodeUtf8Prefix(emoji.copyOfRange(0, 2)))
        assertEquals("🚀", decodeUtf8Prefix(emoji))
    }

    @Test
    fun `sha256 fingerprint matches openssh format`() {
        val keyBytes = "test-host-key".toByteArray()
        val keyBase64 = Base64.getEncoder().encodeToString(keyBytes)
        val digest = MessageDigest.getInstance("SHA-256").digest(keyBytes)
        val expected = "SHA256:" + Base64.getEncoder().encodeToString(digest).trimEnd('=')

        assertEquals(expected, sshKeyFingerprint(keyBase64))
        assertTrue(sshKeyFingerprint(keyBase64).startsWith("SHA256:"))
        assertFalse(sshKeyFingerprint(keyBase64).contains("="))
    }

    @Test
    fun `known hosts json round trips and skips invalid entries`() {
        val entries = listOf(
            SshKnownHost(
                host = "Example.COM",
                port = 22,
                algorithm = "ssh-ed25519",
                keyBase64 = "AAAA",
                addedAt = 123L,
            ),
            SshKnownHost(
                host = "10.0.0.2",
                port = 2222,
                algorithm = "rsa-sha2-256",
                keyBase64 = "BBBB",
                addedAt = 456L,
            ),
        )

        assertEquals(entries, decodeKnownHosts(encodeKnownHosts(entries)))
        assertEquals(emptyList<SshKnownHost>(), decodeKnownHosts("not-json"))
        assertEquals(
            listOf(entries.first()),
            decodeKnownHosts(
                """[{"host":"Example.COM","port":22,"algorithm":"ssh-ed25519","key":"AAAA","addedAt":123},
                   {"host":"","port":22,"algorithm":"x","key":"y"}]""",
            ),
        )
    }
}