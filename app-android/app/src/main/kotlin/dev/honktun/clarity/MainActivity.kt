package dev.honktun.clarity

import android.graphics.Color as AColor
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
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
        val light = SystemBarStyle.light(AColor.TRANSPARENT, AColor.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = light, navigationBarStyle = light)
        setContent { ClarityApp() }
    }
}

enum class Tab(val icon: ImageVector, val label: String) {
    Home(Glyph.Home, "首页"),
    Nodes(Glyph.Globe, "节点"),
    Conns(Glyph.Swap, "连接"),
    Settings(Glyph.Gear, "设置"),
}

enum class Sub { None, Logs, Apps, Subs, Editor, ConfigSub, Dns }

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

    MaterialTheme(colorScheme = lightColorScheme(primary = Orange, background = Cream, surface = Color.White, onSurface = Ink)) {
        // The cream background also fills the status-bar strip; statusBarsPadding consumes that inset for every
        // screen below, so scrolled content is laid out (and clipped) under the clock instead of behind it.
        Box(Modifier.fillMaxSize().background(Cream).statusBarsPadding()) {
            when (sub) {
                Sub.Logs -> LogsScreen(vm) { sub = Sub.None }
                Sub.Apps -> AppsScreen(vm) { sub = Sub.None }
                Sub.Subs -> SubsScreen(vm) { sub = Sub.None }
                Sub.Editor -> EditorScreen(vm) { sub = Sub.None }
                Sub.ConfigSub -> ConfigSubScreen(vm) { sub = Sub.None }
                Sub.Dns -> DnsScreen(vm) { sub = Sub.None }
                Sub.None -> {
                    when (tab) {
                        Tab.Home -> HomeScreen(vm, openLogs = { sub = Sub.Logs }, openSubs = { sub = Sub.Subs })
                        Tab.Nodes -> NodesScreen(vm)
                        Tab.Conns -> ConnsScreen(vm)
                        Tab.Settings -> SettingsScreen(
                            vm,
                            openApps = { sub = Sub.Apps },
                            openLogs = { sub = Sub.Logs },
                            openSubs = { sub = Sub.Subs },
                            openConfigSub = { sub = Sub.ConfigSub },
                            openEditor = { sub = Sub.Editor },
                            openDns = { sub = Sub.Dns },
                        )
                    }
                    BottomBar(tab, Modifier.align(Alignment.BottomCenter)) { tab = it }
                }
            }
            ModuleInstallHost(vm)
        }
    }
}

/** Black floating pill; the active tab is an orange capsule. */
@Composable
private fun BottomBar(current: Tab, modifier: Modifier, onSelect: (Tab) -> Unit) {
    Row(
        modifier.navigationBarsPadding().padding(bottom = 12.dp)
            .clip(RoundedCornerShape(30.dp)).background(Ink).padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tab.entries.forEach { t ->
            val on = t == current
            Box(
                Modifier.width(60.dp).height(46.dp).clip(RoundedCornerShape(23.dp))
                    .background(if (on) Orange else Color.Transparent)
                    .clickable { onSelect(t) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(t.icon, t.label, Modifier.size(22.dp), tint = if (on) Color.White else Color(0xFF9A958C))
            }
        }
    }
}
