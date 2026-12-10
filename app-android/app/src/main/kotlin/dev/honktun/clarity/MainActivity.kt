package dev.honktun.clarity

import android.graphics.Color as AColor
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Look.load(this)
        setContent {
            val sysDark = isSystemInDarkTheme()
            val dark = when (Look.mode) { 1 -> false; 2 -> true; else -> sysDark }
            SideEffect { Look.dark = dark }
            LaunchedEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(AColor.TRANSPARENT)
                else SystemBarStyle.light(AColor.TRANSPARENT, AColor.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            ClarityApp()
        }
    }
}

enum class Tab(val icon: ImageVector, val label: String) {
    Home(Glyph.Home, "首页"),
    Nodes(Glyph.Globe, "节点"),
    Conns(Glyph.Swap, "连接"),
    Settings(Glyph.Gear, "设置"),
}

enum class Sub { None, Logs, Apps, Editor, Wifi }

@Composable
fun ClarityApp(vm: AppVm = viewModel()) {
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    var sub by rememberSaveable { mutableStateOf(Sub.None) }
    val ctx = LocalContext.current

    LaunchedEffect(Unit) {
        vm.refreshStatus()
        vm.autoPullIfDue()
    }
    LaunchedEffect(vm.toast) {
        vm.toast?.let {
            Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show()
            vm.toast = null
        }
    }
    BackHandler(enabled = sub != Sub.None) { sub = Sub.None }
    BackHandler(enabled = sub == Sub.None && tab != Tab.Home) { tab = Tab.Home }

    val scheme = if (Look.dark) darkColorScheme(primary = Orange, background = Cream, surface = Card, onSurface = Ink, onBackground = Ink)
    else lightColorScheme(primary = Orange, background = Cream, surface = Card, onSurface = Ink)
    MaterialTheme(colorScheme = scheme) {
        // The cream background also fills the status-bar strip; statusBarsPadding consumes that inset for every
        // screen below, so scrolled content is laid out (and clipped) under the clock instead of behind it.
        Box(Modifier.fillMaxSize().background(Cream).statusBarsPadding()) {
            // 子页面从右侧滑入；标签页之间淡入并按方向轻微平移
            AnimatedContent(
                sub,
                transitionSpec = {
                    val ease = tween<IntOffset>(320, easing = FastOutSlowInEasing)
                    if (targetState != Sub.None) {
                        (slideInHorizontally(ease) { it / 3 } + fadeIn(tween(220))) togetherWith fadeOut(tween(160))
                    } else {
                        fadeIn(tween(220)) togetherWith (slideOutHorizontally(ease) { it / 3 } + fadeOut(tween(200)))
                    }
                },
                label = "sub",
            ) { s ->
                Box(Modifier.fillMaxSize().background(Cream)) {
                    when (s) {
                        Sub.Logs -> LogsScreen(vm) { sub = Sub.None }
                        Sub.Apps -> AppsScreen(vm) { sub = Sub.None }
                        Sub.Editor -> EditorScreen(vm) { sub = Sub.None }
                        Sub.Wifi -> WifiScreen(vm) { sub = Sub.None }
                        Sub.None -> {
                            AnimatedContent(
                                tab,
                                transitionSpec = {
                                    val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                                    (slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { dir * it / 8 } + fadeIn(tween(240))) togetherWith
                                        (slideOutHorizontally(tween(280, easing = FastOutSlowInEasing)) { -dir * it / 8 } + fadeOut(tween(180)))
                                },
                                label = "tab",
                            ) { t ->
                                Box(Modifier.fillMaxSize().background(Cream)) {
                                    when (t) {
                                        Tab.Home -> HomeScreen(vm, openLogs = { sub = Sub.Logs }, openConfig = { tab = Tab.Settings })
                                        Tab.Nodes -> NodesScreen(vm)
                                        Tab.Conns -> ConnsScreen(vm)
                                        Tab.Settings -> SettingsScreen(
                                            vm,
                                            openApps = { sub = Sub.Apps },
                                            openLogs = { sub = Sub.Logs },
                                            openEditor = { sub = Sub.Editor },
                                            openWifi = { sub = Sub.Wifi },
                                        )
                                    }
                                }
                            }
                            BottomBar(tab, Modifier.align(Alignment.BottomCenter)) { tab = it }
                        }
                    }
                }
            }
            ModuleInstallHost(vm)
        }
    }
}

/** Floating pill; the active tab is an accent capsule that slides between tabs. */
@Composable
private fun BottomBar(current: Tab, modifier: Modifier, onSelect: (Tab) -> Unit) {
    val itemW = 60.dp
    val gap = 6.dp
    val x by animateDpAsState((itemW + gap) * current.ordinal, spring(dampingRatio = 0.75f, stiffness = 500f), label = "tabX")
    Box(
        modifier.navigationBarsPadding().padding(bottom = 12.dp)
            .clip(RoundedCornerShape(30.dp)).background(Bar).padding(6.dp),
    ) {
        Box(Modifier.offset(x = x).width(itemW).height(46.dp).clip(RoundedCornerShape(23.dp)).background(Orange))
        Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
            Tab.entries.forEach { t ->
                val on = t == current
                val tint by animateColorAsState(if (on) Color.White else Color(0xFF9A958C), tween(220), label = "tabTint")
                Box(
                    Modifier.width(itemW).height(46.dp).clip(RoundedCornerShape(23.dp))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSelect(t) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(t.icon, t.label, Modifier.size(22.dp), tint = tint)
                }
            }
        }
    }
}
