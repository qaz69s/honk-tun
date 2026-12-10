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

    // Wi-Fi auto start/stop
    var smartSupported by mutableStateOf(true)
    var smartSsid by mutableStateOf("")
    var smartNet by mutableStateOf("")
    var smartList by mutableStateOf<List<String>>(emptyList())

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
    var engineLog by mutableStateOf("")
    var diagText by mutableStateOf("")
    var diagBusy by mutableStateOf(false)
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
        syncConfigIfPending(s)
    }

    private var syncedSha: String? = null

    /**
     * Cold case: honk runs, but config.dae is not what it took last (written while the app was closed, by an older
     * app, or before a module update). Pushes it once per file version: hot import, else a restart that re-imports.
     */
    private fun syncConfigIfPending(s: Status) {
        if (s.state != RootState.Running || !s.configPending || cfgBusy || installing) return
        if (syncedSha == s.configSha) return
        syncedSha = s.configSha
        cfgBusy = true
        viewModelScope.launch(Dispatchers.IO) {
            val r = ConfigPull.pushToEngine()
            val shown = ConfigPull.Result(r.ok, (if (r.ok) "配置已同步：" else "配置同步失败：") + r.message, r.issues)
            cfgStore.record(shown)
            syncCfg()
            afterConfigChange(shown)
        }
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
    fun saveSettings(changes: Map<String, String>, restart: Boolean = true, done: (() -> Unit)? = null) {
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
            } else if (running && restart) {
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

    fun loadSmart() {
        viewModelScope.launch(Dispatchers.IO) {
            val out = Root.smartStatus()
            if (out.text.contains("NOSMART")) { smartSupported = false; return@launch }
            smartSupported = true
            val head = out.text.substringBefore("---LIST---")
            fun v(k: String) = head.lines().firstOrNull { it.startsWith("$k=") }?.substringAfter('=')?.trim() ?: ""
            smartSsid = v("ssid")
            smartNet = v("net")
            smartList = out.text.substringAfter("---LIST---", "").lines().map { it.trim() }.filter { it.isNotEmpty() }
        }
    }

    /** SMART on/off needs no restart: only the watcher starts or stops. */
    fun setSmart(on: Boolean) {
        saveSettings(mapOf("SMART" to if (on) "1" else "0"), restart = false) {
            viewModelScope.launch(Dispatchers.IO) {
                Root.smart(if (on) "ensure" else "kill")
                refreshStatus()
            }
        }
    }

    fun smartAdd(name: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            val out = Root.smart("ssid add" + (name?.trim()?.takeIf { it.isNotEmpty() }?.let { " " + Root.q(it) } ?: ""))
            if (out.code != 0) toast = out.text.trim().ifEmpty { "添加失败" }
            loadSmart()
        }
    }

    fun smartRemove(name: String) {
        viewModelScope.launch(Dispatchers.IO) {
            Root.smart("ssid remove " + Root.q(name))
            loadSmart()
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
        log = DiagText.redact(Root.log()).ifBlank { "（日志为空）" }
    }

    suspend fun loadEngineLog() = withContext(Dispatchers.IO) {
        engineLog = DiagText.redact(Root.engineLog()).ifBlank { "（日志为空）" }
    }

    /** Runs the root diagnostics; [diagText] fills in as sections finish. */
    fun runDiag() {
        if (diagBusy) return
        diagBusy = true
        diagText = "诊断中…"
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val ver = runCatching {
                val info = pm.getPackageInfo(app.packageName, 0)
                "${info.versionName} (${info.longVersionCode})"
            }.getOrDefault("?")
            diagText = try {
                Diagnose.collect(api, settings, ver) { diagText = "$it\n诊断中…" }
            } catch (e: Exception) {
                diagText.removeSuffix("诊断中…") + "\n诊断中断：" + (e.message ?: e.javaClass.simpleName)
            }
            diagBusy = false
        }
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

    // ---- config: one URL → source file → 覆写 → config.dae ----

    private val cfgStore = ConfigSubStore(app)

    var subsLoaded by mutableStateOf(false)
    var subsPlaceholder by mutableStateOf(false)
    var cfgBusy by mutableStateOf(false)

    var cfgUrl by mutableStateOf(cfgStore.url)
    var cfgInterval by mutableStateOf(cfgStore.interval)
    var cfgStatusTime by mutableStateOf(cfgStore.statusTime)
    var cfgStatusOk by mutableStateOf(cfgStore.statusOk)
    var cfgStatusMsg by mutableStateOf(cfgStore.statusMsg)
    var cfgChanges by mutableStateOf(cfgStore.overrideChanges)
    var cfgWarnings by mutableStateOf(cfgStore.overrideWarnings)
    private var autoChecked = false

    /** Whether the config still only has the template's example subscription (Home shows a setup card). */
    suspend fun loadSubs() = withContext(Dispatchers.IO) {
        val text = ConfigFile.readSource() ?: return@withContext
        subsPlaceholder = DaeSubs.find(text)?.placeholderOnly == true
        subsLoaded = true
    }

    /** The user's own config file (config.source.dae, or config.dae before the first 0.3 save). */
    suspend fun readSource(): String? = withContext(Dispatchers.IO) { ConfigFile.readSource() }

    suspend fun hasBackup(): Boolean = withContext(Dispatchers.IO) { ConfigFile.hasBackup() }

    /** Validation without saving, of the file the source turns into; lines point back into the source. */
    suspend fun validate(source: String): ValidationResult = withContext(Dispatchers.IO) {
        val o = ConfigOverride.apply(source)
        if (running) {
            try {
                return@withContext ConfigPull.mapIssues(api.validateConfig(o.text), o)
            } catch (e: Exception) {
                if (e is HttpError && e.code == 401) return@withContext ValidationResult(false, listOf(ConfigIssue("error", null, "API 鉴权失败（SECRET 不匹配）")))
            }
        }
        val err = basicConfigCheck(source)
        ValidationResult(err == null, listOfNotNull(err?.let { ConfigIssue("error", null, it) }, ConfigIssue("info", null, "引擎未运行，只做了基本检查")))
    }

    /** Saves [source] as the user's file, regenerates config.dae, validates, restarts; [done] runs on the main thread. */
    fun applyConfig(source: String, done: (ConfigPull.Result) -> Unit = {}) {
        if (cfgBusy) return
        cfgBusy = true
        viewModelScope.launch(Dispatchers.IO) {
            val r = ConfigPull.applyConfig(source)
            cfgStore.record(r)
            syncCfg()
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

    /** Puts the previous source back (and regenerates config.dae from it). */
    fun restoreBackup(done: (ConfigPull.Result) -> Unit = {}) {
        if (cfgBusy) return
        cfgBusy = true
        viewModelScope.launch(Dispatchers.IO) {
            val bak = ConfigFile.readBackup()
            val r = if (bak == null) ConfigPull.Result(false, "没有备份") else ConfigPull.applyConfig(bak)
            val shown = if (r.ok) ConfigPull.Result(true, "已恢复备份并重启", r.issues, r.override) else r
            cfgStore.record(shown)
            syncCfg()
            afterConfigChange(shown)
            withContext(Dispatchers.Main) { done(shown) }
        }
    }

    private fun syncCfg() {
        cfgUrl = cfgStore.url
        cfgInterval = cfgStore.interval
        cfgStatusTime = cfgStore.statusTime
        cfgStatusOk = cfgStore.statusOk
        cfgStatusMsg = cfgStore.statusMsg
        cfgChanges = cfgStore.overrideChanges
        cfgWarnings = cfgStore.overrideWarnings
    }

    private fun mirrorCfg() {
        viewModelScope.launch(Dispatchers.IO) {
            if (state == RootState.Running || state == RootState.Stopped) cfgStore.mirror()
        }
    }

    fun changeCfgUrl(url: String) {
        cfgStore.url = url
        if (url.isBlank()) ConfigPull.schedule(getApplication<Application>(), 0)
        else if (cfgStore.interval > 0) ConfigPull.schedule(getApplication<Application>(), cfgStore.interval)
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
        if (h <= 0 || cfgStore.url.isBlank()) return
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
