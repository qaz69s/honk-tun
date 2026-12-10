package dev.honktun.clarity

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlin.concurrent.thread

/** 快捷设置磁贴：一键启停 honk。 */
class HonkTileService : TileService() {
    @Volatile private var busy = false

    override fun onStartListening() {
        super.onStartListening()
        if (!busy) refresh()
    }

    override fun onClick() {
        super.onClick()
        if (busy) return
        val wasOn = qsTile?.state == Tile.STATE_ACTIVE
        busy = true
        show(Tile.STATE_UNAVAILABLE, if (wasOn) "正在停止…" else "正在启动…")
        thread {
            Root.control(if (wasOn) "stop" else "start")
            busy = false
            refresh()
        }
    }

    private fun refresh() = thread {
        when (Root.status().state) {
            RootState.Running -> show(Tile.STATE_ACTIVE, "运行中")
            RootState.Stopped -> show(Tile.STATE_INACTIVE, "已停止")
            RootState.NoModule -> show(Tile.STATE_UNAVAILABLE, "未安装模块")
            else -> show(Tile.STATE_UNAVAILABLE, "无 Root")
        }
    }

    private fun show(state: Int, sub: String) {
        val t = qsTile ?: return
        t.state = state
        t.label = getString(R.string.app_name)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) t.subtitle = sub
        t.updateTile()
    }
}
