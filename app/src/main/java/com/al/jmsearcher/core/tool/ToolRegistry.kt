package com.al.jmsearcher.core.tool

import com.al.jmsearcher.tools.codec.Base64Tool
import com.al.jmsearcher.tools.codec.UrlCodecTool
import com.al.jmsearcher.tools.database.mysql.MySqlBrowserTool
import com.al.jmsearcher.tools.developer.HashTool
import com.al.jmsearcher.tools.developer.JsonFormatterTool
import com.al.jmsearcher.tools.device.ble.BleDebuggerTool
import com.al.jmsearcher.tools.device.noise.NoiseMeterTool
import com.al.jmsearcher.tools.device.remote.RemoteControlTool
import com.al.jmsearcher.tools.device.sensors.SensorDashboardTool
import com.al.jmsearcher.tools.entertainment.casino.CasinoTool
import com.al.jmsearcher.tools.entertainment.farm.FarmTool
import com.al.jmsearcher.tools.entertainment.fireworks.FireworksTool
import com.al.jmsearcher.tools.entertainment.stock.StockTool
import com.al.jmsearcher.tools.entertainment.tarot.TarotTool
import com.al.jmsearcher.tools.image.ImageCompressorTool
import com.al.jmsearcher.tools.image.exif.ExifTool
import com.al.jmsearcher.tools.network.capture.PacketCaptureTool
import com.al.jmsearcher.tools.network.diagnostics.NetworkDiagnosticsTool
import com.al.jmsearcher.tools.network.fileshare.LanFileShareTool
import com.al.jmsearcher.tools.network.jm.JmQueryTool
import com.al.jmsearcher.tools.network.magnet.MagnetPreviewTool
import com.al.jmsearcher.tools.network.portscan.PortScanTool
import com.al.jmsearcher.tools.network.wake.LanWakeTool
import com.al.jmsearcher.tools.network.webgrab.WebGrabberTool
import com.al.jmsearcher.tools.qr.QrWorkshopTool
import com.al.jmsearcher.tools.server.sftp.SftpBrowserTool
import com.al.jmsearcher.tools.server.ssh.SshTerminalTool
import com.al.jmsearcher.tools.simulate.probability.ProbabilitySimulatorTool
import com.al.jmsearcher.tools.text.TextCounterTool
import com.al.jmsearcher.tools.time.TimeTool

/**
 * 工具注册表 —— 整个工具箱唯一的注册入口。
 *
 * 新增工具只需要两步：
 * 1. 在 `tools/` 下创建实现 [Tool] 的对象；
 * 2. 把该对象加入下面的 [catalog] 列表。
 *
 * 首页、搜索、收藏、最近使用都会自动感知新工具。
 */
object ToolRegistry {

    private val catalog: List<Tool> = listOf(
        // 文本
        TextCounterTool,
        // 编码转换
        Base64Tool,
        UrlCodecTool,
        // 开发
        JsonFormatterTool,
        HashTool,
        MySqlBrowserTool,
        SshTerminalTool,
        SftpBrowserTool,
        // 时间
        TimeTool,
        // 网络
        MagnetPreviewTool,
        JmQueryTool,
        PacketCaptureTool,
        LanWakeTool,
        PortScanTool,
        NetworkDiagnosticsTool,
        WebGrabberTool,
        LanFileShareTool,
        // 设备
        RemoteControlTool,
        SensorDashboardTool,
        NoiseMeterTool,
        BleDebuggerTool,
        // 娱乐
        TarotTool,
        FireworksTool,
        FarmTool,
        StockTool,
        CasinoTool,
        // 其他
        QrWorkshopTool,
        ImageCompressorTool,
        ExifTool,
        ProbabilitySimulatorTool,
    )

    private val index: Map<String, Tool> = catalog.associateBy { it.metadata.id }

    init {
        val duplicates = catalog.groupBy { it.metadata.id }
            .filterValues { it.size > 1 }
            .keys
        require(duplicates.isEmpty()) { "存在重复的工具 id: $duplicates" }
    }

    /** 全部工具，按注册顺序返回。 */
    val all: List<Tool> get() = catalog

    fun find(id: String): Tool? = index[id]

    /** 首页搜索：匹配名称、描述、分类名与关键词。 */
    fun search(query: String): List<Tool> {
        val keyword = query.trim()
        if (keyword.isEmpty()) return emptyList()
        return catalog.filter { tool ->
            val meta = tool.metadata
            meta.name.contains(keyword, ignoreCase = true) ||
                meta.description.contains(keyword, ignoreCase = true) ||
                meta.category.label.contains(keyword, ignoreCase = true) ||
                meta.keywords.any { it.contains(keyword, ignoreCase = true) }
        }
    }
}