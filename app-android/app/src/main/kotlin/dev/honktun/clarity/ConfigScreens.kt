package dev.honktun.clarity

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun clipboardText(ctx: Context): String =
    runCatching { ctx.getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString() }.getOrNull()?.trim() ?: ""

/** Small pill button: orange filled when [primary], beige otherwise. */
@Composable
private fun Pill(text: String, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier.height(36.dp).clip(RoundedCornerShape(18.dp))
            .background(if (!enabled) Beige else if (primary) Orange else Beige)
            .clickable(enabled = enabled && !busy, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(16.dp), color = if (primary) Color.White else Orange, strokeWidth = 2.dp)
        else Text(text, color = if (!enabled) Gray else if (primary) Color.White else Ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** Labeled single-line input on a beige field. */
@Composable
private fun Field(label: String, value: String, hint: String, onChange: (String) -> Unit, trailing: (@Composable () -> Unit)? = null) {
    Column {
        Text(label, color = Gray, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Row(
            Modifier.padding(top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Beige).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                if (value.isEmpty()) Text(hint, color = Gray, fontSize = 13.sp)
                BasicTextField(value, onChange, singleLine = true, textStyle = TextStyle(color = Ink, fontSize = 13.sp), modifier = Modifier.fillMaxWidth())
            }
            trailing?.invoke()
        }
    }
}

/** The config-URL dialog. */
@Composable
private fun UrlDialog(url0: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val ctx = LocalContext.current
    var url by remember { mutableStateOf(url0) }
    val t = url.trim()
    val urlOk = t.isEmpty() || t.startsWith("http://") || t.startsWith("https://")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("配置链接", fontSize = 18.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("完整配置文件链接（非节点订阅）", color = Gray, fontSize = 12.sp)
                SpacerH(10.dp)
                Field("链接", url, "https://…", { url = it }) {
                    Text(
                        "粘贴",
                        Modifier.padding(start = 8.dp).clip(RoundedCornerShape(10.dp)).background(Color.White).clickable { url = clipboardText(ctx) }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        color = Orange,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (!urlOk) Text("需以 http(s):// 开头", color = Red, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            }
        },
        confirmButton = { TextButton({ onSave(t) }, enabled = urlOk) { Text("保存", color = if (urlOk) Orange else Gray) } },
        dismissButton = { TextButton(onDismiss) { Text("取消", color = Gray) } },
        containerColor = Color.White,
    )
}

@Composable
private fun Confirm(title: String, text: String, ok: String = "确定", onDismiss: () -> Unit, onOk: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold) },
        text = { Text(text, fontSize = 13.sp, color = Ink) },
        confirmButton = { TextButton({ onDismiss(); onOk() }) { Text(ok, color = Orange) } },
        dismissButton = { TextButton(onDismiss) { Text("取消", color = Gray) } },
        containerColor = Color.White,
    )
}

// ======================= 配置编辑器 =======================

@Composable
fun EditorScreen(vm: AppVm, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var original by remember { mutableStateOf<String?>(null) }
    var value by remember { mutableStateOf(TextFieldValue("")) }
    var wrap by remember { mutableStateOf(false) }
    var issues by remember { mutableStateOf<List<ConfigIssue>>(emptyList()) }
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var validating by remember { mutableStateOf(false) }
    var hasBak by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<String?>(null) } // leave | reload | backup | save
    val dirty = original != null && value.text != original

    suspend fun reload() {
        val t = vm.readSource()
        original = t
        value = TextFieldValue(t ?: "")
        hasBak = vm.hasBackup()
        if (t == null) message = "读不到配置文件（需要 Root）" to false
    }
    LaunchedEffect(Unit) { reload() }
    BackHandler(enabled = dirty) { ask = "leave" }

    Column(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = Dim.Page)) {
        SubHeader("编辑配置", { if (dirty) ask = "leave" else onBack() }) {
            Pill(if (wrap) "自动换行" else "不换行") { wrap = !wrap }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("校验", busy = validating, enabled = original != null) {
                validating = true
                scope.launch {
                    val v = vm.validate(value.text)
                    issues = v.issues
                    message = (if (v.valid) "校验通过" else "校验未通过") to v.valid
                    validating = false
                }
            }
            Pill("保存并重启", primary = true, busy = vm.cfgBusy, enabled = original != null) { ask = "save" }
            Pill("还原", enabled = original != null) { if (dirty) ask = "reload" else scope.launch { reload() } }
            Pill("恢复备份", enabled = hasBak && !vm.cfgBusy) { ask = "backup" }
        }
        SpacerH(8.dp)
        val msg = message
        if (msg != null) {
            Text((if (dirty) "● 未保存 · " else "") + msg.first, color = if (msg.second) Green else Red, fontSize = 12.sp, maxLines = 4)
        } else if (dirty) {
            Text("● 未保存", color = Orange, fontSize = 12.sp)
        }
        if (issues.isNotEmpty()) {
            Column(Modifier.padding(top = 6.dp).fillMaxWidth().heightIn(max = 120.dp).clip(RoundedCornerShape(14.dp)).background(Color.White).verticalScroll(rememberScrollState()).padding(10.dp)) {
                issues.forEach { iss ->
                    Text(
                        (iss.line?.let { "第 $it 行 · " } ?: "") + iss.message,
                        Modifier.fillMaxWidth().clickable(enabled = iss.line != null) {
                            val ln = iss.line ?: return@clickable
                            var off = 0
                            var cur = 1
                            val t = value.text
                            while (cur < ln && off < t.length) {
                                val nl = t.indexOf('\n', off)
                                if (nl < 0) break
                                off = nl + 1
                                cur++
                            }
                            value = value.copy(selection = TextRange(off))
                        }.padding(vertical = 3.dp),
                        color = when (iss.level) { "error" -> Red; "warning" -> Amber; else -> Gray },
                        fontSize = 12.sp,
                    )
                }
            }
        }
        SpacerH(8.dp)
        BentoCard(Modifier.fillMaxWidth().weight(1f).padding(bottom = Dim.Page), padding = 12.dp) {
            if (original == null) {
                Text("读取中…", color = Gray, fontSize = 13.sp)
            } else {
                val style = TextStyle(color = Ink, fontSize = 12.sp, lineHeight = 17.sp, fontFamily = FontFamily.Monospace)
                Row(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    if (!wrap) {
                        val count = value.text.count { it == '\n' } + 1
                        Text(
                            (1..count).joinToString("\n"),
                            Modifier.padding(end = 8.dp),
                            style = style.copy(color = Gray, textAlign = TextAlign.End),
                        )
                        Box(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                            BasicTextField(value, { value = it }, textStyle = style, modifier = Modifier.widthIn(min = 300.dp))
                        }
                    } else {
                        BasicTextField(value, { value = it }, textStyle = style, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }

    when (ask) {
        "leave" -> Confirm("放弃修改？", "配置的改动还没保存。", "放弃", { ask = null }) { onBack() }
        "reload" -> Confirm("还原？", "放弃改动", "还原", { ask = null }) { scope.launch { reload(); issues = emptyList(); message = null } }
        "backup" -> Confirm("恢复备份？", "换回上次配置并重启", "恢复", { ask = null }) {
            vm.restoreBackup { r ->
                message = r.message to r.ok
                scope.launch { reload() }
            }
        }
        "save" -> Confirm("保存并重启？", "自动适配手机，校验后保存并重启，旧配置自动备份", "保存", { ask = null }) {
            vm.applyConfig(value.text) { r ->
                message = (r.message + (r.override?.let { o -> overrideSummary(o.changes, o.warnings) } ?: "")) to r.ok
                issues = r.issues
                if (r.ok) scope.launch { reload() }
            }
        }
    }
}

/** "\n已覆写：…" lines for a result message; empty when nothing was changed. */
internal fun overrideSummary(changes: List<String>, warnings: List<String>): String = buildString {
    changes.forEach { append("\n· ").append(it) }
    warnings.forEach { append("\n⚠ ").append(it) }
}

// ======================= 设置 · 配置 =======================

/**
 * The config card at the top of 设置: the config URL, update now / auto update, import, edit, and what the
 * last update did (time, success, what the 覆写 changed).
 */
@Composable
fun ConfigCard(vm: AppVm, enabled: Boolean, openEditor: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var editUrl by remember { mutableStateOf(false) }
    var imported by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
            }
            when {
                text == null -> vm.toast = "读不了这个文件"
                text.length > ConfigPull.MAX_BYTES -> vm.toast = "文件超过 8 MB"
                else -> imported = text.removePrefix("\uFEFF")
            }
        }
    }

    BentoCard(Modifier.fillMaxWidth(), padding = 0.dp) {
        NavRow("配置链接", vm.cfgUrl.ifBlank { "点这里填写配置文件的下载链接" }, if (vm.cfgUrl.isBlank()) "未设置" else null, enabled = enabled) { editUrl = true }
        Column(Modifier.padding(start = Dim.RowPadH, end = Dim.RowPadH, bottom = 12.dp)) {
            val status = when {
                vm.cfgStatusTime == 0L -> "还没有更新过"
                else -> "上次更新 ${agoCn(vm.cfgStatusTime)} · " + (if (vm.cfgStatusOk) "成功" else "失败")
            }
            Text(status, color = if (vm.cfgStatusTime == 0L) Gray else if (vm.cfgStatusOk) Green else Red, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            if (vm.cfgStatusTime != 0L && vm.cfgStatusMsg.isNotBlank()) {
                Text(vm.cfgStatusMsg, color = Gray, fontSize = Type.Small, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            if (vm.cfgChanges.isNotEmpty() || vm.cfgWarnings.isNotEmpty()) {
                SpacerH(8.dp)
                var showChanges by remember { mutableStateOf(false) }
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Beige).clickable { showChanges = !showChanges }.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    val head = "已适配手机 · ${vm.cfgChanges.size} 项" + (if (vm.cfgWarnings.isNotEmpty()) " · ${vm.cfgWarnings.size} 个提醒" else "")
                    Text(head + if (showChanges) "  ▴" else "  ▾", color = if (vm.cfgWarnings.isNotEmpty()) Amber else Ink, fontSize = Type.Small, fontWeight = FontWeight.Bold)
                    if (showChanges) {
                        vm.cfgChanges.forEach { Text("· $it", color = Gray, fontSize = Type.Small) }
                        vm.cfgWarnings.forEach { Text("⚠ $it", color = Amber, fontSize = Type.Small) }
                    }
                }
            }
            SpacerH(10.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("立即更新", Modifier.weight(1f), primary = true, enabled = enabled && vm.cfgUrl.isNotBlank(), busy = vm.cfgBusy) { vm.pullConfig(force = true) }
                Pill("从文件导入", Modifier.weight(1f), enabled = enabled && !vm.cfgBusy) { picker.launch(arrayOf("*/*")) }
            }
            SpacerH(12.dp)
            Text("自动更新", color = Gray, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            SpacerH(6.dp)
            val hours = listOf(0, 6, 24)
            Segmented(listOf("关", "每 6 小时", "每 24 小时"), hours.indexOf(vm.cfgInterval).coerceAtLeast(0), enabled = enabled && vm.cfgUrl.isNotBlank()) { vm.changeCfgInterval(hours[it]) }
        }
        InsetDivider()
        NavRow("编辑配置", "编辑配置，保存后重启", null, enabled = enabled, onClick = openEditor)
    }
    SpacerH(Dim.Gap)

    if (editUrl) {
        UrlDialog(vm.cfgUrl, { editUrl = false }) { url ->
            editUrl = false
            val changed = url != vm.cfgUrl
            vm.changeCfgUrl(url)
            if (changed && url.isNotBlank()) vm.pullConfig(force = true)
        }
    }
    imported?.let { text ->
        Confirm("导入这个配置？", "共 ${text.lines().size} 行，替换当前配置并重启（自动备份）", "导入", { imported = null }) {
            vm.applyConfig(text)
        }
    }
}
