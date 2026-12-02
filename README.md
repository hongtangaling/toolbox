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
│   └── network/                     # 磁力链预览、JMid 查询（章节预览与保存）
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