package com.al.jmsearcher.tools.network.webgrab

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.core.util.copyToClipboard
import com.al.jmsearcher.ui.components.ToolBody
import com.al.jmsearcher.ui.components.ToolFilterChip

/**
 * 网页抓取：输入一个公开页面地址，提取正文和图片并保存到本地。
 *
 * 只抓当前页面一层，不执行 JavaScript，不处理登录/付费墙/验证码；
 * 请求前会检查 robots.txt，图片下载串行并保留间隔。
 */
object WebGrabberTool : Tool {

    override val metadata = ToolMetadata(
        id = "web-grabber",
        name = "网页抓取",
        description = "从公开网页提取正文和图片，保存到本地",
        category = ToolCategory.NETWORK,
        icon = Icons.Outlined.TravelExplore,
        keywords = listOf(
            "网页", "抓取", "爬取", "爬虫", "正文", "图片", "下载",
            "url", "web", "scrape", "crawler", "page",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val viewModel: WebGrabberViewModel = viewModel { WebGrabberViewModel() }
        val context = LocalContext.current
        val focusManager = LocalFocusManager.current

        var pendingTextSave by remember { mutableStateOf(false) }
        var pendingImageSave by remember { mutableStateOf(false) }
        val permissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { granted ->
            if (granted) {
                if (pendingTextSave) viewModel.saveText(context)
                if (pendingImageSave) viewModel.saveSelectedImages(context)
            } else {
                Toast.makeText(context, "没有存储权限，无法保存到公共目录", Toast.LENGTH_SHORT).show()
            }
            pendingTextSave = false
            pendingImageSave = false
        }

        fun ensureStoragePermission(forImages: Boolean, action: () -> Unit) {
            if (!needsLegacyStoragePermission(context)) {
                action()
                return
            }
            if (forImages) pendingImageSave = true else pendingTextSave = true
            permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }

        fun startGrab() {
            focusManager.clearFocus()
            viewModel.grab()
        }

        ToolBody(modifier) {
            ComplianceCard()

            OutlinedTextField(
                value = viewModel.url,
                onValueChange = viewModel::onUrlChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("网页地址") },
                placeholder = { Text("https://example.com/article") },
                minLines = 1,
                maxLines = 3,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Go,
                ),
                keyboardActions = KeyboardActions(onGo = { startGrab() }),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolFilterChip(
                    selected = viewModel.includeText,
                    onClick = viewModel::toggleText,
                    label = "文字",
                )
                ToolFilterChip(
                    selected = viewModel.includeImages,
                    onClick = viewModel::toggleImages,
                    label = "图片",
                )
            }

            val canGrab = viewModel.url.isNotBlank() &&
                (viewModel.includeText || viewModel.includeImages) &&
                viewModel.state !is GrabState.Loading

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = { startGrab() }, enabled = canGrab) {
                    Text(if (viewModel.state is GrabState.Loading) "抓取中…" else "抓取")
                }
                OutlinedButton(
                    onClick = { readClipboard(context)?.let(viewModel::onUrlChange) },
                ) {
                    Text("粘贴")
                }
                TextButton(
                    onClick = viewModel::clear,
                    enabled = viewModel.url.isNotEmpty() ||
                        viewModel.state !is GrabState.Idle,
                ) {
                    Text("清空")
                }
                if (viewModel.state is GrabState.Loading) {
                    TextButton(onClick = viewModel::cancel) { Text("停止") }
                }
            }

            if (!viewModel.includeText && !viewModel.includeImages) {
                Text(
                    text = "请至少选择“文字”或“图片”中的一种。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            when (val current = viewModel.state) {
                GrabState.Idle -> Text(
                    text = "输入公开网页地址，选择要保存的内容后点击抓取。只会读取当前这一个页面。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                GrabState.Loading -> LoadingHint()

                is GrabState.Error -> ErrorHint(current.message)

                is GrabState.Ready -> {
                    PageSummaryCard(current.page)
                    if (viewModel.includeText) {
                        TextResultCard(
                            page = current.page,
                            saveState = viewModel.textSaveState,
                            onSave = {
                                ensureStoragePermission(forImages = false) {
                                    viewModel.saveText(context)
                                }
                            },
                        )
                    }
                    if (viewModel.includeImages) {
                        ImageResultCard(
                            page = current.page,
                            selectedImages = viewModel.selectedImages,
                            saveState = viewModel.saveState,
                            onToggle = viewModel::toggleImage,
                            onSelectAll = viewModel::selectAllImages,
                            onClearSelection = viewModel::clearImageSelection,
                            onSave = {
                                ensureStoragePermission(forImages = true) {
                                    viewModel.saveSelectedImages(context)
                                }
                            },
                        )
                    }
                }
            }

            DividerNote()
            Text(
                text = "只抓当前页面一层，不执行 JavaScript；懒加载图片可能缺失，CSS 背景图不抓。" +
                    "单次最多 ${GRAB_MAX_IMAGES} 张，单张不超过 ${formatSize(GRAB_MAX_IMAGE_BYTES)}。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ComplianceCard() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "使用前请确认",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "只抓取公开可访问的页面，不处理登录、付费墙、验证码，也不绕过访问限制。" +
                    "请遵守目标网站的 robots.txt、服务条款与版权；图片版权归原作者，" +
                    "仅供个人离线查看，请勿再分发或商用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PageSummaryCard(page: GrabPage) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = page.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = page.url,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (page.text.isNotBlank()) {
                    InfoBadge("正文 ${page.text.length} 字")
                }
                if (page.images.isNotEmpty()) {
                    InfoBadge("图片 ${page.images.size} 张")
                }
            }
            Text(
                text = if (page.robotsChecked) {
                    "已检查 robots.txt"
                } else {
                    "未能读取 robots.txt，已按允许处理"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun InfoBadge(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun TextResultCard(
    page: GrabPage,
    saveState: TextSaveState,
    onSave: () -> Unit,
) {
    val context = LocalContext.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "正文",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )

            if (page.text.isBlank()) {
                Text(
                    text = "没有提取到正文，可能是纯图片页或需要 JavaScript 渲染。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                ) {
                    SelectionContainer {
                        Text(
                            text = page.text,
                            modifier = Modifier
                                .heightIn(max = 280.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { copyToClipboard(context, page.text) },
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.size(6.dp))
                        Text("复制", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = onSave,
                        enabled = saveState !is TextSaveState.Saving,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Save,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(
                            text = if (saveState is TextSaveState.Saving) "保存中…" else "保存 txt",
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    TextButton(onClick = { shareText(context, page.text) }) {
                        Text("分享", maxLines = 1, softWrap = false)
                    }
                }

                when (saveState) {
                    TextSaveState.Idle, TextSaveState.Saving -> Unit
                    is TextSaveState.Done -> MessageSurface(
                        text = "正文已保存到 ${saveState.path}",
                    )
                    is TextSaveState.Error -> MessageSurface(
                        text = saveState.message,
                        isError = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun ImageResultCard(
    page: GrabPage,
    selectedImages: Set<String>,
    saveState: SaveState,
    onToggle: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onSave: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "图片（${page.images.size} 张，已选 ${selectedImages.size} 张）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (page.images.isNotEmpty()) {
                    TextButton(onClick = onSelectAll) { Text("全选") }
                    TextButton(onClick = onClearSelection) { Text("全不选") }
                }
            }

            if (page.images.isEmpty()) {
                Text(
                    text = "没有找到可下载的图片。懒加载、CSS 背景图、" +
                        "需要登录或 JavaScript 渲染的图片可能抓不到。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    page.images.chunked(3).forEach { rowImages ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowImages.forEach { image ->
                                ImageCell(
                                    image = image,
                                    selected = image.url in selectedImages,
                                    modifier = Modifier.weight(1f),
                                    onClick = { onToggle(image.url) },
                                )
                            }
                            repeat(3 - rowImages.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }

                Button(
                    onClick = onSave,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = selectedImages.isNotEmpty() && saveState !is SaveState.Saving,
                ) {
                    Text(
                        if (saveState is SaveState.Saving) {
                            "保存中…"
                        } else {
                            "保存选中的 ${selectedImages.size} 张到相册"
                        },
                    )
                }

                when (val current = saveState) {
                    SaveState.Idle -> Unit
                    is SaveState.Saving -> {
                        LinearProgressIndicator(
                            progress = {
                                if (current.total <= 0) {
                                    0f
                                } else {
                                    current.done.toFloat() / current.total
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "正在保存 ${current.done}/${current.total}…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    is SaveState.Done -> {
                        val message = buildString {
                            if (current.saved > 0) {
                                append("已保存 ${current.saved} 张到 ${current.directory}")
                            }
                            if (current.failed > 0) {
                                if (isNotEmpty()) append("；")
                                append("${current.failed} 张失败")
                                current.firstError?.let { append("：$it") }
                            }
                            if (isEmpty()) append("没有保存任何图片")
                        }
                        MessageSurface(
                            text = message,
                            isError = current.saved == 0 && current.failed > 0,
                        )
                    }

                    is SaveState.Error -> MessageSurface(
                        text = current.message,
                        isError = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun ImageCell(
    image: GrabImage,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
    ) {
        SubcomposeAsyncImage(
            model = ImageRequest.Builder(context)
                .data(image.url)
                .crossfade(true)
                .build(),
            contentDescription = image.alt.ifBlank { "网页图片" },
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            loading = {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                }
            },
            error = {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.BrokenImage,
                        contentDescription = "缩略图加载失败",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
        )

        if (selected) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
            )
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = "已选择",
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }

        if (image.alt.isNotBlank()) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(),
                color = Color.Black.copy(alpha = 0.55f),
                contentColor = Color.White,
            ) {
                Text(
                    text = image.alt,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun LoadingHint() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                strokeWidth = 2.dp,
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "正在读取页面",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "检查 robots.txt、解析正文与图片地址…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ErrorHint(message: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun MessageSurface(text: String, isError: Boolean = false) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = if (isError) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        },
        contentColor = if (isError) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onSecondaryContainer
        },
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(12.dp),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun DividerNote() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

private fun needsLegacyStoragePermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        ) != PackageManager.PERMISSION_GRANTED

private fun readClipboard(context: Context): String? {
    val manager = context.getSystemService(ClipboardManager::class.java) ?: return null
    val clip = manager.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0)
        .coerceToText(context)
        ?.toString()
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
}

private fun shareText(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, "分享正文"))
    }.onFailure {
        Toast.makeText(context, "没有可用的分享应用", Toast.LENGTH_SHORT).show()
    }
}