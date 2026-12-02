package com.al.jmsearcher.tools.network.jm

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

/**
 * 章节预览页：左右翻页浏览图片，可一键把整章保存到相册。
 *
 * 被 [com.al.jmsearcher.tools.network.jm.JmQueryTool] 内嵌展示，
 * 因此只负责内容区域，标题栏仍由 ToolScreen 提供。
 */
@Composable
fun JmReaderScreen(
    viewModel: JmReaderViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var awaitingPermission by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        if (awaitingPermission) {
            awaitingPermission = false
            // 无论是否授权都继续保存；保存器会在无权限时降级到应用私有目录。
            viewModel.saveChapter()
        }
    }

    val requestSave: () -> Unit = {
        val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) != PackageManager.PERMISSION_GRANTED
        when {
            needsPermission && !awaitingPermission -> {
                awaitingPermission = true
                permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }

            else -> viewModel.saveChapter()
        }
    }

    BackHandler { viewModel.close() }

    when (val current = viewModel.state) {
        JmReaderState.Closed -> Unit

        JmReaderState.Loading -> ReaderLoading(
            modifier = modifier,
            onBack = viewModel::close,
        )

        is JmReaderState.Error -> ReaderError(
            message = current.message,
            modifier = modifier,
            onBack = viewModel::close,
        )

        is JmReaderState.Ready -> ReaderContent(
            viewModel = viewModel,
            chapter = current.chapter,
            modifier = modifier,
            onSave = requestSave,
        )
    }
}

@Composable
private fun ReaderContent(
    viewModel: JmReaderViewModel,
    chapter: JmChapterDetail,
    modifier: Modifier,
    onSave: () -> Unit,
) {
    val pagerState = rememberPagerState(pageCount = { chapter.pages.size })
    val currentPage = pagerState.currentPage

    LaunchedEffect(currentPage, chapter.photoId) {
        // 当前页优先，顺带预取相邻页，翻页时更顺滑。
        viewModel.ensurePage(currentPage)
        viewModel.ensurePage(currentPage + 1)
        viewModel.ensurePage(currentPage - 1)
    }

    Column(modifier.fillMaxSize()) {
        ReaderToolbar(
            chapter = chapter,
            currentPage = currentPage,
            saveState = viewModel.saveState,
            onBack = viewModel::close,
            onSave = onSave,
            onCancelSave = viewModel::cancelSave,
        )

        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            key = { index -> "${chapter.photoId}:$index" },
        ) { index ->
            ReaderPage(
                viewModel = viewModel,
                pageIndex = index,
                pageCount = chapter.pages.size,
            )
        }

        SaveMessage(
            state = viewModel.saveState,
            onDismiss = viewModel::dismissSaveMessage,
        )
    }
}

@Composable
private fun ReaderToolbar(
    chapter: JmChapterDetail,
    currentPage: Int,
    saveState: JmSaveState,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onCancelSave: () -> Unit,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(2.dp))
                Text("详情")
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
            ) {
                Text(
                    text = chapter.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "第 ${currentPage + 1} / ${chapter.pages.size} 页",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            when (saveState) {
                is JmSaveState.Saving -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${saveState.done}/${saveState.total}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = onCancelSave) {
                        Text("取消")
                    }
                }

                else -> TextButton(onClick = onSave) {
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("保存本章")
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun ReaderPage(
    viewModel: JmReaderViewModel,
    pageIndex: Int,
    pageCount: Int,
) {
    val pageState = viewModel.pageUi[pageIndex]

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        when (pageState) {
            null, JmPageUiState.Loading -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 3.dp,
                )
                Text(
                    text = "第 ${pageIndex + 1} / $pageCount 页",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            is JmPageUiState.Error -> Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.BrokenImage,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = pageState.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = { viewModel.retryPage(pageIndex) }) {
                    Text("重试")
                }
            }

            is JmPageUiState.Ready -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
            ) {
                Image(
                    bitmap = pageState.bitmap.asImageBitmap(),
                    contentDescription = "第 ${pageIndex + 1} 页",
                    modifier = Modifier.fillMaxWidth(),
                    contentScale = ContentScale.FillWidth,
                )
            }
        }
    }
}

@Composable
private fun ReaderLoading(
    modifier: Modifier,
    onBack: () -> Unit,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CircularProgressIndicator()
            Text(
                text = "正在加载章节…",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = onBack) {
                Text("返回详情")
            }
        }
    }
}

@Composable
private fun ReaderError(
    message: String,
    modifier: Modifier,
    onBack: () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = onBack) {
                    Text("返回详情")
                }
            }
        }
    }
}

@Composable
private fun SaveMessage(
    state: JmSaveState,
    onDismiss: () -> Unit,
) {
    val (message, containerColor, contentColor) = when (state) {
        is JmSaveState.Success -> Triple(
            state.message,
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )

        is JmSaveState.Error -> Triple(
            state.message,
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )

        JmSaveState.Idle, is JmSaveState.Saving -> return
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = onDismiss) {
                Text("知道了")
            }
        }
    }
}