# ToolBox

一个用 Jetpack Compose 编写的可扩展 Android 工具箱。

首页自动聚合所有已注册工具，支持搜索、收藏、最近使用与分类分组。新增工具不需要改动首页或导航代码。

## 技术栈

- Kotlin 2.0 + Jetpack Compose（Material 3，内置高对比度浅色/深色主题，可选动态取色）
- Navigation Compose
- DataStore Preferences（收藏、最近使用）
- OkHttp（网络请求）+ Coil（远程图片加载）+ ZXing（分享链接二维码）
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
│   └── network/                     # 磁力链预览、JMid 查询、免 Root 抓包（本机/内网代理）、局域网唤醒、内网端口扫描、局域网文件分享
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

### 内网设备（HTTP 代理）

抓包页面的「内网设备（代理）」模式用于抓取同一局域网内、你拥有或获授权的设备：

- 手机启动一个监听 `0.0.0.0:8899` 的 HTTP 代理，页面会列出手机当前的局域网
  IPv4 地址；在其他设备的 Wi-Fi 高级设置里添加手动代理（主机=手机 IP，端口=8899）。
- 只接受私有网段客户端（10/8、172.16/12、192.168/16），避免手机成为公共代理。
- 支持普通 HTTP（绝对 URI / origin-form）与 HTTPS 的 CONNECT 隧道：
  明文 HTTP 请求/响应会正常解码；HTTPS **只记录目标、SNI、端口和流量大小，不解密正文**。
  即使抓包手机已 Root 也一样：解密需要代理端实现 MITM，且目标设备安装并信任本应用的
  CA，当前模式没有实现。界面会在代理卡片、TLS 连接行和详情页明确标注这一点。
- 不支持的场景：不走系统代理的 App、QUIC/UDP、WebSocket Upgrade、透明代理，
  以及局域网内的被动流量。Android 未 Root 时无法开启混杂模式，VpnService
  也只覆盖本机，因此不存在“无需配置就抓整个局域网”的实现。
- 本模式与「本机设备（VPN）」互斥，运行期间不能切换；停止代理会断开所有连接。
- 代理同样只应在本机与目标设备都属于你的环境中使用，不要对公共 Wi-Fi 开放。

## 局域网唤醒（Wake-on-LAN）

`tools/network/wake/` 把「设备发现」和「Wake-on-LAN」合并成一个工具：

- 扫描通过 SSDP（239.255.255.250:1900）与 mDNS（224.0.0.251:5353）并行发现
  同一局域网的电视、电脑、NAS、打印机等；扫描期间持有 Wi-Fi MulticastLock，
  需要 `CHANGE_WIFI_MULTICAST_STATE` 权限（安装时自动授予）。
- SSDP 描述文件只允许访问私有网段，避免设备把请求引向公网地址。
- 魔术包为 6 字节 `0xFF` + MAC 重复 16 次，同时发往全局广播、当前子网定向
  广播、目标 IP，以及 7/9 端口；保存过的设备可在列表里一键唤醒。
- Android 无法读取其他设备的 MAC，保存目标时需要手动填写（可从设备标签或
  路由器后台查看）；扫描时会尽力从 `/proc/net/arp` 自动匹配，读不到不影响使用。
- 仅用于唤醒你拥有或获授权的设备；局域网扫描同理，不要对公共网络使用。

## 内网端口扫描

`tools/network/portscan/` 复用局域网发现结果，选中设备或手动输入 IP 后扫描端口：

- 目标只接受私有 IPv4（10/8、172.16/12、192.168/16），公网地址与域名会被拒绝，
  避免工具被用作公网批量扫描器。
- 默认扫描 33 个常见 TCP 端口（22、80、443、3389、5432、3306、6379 等），
  可追加自定义端口，支持 `8000-8100,9000` 写法，上限 100 个。
- TCP 采用 connect 探测：连接成功即「开放」，`Connection refused` 为「关闭」，
  超时或不可达为「被过滤」。并发 48，单端口超时 700ms。
- UDP 只探测 53/67/68/69/123/137/161/1900/5353/5355：收到响应才标记「开放」，
  ICMP 端口不可达为「关闭」，超时为「无响应，可能开放或被过滤」——UDP 无连接，
  不能把超时当作关闭。DNS/NTP/SSDP 会发送对应协议的探测包，其余端口发 1 字节。
- 每个端口都标注常见服务名（SSH、RDP、PostgreSQL、Redis 等）；未知端口显示
  「未知服务」，不会主动猜测 Banner。
- 扫描会产生额外的连接和日志，只用于你拥有或获授权的设备与网络。

## 局域网文件分享

`tools/network/fileshare/` 把手机变成临时的局域网下载站，一台设备可同时服务多台设备：

- 在工具中选择一个或多个文件后开启分享，手机监听 `0.0.0.0:8088`，页面列出
  `http://手机IP:8088/t/<随机令牌>/`；同一局域网内的其他设备用浏览器打开即可
  下载，不需要安装本应用，也没有接收端数量限制（并发上限 32）。
- 界面会把访问链接直接渲染成二维码，另一台设备扫码即可打开下载页，不必手动
  输入地址；手机同时有 Wi-Fi、热点等多个地址时，可以切换二维码对应的地址。
  扫码不方便时仍可复制链接。
- 链接带 8 位随机路径，停止分享后立即失效；服务只接受私有网段客户端
  （10/8、172.16/12、192.168/16）和本机回环，避免成为公共文件服务器。
- 文件通过 ContentResolver 流式读取，不复制到应用目录；大文件支持 HTTP Range
  断点/分段下载，未知大小时按连接关闭结束。
- 分享期间由前台服务维持，锁屏或切到后台仍可下载；通知栏可随时停止。
- 只提供下载，不提供上传；HTTP 明文传输，内容在局域网内可见。请只在自有或
  获授权的 Wi-Fi 使用，不要对公共网络开放，也不要分享敏感文件。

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