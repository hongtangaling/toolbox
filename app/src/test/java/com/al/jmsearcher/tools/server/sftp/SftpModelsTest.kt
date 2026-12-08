package com.al.jmsearcher.tools.server.sftp

import com.jcraft.jsch.SftpException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SftpModelsTest {

    @Test
    fun `拼接远程路径兼容根目录与末尾斜杠`() {
        assertEquals("/home/app/readme.txt", remoteChildPath("/home/app", "readme.txt"))
        assertEquals("/root.txt", remoteChildPath("/", "root.txt"))
        assertEquals("/home/app/readme.txt", remoteChildPath("/home/app/", "readme.txt"))
        assertEquals("/home/app", remoteChildPath("/home", "app"))
    }

    @Test
    fun `归一化远程路径`() {
        assertEquals("/", normalizeRemotePath("/."))
        assertEquals("/home/app", normalizeRemotePath("/home/app/"))
        assertEquals("/home/app", normalizeRemotePath("/home/./app"))
        assertEquals("/home", normalizeRemotePath("/home/app/.."))
        assertEquals("/", normalizeRemotePath("../../.."))
        assertEquals("/srv/a", normalizeRemotePath("//srv//a//"))
    }

    @Test
    fun `求父目录`() {
        assertEquals("/home", remoteParentPath("/home/app"))
        assertEquals("/", remoteParentPath("/home"))
        assertEquals("/", remoteParentPath("/"))
        assertEquals("/", remoteParentPath("/home/"))
    }

    @Test
    fun `远程名称校验拒绝空名称与路径分隔符`() {
        assertNull(sftpNameError("report.txt"))
        assertEquals("名称不能为空", sftpNameError("   "))
        assertEquals("名称不能是 . 或 ..", sftpNameError(".."))
        assertEquals("名称不能包含 /", sftpNameError("a/b"))
        assertTrue(sftpNameError("a".repeat(MAX_SFTP_NAME_LENGTH + 1))!!.contains("255"))
    }

    @Test
    fun `上传名去掉本地路径并清理控制字符`() {
        assertEquals("photo.jpg", sanitizeSftpUploadName("C:\\Users\\me\\photo.jpg"))
        assertEquals("photo.jpg", sanitizeSftpUploadName("/sdcard/photo.jpg"))
        assertEquals("upload.bin", sanitizeSftpUploadName(".."))
        assertEquals("a_b", sanitizeSftpUploadName("a\u0000b"))
    }

    @Test
    fun `下载名阻止目录穿越并保留扩展名`() {
        assertEquals("passwd", sanitizeSftpDownloadName("../../etc/passwd"))
        assertEquals("a_b_c", sanitizeSftpDownloadName("a:b*c"))
        assertEquals("download.bin", sanitizeSftpDownloadName(".."))
        val longName = "x".repeat(200) + ".tar.gz"
        val cleaned = sanitizeSftpDownloadName(longName)
        assertTrue(cleaned.length <= 120)
        assertTrue(cleaned.endsWith(".gz"))
    }

    @Test
    fun `重名时追加序号且不破坏扩展名`() {
        val existing = listOf("report.txt", "report (1).txt")
        assertEquals("report (2).txt", uniqueSftpName("report.txt", existing))
        assertEquals("other.txt", uniqueSftpName("other.txt", existing))
        assertEquals("Makefile (1)", uniqueSftpName("Makefile", listOf("Makefile")))
    }

    @Test
    fun `目录排在文件前并可过滤隐藏项`() {
        val entries = listOf(
            entry("b.txt", isDirectory = false, size = 10, modified = 100),
            entry(".hidden", isDirectory = false, size = 5, modified = 300),
            entry("zdir", isDirectory = true, size = 0, modified = 50),
            entry("adir", isDirectory = true, size = 0, modified = 200),
            entry("a.txt", isDirectory = false, size = 20, modified = 400),
        )

        val visible = sortSftpEntries(entries, SftpSort.Name, showHidden = false)
        assertEquals(listOf("adir", "zdir", "a.txt", "b.txt"), visible.map { it.name })

        val withHidden = sortSftpEntries(entries, SftpSort.Modified, showHidden = true)
        assertEquals(listOf("adir", "zdir"), withHidden.take(2).map { it.name })
        assertEquals("a.txt", withHidden[2].name)
        assertEquals(".hidden", withHidden[3].name)
        assertEquals("b.txt", withHidden[4].name)
    }

    @Test
    fun `按大小排序且截断数量`() {
        val entries = listOf(
            entry("small", isDirectory = false, size = 1, modified = 1),
            entry("large", isDirectory = false, size = 100, modified = 2),
            entry("medium", isDirectory = false, size = 50, modified = 3),
        )
        val sorted = sortSftpEntries(
            entries,
            sort = SftpSort.Size,
            showHidden = true,
            limit = 2,
        )
        assertEquals(listOf("large", "medium"), sorted.map { it.name })
    }

    @Test
    fun `隐藏项统计不会被排序逻辑吞掉`() {
        val entries = listOf(
            entry(".git", isDirectory = true, size = 0, modified = 0),
            entry("main.kt", isDirectory = false, size = 1, modified = 0),
        )
        assertEquals(1, sortSftpEntries(entries, SftpSort.Name, showHidden = false).size)
        assertEquals(2, sortSftpEntries(entries, SftpSort.Name, showHidden = true).size)
    }

    @Test
    fun `判断目录自身与子目录`() {
        assertTrue(isSameOrChildPath("/home/app", "/home/app"))
        assertTrue(isSameOrChildPath("/home/app/", "/home/app/sub/file.txt"))
        assertTrue(isSameOrChildPath("/", "/etc"))
        assertFalse(isSameOrChildPath("/home/app", "/home/application"))
        assertFalse(isSameOrChildPath("/home/app", "/home"))
        assertFalse(isSameOrChildPath("/home/app", "/home/app2/sub"))
    }

    @Test
    fun `条目类型优先显示符号链接`() {
        assertEquals("文件", sftpEntryTypeLabel(entry("a.txt", false, 1, 0)))
        assertEquals("文件夹", sftpEntryTypeLabel(entry("dir", true, 0, 0)))
        assertEquals(
            "符号链接",
            sftpEntryTypeLabel(entry("link", false, 1, 0).copy(isLink = true)),
        )
    }

    @Test
    fun `SFTP 错误按错误码翻译成中文`() {
        val missing = SftpException(2, "No such file")
        assertEquals("打开目录失败：文件或目录不存在", mapSftpError(missing, "打开目录"))

        val denied = SftpException(3, "Permission denied")
        assertEquals("删除失败：权限不足", mapSftpError(denied, "删除"))

        val failure = SftpException(4, "SSH_FX_FAILURE: Failure")
        assertEquals("删除失败：服务器拒绝了该操作", mapSftpError(failure, "删除"))

        val generic = IOException("socket closed")
        assertEquals("下载失败：socket closed", mapSftpError(generic, "下载"))
        assertFalse(mapSftpError(generic, "下载").contains("null"))
    }

    private fun entry(
        name: String,
        isDirectory: Boolean,
        size: Long,
        modified: Long,
    ): SftpEntry = SftpEntry(
        name = name,
        path = "/home/$name",
        isDirectory = isDirectory,
        isLink = false,
        size = size,
        modifiedSeconds = modified,
        permissions = if (isDirectory) "drwxr-xr-x" else "-rw-r--r--",
        longName = "",
    )
}