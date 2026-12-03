# ToolBox

一个用 Jetpack Compose 编写的可扩展 Android 工具箱。

首页自动聚合所有已注册工具，支持搜索、收藏、最近使用与分类分组。新增工具不需要改动首页或导航代码。

## 技术栈

- Kotlin 2.0 + Jetpack Compose（Material 3，内置高对比度浅色/深色主题，可选动态取色）
- Navigation Compose
- DataStore Preferences（收藏、最近使用）
- OkHttp（网络请求）+ Coil（远程图片加载）
- 单模块 + 分层包结构

## 目录结构

```
app/src/main/java/com/al/jmsearcher/
├── MainActivity.kt                  # 仅负责挂载 Compose 与主题
├── navigation/
│   └── AppNavHost.kt                # 首页 ↔ 工具页 路由
├── core/
│   ├── tool/                        # 工具基础设施
│   │   ├── Tool.kt                  # Tool 契约 + ToolMetadata + ToolNavigator
│   │   ├── ToolCategory.kt          # 分类（枚举顺序 = 首页分组顺序）
│   │   └── ToolRegistry.kt          # 唯一注册表 + 搜索
│   └── util/Clipboard.kt
├── data/
│   └── ToolPreferences.kt           # 收藏 / 最近使用持久化
├── feature/
│   ├── home/                        # 搜索 + 分类网格首页
│   └── tool/ToolScreen.kt           # 统一工具页骨架（标题栏、返回）
├── tools/                           # 各工具实现，按领域分包
│   ├── text/
│   ├── codec/
│   ├── developer/
│   └── network/                     # 磁力链预览、JMid 查询（章节预览与保存）、免 Root 抓包
└── ui/
    ├── components/                  # ToolBody、ToolCard、ResultBox
    └── theme/                       # 配色与排版
```

## 新增一个工具（3 步）

**第 1 步：在 `tools/<领域>/` 下创建工具**

```kotlin
object MyTool : Tool {

    override val metadata = ToolMetadata(
        id = "my-tool",                       // 全局唯一，建议 kebab-case
        name = "我的工具",
        description = "一句话说明它能做什么",
        category = ToolCategory.DEVELOPER,    // 决定首页分组
        icon = Icons.Outlined.Build,
        keywords = listOf("关键字", "keyword"), // 参与搜索
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        ToolBody(modifier) {
            // 工具界面；navigator.openTool("another-tool") 可跳转到其他工具
        }
    }
}
```

**第 2 步：注册到 `core/tool/ToolRegistry.kt`**

```kotlin
private val catalog: List<Tool> = listOf(
    TextCounterTool,
    Base64Tool,
    // ...
    MyTool,   // ← 加这一行
)
```

**第 3 步：运行。** 首页、搜索、收藏、最近使用会自动出现新工具。

## 网络抓包（免 Root）

`tools/network/capture/` 通过 `VpnService` 接管设备 TCP/UDP 流量，不需要 Root：

```
VpnService TUN ──tun2socks(gVisor)──> 本地 127.0.0.1 SOCKS5 ──> 应用直连（已排除在 VPN 外）
```

- 首次使用需要在系统弹窗中明确授权 VPN，抓包期间通知栏常驻前台服务，可随时停止。
- 本应用通过 `addDisallowedApplication` 排除在 VPN 外，因此 SOCKS5 转发不会回环；
  此时 `VpnService.protect()` 会返回 false，属于正常现象。
- TUN 的 fd 用 `detachFd()` 交给 tun2socks，由 `Engine.stop()` 负责关闭；
  Java 侧不能再关一次，否则 fd 复用会触发 fdsan 导致进程崩溃。
- 只覆盖 TCP/UDP：ICMP 等原始 IP 协议不会转发，TLS/QUIC 载荷保持加密。
- 列表内容全部在内存中，最多保留 300 条连接；可查看目标地址、SNI/HTTP Host、
  流量大小与原始字节的十六进制预览。
- 可读协议会额外解码成文本：DNS 的查询/应答（含 CNAME、A/AAAA 等解析结果）
  和明文 HTTP 的请求/响应；UDP DNS 按事务 ID 配对，保证查询与应答对应。
- keep-alive 连接上的多条请求/响应会按 `Content-Length`、chunked（含 trailer）
  分帧逐条解码，而不是只显示第一条；连接被复用时也能看到后续响应正文。
  仍受每方向 64KB 嗅探上限约束，超长连接靠后的报文可能被截断。
- 响应正文是图片（`Content-Type: image/*`）且完整落在抓包缓冲内时，详情页会直接
  渲染缩略预览；缓冲上限为每方向 64KB，更大的图片仍只显示头部和截断提示。
- 内置 Root 检测：点击后仅执行 `su -c id` 判断设备是否已有 Root，不会尝试提权；
  未 Root 时抓包行为不变。
- 检测到 Root 后可手动启用「HTTPS 解密」：把应用生成的自签 CA 通过 Root
  bind mount 到 `/system/etc/security/cacerts`，抓包时对 443/TCP 连接按 SNI
  动态签发证书做中间人解密，明文复用同一套请求/响应解码。证书固定、QUIC、
  HTTP/2-only 以及微信等私有协议仍可能无法解密；停止抓包不会自动卸载证书，
  用完需点「停止并卸载证书」。

## 约定

- 工具的 `id` 必须全局唯一，`ToolRegistry` 启动时会校验重复。
- `Content` 只实现主体内容；标题栏与返回键由 `ToolScreen` 统一提供。
- 表单型工具优先使用 `ToolBody`（自动滚动、避开键盘）。
- 输入 → 输出的工具优先使用 `ResultBox`（只读、可选中、自带复制）。
- 业务逻辑与 Compose UI 分离，放在工具自己的类/函数中，便于单元测试（参考 `TextStats`）。
- 新增分类时修改 `ToolCategory` 枚举即可；没有工具的分类会自动隐藏。
- 工具数据只持久化 id，删除工具不会导致本地数据损坏。
- 依赖第三方接口的工具需要在界面上标注数据来源（参考 `MagnetPreviewTool`）。
- 下载类工具要优先使用 MediaStore 写入公共目录；Android 9 及以下才申请存储权限（参考 `JmChapterSaver`）。

## 构建

```bash
./gradlew :app:assembleDebug
```