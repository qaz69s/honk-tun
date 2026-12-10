package dev.honktun.clarity

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Bottom = 120.dp

// ======================= 首页 =======================

@Composable
fun HomeScreen(vm: AppVm, openLogs: () -> Unit, openSubs: () -> Unit) {
    Polling(1000) { if (vm.state != RootState.NoRoot && vm.state != RootState.NoModule) vm.pollHome() }
    Polling(5000) { vm.refreshStatus() }
    LaunchedEffect(vm.state) { if ((vm.state == RootState.Running || vm.state == RootState.Stopped) && !vm.subsLoaded) vm.loadSubs() }

    val t = vm.traffic
    val overline = buildString {
        append(weekdayCn()).append(" · ")
        val since = t?.since
        append(
            when {
                vm.running && since != null -> "已运行 " + durationCn(System.currentTimeMillis() - since)
                vm.running -> "运行中"
                vm.state == RootState.Stopped -> "未运行"
                vm.state == RootState.NoRoot -> "无 Root 权限"
                vm.state == RootState.NoModule -> if (vm.rebootPending) "重启后生效" else "未安装模块"
                else -> "检测中"
            },
        )
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 20.dp).padding(bottom = Bottom)) {
        Header(overline, "Honk Box") { RoundButton(Glyph.Doc, Ink, Color.White, 48.dp, onClick = openLogs) }

        if (vm.showModuleCard()) {
            ModuleCard(vm)
            SpacerH(12.dp)
        }

        if (vm.subsPlaceholder) {
            BentoCard(Modifier.fillMaxWidth(), color = Orange, onClick = openSubs) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("还没有订阅，点这里添加", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text("config.dae 里还是示例链接", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
                    }
                    Icon(Glyph.Chevron, null, Modifier.size(20.dp), tint = Color.White)
                }
            }
            SpacerH(12.dp)
        }

        Row(Modifier.fillMaxWidth().height(224.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PowerCard(vm, Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BentoCard(Modifier.weight(1f).fillMaxWidth()) {
                    Label("本次流量")
                    Spacer(Modifier.weight(1f))
                    val total = t?.let { if (it.upTotal == null && it.downTotal == null) null else (it.upTotal ?: 0) + (it.downTotal ?: 0) }
                    BigNumber(total?.let { sizeParts(it) } ?: ("—" to ""))
                }
                BentoCard(Modifier.weight(1f).fillMaxWidth()) {
                    Label("连接 · 内存")
                    Spacer(Modifier.weight(1f))
                    val mem = vm.rss?.let { " / " + sizeText(it) } ?: ""
                    BigNumber((vm.connTotal?.toString() ?: "—") to mem, unitSize = 15)
                }
            }
        }
        SpacerH(12.dp)

        BentoCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Label("实时速率")
                    val (v, u) = sizeParts(t?.down ?: 0)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(v, color = Ink, fontSize = 29.sp, fontWeight = FontWeight.Black)
                        Text(" $u/s ↓", color = Gray, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 6.dp))
                    }
                    Text("↑ " + rateText(t?.up ?: 0), color = Gray, fontSize = 14.sp)
                }
                Sparkline(vm.downHistory.toList(), Modifier.width(150.dp).height(68.dp))
            }
        }
        SpacerH(12.dp)

        if (vm.modeSupported) {
            BentoCard(Modifier.fillMaxWidth()) {
                Label("出站模式")
                SpacerH(14.dp)
                val modes = listOf("rule", "global", "direct")
                Segmented(listOf("规则", "全局", "直连"), modes.indexOf(vm.mode), enabled = vm.apiOk) { vm.changeMode(modes[it]) }
            }
            SpacerH(12.dp)
        }

        BentoCard(Modifier.fillMaxWidth()) {
            Label("当前出口")
            SpacerH(12.dp)
            val exit = vm.currentExit()
            if (exit == null || !vm.apiOk) {
                Text(if (vm.apiOk) "还没有选中的节点" else "引擎未运行或 API 不可达", color = Gray, fontSize = 14.sp)
            } else {
                val (path, member, node) = exit
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CountryBadge(node?.name ?: member.name, 58.dp)
                    SpacerW(14.dp)
                    Column(Modifier.weight(1f)) {
                        Text(node?.name ?: member.name, color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(path.joinToString(" › ") + (node?.let { " · " + it.protocol } ?: ""), color = Gray, fontSize = 12.sp, maxLines = 2)
                    }
                    val ms = vm.latencyOf(member)
                    Text(
                        latencyText(ms).replace("ms", " ms"),
                        Modifier.clip(RoundedCornerShape(16.dp)).background(if (ms != null && ms in 0..199) GreenSoft else Beige).padding(horizontal = 14.dp, vertical = 8.dp),
                        color = latencyColor(ms),
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun BigNumber(parts: Pair<String, String>, unitSize: Int = 17) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(parts.first, color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Black, maxLines = 1)
        if (parts.second.isNotEmpty()) {
            Text(" " + parts.second.trim(), color = Gray, fontSize = unitSize.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(bottom = 5.dp))
        }
    }
}

@Composable
private fun PowerCard(vm: AppVm, modifier: Modifier) {
    val (top, big, small) = when (vm.state) {
        RootState.Running -> Triple("TUN · 运行中", "已连接", if (vm.apiOk) "点按断开" else "API 未响应 · 点按断开")
        RootState.Stopped -> Triple("TUN · 已停止", "未连接", "点按连接")
        RootState.NoRoot -> Triple("TUN · 不可用", "无 Root", "授予 Root 后点按重试")
        RootState.NoModule -> Triple("TUN · 不可用", "未安装", if (vm.rebootPending) "模块已安装，重启后生效" else if (vm.bundled != null) "点上方按钮一键安装模块" else "请先刷入 honk_tun 模块")
        RootState.Unknown -> Triple("TUN", "检测中", "正在请求 Root…")
    }
    val active = vm.state == RootState.Running
    BentoCard(modifier, color = if (active) Orange else Ink, onClick = { vm.toggleTun() }) {
        Text(top, color = Color.White.copy(alpha = 0.9f), fontSize = 14.sp, fontWeight = FontWeight.Bold)
        SpacerH(10.dp)
        Box(Modifier.size(78.dp).shadow(10.dp, CircleShape).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
            if (vm.busy) CircularProgressIndicator(Modifier.size(30.dp), color = Orange, strokeWidth = 3.dp)
            else Icon(Glyph.Power, "开关", Modifier.size(36.dp), tint = if (active) Orange else Ink)
        }
        Spacer(Modifier.weight(1f))
        Text(big, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Black, maxLines = 1)
        Text(small, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, maxLines = 2)
    }
}

// ======================= 节点 =======================

@Composable
fun NodesScreen(vm: AppVm) {
    LaunchedEffect(Unit) { vm.loadCatalog() }
    Polling(5000) { vm.loadCatalog() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val groups = vm.groups
    val group = groups.getOrNull(tab.coerceAtMost((groups.size - 1).coerceAtLeast(0)))
    val nodeCount = vm.nodes.values.count { !it.builtin }

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = Bottom)) {
        item {
            Header("$nodeCount 个节点 · " + (vm.lastProbe?.let { agoCn(it) + "测速" } ?: "尚未测速"), "节点") {
                RoundButton(Glyph.Zap, Orange, Color.White, 60.dp, busy = vm.probing) { vm.probe(group) }
            }
        }
        if (groups.isEmpty()) {
            item { EmptyCard(vm.catalogError ?: if (vm.apiOk) "配置里没有策略组" else "正在连接 honk-tund…") }
            return@LazyColumn
        }
        item {
            ChipRow(groups.map { it.name }, groups.indexOf(group)) { tab = it }
            SpacerH(16.dp)
        }
        val members = group?.members.orEmpty()
        itemsIndexed(members, key = { _, m -> group!!.id + m.id }) { i, m ->
            val first = i == 0
            val last = i == members.lastIndex
            val shape = RoundedCornerShape(
                topStart = if (first) 28.dp else 0.dp,
                topEnd = if (first) 28.dp else 0.dp,
                bottomStart = if (last) 28.dp else 0.dp,
                bottomEnd = if (last) 28.dp else 0.dp,
            )
            val node = if (m.isGroup) null else vm.memberNode(m)
            Column(Modifier.fillMaxWidth().clip(shape).background(Color.White).clickable { vm.select(group!!, m) }.padding(horizontal = 18.dp)) {
                Row(Modifier.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    CountryBadge(m.name, 50.dp, group = m.isGroup)
                    SpacerW(14.dp)
                    Column(Modifier.weight(1f)) {
                        Text(m.name, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (m.isGroup) "策略组" else node?.protocol ?: "", color = Gray, fontSize = 13.sp, maxLines = 1)
                    }
                    LatencyLabel(vm.latencyOf(m))
                    SpacerW(14.dp)
                    RadioDot(group!!.selected == m.id)
                }
                if (!last) Divider()
            }
        }
        if (group != null && !group.canSelect) {
            item {
                SpacerH(10.dp)
                Text("「${group.name}」是自动组（${group.policy}），由 honk 自动选择", color = Gray, fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun EmptyCard(text: String) {
    BentoCard(Modifier.fillMaxWidth()) { Text(text, color = Gray, fontSize = 14.sp) }
}

// ======================= 连接 =======================

@Composable
fun ConnsScreen(vm: AppVm) {
    Polling(1000) { vm.pollConns() }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val list = vm.conns.filter {
        when (filter) {
            1 -> !it.direct
            2 -> it.direct
            else -> true
        }
    }
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = Bottom),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Header("${vm.connTotal ?: vm.conns.size} 个活动连接", "连接")
            Segmented(listOf("全部", "代理", "直连"), filter) { filter = it }
            SpacerH(6.dp)
        }
        if (!vm.apiOk) item { EmptyCard("引擎未运行或 API 不可达") }
        else if (list.isEmpty()) item { EmptyCard("暂无连接") }
        items(list, key = { it.id }) { c -> ConnRow(vm, c) }
    }
}

@Composable
private fun ConnRow(vm: AppVm, c: Conn) {
    val pkg = remember(c.uid) { vm.pkgOf(c.uid) }
    val icon = remember(pkg) { pkg?.let { vm.icon(it) } }
    val app = remember(c.uid, c.process) { vm.labelOf(c.uid, c.process) }
    val out = when {
        c.direct -> "直连"
        c.outbound == "block" -> "拦截"
        else -> c.leafId?.let { vm.nodes[it]?.name } ?: c.outbound ?: "代理"
    }
    BentoCard(Modifier.fillMaxWidth(), padding = 16.dp) {
        Row {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(Beige), contentAlignment = Alignment.Center) {
                if (icon != null) Image(icon, null, Modifier.size(36.dp))
                else Text(app.take(1), color = Gray, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
            SpacerW(12.dp)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        if (c.port.isEmpty()) c.host else "${c.host}:${c.port}",
                        Modifier.weight(1f),
                        color = Ink,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    SpacerW(8.dp)
                    Text(rateText(vm.connRates[c.id] ?: 0), color = Ink, fontSize = 13.sp)
                }
                Text("$app · $out · ${if (c.udp) "UDP" else "TCP"}", color = Gray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                SpacerH(6.dp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    c.rule?.let { Tag(shortRule(it)) }
                    if (c.direct) {
                        SpacerW(6.dp)
                        Tag("直连", GreenSoft, Green)
                    }
                    Spacer(Modifier.weight(1f))
                    Box(Modifier.size(28.dp).clip(CircleShape).background(Beige).clickable { vm.closeConn(c.id) }, contentAlignment = Alignment.Center) {
                        Icon(Glyph.Close, "关闭连接", Modifier.size(14.dp), tint = Gray)
                    }
                }
            }
        }
    }
}

/** `domain(geosite:youtube) -> proxy` style expressions trimmed to their first matcher. */
private fun shortRule(expr: String): String {
    val m = Regex("\\(([^()]{1,40})\\)").find(expr)?.groupValues?.get(1)
    return (m ?: expr).take(32)
}
