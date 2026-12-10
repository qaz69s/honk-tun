package dev.honktun.clarity

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

// ======================= 设置 =======================

@Composable
fun SettingsScreen(vm: AppVm, openApps: () -> Unit, openLogs: () -> Unit, openSubs: () -> Unit, openConfigSub: () -> Unit, openEditor: () -> Unit) {
    LaunchedEffect(Unit) {
        vm.refreshStatus()
        vm.loadSubs()
        vm.loadProviders()
    }
    var showDns by remember { mutableStateOf(false) }
    val s = vm.settings
    val rooted = vm.state == RootState.Running || vm.state == RootState.Stopped
    val editable = rooted && s.loaded && !vm.busy

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 20.dp).padding(bottom = 120.dp)) {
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
                    fontSize = 13.sp,
                )
            }
            SpacerH(12.dp)
        }

        // 配置
        BentoCard(Modifier.fillMaxWidth(), padding = 0.dp) {
            val subCount = vm.subEntries.count { "example.com" !in it.url }
            NavRow("订阅管理", if (!vm.subsLoaded) null else if (subCount == 0) "未添加" else "$subCount 个", enabled = rooted, onClick = openSubs)
            InsetDivider()
            NavRow("配置订阅", vm.cfgSubs.getOrNull(vm.cfgActive)?.let { it.name.ifBlank { "已设置" } } ?: "未设置", enabled = rooted, onClick = openConfigSub)
            InsetDivider()
            NavRow("配置编辑器", "config.dae", enabled = rooted, onClick = openEditor)
        }
        SpacerH(12.dp)

        BentoCard(Modifier.fillMaxWidth(), padding = 0.dp) {
            val modeText = when (s.appMode) {
                "blacklist" -> "黑名单 · ${s.appList.size} 个应用"
                "whitelist" -> "白名单 · ${s.appList.size} 个应用"
                else -> "关闭"
            }
            NavRow("分应用代理", modeText, enabled = editable, onClick = openApps)
            InsetDivider()
            SwitchRow("热点共享代理", s["TETHER"] == "1", editable) { vm.saveSettings(mapOf("TETHER" to if (it) "1" else "0")) }
        }
        SpacerH(12.dp)

        BentoCard(Modifier.fillMaxWidth(), padding = 0.dp) {
            SwitchRow("IPv6", s["IPV6"] == "1", editable) { vm.saveSettings(mapOf("IPV6" to if (it) "1" else "0")) }
            InsetDivider()
            SwitchRow("开机自启", vm.autostart, rooted && !vm.busy) { vm.setAutostartFlag(it) }
        }
        SpacerH(12.dp)

        BentoCard(Modifier.fillMaxWidth(), padding = 0.dp) {
            NavRow("DNS", s["DNS"].substringBefore(',').ifEmpty { null }) { showDns = true }
            InsetDivider()
            NavRow("日志", null, onClick = openLogs)
        }
        SpacerH(12.dp)

        // 关于
        Label("关于", Gray)
        SpacerH(8.dp)
        BentoCard(Modifier.fillMaxWidth(), padding = 0.dp) {
            NavRow("honk-tund", vm.version ?: "—", chevron = false) {}
            InsetDivider()
            val installed = when {
                vm.moduleVersion != null -> vm.moduleVersion + (vm.moduleCode?.let { " ($it)" } ?: "")
                vm.state == RootState.NoModule -> "未安装"
                else -> "—"
            }
            NavRow("模块版本", installed, chevron = false) {}
            vm.pendingVersion?.let {
                InsetDivider()
                NavRow("待生效", "$it · 重启后生效", chevron = false) {}
            }
            InsetDivider()
            NavRow("App 内置模块", vm.bundled?.let { "${it.version} (${it.code})" } ?: "无", chevron = false) {}
            InsetDivider()
            NavRow(installLabel(vm), if (vm.moduleOutdated) "有新版本" else null, enabled = vm.canInstall) { vm.installModule() }
            if (vm.rebootPending) {
                InsetDivider()
                NavRow("立即重启手机", null) { vm.reboot() }
            }
        }
        SpacerH(12.dp)

        BentoCard(Modifier.fillMaxWidth(), padding = 0.dp) {
            Row(
                Modifier.fillMaxWidth().clickable(enabled = rooted && !vm.busy) { vm.restartService() }.padding(horizontal = 18.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("重启 honk 服务", Modifier.weight(1f), color = Red, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                if (vm.busy) CircularProgressIndicator(Modifier.size(18.dp), color = Red, strokeWidth = 2.dp)
                else Icon(Glyph.Chevron, null, Modifier.size(20.dp), tint = Gray)
            }
        }
    }

    if (showDns) {
        AlertDialog(
            onDismissRequest = { showDns = false },
            confirmButton = { TextButton({ showDns = false }) { Text("好", color = Orange) } },
            title = { Text("DNS") },
            text = {
                Column {
                    Text("兜底 DNS（settings.conf → DNS）", color = Gray, fontSize = 12.sp)
                    Text(s["DNS"].replace(",", "\n").ifEmpty { "—" }, color = Ink, fontSize = 14.sp)
                    SpacerH(10.dp)
                    Text("分流用的 DNS 规则写在 /data/adb/honk/config.dae 的 dns { } 里。", color = Gray, fontSize = 12.sp)
                    SpacerH(6.dp)
                    Text("API：${s.apiAddress}", color = Gray, fontSize = 12.sp)
                }
            },
            containerColor = Color.White,
        )
    }
}

@Composable
internal fun InsetDivider() = Box(Modifier.padding(horizontal = 18.dp)) { Divider() }

@Composable
internal fun NavRow(title: String, value: String?, enabled: Boolean = true, chevron: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(horizontal = 18.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), color = if (enabled) Ink else Gray, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        if (value != null) Text(value, color = Color(0xFF5E5A53), fontSize = 14.sp, maxLines = 1)
        if (chevron) Icon(Glyph.Chevron, null, Modifier.padding(start = 6.dp).size(20.dp), tint = Gray)
    }
}

@Composable
private fun SwitchRow(title: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), color = if (enabled) Ink else Gray, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        OrangeSwitch(checked, enabled, onChange)
    }
}

@Composable
internal fun SubHeader(title: String, onBack: () -> Unit, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundButton(Glyph.Back, Color.White, Ink, 46.dp, onClick = onBack)
        Text(title, Modifier.weight(1f).padding(start = 14.dp), color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Black)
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
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 110.dp)) {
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
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White).padding(horizontal = 16.dp, vertical = 13.dp),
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
                    Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(20.dp)).background(Color.White)
                        .clickable { if (on) picked.remove(a.pkg) else picked.add(a.pkg) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        if (icon != null) Image(icon, null, Modifier.size(40.dp))
                    }
                    SpacerW(12.dp)
                    Column(Modifier.weight(1f)) {
                        Text(a.label, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(a.pkg, color = Gray, fontSize = 11.sp, maxLines = 1)
                    }
                    OrangeSwitch(on, mode != "off") { if (it) picked.add(a.pkg) else picked.remove(a.pkg) }
                }
            }
        }
        Box(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(20.dp).fillMaxWidth().height(56.dp)
                .clip(RoundedCornerShape(28.dp)).background(if (vm.busy) Gray else Orange)
                .clickable(enabled = !vm.busy) {
                    vm.saveSettings(mapOf("APP_MODE" to mode, "APP_LIST" to picked.distinct().joinToString(" ")), onBack)
                },
            contentAlignment = Alignment.Center,
        ) {
            if (vm.busy) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
            else Text("保存并应用", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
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
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp)) {
        SubHeader("日志", onBack) {
            RoundButton(Glyph.Refresh, Ink, Color.White, 46.dp) { scope.launch { vm.loadLog() } }
        }
        BentoCard(Modifier.fillMaxWidth().weight(1f).padding(bottom = 16.dp), padding = 14.dp) {
            Box(Modifier.fillMaxSize().verticalScroll(scroll).horizontalScroll(rememberScrollState())) {
                Text(vm.log.ifEmpty { "读取中…" }, color = Ink, fontSize = 11.sp, fontFamily = FontFamily.Monospace, lineHeight = 14.sp)
            }
        }
        Spacer(Modifier.height(0.dp))
    }
}
