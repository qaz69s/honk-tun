package dev.honktun.clarity

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

// ======================= 设置 =======================

@Composable
fun SettingsScreen(
    vm: AppVm,
    openApps: () -> Unit,
    openLogs: () -> Unit,
    openSubs: () -> Unit,
    openConfigSub: () -> Unit,
    openEditor: () -> Unit,
    openDns: () -> Unit,
) {
    LaunchedEffect(Unit) {
        vm.refreshStatus()
        vm.loadSubs()
        vm.loadProviders()
    }
    val s = vm.settings
    val rooted = vm.state == RootState.Running || vm.state == RootState.Stopped
    val editable = rooted && s.loaded && !vm.busy

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Dim.Page).padding(bottom = navClearance())) {
        Header(null, "设置")
        if (!rooted) {
            BentoCard(Modifier.fillMaxWidth(), color = OrangeSoft) {
                Text(
                    when (vm.state) {
                        RootState.NoModule -> when {
                            vm.rebootPending -> "模块已安装，重启手机后生效。"
                            vm.bundled != null -> "没有找到 honk_tun 模块，可以在下方「关于」里一键安装。"
                            else -> "没有找到 honk_tun 模块，请先在 Magisk / KernelSU 里刷入。"
                        }
                        RootState.Unknown -> "正在请求 Root 权限…"
                        else -> "没有 Root 权限，设置不可用。请在 Root 管理器里允许 Honk Box。"
                    },
                    color = Ink,
                    fontSize = Type.Body,
                )
            }
            SpacerH(Dim.Gap)
        }

        SectionTitle("配置")
        SettingsCard {
            val subCount = vm.subEntries.count { "example.com" !in it.url }
            NavRow("订阅管理", "添加或修改节点订阅链接", if (!vm.subsLoaded) null else if (subCount == 0) "未添加" else "$subCount 个", enabled = rooted, onClick = openSubs)
            InsetDivider()
            NavRow("配置订阅", "整份配置从一个链接下载，可定时更新", vm.cfgSubs.getOrNull(vm.cfgActive)?.let { it.name.ifBlank { "已设置" } } ?: "未设置", enabled = rooted, onClick = openConfigSub)
            InsetDivider()
            NavRow("配置编辑器", "直接修改配置文件 config.dae", null, enabled = rooted, onClick = openEditor)
        }

        SectionTitle("代理范围")
        SettingsCard {
            val modeText = when (s.appMode) {
                "blacklist" -> "黑名单 · ${s.appList.size} 个"
                "whitelist" -> "白名单 · ${s.appList.size} 个"
                else -> "全部走代理"
            }
            NavRow("分应用代理", "选择哪些应用走代理、哪些不走", modeText, enabled = editable, onClick = openApps)
            InsetDivider()
            SwitchRow("热点共享代理", "连你热点或 USB 共享的设备也走代理", s["TETHER"] == "1", editable) { vm.saveSettings(mapOf("TETHER" to if (it) "1" else "0")) }
            InsetDivider()
            SwitchRow("IPv6", "IPv6 流量也走代理；关掉则 IPv6 不经过代理", s["IPV6"] == "1", editable) { vm.saveSettings(mapOf("IPV6" to if (it) "1" else "0")) }
        }

        SectionTitle("运行")
        SettingsCard {
            SwitchRow("开机自启", "手机开机后自动打开代理", vm.autostart, rooted && !vm.busy) { vm.setAutostartFlag(it) }
            InsetDivider()
            NavRow("日志", "查看运行记录，出问题时用来排查", null, onClick = openLogs)
            InsetDivider()
            NavRow("重启 honk 服务", "改了设置没生效时用，会断网几秒", null, enabled = rooted && !vm.busy, danger = true, busy = vm.busy, onClick = { vm.restartService() })
        }

        SectionTitle("高级")
        SettingsCard {
            NavRow("DNS", "解析节点服务器地址用的 DNS，一般不用改", dnsLabel(s["DNS"]), enabled = editable, onClick = openDns)
        }

        SectionTitle("关于")
        SettingsCard {
            NavRow("honk-tund 版本", null, vm.version ?: "—", chevron = false) {}
            InsetDivider()
            val installed = when {
                vm.moduleVersion != null -> vm.moduleVersion + (vm.moduleCode?.let { " ($it)" } ?: "")
                vm.state == RootState.NoModule -> "未安装"
                else -> "—"
            }
            NavRow("模块版本", null, installed, chevron = false) {}
            vm.pendingVersion?.let {
                InsetDivider()
                NavRow("待生效", "已装好，重启手机后生效", it, chevron = false) {}
            }
            InsetDivider()
            NavRow("App 内置模块", "这个 App 自带的模块版本", vm.bundled?.let { "${it.version} (${it.code})" } ?: "无", chevron = false) {}
            InsetDivider()
            NavRow(installLabel(vm), "用 App 自带的模块覆盖安装，配置会保留", if (vm.moduleOutdated) "有新版本" else null, enabled = vm.canInstall) { vm.installModule() }
            if (vm.rebootPending) {
                InsetDivider()
                NavRow("立即重启手机", "让新装的模块生效", null) { vm.reboot() }
            }
        }
    }
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    BentoCard(Modifier.fillMaxWidth(), padding = 0.dp, content = content)
    SpacerH(Dim.Gap)
}

@Composable
internal fun InsetDivider() = Box(Modifier.padding(horizontal = Dim.RowPadH)) { Divider() }

/** Settings row: title, optional one-line gray description, value on the right, chevron. */
@Composable
internal fun NavRow(
    title: String,
    desc: String?,
    value: String?,
    enabled: Boolean = true,
    chevron: Boolean = true,
    danger: Boolean = false,
    busy: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dim.RowH).clickable(enabled = enabled && chevron, onClick = onClick)
            .padding(horizontal = Dim.RowPadH, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (!enabled) Gray else if (danger) Red else Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (desc != null) Text(desc, color = Gray, fontSize = Type.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (value != null) {
            SpacerW(8.dp)
            Text(value, color = Color(0xFF5E5A53), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
        }
        if (busy) CircularProgressIndicator(Modifier.padding(start = 6.dp).size(16.dp), color = if (danger) Red else Orange, strokeWidth = 2.dp)
        else if (chevron) Icon(Glyph.Chevron, null, Modifier.padding(start = 4.dp).size(18.dp), tint = Gray)
    }
}

@Composable
private fun SwitchRow(title: String, desc: String?, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dim.RowH).padding(start = Dim.RowPadH, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) Ink else Gray, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (desc != null) Text(desc, color = Gray, fontSize = Type.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        SpacerW(8.dp)
        OrangeSwitch(checked, enabled, onChange)
    }
}

@Composable
internal fun SubHeader(title: String, onBack: () -> Unit, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundButton(Glyph.Back, Color.White, Ink, onClick = onBack)
        Text(title, Modifier.weight(1f).padding(start = 12.dp), color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Black)
        action?.invoke()
    }
}

// ======================= DNS =======================

/** Preset bootstrap DNS servers (settings.conf DNS=, passed to honk-tund --dns). */
private class DnsPreset(val name: String, val value: String, val note: String)

private val dnsPresets = listOf(
    DnsPreset("阿里 DNS", "223.5.5.5:53,223.6.6.6:53", "223.5.5.5 · 推荐，国内最稳"),
    DnsPreset("腾讯 DNS", "119.29.29.29:53,182.254.116.116:53", "119.29.29.29 · 国内可用"),
    DnsPreset("阿里 + 腾讯", "223.5.5.5:53,119.29.29.29:53", "223.5.5.5 和 119.29.29.29 · 默认设置，一个不通换另一个"),
    DnsPreset("Cloudflare", "1.1.1.1:53,1.0.0.1:53", "1.1.1.1 · 国外，国内直连可能不稳"),
    DnsPreset("Google", "8.8.8.8:53,8.8.4.4:53", "8.8.8.8 · 国外，国内直连可能不稳"),
)

private fun normDns(v: String) = v.split(',').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(",")

/** Short label for the settings row: preset name or the first server. */
private fun dnsLabel(raw: String): String? {
    val v = normDns(raw)
    if (v.isEmpty()) return null
    return dnsPresets.firstOrNull { it.value == v }?.name ?: v.substringBefore(',').removeSuffix(":53")
}

/**
 * Parses user input ("1.2.3.4", "1.2.3.4:53", "[2001::1]:53", comma or space separated) into the
 * ip:port list honk-tund's --dns accepts; null when any entry is not an IP address.
 */
private fun parseDnsInput(text: String): String? {
    val parts = text.split(',', ' ', '\n', '，').map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.isEmpty()) return null
    val v4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})(?::(\\d{1,5}))?$")
    val v6 = Regex("^\\[([0-9a-fA-F:.]+)](?::(\\d{1,5}))?$")
    val bare6 = Regex("^[0-9a-fA-F]*:[0-9a-fA-F:.]+$")
    return parts.map { p ->
        val m4 = v4.find(p)
        when {
            m4 != null -> {
                if ((1..4).any { (m4.groupValues[it].toIntOrNull() ?: 999) > 255 }) return null
                val port = m4.groupValues[5].ifEmpty { "53" }
                if ((port.toIntOrNull() ?: 0) !in 1..65535) return null
                "${m4.groupValues[1]}.${m4.groupValues[2]}.${m4.groupValues[3]}.${m4.groupValues[4]}:$port"
            }
            v6.matches(p) -> {
                val m = v6.find(p)!!
                val port = m.groupValues[2].ifEmpty { "53" }
                if ((port.toIntOrNull() ?: 0) !in 1..65535) return null
                "[${m.groupValues[1]}]:$port"
            }
            bare6.matches(p) -> "[$p]:53"
            else -> return null
        }
    }.joinToString(",")
}

@Composable
fun DnsScreen(vm: AppVm, onBack: () -> Unit) {
    val current = normDns(vm.settings["DNS"])
    val presetIdx = dnsPresets.indexOfFirst { it.value == current }
    // index into dnsPresets, or -1 for 自定义
    var pick by rememberSaveable { mutableStateOf(if (presetIdx >= 0 || current.isEmpty()) presetIdx.coerceAtLeast(0) else -1) }
    var custom by rememberSaveable { mutableStateOf(if (presetIdx < 0) current.replace(",", ", ") else "") }
    val parsed = if (pick == -1) parseDnsInput(custom) else dnsPresets[pick].value
    val changed = parsed != null && parsed != current
    val editable = (vm.state == RootState.Running || vm.state == RootState.Stopped) && vm.settings.loaded

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Dim.Page).padding(bottom = 110.dp).navigationBarsPadding()) {
            SubHeader("DNS", onBack)
            BentoCard(Modifier.fillMaxWidth(), color = Beige) {
                Text("这是做什么的", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                SpacerH(4.dp)
                Text(
                    "honk 连接节点前，要先把节点的服务器域名（比如 hk1.example.com）查成 IP 地址，这一步就用这里的 DNS。" +
                        "查询是直连发出的，不经过代理。",
                    color = Ink,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
                SpacerH(6.dp)
                Text(
                    "手机里各个 App 上网时的 DNS 由配置文件 config.dae 里的 dns 部分负责分流，不受这里影响。" +
                        "如果配置里写了 bootstrap_resolver，会优先用它，这里只是备用。",
                    color = Gray,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
                SpacerH(6.dp)
                Text("一般不用改。节点一直连不上、日志里提示域名解析失败时，可以换一个试试。", color = Gray, fontSize = 12.sp, lineHeight = 17.sp)
            }
            SpacerH(Dim.Gap)
            SectionTitle("选择 DNS")
            BentoCard(Modifier.fillMaxWidth(), padding = 0.dp) {
                dnsPresets.forEachIndexed { i, p ->
                    if (i > 0) InsetDivider()
                    DnsOption(p.name, p.note, pick == i, editable) { pick = i }
                }
                InsetDivider()
                DnsOption("自定义…", "填你自己的 DNS 服务器 IP", pick == -1, editable) { pick = -1 }
                if (pick == -1) {
                    Column(Modifier.padding(start = Dim.RowPadH, end = Dim.RowPadH, bottom = 14.dp)) {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Beige).padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.weight(1f)) {
                                if (custom.isEmpty()) Text("例如 223.5.5.5, 119.29.29.29", color = Gray, fontSize = 13.sp)
                                BasicTextField(custom, { custom = it }, singleLine = true, textStyle = TextStyle(color = Ink, fontSize = 13.sp), modifier = Modifier.fillMaxWidth())
                            }
                        }
                        SpacerH(6.dp)
                        if (custom.isNotBlank() && parsed == null) {
                            Text("请填 IP 地址（不支持域名），多个用逗号隔开；端口不写默认 53", color = Red, fontSize = Type.Small)
                        } else {
                            Text("可以填多个，用逗号隔开，按顺序尝试；端口不写默认 53", color = Gray, fontSize = Type.Small)
                        }
                    }
                }
            }
            SpacerH(8.dp)
            Text("当前：" + (current.ifEmpty { "未设置（使用内置默认）" }), color = Gray, fontSize = Type.Small, modifier = Modifier.padding(start = 4.dp))
        }
        PrimaryButton(
            if (changed) "保存并重启" else "未修改",
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(Dim.Page),
            enabled = editable && changed,
            busy = vm.busy,
        ) {
            parsed?.let { vm.saveSettings(mapOf("DNS" to it), onBack) }
        }
    }
}

@Composable
private fun DnsOption(title: String, note: String, on: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dim.RowH).clickable(enabled = enabled, onClick = onClick).padding(horizontal = Dim.RowPadH, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Ink, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1)
            Text(note, color = Gray, fontSize = Type.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        SpacerW(8.dp)
        RadioDot(on)
    }
}

// ======================= 分应用代理 =======================

@Composable
fun AppsScreen(vm: AppVm, onBack: () -> Unit) {
    LaunchedEffect(Unit) { vm.loadApps() }
    val modes = listOf("blacklist", "whitelist", "off")
    var mode by rememberSaveable { mutableStateOf(vm.settings.appMode) }
    val picked = remember { mutableStateListOf<String>().apply { addAll(vm.settings.appList) } }
    var query by rememberSaveable { mutableStateOf("") }
    var showSystem by rememberSaveable { mutableStateOf(false) }
    val list = vm.apps.filter { a ->
        (showSystem || !a.system || a.pkg in picked) &&
            (query.isBlank() || a.label.contains(query, true) || a.pkg.contains(query, true))
    }.sortedByDescending { it.pkg in picked }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Dim.Page, end = Dim.Page, bottom = 110.dp)) {
            item {
                SubHeader("分应用代理", onBack)
                Segmented(listOf("黑名单", "白名单", "关闭"), modes.indexOf(mode).coerceAtLeast(0)) { mode = modes[it] }
                SpacerH(8.dp)
                Text(
                    when (mode) {
                        "blacklist" -> "选中的应用不走代理，其余全部走代理"
                        "whitelist" -> "只有选中的应用走代理（热点共享不生效）"
                        else -> "所有应用都走代理"
                    },
                    color = Gray,
                    fontSize = 12.sp,
                )
                SpacerH(12.dp)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White).padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Glyph.Search, null, Modifier.size(18.dp), tint = Gray)
                    SpacerW(10.dp)
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text("搜索应用或包名", color = Gray, fontSize = 14.sp)
                        BasicTextField(query, { query = it }, singleLine = true, textStyle = TextStyle(color = Ink, fontSize = 14.sp), modifier = Modifier.fillMaxWidth())
                    }
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("显示系统应用", Modifier.weight(1f), color = Ink, fontSize = 14.sp)
                    OrangeSwitch(showSystem) { showSystem = it }
                }
                Text("已选 ${picked.size} 个", color = Gray, fontSize = 12.sp)
                SpacerH(8.dp)
            }
            if (vm.apps.isEmpty()) item { EmptyCard("正在读取应用列表…") }
            items(list, key = { it.pkg }) { a ->
                val icon = remember(a.pkg) { vm.icon(a.pkg) }
                val on = a.pkg in picked
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(16.dp)).background(Color.White)
                        .clickable { if (on) picked.remove(a.pkg) else picked.add(a.pkg) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                        if (icon != null) Image(icon, null, Modifier.size(34.dp))
                    }
                    SpacerW(12.dp)
                    Column(Modifier.weight(1f)) {
                        Text(a.label, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(a.pkg, color = Gray, fontSize = 11.sp, maxLines = 1)
                    }
                    OrangeSwitch(on, mode != "off") { if (it) picked.add(a.pkg) else picked.remove(a.pkg) }
                }
            }
        }
        PrimaryButton(
            "保存并应用",
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(Dim.Page),
            busy = vm.busy,
        ) {
            vm.saveSettings(mapOf("APP_MODE" to mode, "APP_LIST" to picked.distinct().joinToString(" ")), onBack)
        }
    }
}

// ======================= 日志 =======================

@Composable
fun LogsScreen(vm: AppVm, onBack: () -> Unit) {
    Polling(3000) { vm.loadLog() }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(vm.log) { scroll.scrollTo(scroll.maxValue) }
    Column(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = Dim.Page)) {
        SubHeader("日志", onBack) {
            RoundButton(Glyph.Refresh, Ink, Color.White) { scope.launch { vm.loadLog() } }
        }
        BentoCard(Modifier.fillMaxWidth().weight(1f).padding(bottom = Dim.Page), padding = 12.dp) {
            Box(Modifier.fillMaxSize().verticalScroll(scroll).horizontalScroll(rememberScrollState())) {
                Text(vm.log.ifEmpty { "读取中…" }, color = Ink, fontSize = 11.sp, fontFamily = FontFamily.Monospace, lineHeight = 14.sp)
            }
        }
    }
}
