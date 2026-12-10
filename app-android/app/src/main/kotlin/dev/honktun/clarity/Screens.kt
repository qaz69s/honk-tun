package dev.honktun.clarity

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ======================= 首页 =======================

@Composable
fun HomeScreen(vm: AppVm, openLogs: () -> Unit, openConfig: () -> Unit) {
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
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Dim.Page).padding(bottom = navClearance()),
        verticalArrangement = Arrangement.spacedBy(Dim.Gap),
    ) {
        Header(overline, "Honk Box") { RoundButton(Glyph.Doc, Ink, OnInk, onClick = openLogs) }

        if (vm.showModuleCard()) ModuleCard(vm)

        if (vm.subsPlaceholder && vm.cfgUrl.isBlank()) {
            BentoCard(Modifier.fillMaxWidth(), color = Orange, onClick = openConfig) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("还没有配置", color = Color.White, fontSize = Type.CardTitle, fontWeight = FontWeight.Bold)
                        Text("点这里填配置链接", color = Color.White.copy(alpha = 0.85f), fontSize = Type.Small)
                    }
                    Icon(Glyph.Chevron, null, Modifier.size(18.dp), tint = Color.White)
                }
            }
        }

        // TUN switch + two stat cards: one row, all three the same height and visual weight.
        Row(Modifier.fillMaxWidth().height(156.dp), horizontalArrangement = Arrangement.spacedBy(Dim.Gap)) {
            PowerCard(vm, Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Dim.Gap)) {
                BentoCard(Modifier.weight(1f).fillMaxWidth(), padding = 14.dp) {
                    Label("本次流量")
                    Spacer(Modifier.weight(1f))
                    val total = t?.let { if (it.upTotal == null && it.downTotal == null) null else (it.upTotal ?: 0) + (it.downTotal ?: 0) }
                    BigNumber(total?.let { sizeParts(it) } ?: ("—" to ""))
                }
                BentoCard(Modifier.weight(1f).fillMaxWidth(), padding = 14.dp) {
                    Label("连接 · 内存")
                    Spacer(Modifier.weight(1f))
                    val mem = vm.rss?.let { " / " + sizeText(it) } ?: ""
                    BigNumber((vm.connTotal?.toString() ?: "—") to mem)
                }
            }
        }

        BentoCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Label("实时速率")
                    SpacerH(4.dp)
                    val (v, u) = sizeParts(t?.down ?: 0)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(v, color = Ink, fontSize = Type.Number, fontWeight = FontWeight.Black, maxLines = 1)
                        Text(" $u/s ↓", color = Gray, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 4.dp))
                    }
                    Text("↑ " + rateText(t?.up ?: 0), color = Gray, fontSize = 12.sp)
                }
                Sparkline(vm.downHistory.toList(), Modifier.width(128.dp).height(48.dp))
            }
        }

        if (vm.modeSupported) {
            BentoCard(Modifier.fillMaxWidth()) {
                Label("出站模式")
                SpacerH(10.dp)
                val modes = listOf("rule", "global", "direct")
                Segmented(listOf("规则", "全局", "直连"), modes.indexOf(vm.mode), enabled = vm.apiOk) { vm.changeMode(modes[it]) }
            }
        }

        BentoCard(Modifier.fillMaxWidth()) {
            Label("当前出口")
            SpacerH(10.dp)
            val exit = vm.currentExit()
            if (exit == null || !vm.apiOk) {
                Text(if (vm.apiOk) "还没有选中的节点" else "引擎未运行或 API 不可达", color = Gray, fontSize = Type.Body)
            } else {
                val (path, member, node) = exit
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CountryBadge(node?.name ?: member.name, 40.dp)
                    SpacerW(12.dp)
                    Column(Modifier.weight(1f)) {
                        Text(node?.name ?: member.name, color = Ink, fontSize = Type.CardTitle, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(path.joinToString(" › ") + (node?.let { " · " + it.protocol } ?: ""), color = Gray, fontSize = Type.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    SpacerW(8.dp)
                    LatencyPill(vm.latencyOf(member))
                }
            }
        }
    }
}

@Composable
private fun LatencyPill(ms: Int?) {
    Text(
        latencyText(ms),
        Modifier.clip(RoundedCornerShape(10.dp)).background(if (ms != null && ms in 0..199) GreenSoft else Beige).padding(horizontal = 10.dp, vertical = 5.dp),
        color = latencyColor(ms),
        fontWeight = FontWeight.Bold,
        fontSize = 12.sp,
        maxLines = 1,
    )
}

@Composable
private fun BigNumber(parts: Pair<String, String>) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(parts.first, color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Black, maxLines = 1)
        if (parts.second.isNotEmpty()) {
            Text(" " + parts.second.trim(), color = Gray, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(bottom = 3.dp))
        }
    }
}

@Composable
private fun PowerCard(vm: AppVm, modifier: Modifier) {
    val (top, big, small) = when (vm.state) {
        RootState.Running -> Triple("TUN", "已连接", if (vm.apiOk) "" else "API 未响应")
        RootState.Stopped -> Triple("TUN", "未连接", "")
        RootState.NoRoot -> Triple("TUN", "无 Root", "授权后点按重试")
        RootState.NoModule -> Triple("TUN", "未安装", if (vm.rebootPending) "重启手机生效" else if (vm.bundled != null) "点上方安装" else "请先刷入模块")
        RootState.Unknown -> Triple("TUN", "检测中", "")
    }
    val active = vm.state == RootState.Running
    BentoCard(modifier, color = animateColorAsState(if (active) Orange else Bar, tween(300), label = "power").value, onClick = { vm.toggleTun() }, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(top, Modifier.weight(1f), color = Color.White.copy(alpha = 0.9f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        SpacerH(10.dp)
        Box(Modifier.size(48.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
            if (vm.busy) CircularProgressIndicator(Modifier.size(20.dp), color = Orange, strokeWidth = 2.dp)
            else Icon(Glyph.Power, "开关", Modifier.size(22.dp), tint = if (active) Orange else Color(0xFF1F1D1A))
        }
        Spacer(Modifier.weight(1f))
        Text(big, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black, maxLines = 1)
        if (small.isNotEmpty()) Text(small, color = Color.White.copy(alpha = 0.85f), fontSize = Type.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ======================= 节点 =======================

/** Plain-language name of a honk group policy. */
fun policyCn(policy: String): String = when (policy.lowercase()) {
    "selector", "select" -> "手动选择"
    "urltest", "url-test", "url_test" -> "自动选最快"
    "fallback" -> "故障转移"
    "loadbalance", "load_balance", "roundrobin" -> "负载均衡"
    "score" -> "自动选最稳"
    else -> policy
}

@Composable
fun NodesScreen(vm: AppVm) {
    LaunchedEffect(Unit) { vm.loadCatalog() }
    Polling(5000) { vm.loadCatalog() }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val groups = vm.groups
    val nodeCount = vm.nodes.values.count { !it.builtin }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Dim.Page, end = Dim.Page, bottom = navClearance())) {
        item(key = "header") {
            Header("$nodeCount 节点 · ${groups.size} 组" + (vm.lastProbe?.let { " · " + agoCn(it) + "测速" } ?: ""), "节点") {
                RoundButton(Glyph.Zap, Orange, Color.White, busy = vm.probing) { vm.probeAll() }
            }
        }
        if (groups.isEmpty()) {
            item { EmptyCard(vm.catalogError ?: if (vm.apiOk) "配置里没有策略组" else "正在连接 honk-tund…") }
            return@LazyColumn
        }
        groups.forEachIndexed { gi, g ->
            val expanded = open == g.id
            item(key = "g:" + g.id) {
                GroupRow(vm, g, expanded, Modifier.animateItem().padding(top = if (gi == 0) 0.dp else Dim.Gap)) { open = if (expanded) null else g.id }
            }
            if (expanded) {
                if (!g.canSelect) {
                    item(key = "n:" + g.id) {
                        Text(
                            "自动选择，不可手动切换",
                            Modifier.fillMaxWidth().background(Card).padding(horizontal = Dim.RowPadH, vertical = 6.dp),
                            color = Gray,
                            fontSize = Type.Small,
                        )
                    }
                }
                // The node in use goes first; the rest keep the config's order.
                val ordered = g.members.sortedByDescending { it.id == g.selected }
                itemsIndexed(ordered, key = { _, m -> "m:" + g.id + ":" + m.id }) { i, m ->
                    Box(Modifier.animateItem()) { MemberRow(vm, g, m, last = i == ordered.lastIndex) }
                }
                if (g.members.isEmpty()) {
                    item(key = "e:" + g.id) {
                        Text(
                            "这个组没有成员",
                            Modifier.fillMaxWidth().clip(segmentShape(false, true)).background(Card).padding(Dim.RowPadH),
                            color = Gray,
                            fontSize = Type.Body,
                        )
                    }
                }
            }
        }
    }
}

/** One policy group: name, policy, what it uses now and how fast; tap to show its members. */
@Composable
private fun GroupRow(vm: AppVm, g: GroupInfo, expanded: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    val sel = g.members.firstOrNull { it.id == g.selected }
    val leafName = g.leaf?.let { vm.nodes[it]?.name }
    val current = when {
        sel == null -> "未选择"
        sel.isGroup && leafName != null && leafName != sel.name -> "${sel.name} › $leafName"
        else -> sel.name
    }
    Column(modifier.fillMaxWidth().clip(segmentShape(true, !expanded)).background(Card)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClick = onToggle).padding(horizontal = Dim.RowPadH, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CountryBadge(leafName ?: sel?.name ?: g.name, Dim.Badge, group = sel == null || (sel.isGroup && leafName == null))
            SpacerW(12.dp)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(g.name, color = Ink, fontSize = Type.CardTitle, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    SpacerW(6.dp)
                    Tag(policyCn(g.policy))
                    SpacerW(4.dp)
                    Text("${g.members.size}", color = Gray, fontSize = Type.Small)
                }
                Text(current, color = Gray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            SpacerW(8.dp)
            LatencyLabel(sel?.let { vm.latencyOf(it) })
            SpacerW(6.dp)
            Icon(Glyph.Chevron, if (expanded) "收起" else "展开", Modifier.size(18.dp).rotate(if (expanded) 90f else 0f), tint = Gray)
        }
        if (expanded) Box(Modifier.padding(horizontal = Dim.RowPadH)) { Divider() }
    }
}

@Composable
private fun MemberRow(vm: AppVm, g: GroupInfo, m: Member, last: Boolean) {
    val node = if (m.isGroup) null else vm.memberNode(m)
    val on = g.selected == m.id
    Column(Modifier.fillMaxWidth().clip(segmentShape(false, last)).background(Card).background(if (on) Orange.copy(alpha = 0.07f) else Color.Transparent)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(enabled = g.canSelect) { vm.select(g, m) }
                .padding(start = Dim.RowPadH + 8.dp, end = Dim.RowPadH, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CountryBadge(m.name, 30.dp, group = m.isGroup)
            SpacerW(10.dp)
            Column(Modifier.weight(1f)) {
                Text(m.name, color = Ink, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (m.isGroup) Tag("策略组") else node?.protocol?.takeIf { it.isNotBlank() }?.let { Text(it, color = Gray, fontSize = Type.Small, maxLines = 1) }
            }
            SpacerW(8.dp)
            LatencyLabel(vm.latencyOf(m))
            SpacerW(10.dp)
            RadioDot(on)
        }
        if (!last) Box(Modifier.padding(start = Dim.RowPadH + 48.dp, end = Dim.RowPadH)) { Divider() }
        else SpacerH(4.dp)
    }
}

@Composable
fun EmptyCard(text: String) {
    BentoCard(Modifier.fillMaxWidth()) { Text(text, color = Gray, fontSize = Type.Body) }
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
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Dim.Page, end = Dim.Page, bottom = navClearance())) {
        item(key = "header") {
            Header("${vm.connTotal ?: vm.conns.size} 个活动连接", "连接")
            Segmented(listOf("全部", "代理", "直连"), filter) { filter = it }
            SpacerH(Dim.Gap)
        }
        if (!vm.apiOk) item { EmptyCard("引擎未运行或 API 不可达") }
        else if (list.isEmpty()) item { EmptyCard("暂无连接") }
        itemsIndexed(list, key = { _, c -> c.id }) { i, c -> ConnRow(vm, c, first = i == 0, last = i == list.lastIndex) }
    }
}

/** One connection, one row: icon · host:port over "app · rule · exit · TCP" · speed · close. */
@Composable
private fun ConnRow(vm: AppVm, c: Conn, first: Boolean, last: Boolean) {
    val pkg = remember(c.uid) { vm.pkgOf(c.uid) }
    val icon = remember(pkg) { pkg?.let { vm.icon(it) } }
    val app = remember(c.uid, c.process) { vm.labelOf(c.uid, c.process) }
    val blocked = c.outbound == "block"
    val out = when {
        c.direct -> null
        blocked -> null
        else -> c.leafId?.let { vm.nodes[it]?.name } ?: c.outbound ?: "代理"
    }
    val sub = listOfNotNull(app, c.rule?.let { shortRule(it) }, out, if (c.udp) "UDP" else "TCP").joinToString(" · ")
    Column(Modifier.fillMaxWidth().clip(segmentShape(first, last)).background(Card)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(Beige), contentAlignment = Alignment.Center) {
                if (icon != null) Image(icon, null, Modifier.size(28.dp))
                else Text(app.take(1), color = Gray, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            SpacerW(10.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    if (c.port.isEmpty()) c.host else "${c.host}:${c.port}",
                    color = Ink,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (c.direct) {
                        Tag("直连", GreenSoft, Green)
                        SpacerW(4.dp)
                    } else if (blocked) {
                        Tag("拦截", RedSoft, Red)
                        SpacerW(4.dp)
                    }
                    Text(sub, color = Gray, fontSize = Type.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            SpacerW(6.dp)
            Text(rateText(vm.connRates[c.id] ?: 0), color = Ink, fontSize = 12.sp, maxLines = 1)
            Box(Modifier.size(32.dp).clip(CircleShape).clickable { vm.closeConn(c.id) }, contentAlignment = Alignment.Center) {
                Icon(Glyph.Close, "关闭连接", Modifier.size(14.dp), tint = Gray)
            }
        }
        if (!last) Box(Modifier.padding(start = 56.dp, end = 14.dp)) { Divider() }
    }
}

/** `domain(geosite:youtube) -> proxy` style expressions trimmed to their first matcher. */
private fun shortRule(expr: String): String {
    val m = Regex("\\(([^()]{1,40})\\)").find(expr)?.groupValues?.get(1)
    return (m ?: expr).take(28)
}
