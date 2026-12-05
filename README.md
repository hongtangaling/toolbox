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
│   ├── device/                      # 远程控屏（MediaProjection + 无障碍手势 + MJPEG）
│   └── network/                     # 磁力链预览、JMid 查询、免 Root 抓包（本机/内网代理）、局域网唤醒、内网端口扫描、文件分享（局域网/公网 IPv6/P2P 直连）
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

## 文件分享（局域网 / 公网 IPv6 / P2P 直连）

`tools/network/fileshare/` 把手机变成临时的下载站，一台设备可同时服务多台设备。
工具顶部提供三个标签，开始分享前自行选择：

- **局域网传输**：手机监听 `0.0.0.0:8088`，页面列出
  `http://手机IP:8088/t/<随机令牌>/`；同一局域网内的其他设备用浏览器打开即可
  下载，不需要安装本应用，也没有接收端数量限制（并发上限 32）。
  除 10/8、172.16/12、192.168/16 外，也接受 100.64/10 网段的客户端；
  两端安装 Tailscale 等虚拟局域网后，即使双方都在运营商 CGNAT 后面，也可以
  用手机的 100.x 地址直接下载，不需要公网 IP 或端口映射。
- **非局域网传输**：手机监听 `[::]:8088`，检测当前全局 IPv6 地址（2000::/3），
  生成 `http://[IPv6地址]:8088/t/<随机令牌>/`。双方都有可用的全局 IPv6 且
  网络允许入站时，可以跨网络直接下载，不经过任何中转服务器，也不需要账号。
  `fe80::` 链路本地地址和 `fd00::` 唯一本地地址不能用于跨网络访问。
- **P2P 直连**：双方都安装本应用，用 WebRTC DataChannel 直接传输文件，不需要
  任何中转服务器，也不需要公网 IPv6。异地时按「发送方生成邀请码 → 分享到
  微信/QQ → 接收方复制整条消息后粘贴、生成应答码 → 发回给发送方粘贴」完成配对，
  全程不用扫码；应用会从聊天消息中提取 `JMP2P1:` 开头的配对码，复制整段文字也能识别。
  面对面时仍可直接扫描邀请码/应答码。SDP 先做 deflate 压缩再编码，
  应用会记住上次使用的角色。连接使用公共 STUN 发现 NAT 映射，文件经
  DTLS 加密后点对点直传；不提供 TURN 中转，遇到对称 NAT 或禁止 UDP 的网络会
  明确提示打洞失败。模拟器/虚拟机（QEMU user-mode 的 10.0.2.x 网络）以及不少
  5G 运营商网络都是对称 NAT，只能收到自己发往目标的回包，无法作为 P2P 端点；
  验证连通性请优先用两台真机连接同一个 Wi-Fi。失败时界面会显示本机收集到的
  host/srflx 候选数量，也可以用 `adb logcat -s P2pConnection` 查看详细 ICE 日志。
  如果双方都在运营商 CGNAT 后面（例如手机 5G + 电脑也用蜂窝网络），纯 P2P
  无法打洞；此时可改用同一 Wi-Fi/手机热点，或先用 Tailscale 等工具组成虚拟
  局域网再走「局域网传输」，也可以自行配置 TURN 中转。
  接收的文件保存到「下载/ToolBox P2P」，逐个文件校验 SHA-256，
  校验失败会删除半成品。传输期间由前台服务维持，通知栏可停止。
- 界面会把访问链接直接渲染成二维码，另一台设备扫码即可打开下载页，不必手动
  输入地址；手机同时有多个地址（Wi-Fi、热点、多个 IPv6）时，可以切换二维码
  对应的地址。扫码不方便时仍可复制链接。
- 链接带 8 位随机路径，停止分享后立即失效。局域网模式只接受私有网段和本机
  回环客户端；IPv6 模式额外接受全局 IPv6，全局 IPv4 会被拒绝。
- 文件通过 ContentResolver 流式读取，不复制到应用目录；大文件支持 HTTP Range
  断点/分段下载，未知大小时按连接关闭结束。
- 分享期间由前台服务维持，锁屏或切到后台仍可下载；通知栏可随时停止。
- 局域网/IPv6 模式只提供下载，不提供上传；HTTP 明文传输。IPv6 模式下服务对公网可达，任何
  拿到二维码或链接的人都能下载，地址也可能随网络切换而变化。请只分享非敏感
  文件，在可信设备间使用，用完立即停止；不要在公共网络上分享敏感内容。

### 电脑端（浏览器网页版）

`desktop/ToolBoxP2P.html` 是无需安装的单文件网页客户端，使用与安卓端完全相同的
`JMP2P1:` 配对码和 WebRTC 文件协议，因此三种方向都支持：

- **手机 → 电脑**：手机选「发送文件」生成邀请码，发到微信/QQ；电脑用 Chrome/Edge
  打开网页并选「接收文件」，粘贴整条消息生成应答码，再发回手机粘贴。
- **电脑 → 手机**：电脑选「发送文件」生成邀请码发给手机，手机粘贴后生成应答码，
  电脑再把应答码粘贴回来即可；手机端保存到「下载/ToolBox P2P」。
- **电脑 → 电脑**：同一网页开两个窗口，一个选发送、一个选接收，互发配对码即可。

直接双击以 `file://` 打开即可，文件只经过 WebRTC 加密通道，不会上传到任何服务器。
浏览器需要支持 WebRTC 与 `deflate-raw` 压缩流（较新的 Chrome / Edge 均可）。接收到的
文件需要点「保存」后才会落盘。同一 Wi-Fi 下如果电脑与手机连不上，通常是 Chrome 用
mDNS 隐藏了局域网 IP，可用 `--disable-features=WebRtcHideLocalIpsWithMdns` 启动
Chrome 再试。网页版同样没有 TURN 中转，对称 NAT 网络无法打洞。在地址后加
`#selftest` 可运行 SHA-256、配对码往返与本机 WebRTC 传输自测。

## 远程控屏（手机被控，浏览器操作）

`tools/device/remote/` 把手机变成临时的“远程桌面”：手机用 `MediaProjection` 录屏，
通过本地 HTTP 服务以 MJPEG 推送画面；电脑或另一台手机用浏览器打开链接/扫码后，
可以点击、滑动、长按，以及使用返回、主页、多任务按钮。控制端不需要安装任何客户端。

- **权限**：每次开始都要在系统弹窗中允许录屏；手势注入需要用户手动在系统设置里开启
  “ToolBox 远程控屏”无障碍服务（`canPerformGestures`，不读取窗口内容）。未开启无障碍时
  仍可查看画面，但不能操作。Android 13+ 侧载安装的应用可能还需要在“应用信息”里允许受限设置。
- **网络**：手机监听 `0.0.0.0:8090`（被占用时自动换随机端口），页面列出当前局域网 IPv4
  与 100.64/10（Tailscale）地址，默认生成二维码。只接受 10/8、172.16/12、192.168/16、
  100.64/10 与回环客户端，公网地址会被直接断开；服务不监听公网 IPv6。异地使用时，
  两端先接入 Tailscale 等虚拟局域网，再打开手机的 100.x 地址。
- **交互**：控制页把画面按 `object-fit: contain` 显示，触摸坐标归一化后 POST 到手机；
  手机端用 `GestureDescription` 注入点击/滑动/长按，用 `performGlobalAction` 执行返回/
  主页/多任务。只支持单指，不支持键盘、剪贴板、声音或多点触控。
- **安全**：控制页与输入接口都要求路径里的 10 位随机令牌；共享期间前台服务通知常驻，
  通知栏可一键停止；从最近任务划掉本应用也会立即停止。HTTP 是明文，只应在可信局域网
  或 Tailscale 等加密虚拟局域网中使用，不要对公共 Wi-Fi 开放。
- **画质**：开始前可选三档。默认「流畅」为长边 960、JPEG 45、约 10 fps，优先降低手机编码
  压力与触控延迟；「标准」1280/55，「清晰」1600/65、约 8 fps。MJPEG 每帧都是完整 JPEG，
  觉得卡时优先选流畅，或换到 5GHz Wi-Fi / 用 USB 网络共享。没有观看端时只按 1 fps 编码。
- **限制**：锁屏、`FLAG_SECURE` 页面（部分银行/支付/版权应用）会黑屏；延迟明显，不适合
  动作、射击、MOBA 或音游，适合查看、点按和简单回合制/放置类操作。
  屏幕旋转后服务会调整虚拟显示尺寸并更换采集缓冲，可能有短暂停顿。iOS Safari 对 MJPEG
  支持有限，建议控制端使用 Chrome/Edge。
- **合规**：只用于你拥有或明确获授权的设备。本工具不隐藏后台控制、不绕过锁屏、
  不提供游戏挂机/多开或反作弊规避能力；用于在线游戏可能违反游戏服务条款。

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