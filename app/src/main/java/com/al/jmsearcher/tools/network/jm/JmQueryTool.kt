package com.al.jmsearcher.tools.network.jm

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ManageSearch
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.core.util.copyToClipboard
import com.al.jmsearcher.core.util.readClipboardText
import com.al.jmsearcher.ui.components.ToolBody

/** 默认展示的章节数，超出后折叠。 */
private const val COLLAPSED_CHAPTERS = 10

/**
 * JM 号元数据查询：调用禁漫移动端接口获取标题、作者、标签与章节列表，
 * 并支持在应用内预览章节、把整章图片保存到本地。
 *
 * 接口域名可能随官方 APP 版本变化，失效时需要更新
 * [JmQueryApi.DEFAULT_API_DOMAINS]。
 */
object JmQueryTool : Tool {

    override val metadata = ToolMetadata(
        id = "jm-query",
        name = "JMid 查询器",
        description = "按 JM 号查询本子信息，可预览章节并保存到本地",
        category = ToolCategory.NETWORK,
        icon = Icons.AutoMirrored.Outlined.ManageSearch,
        keywords = listOf(
            "jm", "jmid", "jm号", "禁漫", "18comic", "本子", "车号", "漫画",
            "查询", "预览", "下载", "保存",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val context = LocalContext.current
        val viewModel: JmQueryViewModel = viewModel { JmQueryViewModel() }
        val readerViewModel: JmReaderViewModel = viewModel {
            JmReaderViewModel(context.applicationContext)
        }
        val focusManager = LocalFocusManager.current
        val state = viewModel.state

        // 预览页复用同一个工具页面，返回时保留上一次查询结果。
        if (readerViewModel.state !is JmReaderState.Closed) {
            JmReaderScreen(viewModel = readerViewModel, modifier = modifier)
            return
        }

        fun startQuery() {
            focusManager.clearFocus()
            viewModel.query()
        }

        ToolBody(modifier) {
            OutlinedTextField(
                value = viewModel.input,
                onValueChange = viewModel::onInputChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("JM 号或链接") },
                placeholder = { Text("例如 638635、JM638635、…/album/638635") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { startQuery() }),
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { startQuery() },
                    enabled = state !is JmQueryState.Loading,
                ) {
                    Text(if (state is JmQueryState.Loading) "查询中…" else "查询")
                }
                OutlinedButton(
                    onClick = {
                        readClipboardText(context)?.let(viewModel::onInputChange)
                    },
                ) {
                    Text("粘贴")
                }
                TextButton(
                    onClick = viewModel::clear,
                    enabled = viewModel.input.isNotEmpty() || state !is JmQueryState.Idle,
                ) {
                    Text("清空")
                }
            }

            when (val current = state) {
                JmQueryState.Idle -> Text(
                    text = "输入本子编号后点击“查询”，可查看封面、作者、标签与章节；点击章节即可在应用内预览并保存到本地。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                JmQueryState.Loading -> LoadingHint()

                is JmQueryState.Error -> ErrorHint(current.message)

                is JmQueryState.Success -> AlbumResult(
                    album = current.album,
                    onCopy = { copyToClipboard(context, buildShareText(current.album)) },
                    onPreviewChapter = { chapter -> readerViewModel.open(chapter.id) },
                )
            }

            Text(
                text = "数据来源：禁漫移动端接口。预览与保存仅用于个人备份，接口域名变更时可能暂时不可用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
                    text = "正在查询",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "正在请求禁漫接口，请稍候",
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlbumResult(
    album: JmAlbum,
    onCopy: () -> Unit,
    onPreviewChapter: (JmChapter) -> Unit,
) {
    var expanded by remember(album.id) { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top,
            ) {
                AlbumCover(url = album.coverUrl)

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = album.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "JM${album.id}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = album.authors.joinToString(" / ").ifEmpty { "未知作者" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        StatItem(label = "观看", value = album.views)
                        StatItem(label = "喜欢", value = album.likes)
                        StatItem(label = "评论", value = album.commentCount)
                    }
                }
            }

            if (album.tags.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    album.tags.forEach { tag -> TagChip(tag) }
                }
            }

            if (album.description.isNotEmpty()) {
                Text(
                    text = album.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = " 章节（${album.chapters.size}）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Box(Modifier.weight(1f))
                album.chapters.firstOrNull()?.let { first ->
                    TextButton(onClick = { onPreviewChapter(first) }) {
                        Text("预览")
                    }
                }
                TextButton(onClick = onCopy) {
                    Text("复制信息")
                }
            }

            val visibleChapters = if (expanded) {
                album.chapters
            } else {
                album.chapters.take(COLLAPSED_CHAPTERS)
            }
            visibleChapters.forEach { chapter ->
                ChapterRow(
                    chapter = chapter,
                    onClick = { onPreviewChapter(chapter) },
                )
            }

            if (album.chapters.size > COLLAPSED_CHAPTERS) {
                TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (expanded) {
                            "收起章节"
                        } else {
                            "展开全部 ${album.chapters.size} 章"
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun AlbumCover(url: String) {
    val context = LocalContext.current
    SubcomposeAsyncImage(
        model = ImageRequest.Builder(context)
            .data(url)
            .addHeader("Referer", "https://${JmQueryApi.DEFAULT_API_DOMAINS.first()}/")
            .addHeader("X-Requested-With", "com.jiaohua_browser")
            .crossfade(true)
            .build(),
        contentDescription = "本子封面",
        modifier = Modifier
            .width(104.dp)
            .aspectRatio(3f / 4f)
            .clip(RoundedCornerShape(12.dp)),
        contentScale = ContentScale.Crop,
        loading = {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )
            }
        },
        error = {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.BrokenImage,
                    contentDescription = "封面加载失败",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

@Composable
private fun StatItem(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value.ifEmpty { "—" },
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun TagChip(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun ChapterRow(chapter: JmChapter, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = chapter.index.toString(),
            modifier = Modifier.width(28.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = chapter.name.ifEmpty { "第 ${chapter.index} 话" },
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "JM${chapter.id}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = "预览 ${chapter.name}",
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun buildShareText(album: JmAlbum): String = buildString {
    appendLine("JM${album.id}")
    appendLine("标题：${album.name}")
    if (album.authors.isNotEmpty()) {
        appendLine("作者：${album.authors.joinToString(" / ")}")
    }
    if (album.tags.isNotEmpty()) {
        appendLine("标签：${album.tags.joinToString(" ")}")
    }
    appendLine(
        "观看：${album.views.ifEmpty { "—" }}  " +
            "喜欢：${album.likes.ifEmpty { "—" }}  " +
            "评论：${album.commentCount.ifEmpty { "—" }}",
    )
    appendLine("章节（${album.chapters.size}）：")
    album.chapters.forEach { chapter ->
        appendLine("${chapter.index}. ${chapter.name} (JM${chapter.id})")
    }
}.trimEnd()