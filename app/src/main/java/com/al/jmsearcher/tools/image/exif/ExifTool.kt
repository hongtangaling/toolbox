package com.al.jmsearcher.tools.image.exif

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.tools.image.formatByteSize
import com.al.jmsearcher.ui.components.ToolBody

/**
 * EXIF 查看与清除：读取照片里的设备、拍摄参数与 GPS 信息，
 * 并生成一份移除元数据的副本保存到相册，原图保持不动。
 */
object ExifTool : Tool {

    override val metadata = ToolMetadata(
        id = "exif-cleaner",
        name = "EXIF 查看与清除",
        description = "查看照片的相机、拍摄参数与 GPS 位置，生成已去除元数据的副本",
        category = ToolCategory.OTHER,
        icon = Icons.Outlined.ImageSearch,
        keywords = listOf(
            "exif", "metadata", "gps", "privacy", "photo", "camera", "location",
            "元数据", "位置", "定位", "隐私", "相机", "拍摄", "照片", "清除", "去元数据",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val context = LocalContext.current
        val viewModel: ExifToolViewModel = viewModel()

        val picker = rememberLauncherForActivityResult(
            ActivityResultContracts.PickVisualMedia(),
        ) { uri ->
            if (uri != null) viewModel.select(uri)
        }
        val openPicker: () -> Unit = {
            picker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        }

        val storagePermission = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { granted ->
            if (granted) {
                viewModel.clean()
            } else {
                Toast.makeText(context, "没有存储权限，无法把副本保存到相册", Toast.LENGTH_SHORT)
                    .show()
            }
        }
        val requestClean: () -> Unit = {
            val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE,
                ) != PackageManager.PERMISSION_GRANTED
            if (needsPermission) {
                storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            } else {
                viewModel.clean()
            }
        }

        ToolBody(modifier) {
            IntroCard()

            PickerCard(
                uri = viewModel.selectedUri,
                meta = viewModel.selectedMeta,
                loading = viewModel.loading,
                enabled = !viewModel.cleaning,
                onPick = openPicker,
            )

            val info = viewModel.info
            val selected = viewModel.selectedUri != null
            if (info != null && selected) {
                if (info.hasLocation) {
                    LocationAlert(info)
                }
                ActionCard(
                    cleaning = viewModel.cleaning,
                    enabled = !viewModel.loading && viewModel.selectedMeta != null,
                    hasResult = viewModel.result != null,
                    onClean = requestClean,
                )
            }

            viewModel.errorMessage?.let { message ->
                MessageCard(message = message)
            }

            viewModel.result?.let { cleaned ->
                ResultCard(
                    cleaned = cleaned,
                    onPickAnother = {
                        viewModel.reset()
                        openPicker()
                    },
                )
            }

            if (info != null && selected) {
                MetadataCard(info)
            }

            NotesCard()
        }
    }
}

@Composable
private fun IntroCard() {
    CardSurface {
        Text(
            text = "分享照片前，先看看它泄露了什么",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "EXIF 元数据可能记录拍摄时间、设备型号、镜头参数，甚至精确到米的 GPS 坐标。" +
                "本工具只在本机读取这些信息，并可生成一份去掉元数据的副本。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PickerCard(
    uri: Uri?,
    meta: SelectedImageMeta?,
    loading: Boolean,
    enabled: Boolean,
    onPick: () -> Unit,
) {
    CardSurface {
        if (uri == null) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ImageSearch,
                    contentDescription = null,
                    modifier = Modifier.size(38.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "选择一张照片",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "支持 JPEG、PNG、WebP 与 HEIC/HEIF。选图时不要求读取整个相册。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                OutlinedButton(
                    onClick = onPick,
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AddPhotoAlternate,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("从相册选择")
                }
            }
        } else {
            AsyncImage(
                model = uri,
                contentDescription = "所选照片预览",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentScale = ContentScale.Crop,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = meta?.displayName ?: "已选择图片",
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val detail = buildString {
                        if (meta != null && meta.sizeBytes >= 0) {
                            append(formatByteSize(meta.sizeBytes))
                        }
                        val mime = meta?.mimeType.orEmpty()
                        if (mime.isNotBlank()) {
                            if (isNotEmpty()) append(" · ")
                            append(mime)
                        }
                    }
                    if (detail.isNotEmpty()) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                TextButton(onClick = onPick, enabled = enabled) {
                    Text("更换照片")
                }
            }
            if (loading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun LocationAlert(info: ExifInfo) {
    val latitude = info.latitude ?: return
    val longitude = info.longitude ?: return
    val color = MaterialTheme.colorScheme.onErrorContainer
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.LocationOff,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = color,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "这张照片包含地理坐标",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = color,
                )
            }
            Text(
                text = buildString {
                    append(formatLatitude(latitude))
                    append(" · ")
                    append(formatLongitude(longitude))
                    info.altitudeMeters?.let { append(" · 海拔 ${formatDecimal(it, 1)} 米") }
                },
                style = MaterialTheme.typography.bodySmall,
                color = color,
            )
            Text(
                text = "分享原图会暴露拍摄位置；保存干净副本后这些信息会被移除。",
                style = MaterialTheme.typography.bodySmall,
                color = color,
            )
        }
    }
}

@Composable
private fun ActionCard(
    cleaning: Boolean,
    enabled: Boolean,
    hasResult: Boolean,
    onClean: () -> Unit,
) {
    CardSurface {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.DeleteSweep,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "清除并另存",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Text(
            text = "移除 EXIF、XMP、IPTC 等常见元数据，副本保存到「图片/ToolBox 去元数据」。" +
                "原图不会被修改、移动或替换。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = onClean,
            enabled = enabled && !cleaning,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (cleaning) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(Modifier.width(8.dp))
                Text("正在清除…")
            } else {
                Icon(
                    imageVector = Icons.Outlined.DeleteSweep,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(if (hasResult) "再生成一份副本" else "清除并保存副本")
            }
        }
    }
}

@Composable
private fun MessageCard(message: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onErrorContainer,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }
}

@Composable
private fun ResultCard(cleaned: CleanedImage, onPickAnother: () -> Unit) {
    CardSurface {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.CheckCircle,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "干净副本已保存",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Text(
            text = cleaned.savedPath,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            text = "${cleaned.width} × ${cleaned.height} · ${cleaned.formatLabel} · " +
                formatByteSize(cleaned.sizeBytes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (cleaned.sourceSizeBytes >= 0) {
            Text(
                text = "原图 ${formatByteSize(cleaned.sourceSizeBytes)} → 副本 " +
                    formatByteSize(cleaned.sizeBytes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (cleaned.verifiedClean) {
                    Icons.Outlined.CheckCircle
                } else {
                    Icons.Outlined.WarningAmber
                },
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (cleaned.verifiedClean) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (cleaned.verifiedClean) {
                    "复查通过：副本中未发现 EXIF 或 GPS 信息"
                } else {
                    "复查未通过：建议用其他工具再确认一次"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (cleaned.verifiedClean) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
        }
        cleaned.notes.forEach { note ->
            Text(
                text = "• $note",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onPickAnother) {
            Text("再选一张照片")
        }
    }
}

@Composable
private fun MetadataCard(info: ExifInfo) {
    val badgeColor = if (info.hasExif) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    CardSurface {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.ImageSearch,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "元数据详情",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            Surface(
                shape = RoundedCornerShape(50),
                color = badgeColor.copy(alpha = 0.12f),
            ) {
                Text(
                    text = if (info.hasExif) "发现 EXIF" else "未发现 EXIF",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeColor,
                )
            }
        }
        if (info.sections.isEmpty()) {
            Text(
                text = "这张图片没有可展示的元数据。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            info.sections.forEachIndexed { index, section ->
                if (index > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                Text(
                    text = section.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                section.rows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = row.label,
                            modifier = Modifier.width(76.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = row.value,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NotesCard() {
    CardSurface {
        Text(
            text = "说明",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "• JPEG、PNG、WebP 在方向正常时按容器无损剥离元数据，像素和画质不变；" +
                "带旋转标记的图片与 HEIC/HEIF 需要重新编码为 JPEG（质量 95）。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "• 原图保持不动，副本另存到「图片/ToolBox 去元数据」。JPEG 中附带的动态照片视频、" +
                "缩略图与尾随数据不会保留。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "• 元数据可能分散在 EXIF、XMP、IPTC 或扩展块中，本工具处理常见类型；" +
                "复查只能确认 EXIF/GPS 已被移除，不能保证图片中不存在水印或画面本身泄露的信息。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "• 所有读取与清除都在本机完成，不会上传图片。Android 9 及以下首次保存需要存储权限。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CardSurface(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}