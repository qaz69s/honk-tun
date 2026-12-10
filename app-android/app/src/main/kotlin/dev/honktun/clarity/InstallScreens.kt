package dev.honktun.clarity

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Label of the install button: 一键安装模块 / 更新模块 / 重新安装模块. */
fun installLabel(vm: AppVm): String = when {
    vm.state == RootState.NoModule && !vm.rebootPending -> "一键安装模块"
    vm.moduleOutdated -> "更新模块"
    else -> "重新安装模块"
}

private fun AppVm.pendingIsCurrent(): Boolean {
    val b = bundled ?: return false
    return rebootPending && (pendingCode ?: 0) >= b.code
}

/** Whether [ModuleCard] draws anything. */
fun AppVm.showModuleCard(): Boolean = pendingIsCurrent() || moduleOutdated || (state == RootState.NoModule && bundled == null)

/** Home card: shown when the module is missing / older than the bundled one, or waits for a reboot. */
@Composable
fun ModuleCard(vm: AppVm) {
    val b = vm.bundled
    val pendingOk = vm.pendingIsCurrent()
    when {
        pendingOk -> BentoCard(Modifier.fillMaxWidth(), color = Ink) {
            Text("模块 ${vm.pendingVersion ?: ""} 已安装", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text("需要重启手机生效", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
            SpacerH(12.dp)
            PillButton("立即重启", Orange) { vm.reboot() }
        }
        vm.moduleOutdated -> BentoCard(Modifier.fillMaxWidth(), color = Ink) {
            val missing = vm.state == RootState.NoModule
            Text(if (missing) "没有找到 honk_tun 模块" else "模块有新版本", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(
                if (missing) "App 内置了模块 ${b!!.version}，一键刷入，不用再去 Magisk / KernelSU 里手动选文件"
                else "已安装 ${vm.moduleVersion ?: "?"} · 内置 ${b!!.version}，更新会保留你的配置",
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 12.sp,
            )
            SpacerH(12.dp)
            PillButton(installLabel(vm), Orange, enabled = vm.canInstall, busy = vm.installing) { vm.installModule() }
        }
        vm.state == RootState.NoModule && b == null -> BentoCard(Modifier.fillMaxWidth(), color = OrangeSoft) {
            Text("没有找到 honk_tun 模块，请先在 Magisk / KernelSU 里刷入", color = Ink, fontSize = 13.sp)
        }
    }
}

@Composable
fun PillButton(text: String, bg: Color, enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(23.dp)).background(if (enabled) bg else Gray)
            .clickable(enabled = enabled && !busy, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
        else Text(text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

/** The install sheet (progress + output log) and the reboot dialog; lives at the app root. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModuleInstallHost(vm: AppVm) {
    if (vm.installSheet) {
        val installing = rememberUpdatedState(vm.installing)
        val sheet = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden || !installing.value },
        )
        ModalBottomSheet(onDismissRequest = { vm.closeInstall() }, sheetState = sheet, containerColor = Cream) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
                val title = when (vm.installOk) {
                    null -> "正在安装模块…"
                    true -> "安装完成"
                    false -> "安装失败"
                }
                Text(title, color = if (vm.installOk == false) Red else Ink, fontSize = 20.sp, fontWeight = FontWeight.Black)
                Text("内置模块 ${vm.bundled?.version ?: "?"}", color = Gray, fontSize = 12.sp)
                SpacerH(12.dp)
                if (vm.installing) {
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = Orange, trackColor = Beige)
                    SpacerH(12.dp)
                }
                val scroll = rememberScrollState()
                LaunchedEffect(vm.installLog) { scroll.animateScrollTo(scroll.maxValue) }
                BentoCard(Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 340.dp), padding = 14.dp) {
                    Box(Modifier.fillMaxWidth().verticalScroll(scroll).horizontalScroll(rememberScrollState())) {
                        Text(vm.installLog.ifEmpty { "等待 Root 授权…" }, color = Ink, fontSize = 11.sp, fontFamily = FontFamily.Monospace, lineHeight = 14.sp)
                    }
                }
                SpacerH(14.dp)
                when (vm.installOk) {
                    null -> {}
                    true -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f)) { PillButton("稍后", Gray) { vm.closeInstall() } }
                        Box(Modifier.weight(1f)) { PillButton("立即重启", Orange) { vm.reboot() } }
                    }
                    false -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f)) { PillButton("关闭", Ink) { vm.closeInstall() } }
                        Box(Modifier.weight(1f)) { PillButton("重试", Orange, enabled = vm.canInstall) { vm.installModule() } }
                    }
                }
            }
        }
    }
    if (vm.rebootPrompt) {
        AlertDialog(
            onDismissRequest = { vm.rebootPrompt = false },
            title = { Text("安装完成", fontSize = 18.sp, fontWeight = FontWeight.Bold) },
            text = { Text("安装完成，需要重启手机生效", color = Ink, fontSize = 14.sp) },
            confirmButton = { TextButton({ vm.rebootPrompt = false; vm.reboot() }) { Text("立即重启", color = Orange, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton({ vm.closeInstall() }) { Text("稍后", color = Gray) } },
            containerColor = Color.White,
        )
    }
}
