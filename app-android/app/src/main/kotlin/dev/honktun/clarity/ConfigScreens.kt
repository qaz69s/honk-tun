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
import androidx.compose.foundation.layout.statusBarsPadding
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
        modifier.clip(RoundedCornerShape(16.dp))
            .background(if (!enabled) Beige else if (primary) Orange else Beige)
            .clickable(enabled = enabled && !busy, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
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

/** Name + URL dialog shared by 订阅管理 and 配置订阅. */
@Composable
private fun NameUrlDialog(title: String, name0: String, url0: String, nameHint: String, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(name0) }
    var url by remember { mutableStateOf(url0) }
    val urlOk = url.trim().let { it.startsWith("http://") || it.startsWith("https://") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Field("名称", name, nameHint, { name = it })
                SpacerH(12.dp)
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
                if (url.isNotBlank() && !urlOk) Text("链接要以 http:// 或 https:// 开头", color = Red, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            }
        },
        confirmButton = { TextButton({ onSave(name.trim(), url.trim()) }, enabled = urlOk) { Text("确定", color = if (urlOk) Orange else Gray) } },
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

@Composable
private fun ResultLine(text: String, ok: Boolean) {
    if (text.isBlank()) return
    Text(text, color = if (ok) Green else Red, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun BottomAction(text: String, enabled: Boolean, busy: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.navigationBarsPadding().padding(20.dp).fillMaxWidth().height(52.dp)
            .clip(RoundedCornerShape(26.dp)).background(if (enabled && !busy) Orange else Gray)
            .clickable(enabled = enabled && !busy, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
        else Text(text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

// ======================= 订阅管理 =======================

@Composable
fun SubsScreen(vm: AppVm, onBack: () -> Unit) {
    val items = remember { mutableStateListOf<SubEntry>() }
    var loaded by remember { mutableStateOf(false) }
    var dirty by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Int?>(null) } // -1 = new
    var leave by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ConfigPull.Result?>(null) }

    LaunchedEffect(Unit) {
        vm.loadSubs()
        items.clear()
        items.addAll(vm.subEntries)
        loaded = true
        vm.loadProviders()
    }
    val back: () -> Unit = {
        if (dirty) {
            leave = true
        } else {
            onBack()
        }
    }
    BackHandler(enabled = dirty) { leave = true }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 20.dp).padding(bottom = 110.dp)) {
            SubHeader("订阅管理", back)
            Text("写在 config.dae 的 subscription { } 里；保存时只改这一段，旧文件备份为 config.dae.bak，然后重启 honk。", color = Gray, fontSize = 12.sp)
            SpacerH(12.dp)

            if (!loaded) EmptyCard("正在读取 config.dae…")
            else if (items.isEmpty()) EmptyCard("还没有订阅，点下面「添加订阅」")
            items.forEachIndexed { i, e ->
                val placeholder = "example.com" in e.url
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(20.dp)).background(Color.White)
                        .clickable { editing = i }.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(e.name.ifBlank { "（未命名）" }, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            if (placeholder) {
                                SpacerW(6.dp)
                                Tag("示例", OrangeSoft, Orange)
                            }
                        }
                        Text(e.url, color = Gray, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).clickable { items.removeAt(i); dirty = true }, contentAlignment = Alignment.Center) {
                        Icon(Glyph.Close, "删除", Modifier.size(18.dp), tint = Gray)
                    }
                }
            }
            SpacerH(8.dp)
            Pill("＋ 添加订阅", Modifier.fillMaxWidth(), enabled = loaded) { editing = -1 }
            result?.let { ResultLine(it.message, it.ok) }
            SpacerH(16.dp)

            val subs = vm.providers.filter { it.kind == "subscription" }
            BentoCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("更新订阅", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        val last = subs.mapNotNull { it.updatedAt }.maxOrNull()
                        val err = subs.firstOrNull { it.error != null }?.error
                        Text(
                            when {
                                !vm.apiOk && subs.isEmpty() -> "引擎未运行"
                                subs.isEmpty() -> "引擎里没有订阅"
                                err != null -> "上次更新 ${agoCn(last)} · 出错：${err.take(40)}"
                                else -> "上次更新 ${agoCn(last)} · ${subs.sumOf { it.nodeCount }} 个节点"
                            },
                            color = Gray,
                            fontSize = 12.sp,
                            maxLines = 2,
                        )
                    }
                    Pill("更新", primary = true, busy = vm.updatingSubs) { vm.updateSubscriptions() }
                }
            }
        }
        BottomAction("保存并重启", dirty, vm.cfgBusy, Modifier.align(Alignment.BottomCenter)) {
            vm.saveSubs(items.toList()) { r ->
                result = r
                if (r.ok) {
                    dirty = false
                    items.clear()
                    items.addAll(vm.subEntries)
                }
            }
        }
    }

    editing?.let { idx ->
        val e = items.getOrNull(idx)
        NameUrlDialog(
            if (e == null) "添加订阅" else "编辑订阅",
            e?.name ?: "",
            e?.url?.takeUnless { "example.com" in it } ?: "",
            "例如 my_sub（字母/数字/下划线）",
            onDismiss = { editing = null },
        ) { name, url ->
            var tag = DaeSubs.cleanName(name)
            if (tag.isEmpty()) {
                var n = items.size + 1
                while (items.any { it.name == "sub$n" }) n++
                tag = "sub$n"
            }
            if (e == null) {
                items.removeAll { "example.com" in it.url }
                items.add(SubEntry(tag, url))
            } else {
                items[idx] = SubEntry(tag, url)
            }
            dirty = true
            editing = null
        }
    }
    if (leave) Confirm("放弃修改？", "订阅的改动还没保存。", "放弃", { leave = false }) { onBack() }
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
        val t = vm.readConfig()
        original = t
        value = TextFieldValue(t ?: "")
        hasBak = vm.hasBackup()
        if (t == null) message = "读不到 config.dae（需要 Root）" to false
    }
    LaunchedEffect(Unit) { reload() }
    BackHandler(enabled = dirty) { ask = "leave" }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp)) {
        SubHeader("配置编辑器", { if (dirty) ask = "leave" else onBack() }) {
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
        BentoCard(Modifier.fillMaxWidth().weight(1f).padding(bottom = 16.dp), padding = 12.dp) {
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
        "leave" -> Confirm("放弃修改？", "config.dae 的改动还没保存。", "放弃", { ask = null }) { onBack() }
        "reload" -> Confirm("还原？", "丢掉编辑器里的改动，重新读取磁盘上的 config.dae。", "还原", { ask = null }) { scope.launch { reload(); issues = emptyList(); message = null } }
        "backup" -> Confirm("恢复备份？", "用 config.dae.bak 覆盖当前配置并重启 honk（当前文件会变成新的 .bak）。", "恢复", { ask = null }) {
            vm.restoreBackup { r ->
                message = r.message to r.ok
                scope.launch { reload() }
            }
        }
        "save" -> Confirm("保存并重启？", "先校验，再把旧文件备份为 config.dae.bak，写入后重启 honk。", "保存", { ask = null }) {
            vm.applyConfig(value.text) { r ->
                message = r.message to r.ok
                issues = r.issues
                if (r.ok) scope.launch { reload() }
            }
        }
    }
}

// ======================= 配置订阅 =======================

@Composable
fun ConfigSubScreen(vm: AppVm, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<Int?>(null) }
    var askPull by remember { mutableStateOf(false) }
    var imported by remember { mutableStateOf<String?>(null) }
    var importMsg by remember { mutableStateOf<ConfigPull.Result?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
            }
            if (text == null) importMsg = ConfigPull.Result(false, "读不了这个文件")
            else if (text.length > ConfigPull.MAX_BYTES) importMsg = ConfigPull.Result(false, "文件超过 8 MB")
            else imported = text.removePrefix("\uFEFF")
        }
    }
    val list = vm.cfgSubs

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 20.dp).padding(bottom = 40.dp).navigationBarsPadding()) {
        SubHeader("配置订阅", onBack)
        Text("订阅一个返回完整 dae 配置的链接。拉取后会校验、把当前 config.dae 备份为 .bak，再写入并重启 honk。", color = Gray, fontSize = 12.sp)
        SpacerH(12.dp)

        if (list.isEmpty()) EmptyCard("还没有配置订阅")
        list.forEachIndexed { i, s ->
            val on = i == vm.cfgActive
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(20.dp)).background(Color.White)
                    .clickable { vm.setCfgSubs(list, i) }.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioDot(on)
                SpacerW(12.dp)
                Column(Modifier.weight(1f)) {
                    Text(s.name.ifBlank { "配置 ${i + 1}" }, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(s.url, color = Gray, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("编辑", Modifier.clip(RoundedCornerShape(12.dp)).clickable { editing = i }.padding(8.dp), color = Orange, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Box(
                    Modifier.size(36.dp).clip(RoundedCornerShape(18.dp)).clickable {
                        val next = list.toMutableList().also { it.removeAt(i) }
                        vm.setCfgSubs(next, if (vm.cfgActive >= i) (vm.cfgActive - 1).coerceAtLeast(0) else vm.cfgActive)
                    },
                    contentAlignment = Alignment.Center,
                ) { Icon(Glyph.Close, "删除", Modifier.size(16.dp), tint = Gray) }
            }
        }
        SpacerH(8.dp)
        Pill("＋ 添加配置链接", Modifier.fillMaxWidth()) { editing = -1 }
        SpacerH(16.dp)

        BentoCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("拉取", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text("上次拉取：${if (vm.cfgLastTime == 0L) "从未" else agoCn(vm.cfgLastTime)}", color = Gray, fontSize = 12.sp)
                }
                Pill("拉取并应用", primary = true, busy = vm.cfgBusy, enabled = list.isNotEmpty()) { askPull = true }
            }
            ResultLine(vm.cfgLastResult, vm.cfgLastOk)
            SpacerH(14.dp)
            Label("自动更新")
            SpacerH(8.dp)
            val hours = listOf(0, 6, 24)
            Segmented(listOf("关闭", "每 6 小时", "每 24 小时"), hours.indexOf(vm.cfgInterval).coerceAtLeast(0)) { vm.changeCfgInterval(hours[it]) }
            SpacerH(8.dp)
            Text("后台定时拉取（WorkManager，需联网）；打开 App 时若已错过也会补拉。内容没变就不重启。", color = Gray, fontSize = 11.sp)
        }
        SpacerH(12.dp)

        BentoCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("从文件导入", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text("选一个 .dae 文件替换 config.dae", color = Gray, fontSize = 12.sp)
                }
                Pill("选择文件", enabled = !vm.cfgBusy) { picker.launch(arrayOf("*/*")) }
            }
            importMsg?.let { ResultLine(it.message, it.ok) }
        }
    }

    editing?.let { idx ->
        val s = list.getOrNull(idx)
        NameUrlDialog(if (s == null) "添加配置链接" else "编辑配置链接", s?.name ?: "", s?.url ?: "", "例如 机场配置", { editing = null }) { name, url ->
            val item = ConfigSub(name, url)
            if (s == null) vm.setCfgSubs(list + item, if (list.isEmpty()) 0 else vm.cfgActive)
            else vm.setCfgSubs(list.toMutableList().also { it[idx] = item }, vm.cfgActive)
            editing = null
        }
    }
    if (askPull) {
        val cur = list.getOrNull(vm.cfgActive)
        Confirm("拉取并应用？", "下载「${cur?.name?.ifBlank { null } ?: cur?.url ?: ""}」，覆盖当前 config.dae（旧文件备份为 config.dae.bak）并重启 honk。", "拉取", { askPull = false }) {
            vm.pullConfig(force = true)
        }
    }
    imported?.let { text ->
        Confirm("导入这个配置？", "共 ${text.lines().size} 行。会覆盖当前 config.dae（旧文件备份为 config.dae.bak）并重启 honk。", "导入", { imported = null }) {
            vm.applyConfig(text) { importMsg = it }
        }
    }
}
