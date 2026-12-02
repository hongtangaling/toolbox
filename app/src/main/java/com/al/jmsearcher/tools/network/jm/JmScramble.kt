package com.al.jmsearcher.tools.network.jm

/**
 * 禁漫图片乱序（scramble）规则。
 *
 * 服务端会对较新章节的图片做横向切片重排，客户端按同一规则还原：
 * - 章节编号小于 [LEGACY_SCRAMBLE_ID]：原图，不做处理；
 * - 小于 [TEN_SEGMENT_THRESHOLD]：固定切成 10 片；
 * - 之后按 `md5("<章节号><文件名>")` 末位字符计算切片数。
 *
 * 规则与 jmcomic 的 `JmImageTool.get_num` 保持一致。
 */
internal object JmScramble {

    /** 旧图与乱序图的分界编号，同时也是接口未返回 scramble_id 时的回退值。 */
    const val LEGACY_SCRAMBLE_ID = 220_980L

    private const val TEN_SEGMENT_THRESHOLD = 268_850L
    private const val DIGEST_RANGE_THRESHOLD = 421_926L

    /**
     * 计算一张图片需要还原的横向切片数量，0 表示原图未乱序。
     *
     * @param scrambleId 接口返回的乱序分界值（通常为 220980）。
     * @param photoId 章节编号。
     * @param fileNameWithoutSuffix 不含扩展名的图片文件名，例如 `00001`。
     */
    fun segments(scrambleId: Long, photoId: Long, fileNameWithoutSuffix: String): Int {
        if (photoId < scrambleId) return 0
        if (photoId < TEN_SEGMENT_THRESHOLD) return 10

        val range = if (photoId < DIGEST_RANGE_THRESHOLD) 10 else 8
        val digest = JmQueryApi.md5Hex("$photoId$fileNameWithoutSuffix")
        val lastChar = digest.lastOrNull()?.code ?: return 0
        return (lastChar % range) * 2 + 2
    }
}