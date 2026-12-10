package dev.honktun.clarity

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.platform.LocalContext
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
    openEditor: () -> Unit,
    openWifi: () -> Unit,
) {
    LaunchedEffect(Unit) {
        vm.refreshStatus()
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
                            vm.bundled != null -> "未安装模块，可在「关于」一键安装"
                            else -> "未安装模块，请先刷入"
                        }
                        RootState.Unknown -> "正在请求 Root 权限…"
                        else -> "无 Root 权限，请在 Root 管理器授权"
                    },
                    color = Ink,
                    fontSize = Type.Body,
                )
            }
            SpacerH(Dim.Gap)
        }

        SectionTitle("配置")
        ConfigCard(vm, rooted, openEditor)

        SectionTitle("代理范围")
        SettingsCard {
            val modeText = when (s.appMode) {
                "blacklist" -> "黑名单 · ${s.appList.size} 个"
                "whitelist" -> "白名单 · ${s.appList.size} 个"
                else -> "全部走代理"
            }
            NavRow("分应用代理", null, modeText, enabled = editable, onClick = openApps)
            InsetDivider()
            SwitchRow("热点共享代理", "热点设备也走代理", s["TETHER"] == "1", editable) { vm.saveSettings(mapOf("TETHER" to if (it) "1" else "0")) }
            InsetDivider()
            SwitchRow("局域网强制直连", "默认按配置规则走", s["LAN_PROXY"] == "0", editable) { vm.saveSettings(mapOf("LAN_PROXY" to if (it) "0" else "1")) }
            InsetDivider()
            SwitchRow("IPv6", "IPv6 也走代理", s["IPV6"] == "1", editable) { vm.saveSettings(mapOf("IPV6" to if (it) "1" else "0")) }
        }

        SectionTitle("运行")
        SettingsCard {
            SwitchRow("开机自启", null, vm.autostart, rooted && !vm.busy) { vm.setAutostartFlag(it) }
            InsetDivider()
            NavRow("Wi-Fi 自动启停", null, if (s["SMART"] == "1") "开" else "关", enabled = editable, onClick = openWifi)
            InsetDivider()
            NavRow("日志与诊断", null, null, onClick = openLogs)
            InsetDivider()
            NavRow("重启 honk 服务", "会断网几秒", null, enabled = rooted && !vm.busy, danger = true, busy = vm.busy, onClick = { vm.restartService() })
        }

        SectionTitle("外观")
        AppearanceCard()

        SectionTitle("关于")
        SettingsCard {
            NavRow("内核版本", null, vm.version ?: "—", chevron = false) {}
            // Module rows only when there is something to do.
            if (vm.state == RootState.NoModule || vm.moduleOutdated) {
                InsetDivider()
                NavRow(installLabel(vm), null, null, enabled = vm.canInstall) { vm.installModule() }
            }
            if (vm.rebootPending || vm.pendingVersion != null) {
                InsetDivider()
                NavRow("重启手机生效", null, null) { vm.reboot() }
            }
        }
    }
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    BentoCard(Modifier.fillMaxWidth().animateContentSize(tween(260)), padding = 0.dp, content = content)
    SpacerH(Dim.Gap)
}

/** 主题模式 + 主题色，存在本机，立即生效。 */
@Composable
private fun AppearanceCard() {
    val ctx = LocalContext.current
    BentoCard(Modifier.fillMaxWidth()) {
        Label("主题")
        SpacerH(8.dp)
        Segmented(listOf("跟随系统", "浅色", "深色"), Look.mode) { Look.mode = it; Look.save(ctx) }
        SpacerH(14.dp)
        Label("主题色")
        SpacerH(10.dp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Look.accents.forEachIndexed { i, c ->
                val on = Look.accent == i
                val ring by animateDpAsState(if (on) 3.dp else 0.dp, tween(200), label = "ring")
                Box(
                    Modifier.size(38.dp).clip(CircleShape).border(ring, Ink, CircleShape).padding(5.dp).clip(CircleShape).background(c)
                        .pressable { Look.accent = i; Look.save(ctx) },
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.animation.AnimatedVisibility(on, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(Color.White))
                    }
                }
            }
        }
    }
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
            Text(value, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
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
        RoundButton(Glyph.Back, Card, Ink, onClick = onBack)
        Text(title, Modifier.weight(1f).padding(start = 12.dp), color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Black)
        action?.invoke()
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
                        "blacklist" -> "选中的应用不走代理"
                        "whitelist" -> "仅选中的应用走代理"
                        else -> "所有应用都走代理"
                    },
                    color = Gray,
                    fontSize = 12.sp,
                )
                SpacerH(12.dp)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card).padding(horizontal = 14.dp, vertical = 11.dp),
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
                    Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(16.dp)).background(Card)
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
            vm.saveSettings(mapOf("APP_MODE" to mode, "APP_LIST" to picked.distinct().joinToString(" ")), done = onBack)
        }
    }
}

// ======================= 日志 =======================

@Composable
fun LogsScreen(vm: AppVm, onBack: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Polling(3000) {
        when (tab) {
            0 -> vm.loadLog()
            1 -> vm.loadEngineLog()
        }
    }
    LaunchedEffect(tab) { if (tab == 2 && vm.diagText.isEmpty()) vm.runDiag() }
    val text = when (tab) {
        0 -> vm.log
        1 -> vm.engineLog
        else -> vm.diagText
    }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    // logs follow the tail; the diagnostics report reads from the top
    LaunchedEffect(tab, text) { if (tab != 2) scroll.scrollTo(scroll.maxValue) }
    LaunchedEffect(tab) { if (tab == 2) scroll.scrollTo(0) }
    Column(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = Dim.Page)) {
        SubHeader("日志", onBack) {
            RoundButton(Glyph.Copy, Card, Ink) {
                if (text.isNotBlank()) {
                    ctx.getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText(listOf("运行日志", "引擎日志", "诊断")[tab], text))
                    vm.toast = "已复制"
                }
            }
            SpacerW(8.dp)
            RoundButton(Glyph.Refresh, Ink, OnInk, busy = tab == 2 && vm.diagBusy) {
                when (tab) {
                    0 -> scope.launch { vm.loadLog() }
                    1 -> scope.launch { vm.loadEngineLog() }
                    else -> vm.runDiag()
                }
            }
        }
        Segmented(listOf("运行日志", "引擎日志", "诊断"), tab) { tab = it }
        SpacerH(8.dp)
        BentoCard(Modifier.fillMaxWidth().weight(1f).padding(bottom = Dim.Page), padding = 12.dp) {
            Box(Modifier.fillMaxSize().verticalScroll(scroll).horizontalScroll(rememberScrollState())) {
                Text(text.ifEmpty { "读取中…" }, color = Ink, fontSize = 11.sp, fontFamily = FontFamily.Monospace, lineHeight = 14.sp)
            }
        }
    }
}

// ======================= Wi-Fi 自动启停 =======================

@Composable
fun WifiScreen(vm: AppVm, onBack: () -> Unit) {
    LaunchedEffect(Unit) { vm.loadSmart() }
    Polling(5000) { vm.loadSmart() }
    val s = vm.settings
    val on = s["SMART"] == "1"
    val editable = s.loaded && !vm.busy
    var input by rememberSaveable { mutableStateOf("") }
    val modes = listOf("stop_on_match", "start_on_match")
    val cell = listOf("start", "stop", "keep")

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = Dim.Page).padding(bottom = Dim.Page)) {
        SubHeader("Wi-Fi 自动启停", onBack)
        if (!vm.smartSupported) {
            EmptyCard("模块版本太旧，先更新模块")
            return@Column
        }
        SettingsCard {
            SwitchRow("开启", "按连接的网络自动启停", on, editable) { vm.setSmart(it) }
        }

        SectionTitle("列表里的 Wi-Fi")
        Segmented(listOf("停止代理", "才启动代理"), modes.indexOf(s["SMART_MODE"].ifEmpty { "stop_on_match" }).coerceAtLeast(0), editable) {
            vm.saveSettings(mapOf("SMART_MODE" to modes[it]), restart = false)
        }
        SpacerH(Dim.Gap)
        SectionTitle("移动数据时")
        Segmented(listOf("启动", "停止", "不变"), cell.indexOf(s["SMART_ON_CELLULAR"].ifEmpty { "start" }).coerceAtLeast(0), editable) {
            vm.saveSettings(mapOf("SMART_ON_CELLULAR" to cell[it]), restart = false)
        }
        SpacerH(Dim.Gap)

        SectionTitle("Wi-Fi 列表")
        SettingsCard {
            val now = when (vm.smartNet) {
                "wifi" -> vm.smartSsid
                "cellular" -> "移动数据"
                "none" -> "无网络"
                else -> "读取中…"
            }
            val canAdd = vm.smartNet == "wifi" && vm.smartSsid.isNotEmpty() && vm.smartSsid !in vm.smartList
            NavRow("添加当前 Wi-Fi", null, now, enabled = canAdd, chevron = canAdd) { vm.smartAdd(null) }
            vm.smartList.forEach { name ->
                InsetDivider()
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Dim.RowH).padding(start = Dim.RowPadH, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(name, Modifier.weight(1f), color = Ink, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).clickable { vm.smartRemove(name) }, contentAlignment = Alignment.Center) {
                        Icon(Glyph.Close, "删除", Modifier.size(18.dp), tint = Gray)
                    }
                }
            }
            InsetDivider()
            Row(
                Modifier.fillMaxWidth().heightIn(min = Dim.RowH).padding(start = Dim.RowPadH, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (input.isEmpty()) Text("手动输入，支持 前缀* / *后缀", color = Gray, fontSize = 14.sp, maxLines = 1)
                    BasicTextField(input, { input = it }, singleLine = true, textStyle = TextStyle(color = Ink, fontSize = 14.sp), modifier = Modifier.fillMaxWidth())
                }
                Text(
                    "添加",
                    Modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = input.isNotBlank()) { vm.smartAdd(input); input = "" }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    color = if (input.isNotBlank()) Orange else Gray,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
