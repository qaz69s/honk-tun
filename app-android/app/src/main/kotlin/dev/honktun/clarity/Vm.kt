package dev.honktun.clarity

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

class AppEntry(val pkg: String, val label: String, val system: Boolean)

class AppVm(app: Application) : AndroidViewModel(app) {
    private val api = Api()
    private val pm: PackageManager = app.packageManager

    var state by mutableStateOf(RootState.Unknown)
    var settings by mutableStateOf(Settings(""))
    var autostart by mutableStateOf(true)
    var moduleVersion by mutableStateOf<String?>(null)
    var moduleCode by mutableStateOf<Int?>(null)
    var pendingVersion by mutableStateOf<String?>(null)
    var pendingCode by mutableStateOf<Int?>(null)
    var busy by mutableStateOf(false)
    var toast by mutableStateOf<String?>(null)

    var apiOk by mutableStateOf(false)
    var traffic by mutableStateOf<Traffic?>(null)
    val downHistory = mutableStateListOf<Long>()
    var rss by mutableStateOf<Long?>(null)
    var connTotal by mutableStateOf<Int?>(null)
    var mode by mutableStateOf<String?>(null)
    var modeSupported by mutableStateOf(true)
    var version by mutableStateOf<String?>(null)

    var groups by mutableStateOf<List<GroupInfo>>(emptyList())
    var nodes by mutableStateOf<Map<String, NodeInfo>>(emptyMap())
    val probes = mutableStateMapOf<String, Int>()
    var lastProbe by mutableStateOf<Long?>(null)
    var probing by mutableStateOf(false)
    var catalogError by mutableStateOf<String?>(null)

    var conns by mutableStateOf<List<Conn>>(emptyList())
    var connRates by mutableStateOf<Map<String, Long>>(emptyMap())
    private var prevBytes: Map<String, Pair<Long, Long>> = emptyMap()

    var providers by mutableStateOf<List<ProviderInfo>>(emptyList())
    var updatingSubs by mutableStateOf(false)

    var log by mutableStateOf("")
    var apps by mutableStateOf<List<AppEntry>>(emptyList())

    private var modeTick = 0

    val running get() = state == RootState.Running

    // ---- root ----

    suspend fun refreshStatus() = withContext(Dispatchers.IO) {
        val s = Root.status()
        state = s.state
        if (s.state != RootState.NoRoot) {
            if (s.settings.loaded) settings = s.settings
            autostart = s.autostart
            moduleVersion = s.moduleVersion
            moduleCode = s.moduleCode
            pendingVersion = s.pendingVersion
            pendingCode = s.pendingCode
        }
        api.base = settings.apiAddress
        api.secret = settings["SECRET"]
    }

    fun toggleTun() {
        if (busy) return
        when (state) {
            RootState.Running, RootState.Stopped -> {}
            else -> {
                viewModelScope.launch { refreshStatus() }
                return
            }
        }
        busy = true
        viewModelScope.launch(Dispatchers.IO) {
            val wasRunning = running
            val out = Root.control(if (wasRunning) "stop" else "start")
            refreshStatus()
            if (out.code != 0 && out.code != 1) toast = "执行失败：" + out.text.takeLast(120)
            if (!wasRunning && !running) toast = "启动失败，请查看日志"
            if (wasRunning) {
                apiOk = false
                traffic = null
                downHistory.clear()
            }
            busy = false
        }
    }

    /** Writes [changes] to settings.conf and restarts honk when it runs. */
    fun saveSettings(changes: Map<String, String>, done: (() -> Unit)? = null) {
        if (busy) return
        busy = true
        viewModelScope.launch(Dispatchers.IO) {
            refreshStatus()
            if (!settings.loaded) {
                toast = "读不到 settings.conf"
                busy = false
                return@launch
            }
            val out = Root.writeSettings(settings.with(changes))
            if (out.code != 0) {
                toast = "保存失败：" + out.text.takeLast(120)
            } else if (running) {
                toast = "已保存，正在重启…"
                Root.control("restart")
                toast = "已保存并重启"
            } else {
                toast = "已保存"
            }
            refreshStatus()
            busy = false
            if (out.code == 0) done?.let { withContext(Dispatchers.Main) { it() } }
        }
    }

    fun setAutostartFlag(on: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val out = Root.setAutostart(on)
            if (out.code != 0) toast = "设置失败"
            refreshStatus()
        }
    }

    fun restartService() {
        if (busy) return
        busy = true
        viewModelScope.launch(Dispatchers.IO) {
            Root.control("restart")
            refreshStatus()
            toast = if (running) "已重启" else "重启失败，请查看日志"
            busy = false
        }
    }

    // ---- bundled module: one-tap install / update ----

    var bundled by mutableStateOf<ModuleInstaller.Bundled?>(null)
    var installSheet by mutableStateOf(false)
    var installing by mutableStateOf(false)
    var installLog by mutableStateOf("")

    /** null while running, then whether the last install succeeded. */
    var installOk by mutableStateOf<Boolean?>(null)
    var rebootPrompt by mutableStateOf(false)

    init {
        viewModelScope.launch(Dispatchers.IO) { bundled = ModuleInstaller.bundled(getApplication()) }
    }

    /** Installed (or staged) module is older than the bundled one, or missing. */
    val moduleOutdated: Boolean
        get() {
            val b = bundled ?: return false
            if ((pendingCode ?: -1) >= b.code) return false
            return state == RootState.NoModule || (moduleCode ?: 0) < b.code
        }

    /** A module was installed and is waiting for a reboot. */
    val rebootPending get() = pendingCode != null

    val canInstall get() = bundled != null && (state == RootState.NoModule || state == RootState.Running || state == RootState.Stopped) && !installing

    fun installModule() {
        if (installing || bundled == null) return
        installing = true
        installOk = null
        installLog = ""
        installSheet = true
        viewModelScope.launch(Dispatchers.IO) {
            val lines = StringBuilder()
            val out = ModuleInstaller.install(getApplication()) { line ->
                lines.append(line).append('\n')
                installLog = lines.toString()
            }
            if (out.code != 0) {
                if (out.text.isNotBlank() && out.text !in lines) lines.append(out.text).append('\n')
                lines.append(
                    when (out.code) {
                        -1 -> "! 无法获取 Root：${out.text}"
                        -2 -> "! 安装超时"
                        else -> "! 安装失败（退出码 ${out.code}）"
                    },
                )
                installLog = lines.toString()
            }
            refreshStatus()
            installOk = out.code == 0
            installing = false
            if (out.code == 0) rebootPrompt = true
        }
    }

    fun closeInstall() {
        if (installing) return
        installSheet = false
        rebootPrompt = false
    }

    fun reboot() {
        viewModelScope.launch(Dispatchers.IO) {
            val out = ModuleInstaller.reboot()
            if (out.code != 0) toast = "重启失败：" + out.text.takeLast(80)
        }
    }

    suspend fun loadLog() = withContext(Dispatchers.IO) {
        log = Root.log().ifBlank { "（日志为空）" }
    }

    // ---- API ----

    suspend fun pollHome() = withContext(Dispatchers.IO) {
        try {
            val t = api.traffic()
            traffic = t
            apiOk = true
            downHistory.add(t.down ?: 0)
            while (downHistory.size > 24) downHistory.removeAt(0)
            rss = runCatching { api.rss() }.getOrNull()
            connTotal = runCatching { api.connCount() }.getOrNull()
            if (modeTick++ % 5 == 0) {
                try {
                    mode = api.mode()
                    modeSupported = true
                } catch (e: HttpError) {
                    if (e.code == 404) modeSupported = false
                }
                if (version == null) version = runCatching { api.version() }.getOrNull()
                if (groups.isEmpty() || modeTick % 10 == 1) loadCatalogInner()
            }
        } catch (e: Exception) {
            apiOk = false
        }
    }

    fun changeMode(m: String) {
        val old = mode
        mode = m
        viewModelScope.launch(Dispatchers.IO) {
            try {
                api.setMode(m)
            } catch (e: Exception) {
                mode = old
                toast = "切换失败：" + (e.message ?: "")
            }
        }
    }

    suspend fun loadCatalog() = withContext(Dispatchers.IO) { loadCatalogInner() }

    private fun loadCatalogInner() {
        try {
            nodes = api.nodes()
            groups = api.groups()
            apiOk = true
            catalogError = null
        } catch (e: Exception) {
            catalogError = if (e is HttpError && e.code == 401) "API 鉴权失败（SECRET 不匹配）" else "无法连接 honk-tund API"
        }
    }

    fun select(group: GroupInfo, member: Member) {
        if (!group.canSelect) {
            toast = "这个组不支持手动选择"
            return
        }
        groups = groups.map { if (it.id == group.id) it.copy(selected = member.id) else it }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                api.select(group.id, member.id)
            } catch (e: Exception) {
                toast = "切换失败：" + (e.message ?: "")
            }
            loadCatalogInner()
        }
    }

    fun probe(group: GroupInfo?) {
        if (group == null || probing) return
        probing = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                probes.putAll(api.probeGroup(group))
                lastProbe = System.currentTimeMillis()
                loadCatalogInner()
            } catch (e: Exception) {
                toast = "测速失败：" + (e.message ?: "")
            }
            probing = false
        }
    }

    /** Speed-tests every group; a member already measured through an earlier group is not probed again. */
    fun probeAll() {
        if (probing) return
        val list = groups
        if (list.isEmpty()) return
        probing = true
        viewModelScope.launch(Dispatchers.IO) {
            val done = HashSet<String>()
            var failed: String? = null
            for (g in list) {
                val todo = g.members.filter { it.id !in done }
                if (todo.isEmpty()) continue
                try {
                    val r = api.probeGroup(g, if (todo.size == g.members.size) null else todo)
                    probes.putAll(r)
                    done.addAll(todo.map { it.id })
                } catch (e: Exception) {
                    if (failed == null) failed = e.message ?: ""
                }
            }
            if (done.isNotEmpty()) lastProbe = System.currentTimeMillis()
            if (failed != null) toast = if (done.isEmpty()) "测速失败：$failed" else "部分策略组测速失败：$failed"
            loadCatalogInner()
            probing = false
        }
    }

    /** Latency shown for [m]: this session's probe, then honk's group health, then the node's own health. */
    fun latencyOf(m: Member): Int? = probes[m.id] ?: m.latency ?: nodes[m.id]?.latency

    fun memberNode(m: Member): NodeInfo? = nodes[m.id] ?: nodes.values.firstOrNull { it.name == m.name }

    /** The first group's selection followed down to a node: (path of group names, leaf member, leaf node). */
    fun currentExit(): Triple<List<String>, Member, NodeInfo?>? {
        var g = groups.firstOrNull() ?: return null
        val path = mutableListOf<String>()
        val seen = HashSet<String>()
        while (seen.add(g.id)) {
            path += g.name
            val m = g.members.firstOrNull { it.id == g.selected } ?: return null
            if (m.isGroup) {
                g = groups.firstOrNull { it.id == m.id || it.name == m.name } ?: return Triple(path, m, null)
            } else {
                val leaf = g.leaf?.let { nodes[it] } ?: memberNode(m)
                return Triple(path, m, leaf)
            }
        }
        return null
    }

    suspend fun pollConns() = withContext(Dispatchers.IO) {
        try {
            val snap = api.connections()
            val now = System.currentTimeMillis()
            val rates = HashMap<String, Long>()
            val next = HashMap<String, Pair<Long, Long>>()
            for (c in snap.list) {
                val total = c.up + c.down
                next[c.id] = total to now
                prevBytes[c.id]?.let { (b, t) ->
                    val dt = (now - t).coerceAtLeast(1)
                    rates[c.id] = ((total - b).coerceAtLeast(0) * 1000 / dt)
                }
            }
            prevBytes = next
            connRates = rates
            conns = snap.list
            connTotal = snap.total
            apiOk = true
            if (nodes.isEmpty()) loadCatalogInner()
        } catch (e: Exception) {
            apiOk = false
        }
    }

    fun closeConn(id: String) {
        conns = conns.filterNot { it.id == id }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                api.closeConnection(id)
            } catch (e: Exception) {
                toast = if (e is HttpError && e.code == 409) "这个连接不能关闭" else "关闭失败"
            }
        }
    }

    suspend fun loadProviders() = withContext(Dispatchers.IO) {
        runCatching { api.providers() }.onSuccess { providers = it }
        if (version == null) version = runCatching { api.version() }.getOrNull()
    }

    fun updateSubscriptions() {
        if (updatingSubs) return
        updatingSubs = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val subs = api.providers().filter { it.kind == "subscription" }
                if (subs.isEmpty()) {
                    toast = "config.dae 里没有订阅"
                } else {
                    val errors = subs.mapNotNull { p -> runCatching { api.refreshProvider(p.id) }.getOrElse { it.message }?.let { "${p.name}: $it" } }
                    toast = if (errors.isEmpty()) "订阅已更新" else "部分失败：" + errors.first()
                }
                providers = api.providers()
                loadCatalogInner()
            } catch (e: Exception) {
                toast = "更新失败：无法连接 API"
            }
            updatingSubs = false
        }
    }

    // ---- config.dae: subscriptions, editor, 配置订阅 ----

    private val cfgStore = ConfigSubStore(app)

    var subEntries by mutableStateOf<List<SubEntry>>(emptyList())
    var subsLoaded by mutableStateOf(false)
    var subsPlaceholder by mutableStateOf(false)
    var cfgBusy by mutableStateOf(false)

    var cfgSubs by mutableStateOf(cfgStore.list)
    var cfgActive by mutableStateOf(cfgStore.active)
    var cfgInterval by mutableStateOf(cfgStore.interval)
    var cfgLastTime by mutableStateOf(cfgStore.lastTime)
    var cfgLastResult by mutableStateOf(cfgStore.lastResult)
    var cfgLastOk by mutableStateOf(cfgStore.lastOk)
    private var autoChecked = false

    suspend fun loadSubs() = withContext(Dispatchers.IO) {
        val text = ConfigFile.read() ?: return@withContext
        val block = DaeSubs.find(text)
        subEntries = block?.entries ?: emptyList()
        subsPlaceholder = block?.placeholderOnly == true
        subsLoaded = true
    }

    suspend fun readConfig(path: String = ConfigFile.PATH): String? = withContext(Dispatchers.IO) { ConfigFile.read(path) }

    suspend fun hasBackup(): Boolean = withContext(Dispatchers.IO) { ConfigFile.hasBackup() }

    /** Validation without saving: API when the engine runs, else the offline check. */
    suspend fun validate(text: String): ValidationResult = withContext(Dispatchers.IO) {
        if (running) {
            try {
                return@withContext api.validateConfig(text)
            } catch (e: Exception) {
                if (e is HttpError && e.code == 401) return@withContext ValidationResult(false, listOf(ConfigIssue("error", null, "API 鉴权失败（SECRET 不匹配）")))
            }
        }
        val err = basicConfigCheck(text)
        ValidationResult(err == null, listOfNotNull(err?.let { ConfigIssue("error", null, it) }, ConfigIssue("info", null, "引擎未运行，只做了基本检查")))
    }

    /** Validates, backs up, writes config.dae and restarts honk; [done] gets the outcome on the main thread. */
    fun applyConfig(text: String, done: (ConfigPull.Result) -> Unit = {}) {
        if (cfgBusy) return
        cfgBusy = true
        viewModelScope.launch(Dispatchers.IO) {
            val r = ConfigPull.applyConfig(text)
            afterConfigChange(r)
            withContext(Dispatchers.Main) { done(r) }
        }
    }

    private suspend fun afterConfigChange(r: ConfigPull.Result) {
        toast = r.message.lineSequence().first()
        refreshStatus()
        loadSubs()
        apiOk = false
        groups = emptyList()
        nodes = emptyMap()
        cfgBusy = false
    }

    /** Rewrites only the subscription block. */
    fun saveSubs(entries: List<SubEntry>, done: (ConfigPull.Result) -> Unit = {}) {
        if (cfgBusy) return
        cfgBusy = true
        viewModelScope.launch(Dispatchers.IO) {
            val text = ConfigFile.read()
            val r = if (text == null) ConfigPull.Result(false, "读不到 config.dae") else ConfigPull.applyConfig(DaeSubs.replace(text, entries))
            afterConfigChange(r)
            withContext(Dispatchers.Main) { done(r) }
        }
    }

    fun restoreBackup(done: (ConfigPull.Result) -> Unit = {}) {
        if (cfgBusy) return
        cfgBusy = true
        viewModelScope.launch(Dispatchers.IO) {
            val out = ConfigFile.restoreBackup()
            val r = if (out.code != 0) {
                ConfigPull.Result(false, "恢复失败：" + out.text.takeLast(80))
            } else {
                Root.control("restart")
                if (Root.status().state == RootState.Running) ConfigPull.Result(true, "已恢复备份并重启") else ConfigPull.Result(false, "已恢复备份，但 honk 没能启动")
            }
            afterConfigChange(r)
            withContext(Dispatchers.Main) { done(r) }
        }
    }

    private fun syncCfg() {
        cfgSubs = cfgStore.list
        cfgActive = cfgStore.active
        cfgInterval = cfgStore.interval
        cfgLastTime = cfgStore.lastTime
        cfgLastResult = cfgStore.lastResult
        cfgLastOk = cfgStore.lastOk
    }

    private fun mirrorCfg() {
        viewModelScope.launch(Dispatchers.IO) {
            if (state == RootState.Running || state == RootState.Stopped) cfgStore.mirror()
        }
    }

    fun setCfgSubs(list: List<ConfigSub>, active: Int) {
        cfgStore.list = list
        cfgStore.active = active.coerceIn(0, (list.size - 1).coerceAtLeast(0))
        syncCfg()
        mirrorCfg()
    }

    fun changeCfgInterval(hours: Int) {
        cfgStore.interval = hours
        ConfigPull.schedule(getApplication<Application>(), hours)
        syncCfg()
        mirrorCfg()
    }

    fun pullConfig(force: Boolean = true) {
        if (cfgBusy) return
        cfgBusy = true
        viewModelScope.launch(Dispatchers.IO) {
            val r = ConfigPull.pull(cfgStore, force)
            syncCfg()
            afterConfigChange(r)
        }
    }

    /** On app open: catch up when the periodic pull has fallen an hour behind (WorkManager may be deferred by the system). */
    fun autoPullIfDue() {
        if (autoChecked) return
        autoChecked = true
        val h = cfgStore.interval
        if (h <= 0 || cfgStore.current() == null) return
        ConfigPull.schedule(getApplication<Application>(), h)
        if (System.currentTimeMillis() - cfgStore.lastTime > (h + 1) * 3_600_000L) pullConfig(force = false)
    }

    // ---- installed apps ----

    suspend fun loadApps() = withContext(Dispatchers.IO) {
        if (apps.isNotEmpty()) return@withContext
        val me = getApplication<Application>().packageName
        apps = pm.getInstalledApplications(0)
            .filter { it.packageName != me }
            .map { AppEntry(it.packageName, it.loadLabel(pm).toString(), it.flags and ApplicationInfo.FLAG_SYSTEM != 0) }
            .sortedWith(compareBy({ it.system }, { it.label.lowercase() }))
    }

    private val icons = ConcurrentHashMap<String, ImageBitmap>()
    private val labels = ConcurrentHashMap<Long, String>()

    fun icon(pkg: String): ImageBitmap? = icons[pkg] ?: runCatching {
        val d = pm.getApplicationIcon(pkg)
        val size = 96
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, size, size)
        d.draw(Canvas(bmp))
        bmp.asImageBitmap().also { icons[pkg] = it }
    }.getOrNull()

    /** The package that owns Android [uid] (any user), or null for system uids. */
    fun pkgOf(uid: Long?): String? {
        if (uid == null) return null
        val appId = (uid % 100000).toInt()
        return pm.getPackagesForUid(appId)?.firstOrNull() ?: pm.getPackagesForUid(uid.toInt())?.firstOrNull()
    }

    fun labelOf(uid: Long?, process: String?): String {
        if (uid == null) return process ?: "未知应用"
        labels[uid]?.let { return it }
        val pkg = pkgOf(uid)
        val label = pkg?.let { runCatching { pm.getApplicationInfo(it, 0).loadLabel(pm).toString() }.getOrNull() }
            ?: process ?: if (uid % 100000 == 0L) "系统" else "uid $uid"
        labels[uid] = label
        return label
    }
}
