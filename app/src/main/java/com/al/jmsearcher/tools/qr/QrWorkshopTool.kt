package com.al.jmsearcher.tools.qr

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.core.util.copyToClipboard
import com.al.jmsearcher.ui.components.QrCode
import com.al.jmsearcher.ui.components.QrScannerDialog
import com.al.jmsearcher.ui.components.ResultBox
import com.al.jmsearcher.ui.components.ToolBody
import com.al.jmsearcher.ui.components.ToolFilterChip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 二维码工坊：生成文本/网址/Wi-Fi/联系人二维码，也可以用相机或相册图片识别二维码。
 *
 * 生成与识别都在本机完成，不联网；识别结果按 Wi-Fi、vCard、网址和普通文本分类展示。
 */
object QrWorkshopTool : Tool {

    override val metadata = ToolMetadata(
        id = "qr-workshop",
        name = "二维码工坊",
        description = "生成文本、网址、Wi-Fi 与联系人二维码，扫码或从图片识别",
        category = ToolCategory.OTHER,
        icon = Icons.Outlined.QrCode2,
        keywords = listOf(
            "qr", "qrcode", "barcode", "scan", "wifi", "vcard",
            "二维码", "扫码", "扫描", "识别", "生成", "名片", "联系人", "网址",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        var tab by rememberSaveable { mutableIntStateOf(0) }
        // 切换标签页时保留另一半的表单内容。
        val stateHolder = rememberSaveableStateHolder()

        ToolBody(modifier) {
            TabRow(selectedTabIndex = tab) {
                Tab(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    text = { Text("生成") },
                )
                Tab(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    text = { Text("识别") },
                )
            }

            stateHolder.SaveableStateProvider(tab) {
                if (tab == 0) GenerateSection() else ScanSection()
            }
        }
    }
}

@Composable
private fun GenerateSection() {
    val context = LocalContext.current
    var kind by rememberSaveable { mutableStateOf(QrGenerateKind.TEXT) }
    var text by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var ssid by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var security by rememberSaveable { mutableStateOf(WifiSecurity.WPA) }
    var hidden by rememberSaveable { mutableStateOf(false) }
    var contactName by rememberSaveable { mutableStateOf("") }
    var contactPhone by rememberSaveable { mutableStateOf("") }
    var contactEmail by rememberSaveable { mutableStateOf("") }
    var contactOrg by rememberSaveable { mutableStateOf("") }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        QrGenerateKind.entries.forEach { option ->
            ToolFilterChip(
                selected = kind == option,
                onClick = { kind = option },
                label = option.label,
            )
        }
    }

    when (kind) {
        QrGenerateKind.TEXT -> OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("二维码内容") },
            placeholder = { Text("任意文字、地址或代码") },
            minLines = 4,
        )

        QrGenerateKind.LINK -> OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("网址") },
            placeholder = { Text("example.com 或 https://...") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )

        QrGenerateKind.WIFI -> {
            OutlinedTextField(
                value = ssid,
                onValueChange = { ssid = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("网络名称（SSID）") },
                singleLine = true,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WifiSecurity.entries.forEach { option ->
                    ToolFilterChip(
                        selected = security == option,
                        onClick = { security = option },
                        label = option.label,
                    )
                }
            }
            if (security != WifiSecurity.OPEN) {
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Wi-Fi 密码") },
                    singleLine = true,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Switch(checked = hidden, onCheckedChange = { hidden = it })
                Text(
                    text = "隐藏网络",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        QrGenerateKind.CONTACT -> {
            OutlinedTextField(
                value = contactName,
                onValueChange = { contactName = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("姓名") },
                singleLine = true,
            )
            OutlinedTextField(
                value = contactPhone,
                onValueChange = { contactPhone = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("电话") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            )
            OutlinedTextField(
                value = contactEmail,
                onValueChange = { contactEmail = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("邮箱") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            )
            OutlinedTextField(
                value = contactOrg,
                onValueChange = { contactOrg = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("公司/组织（可选）") },
                singleLine = true,
            )
        }
    }

    val payload = remember(
        kind,
        text,
        url,
        ssid,
        password,
        security,
        hidden,
        contactName,
        contactPhone,
        contactEmail,
        contactOrg,
    ) {
        when (kind) {
            QrGenerateKind.TEXT -> text.takeIf { it.isNotBlank() }
            QrGenerateKind.LINK -> normalizeUrl(url)
            QrGenerateKind.WIFI -> buildWifiPayload(ssid, password, security, hidden)
            QrGenerateKind.CONTACT -> buildContactPayload(
                name = contactName,
                phone = contactPhone,
                email = contactEmail,
                organization = contactOrg,
            )
        }
    }

    if (payload == null) {
        Text(
            text = when (kind) {
                QrGenerateKind.TEXT -> "输入内容后自动生成二维码"
                QrGenerateKind.LINK -> "输入域名或完整网址，未写协议时自动补 https://"
                QrGenerateKind.WIFI -> "填写网络名称后生成；扫码会直接提示连接该 Wi-Fi"
                QrGenerateKind.CONTACT -> "至少填写姓名、电话、邮箱中的一项"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        QrCode(
            content = payload,
            dimension = 240.dp,
            errorText = "内容太长，二维码放不下；请缩短文字",
        )
    }
    Text(
        text = "内容 ${payload.toByteArray(Charsets.UTF_8).size} 字节；内容越多，二维码越密、扫码越慢",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = { copyToClipboard(context, payload, "二维码内容") },
            modifier = Modifier.weight(1f),
        ) {
            Icon(
                imageVector = Icons.Outlined.ContentCopy,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text("复制内容")
        }
        OutlinedButton(
            onClick = {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, payload)
                }
                runCatching {
                    context.startActivity(Intent.createChooser(intent, "分享二维码内容"))
                }
            },
            modifier = Modifier.weight(1f),
        ) {
            Icon(
                imageVector = Icons.Outlined.Share,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text("分享")
        }
    }
}

@Composable
private fun ScanSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    var decoding by remember { mutableStateOf(false) }
    var raw by rememberSaveable { mutableStateOf<String?>(null) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var showRaw by rememberSaveable { mutableStateOf(false) }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            scanning = true
        } else {
            Toast.makeText(
                context,
                "需要相机权限才能扫码；也可以从相册图片识别",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }
    val imageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            decoding = true
            error = null
            scope.launch {
                val decoded = withContext(Dispatchers.IO) { decodeQrFromUri(context, uri) }
                decoding = false
                if (decoded == null) {
                    error = "没有在这张图片里找到二维码"
                } else {
                    raw = decoded
                    error = null
                    showRaw = false
                }
            }
        }
    }

    Button(
        onClick = {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                scanning = true
            } else {
                cameraLauncher.launch(Manifest.permission.CAMERA)
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(
            imageVector = Icons.Outlined.QrCodeScanner,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text("打开相机扫码")
    }

    OutlinedButton(
        onClick = { imageLauncher.launch("image/*") },
        enabled = !decoding,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(
            imageVector = Icons.Outlined.Image,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(if (decoding) "正在识别…" else "从相册图片识别")
    }

    error?.let { message ->
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
    }

    val result = raw?.let { parseQrContent(it) }
    if (result == null) {
        Text(
            text = "相机只能识别二维码；从相册识别支持截图和照片。识别结果会显示在这里。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        ScanResultCard(
            result = result,
            showRaw = showRaw,
            onToggleRaw = { showRaw = !showRaw },
        )
        TextButton(
            onClick = {
                raw = null
                showRaw = false
                error = null
            },
        ) {
            Text("清除结果")
        }
    }

    if (scanning) {
        QrScannerDialog(
            title = "扫描二维码",
            onDismiss = { scanning = false },
            onScanned = { content ->
                scanning = false
                raw = content
                error = null
                showRaw = false
            },
        )
    }
}

@Composable
private fun ScanResultCard(
    result: QrScanResult,
    showRaw: Boolean,
    onToggleRaw: () -> Unit,
) {
    val context = LocalContext.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = result.typeLabel(),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )

            when (result) {
                is QrScanResult.Wifi -> {
                    InfoRow(label = "网络名称", value = result.ssid)
                    if (result.password.isNotEmpty()) {
                        InfoRow(label = "密码", value = result.password)
                    }
                    InfoRow(label = "加密方式", value = wifiSecurityLabel(result.security))
                    if (result.hidden) InfoRow(label = "隐藏网络", value = "是")
                }

                is QrScanResult.Contact -> {
                    if (result.name.isNotBlank()) InfoRow(label = "姓名", value = result.name)
                    result.phone?.let { InfoRow(label = "电话", value = it) }
                    result.email?.let { InfoRow(label = "邮箱", value = it) }
                    result.organization?.let { InfoRow(label = "公司", value = it) }
                }

                is QrScanResult.Link -> {
                    InfoRow(label = "网址", value = result.raw)
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(result.raw)),
                                )
                            }.onFailure {
                                Toast.makeText(context, "没有可以打开该链接的应用", Toast.LENGTH_SHORT)
                                    .show()
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("用浏览器打开")
                    }
                }

                is QrScanResult.Text -> ResultBox(text = result.raw, label = "内容")
            }

            if (result !is QrScanResult.Text) {
                TextButton(onClick = onToggleRaw) {
                    Text(if (showRaw) "隐藏原始内容" else "查看原始内容")
                }
                if (showRaw) ResultBox(text = result.raw, label = "原始内容")
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            IconButton(
                onClick = { copyToClipboard(context, value, label) },
                modifier = Modifier.size(30.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = "复制$label",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        SelectionContainer {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}

private fun QrScanResult.typeLabel(): String = when (this) {
    is QrScanResult.Wifi -> "Wi-Fi 网络"
    is QrScanResult.Contact -> "联系人名片"
    is QrScanResult.Link -> "网址"
    is QrScanResult.Text -> "文本"
}