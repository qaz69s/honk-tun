package dev.honktun.clarity

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.remember
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.util.Locale

/** App look: dark mode and accent color. Colors below are read through it, so a change redraws everything. */
object Look {
    /** 0 跟随系统 · 1 浅色 · 2 深色 */
    var mode by mutableStateOf(0)
    var dark by mutableStateOf(false)
    var accent by mutableStateOf(0)

    fun load(ctx: android.content.Context) {
        val p = ctx.getSharedPreferences("look", 0)
        mode = p.getInt("mode", 0)
        accent = p.getInt("accent", 0)
    }

    fun save(ctx: android.content.Context) {
        ctx.getSharedPreferences("look", 0).edit().putInt("mode", mode).putInt("accent", accent).apply()
    }
    val accents = listOf(
        Color(0xFFFF6B3D), // 橙
        Color(0xFF3B6FF5), // 蓝
        Color(0xFF1E9E6A), // 绿
        Color(0xFF8B5CF6), // 紫
        Color(0xFFE8457A), // 粉
        Color(0xFF14A3B8), // 青
    )
    val accentNames = listOf("橙", "蓝", "绿", "紫", "粉", "青")
}

private fun pick(light: Long, dark: Long) = Color(if (Look.dark) dark else light)

val Cream get() = pick(0xFFF5F1EA, 0xFF131210)
val Card get() = pick(0xFFFFFFFF, 0xFF1F1D1A)
val Orange get() = Look.accents.getOrElse(Look.accent) { Look.accents[0] }
val OrangeSoft get() = Orange.copy(alpha = if (Look.dark) 0.22f else 0.14f)
val Ink get() = pick(0xFF1F1D1A, 0xFFEFEBE4)
/** Text/icon on an [Ink] background. */
val OnInk get() = pick(0xFFFFFFFF, 0xFF1A1917)
/** The floating tab bar. */
val Bar get() = pick(0xFF1F1D1A, 0xFF2A2825)
val Gray get() = pick(0xFF8C877F, 0xFF8F8A82)
val Muted get() = pick(0xFF5E5A53, 0xFFB5B0A8)
val Beige get() = pick(0xFFEDE7DD, 0xFF2B2926)
val Line get() = pick(0xFFEFEAE2, 0xFF2A2825)
val Track get() = pick(0xFFDDD7CE, 0xFF3A3733)
val Blue = Color(0xFF3B6FF5)
val Green get() = pick(0xFF1E9E4A, 0xFF3CC46A)
val GreenSoft get() = pick(0xFFE2F5E8, 0xFF183524)
val Amber get() = pick(0xFFC98400, 0xFFE0A63A)
val Red get() = pick(0xFFD93B30, 0xFFF0605A)
val RedSoft get() = pick(0xFFFBE3E1, 0xFF3A1E1C)

// ---- icons: 24dp stroke glyphs ----

object Glyph {
    private fun icon(name: String, path: String, width: Float = 2f) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(
            pathData = addPathNodes(path),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
        .build()

    val Home = icon("home", "M3 10.5L12 3l9 7.5V20a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z")
    val Globe = icon("globe", "M12 2a10 10 0 1 0 0 20a10 10 0 1 0 0-20z M2 12h20 M12 2a15 15 0 0 1 4 10a15 15 0 0 1-4 10a15 15 0 0 1-4-10a15 15 0 0 1 4-10z")
    val Swap = icon("swap", "M17 3l4 4-4 4 M3 7h18 M7 21l-4-4 4-4 M21 17H3")
    val Gear = icon("gear", "M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8z M12 2v2 M12 20v2 M4.9 4.9l1.4 1.4 M17.7 17.7l1.4 1.4 M2 12h2 M20 12h2 M6.3 17.7l-1.4 1.4 M19.1 4.9l-1.4 1.4")
    val Power = icon("power", "M12 2v10 M18.4 6.6a9 9 0 1 1-12.8 0", 2.6f)
    val Doc = icon("doc", "M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z M14 2v6h6 M16 13H8 M16 17H8")
    val Zap = icon("zap", "M13 2L3 14h9l-1 8 10-12h-9l1-8z")
    val Chevron = icon("chevron", "M9 18l6-6-6-6")
    val Back = icon("back", "M15 18l-6-6 6-6")
    val Close = icon("close", "M18 6L6 18 M6 6l12 12")
    val Refresh = icon("refresh", "M21 12a9 9 0 1 1-3-6.7L21 8 M21 3v5h-5")
    val Copy = icon("copy", "M9 9h11v11H9z M5 15H4a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1h10a1 1 0 0 1 1 1v1")
    val Search = icon("search", "M11 4a7 7 0 1 0 0 14a7 7 0 1 0 0-14z M21 21l-5-5")
}

// ---- sizing tokens: every screen draws from these ----

object Dim {
    /** Horizontal page margin. */
    val Page = 16.dp
    val CardRadius = 20.dp
    val CardPad = 16.dp

    /** Gap between cards. */
    val Gap = 10.dp

    /** List / settings row. */
    val RowH = 54.dp
    val RowPadH = 16.dp
    val IconButton = 40.dp
    val ButtonH = 44.dp
    val Badge = 36.dp

    /** Height the floating nav pill covers at the bottom (pill + its margin + a little air). */
    val NavClear = 96.dp
}

object Type {
    val PageTitle = 22.sp
    val Overline = 12.sp
    val Section = 13.sp
    val CardTitle = 15.sp
    val Body = 13.sp
    val Small = 11.sp
    val Number = 22.sp
}

/** Bottom padding that keeps the last item clear of the floating nav and the gesture bar. */
@Composable
fun navClearance(): Dp = Dim.NavClear + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

// ---- layout pieces ----

@Composable
fun Header(overline: String?, title: String, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (overline != null) Text(overline, color = Gray, fontSize = Type.Overline, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(title, color = Ink, fontSize = Type.PageTitle, fontWeight = FontWeight.Black)
        }
        action?.invoke()
    }
}

@Composable
fun BentoCard(modifier: Modifier = Modifier, color: Color = Card, onClick: (() -> Unit)? = null, padding: Dp = Dim.CardPad, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(Dim.CardRadius))
            .background(color)
            .then(if (onClick != null) Modifier.pressable(onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

/** Small gray card caption ("本次流量"). */
@Composable
fun Label(text: String, color: Color = Gray) = Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)

/** Gray section title above a group of cards ("配置", "关于"). */
@Composable
fun SectionTitle(text: String) = Text(
    text,
    Modifier.padding(start = 4.dp, top = 6.dp, bottom = 8.dp),
    color = Gray,
    fontSize = Type.Section,
    fontWeight = FontWeight.SemiBold,
)

@Composable
fun RoundButton(icon: ImageVector, bg: Color, tint: Color, size: Dp = Dim.IconButton, busy: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.size(size).pressable(enabled = !busy, onClick = onClick).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        if (busy) CircularProgressIndicator(Modifier.size(size * 0.45f), color = tint, strokeWidth = 2.dp)
        else Icon(icon, null, Modifier.size(size * 0.48f), tint = tint)
    }
}

/** Full-width primary button. */
@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, bg: Color = Orange, enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier.fillMaxWidth().height(Dim.ButtonH).clip(RoundedCornerShape(Dim.ButtonH / 2))
            .background(if (enabled) bg else Gray)
            .pressable(enabled = enabled && !busy, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
        else Text(text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

/** Shape of one row inside a card built from several list items: round only the outer corners. */
fun segmentShape(first: Boolean, last: Boolean) = RoundedCornerShape(
    topStart = if (first) Dim.CardRadius else 0.dp,
    topEnd = if (first) Dim.CardRadius else 0.dp,
    bottomStart = if (last) Dim.CardRadius else 0.dp,
    bottomEnd = if (last) Dim.CardRadius else 0.dp,
)

/** Equal-width segmented control: black selected, beige others. */
@Composable
fun Segmented(options: List<String>, selected: Int, enabled: Boolean = true, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(12.dp))
                    .background(animateColorAsState(if (on) Ink else Beige, tween(220), label = "seg").value)
                    .clickable(enabled = enabled) { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = animateColorAsState(if (on) OnInk else Muted, tween(220), label = "segT").value, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
    }
}

@Composable
fun Tag(text: String, bg: Color = Beige, fg: Color = Muted) {
    Text(
        text,
        Modifier.clip(RoundedCornerShape(6.dp)).background(bg).padding(horizontal = 5.dp, vertical = 1.dp),
        color = fg,
        fontSize = 10.sp,
        lineHeight = 14.sp,
        maxLines = 1,
    )
}

@Composable
fun OrangeSwitch(checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Switch(
    checked = checked,
    onCheckedChange = onChange,
    enabled = enabled,
    colors = SwitchDefaults.colors(
        checkedThumbColor = Color.White,
        checkedTrackColor = Orange,
        checkedBorderColor = Orange,
        uncheckedThumbColor = Color.White,
        uncheckedTrackColor = Track,
        uncheckedBorderColor = Track,
    ),
)

@Composable
fun Divider() = Box(Modifier.fillMaxWidth().height(1.dp).background(Line))

/** Orange (selected) or hollow radio dot. */
@Composable
fun RadioDot(on: Boolean) {
    Box(
        Modifier.size(20.dp).clip(CircleShape)
            .then(if (on) Modifier.background(Orange) else Modifier.border(2.dp, Track, CircleShape)),
        contentAlignment = Alignment.Center,
    ) {
        if (on) Box(Modifier.size(7.dp).clip(CircleShape).background(Color.White))
    }
}

@Composable
fun Sparkline(values: List<Long>, modifier: Modifier) {
    Canvas(modifier) {
        val bars = 12
        val data = values.takeLast(bars)
        val max = (data.maxOrNull() ?: 0L).coerceAtLeast(1L).toFloat()
        val gap = 5.dp.toPx()
        val w = (size.width - gap * (bars - 1)) / bars
        for (i in 0 until bars) {
            val v = data.getOrNull(i - (bars - data.size))
            val frac = if (v == null) 0.12f else (0.18f + 0.82f * (v / max)).coerceIn(0.12f, 1f)
            val h = size.height * frac
            drawRoundRect(
                color = if (v == null) Blue.copy(alpha = 0.18f) else Blue,
                topLeft = Offset(i * (w + gap), size.height - h),
                size = Size(w, h),
                cornerRadius = CornerRadius(w / 2, w / 2),
            )
        }
    }
}

// ---- country badge ----

private val countryWords = listOf(
    "HK" to listOf("香港", "港", "Hong Kong", "HongKong"),
    "TW" to listOf("台湾", "台灣", "Taiwan", "台北"),
    "JP" to listOf("日本", "Japan", "东京", "東京", "大阪", "Tokyo", "Osaka"),
    "SG" to listOf("新加坡", "狮城", "Singapore"),
    "US" to listOf("美国", "美國", "United States", "USA", "洛杉矶", "硅谷", "纽约", "西雅图", "圣何塞"),
    "KR" to listOf("韩国", "韓國", "Korea", "首尔"),
    "GB" to listOf("英国", "英國", "United Kingdom", "伦敦", "UK"),
    "DE" to listOf("德国", "Germany", "法兰克福"),
    "FR" to listOf("法国", "France", "巴黎"),
    "NL" to listOf("荷兰", "Netherlands"),
    "CA" to listOf("加拿大", "Canada"),
    "AU" to listOf("澳大利亚", "澳洲", "Australia"),
    "RU" to listOf("俄罗斯", "Russia"),
    "IN" to listOf("印度", "India"),
    "TR" to listOf("土耳其", "Turkey"),
    "MY" to listOf("马来西亚", "Malaysia"),
    "TH" to listOf("泰国", "Thailand"),
    "VN" to listOf("越南", "Vietnam"),
    "PH" to listOf("菲律宾", "Philippines"),
    "AR" to listOf("阿根廷", "Argentina"),
    "BR" to listOf("巴西", "Brazil"),
    "CN" to listOf("中国", "回国", "China"),
)

/** HK, JP… from a flag emoji, a Chinese or English place name, or a standalone 2-letter code in [name]. */
fun countryOf(name: String): String? {
    val cps = name.codePoints().toArray()
    for (i in 0 until cps.size - 1) {
        val a = cps[i] - 0x1F1E6
        val b = cps[i + 1] - 0x1F1E6
        if (a in 0..25 && b in 0..25) {
            val code = "${'A' + a}${'A' + b}"
            return code
        }
    }
    for ((code, words) in countryWords) if (words.any { name.contains(it, ignoreCase = true) && it != "UK" && it != "USA" }) return code
    val token = Regex("(?<![A-Za-z])([A-Z]{2})(?![A-Za-z])").findAll(name).map { it.value }
    val known = countryWords.map { it.first }.toSet() + "UK"
    return token.firstOrNull { it in known }?.let { if (it == "UK") "GB" else it }
}

private fun badgeColors(code: String?): Pair<Color, Color> = when (code) {
    "HK" -> Color(0xFFFCEBB6) to Color(0xFF8A6100)
    "JP" -> Color(0xFFFCE1E6) to Color(0xFFC0264B)
    "SG" -> Color(0xFFE7E0FB) to Color(0xFF5B3CC4)
    "US" -> Color(0xFFDFE9FC) to Color(0xFF2456C9)
    "TW" -> Color(0xFFEAF0CF) to Color(0xFF5E6B12)
    "KR" -> Color(0xFFDDF3F1) to Color(0xFF13786E)
    "GB", "DE", "FR", "NL" -> Color(0xFFE3E8F3) to Color(0xFF34466E)
    null -> Color(0xFFECE8E1) to Color(0xFF6B665E)
    else -> Color(0xFFF3E6D8) to Color(0xFF8A5A2B)
}

@Composable
fun CountryBadge(name: String, size: Dp = Dim.Badge, group: Boolean = false) {
    val code = if (group) null else countryOf(name)
    val (bg0, fg0) = badgeColors(code)
    val bg = if (Look.dark) fg0.copy(alpha = 0.28f) else bg0
    val fg = if (Look.dark) lerp(fg0, Color.White, 0.55f) else fg0
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(bg), contentAlignment = Alignment.Center) {
        Text(
            code ?: if (group) "组" else name.trim().take(1).uppercase(Locale.ROOT).ifEmpty { "·" },
            color = fg,
            fontWeight = FontWeight.Black,
            fontSize = (size.value * 0.34f).sp,
            textAlign = TextAlign.Center,
        )
    }
}

fun latencyColor(ms: Int?): Color = when {
    ms == null -> Gray
    ms < 0 || ms >= TIMEOUT_MS -> Red
    ms < 100 -> Green
    ms < 200 -> Amber
    else -> Red
}

/** A probe slower than this is shown as a timeout: a node that answers in 12 s is unusable anyway. */
const val TIMEOUT_MS = 3000

fun latencyText(ms: Int?): String = when {
    ms == null -> "—"
    ms < 0 || ms >= TIMEOUT_MS -> "超时"
    else -> "${ms}ms"
}

@Composable
fun LatencyLabel(ms: Int?) = Text(latencyText(ms), color = latencyColor(ms), fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)

// ---- formatting ----

/** (number, unit) in binary units, as "1.86" to "GB". */
fun sizeParts(bytes: Long): Pair<String, String> {
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var v = bytes.toDouble().coerceAtLeast(0.0)
    var i = 0
    while (v >= 1024 && i < units.lastIndex) {
        v /= 1024
        i++
    }
    val s = when {
        i == 0 || v >= 100 -> String.format(Locale.US, "%.0f", v)
        v >= 10 -> String.format(Locale.US, "%.1f", v)
        else -> String.format(Locale.US, "%.2f", v)
    }
    return s to units[i]
}

fun sizeText(bytes: Long) = sizeParts(bytes).let { "${it.first} ${it.second}" }

fun rateText(bps: Long) = sizeText(bps) + "/s"

fun weekdayCn(): String = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")[LocalDate.now().dayOfWeek.value - 1]

fun durationCn(ms: Long): String {
    val m = ms / 60_000
    return when {
        m < 1 -> "不到 1 分钟"
        m < 60 -> "${m}分"
        m < 60 * 24 -> "${m / 60}时${m % 60}分"
        else -> "${m / 1440}天${m % 1440 / 60}时"
    }
}

fun agoCn(epochMs: Long?): String {
    if (epochMs == null) return "从未"
    val m = (System.currentTimeMillis() - epochMs) / 60_000
    return when {
        m < 1 -> "刚刚"
        m < 60 -> "$m 分钟前"
        m < 60 * 24 -> "${m / 60} 小时前"
        else -> "${m / 1440} 天前"
    }
}

/** Runs [block] every [intervalMs] while the screen is at least STARTED. */
@Composable
fun Polling(intervalMs: Long, block: suspend () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val current = rememberUpdatedState(block)
    LaunchedEffect(lifecycle, intervalMs) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                current.value()
                delay(intervalMs)
            }
        }
    }
}

@Composable
fun SpacerH(h: Dp) = Spacer(Modifier.height(h))

@Composable
fun SpacerW(w: Dp) = Spacer(Modifier.width(w))


/** Click with a soft press-down scale. */
fun Modifier.pressable(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, spring(dampingRatio = 0.6f, stiffness = 600f), label = "press")
    this.graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = src, indication = LocalIndication.current, enabled = enabled, onClick = onClick)
}
