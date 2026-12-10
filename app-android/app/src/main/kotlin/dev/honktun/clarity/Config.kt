package dev.honktun.clarity

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Config files on disk, read and written through `su` as base64 so every byte survives the shell. Blocking.
 * [SOURCE] is the user's file exactly as pulled / imported / edited; [PATH] (config.dae, what honk-tund runs)
 * is generated from it by [ConfigOverride].
 */
object ConfigFile {
    const val PATH = "${Root.DIR}/config.dae"
    const val BAK = "$PATH.bak"
    const val SOURCE = "${Root.DIR}/config.source.dae"
    const val SOURCE_BAK = "$SOURCE.bak"
    const val SUB_CONF = "${Root.DIR}/config_sub.conf"

    /** Whole file, or null when missing or unreadable. */
    fun read(path: String = PATH): String? {
        val out = Root.sh("if [ -f '$path' ]; then echo HONK_OK; base64 '$path'; else echo HONK_MISSING; fi", 30)
        if (out.code != 0 || !out.text.startsWith("HONK_OK")) return null
        val b64 = out.text.removePrefix("HONK_OK")
        return runCatching { String(Base64.getMimeDecoder().decode(b64), Charsets.UTF_8) }.getOrNull()
    }

    /** The user's file; before the first save under 0.3 (migration) that is the current config.dae. */
    fun readSource(): String? = read(SOURCE) ?: read(PATH)

    /** The previous source: config.source.dae.bak, else (older installs) config.dae.bak. */
    fun readBackup(): String? = read(SOURCE_BAK) ?: read(BAK)

    fun hasBackup(): Boolean = Root.sh("[ -f '$SOURCE_BAK' ] || [ -f '$BAK' ] && echo YES", 15).text.contains("YES")

    /** Atomically replaces [path] with [text]; with [backup], the old file is copied to `.bak` first. */
    fun write(text: String, path: String = PATH, backup: Boolean = true): Root.Out {
        val b64 = Base64.getMimeEncoder(76, "\n".toByteArray()).encodeToString(text.toByteArray(Charsets.UTF_8))
        val bak = if (backup) "[ -f '$path' ] && cp -p '$path' '$path.bak'\n" else ""
        return Root.sh(
            "mkdir -p '${Root.DIR}'\n" + bak +
                "base64 -d > '$path.tmp' <<'HONK_B64'\n$b64\nHONK_B64\n" +
                "[ -s '$path.tmp' ] || [ ${text.length} -eq 0 ] || { echo '写入失败'; exit 3; }\n" +
                "chmod 600 '$path.tmp' && mv -f '$path.tmp' '$path'",
            60,
        )
    }
}

// ---- subscription { } block ----

data class SubEntry(val name: String, val url: String)

/** Where the `subscription { }` block sits in a config, and what it holds. */
class SubBlock(val start: Int, val end: Int, val entries: List<SubEntry>) {
    val placeholderOnly get() = entries.isNotEmpty() && entries.all { "example.com" in it.url }
}

object DaeSubs {
    private val entryRe = Regex("""^\s*(?:([A-Za-z0-9_.\-]+)\s*:\s*)?(['"])(.*?)\2""")

    /** Finds the top-level `subscription { ... }` block: [start, end) covers the keyword line through the closing brace. */
    fun find(text: String): SubBlock? {
        var i = 0
        var depth = 0
        val n = text.length
        var lineStart = 0
        while (i < n) {
            val c = text[i]
            when {
                c == '#' -> { while (i < n && text[i] != '\n') i++; continue }
                c == '\'' || c == '"' -> { i++; while (i < n && text[i] != c && text[i] != '\n') i++ }
                c == '\n' -> lineStart = i + 1
                c == '{' -> depth++
                c == '}' -> depth = (depth - 1).coerceAtLeast(0)
                depth == 0 && text.startsWith("subscription", i) && (i == 0 || !text[i - 1].isLetterOrDigit() && text[i - 1] != '_') -> {
                    var j = i + "subscription".length
                    while (j < n && (text[j] == ' ' || text[j] == '\t')) j++
                    if (j < n && text[j] == '{') {
                        val close = closing(text, j) ?: return null
                        val body = text.substring(j + 1, close)
                        return SubBlock(lineStart, close + 1, parseBody(body))
                    }
                }
            }
            i++
        }
        return null
    }

    private fun closing(text: String, open: Int): Int? {
        var depth = 0
        var i = open
        while (i < text.length) {
            val c = text[i]
            when (c) {
                '#' -> { while (i < text.length && text[i] != '\n') i++; continue }
                '\'', '"' -> { i++; while (i < text.length && text[i] != c && text[i] != '\n') i++ }
                '{' -> depth++
                '}' -> { depth--; if (depth == 0) return i }
            }
            i++
        }
        return null
    }

    private fun parseBody(body: String): List<SubEntry> = body.lines().mapNotNull { line ->
        val t = line.trim()
        if (t.isEmpty() || t.startsWith("#")) return@mapNotNull null
        val m = entryRe.find(t) ?: return@mapNotNull null
        SubEntry(m.groupValues[1], m.groupValues[3])
    }

    fun entries(text: String): List<SubEntry> = find(text)?.entries ?: emptyList()
}

// ---- validation through the native API ----

data class ConfigIssue(val level: String, val line: Int?, val message: String)

class ValidationResult(val valid: Boolean, val issues: List<ConfigIssue>)

/** `POST /api/v1/config/validate`: full mode laid over the accepted main file first, syntax mode when that is refused. */
fun Api.validateConfig(text: String): ValidationResult {
    fun body(mode: String, path: String?) = JSONObject()
        .put("mode", mode)
        .put("sources", JSONArray().put(JSONObject().put("id", "candidate").put("content", text).apply { if (path != null) put("path", path) }))
        .toString()
    val raw = try {
        val main = runCatching {
            val srcs = obj("/api/v1/config").optJSONArray("sources") ?: JSONArray()
            (0 until srcs.length()).map { srcs.getJSONObject(it) }.firstOrNull { it.optString("kind") == "main" }?.str("path")
        }.getOrNull() ?: "config.dae"
        call("POST", "/api/v1/config/validate", body("full", main), 20000)
    } catch (e: HttpError) {
        if (e.code == 401) throw e
        call("POST", "/api/v1/config/validate", body("syntax", null), 20000)
    }
    val j = JSONObject(raw)
    val diags = j.optJSONArray("diagnostics") ?: JSONArray()
    val issues = (0 until diags.length()).map { i ->
        val d = diags.getJSONObject(i)
        val line = d.num("line")?.toInt() ?: d.optJSONObject("span").num("start_line")?.toInt()
        ConfigIssue(d.optString("level", "error"), line, d.optString("message", d.optString("code")))
    }
    return ValidationResult(j.optBoolean("valid", issues.none { it.level == "error" }), issues)
}

// ---- applying config.dae to the running engine (see ConfigApply) ----

class ImportResult(val next: ConfigApply.Next, val message: String, val issues: List<ConfigIssue> = emptyList())

private fun diagIssues(details: JSONObject?): Pair<List<ConfigApply.Diag>, List<ConfigIssue>> {
    val arr = details?.optJSONArray("diagnostics") ?: JSONArray()
    val diags = ArrayList<ConfigApply.Diag>()
    val issues = ArrayList<ConfigIssue>()
    for (i in 0 until arr.length()) {
        val d = arr.optJSONObject(i) ?: continue
        val level = d.optString("level", "error")
        diags += ConfigApply.Diag(level, d.optString("code"))
        val line = d.num("line")?.toInt() ?: d.optJSONObject("span").num("start_line")?.toInt()
        issues += ConfigIssue(level, line, d.optString("message", d.optString("code")))
    }
    return diags to issues
}

private fun importFailure(error: JSONObject?, fallback: String): ImportResult {
    val details = error?.optJSONObject("details")
    val (diags, issues) = diagIssues(details)
    val reason = details?.str("reason")
    val msg = issues.firstOrNull { it.level == "error" }?.let { (it.line?.let { l -> "第 $l 行 " } ?: "") + it.message }
        ?: listOfNotNull(error?.str("message"), reason).joinToString(" · ").ifEmpty { fallback }
    return ImportResult(ConfigApply.afterImport(false, diags), msg, issues)
}

/**
 * `POST /api/v1/x-honk/config/import {"replace":true}`: the engine re-reads config.dae from disk, validates it,
 * hot-reloads it and records it as a new revision. Never throws.
 */
fun Api.importConfig(): ImportResult {
    val body = try {
        call(
            "POST", "/api/v1/x-honk/config/import", JSONObject().put("replace", true).toString(), 30000,
            mapOf("Idempotency-Key" to java.util.UUID.randomUUID().toString()),
        )
    } catch (e: HttpError) {
        val err = runCatching { JSONObject(e.body).optJSONObject("error") }.getOrNull()
        return importFailure(err, "HTTP ${e.code}")
    } catch (e: Exception) {
        return ImportResult(ConfigApply.Next.Restart, e.message ?: e.javaClass.simpleName)
    }
    val op = try {
        finish(body, 60)
    } catch (e: Exception) {
        return ImportResult(ConfigApply.Next.Restart, e.message ?: "操作超时")
    }
    return if (op.optString("status") == "succeeded" || !op.has("status")) {
        ImportResult(ConfigApply.Next.Done, "已热更新")
    } else {
        importFailure(op.optJSONObject("error"), "热更新失败")
    }
}

/** Offline checks for when the engine is down: not empty, a dae document rather than HTML or a node list. */
fun basicConfigCheck(text: String): String? {
    val t = text.trim()
    return when {
        t.isEmpty() -> "内容为空"
        t.startsWith("<") -> "收到的是网页（HTML），不是配置文件"
        !t.contains('{') -> "看起来是节点订阅，不是完整的 dae 配置"
        t.count { it == '{' } != t.count { it == '}' } -> "大括号不配对"
        else -> null
    }
}

// ---- 配置链接: the whole config file comes from one URL ----

data class ConfigSub(val name: String, val url: String)

/** The config URL and the last update's outcome in app prefs; the URL is mirrored to config_sub.conf for module scripts. */
class ConfigSubStore(ctx: Context) {
    private val prefs = ctx.applicationContext.getSharedPreferences("config_sub", Context.MODE_PRIVATE)

    /** Kept as a list for prefs written by 0.2 (several URLs); 0.3 keeps one. */
    var list: List<ConfigSub>
        get() {
            val arr = runCatching { JSONArray(prefs.getString("list", "[]")) }.getOrDefault(JSONArray())
            return (0 until arr.length()).map { arr.getJSONObject(it).let { o -> ConfigSub(o.optString("name"), o.optString("url")) } }
        }
        set(v) {
            val arr = JSONArray()
            v.forEach { arr.put(JSONObject().put("name", it.name).put("url", it.url)) }
            prefs.edit().putString("list", arr.toString()).apply()
        }

    var active: Int
        get() = prefs.getInt("active", 0)
        set(v) = prefs.edit().putInt("active", v).apply()

    /** The one config URL, or "" when none is set. */
    var url: String
        get() = current()?.url ?: ""
        set(v) {
            list = if (v.isBlank()) emptyList() else listOf(ConfigSub("", v.trim()))
            active = 0
        }

    /** Hours between automatic pulls; 0 is off. */
    var interval: Int
        get() = prefs.getInt("interval", 0)
        set(v) = prefs.edit().putInt("interval", v).apply()

    /** When the URL was last pulled (drives the catch-up pull on app open). */
    var lastTime: Long
        get() = prefs.getLong("last_time", 0)
        set(v) = prefs.edit().putLong("last_time", v).apply()

    /** Outcome of the last config change of any kind (pull, import, editor save). */
    var statusTime: Long
        get() = prefs.getLong("status_time", prefs.getLong("last_time", 0))
        set(v) = prefs.edit().putLong("status_time", v).apply()

    var statusOk: Boolean
        get() = prefs.getBoolean("status_ok", prefs.getBoolean("last_ok", false))
        set(v) = prefs.edit().putBoolean("status_ok", v).apply()

    var statusMsg: String
        get() = prefs.getString("status_msg", null) ?: prefs.getString("last_result", "") ?: ""
        set(v) = prefs.edit().putString("status_msg", v).apply()

    /** What the 覆写 changed / warned about last time, one per line. */
    var overrideChanges: List<String>
        get() = prefs.getString("ovr_changes", "")!!.split('\n').filter { it.isNotBlank() }
        set(v) = prefs.edit().putString("ovr_changes", v.joinToString("\n")).apply()

    var overrideWarnings: List<String>
        get() = prefs.getString("ovr_warnings", "")!!.split('\n').filter { it.isNotBlank() }
        set(v) = prefs.edit().putString("ovr_warnings", v.joinToString("\n")).apply()

    fun current(): ConfigSub? = list.getOrNull(active) ?: list.firstOrNull()

    fun record(r: ConfigPull.Result) {
        statusTime = System.currentTimeMillis()
        statusOk = r.ok
        statusMsg = r.message.lineSequence().first()
        if (r.override != null) {
            overrideChanges = r.override.changes
            overrideWarnings = r.override.warnings
        }
    }

    /** Writes config_sub.conf (KEY='VALUE' lines) through su. */
    fun mirror(): Root.Out {
        fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"
        val text = buildString {
            append("# Honk Box 配置链接（App 写入；模块脚本可读取）\n")
            append("CONFIG_URL=").append(q(url)).append('\n')
            append("CONFIG_SUB_INTERVAL=").append(q(interval.toString())).append('\n')
        }
        return ConfigFile.write(text, ConfigFile.SUB_CONF, backup = false)
    }
}

object ConfigPull {
    const val MAX_BYTES = 8 * 1024 * 1024

    fun download(url: String): String {
        var target = URL(url.trim())
        repeat(5) {
            val c = target.openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 15000
                c.readTimeout = 30000
                c.setRequestProperty("User-Agent", "honk dae")
                c.setRequestProperty("Accept", "*/*")
                val code = c.responseCode
                if (code in 300..399) {
                    val loc = c.getHeaderField("Location") ?: throw IllegalStateException("重定向缺少地址")
                    target = URL(target, loc)
                    return@repeat
                }
                if (code !in 200..299) throw IllegalStateException("HTTP $code")
                val bytes = c.inputStream.use { s ->
                    val buf = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(16384)
                    while (true) {
                        val r = s.read(chunk)
                        if (r < 0) break
                        buf.write(chunk, 0, r)
                        if (buf.size() > MAX_BYTES) throw IllegalStateException("文件超过 8 MB")
                    }
                    buf.toByteArray()
                }
                return String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
            } finally {
                c.disconnect()
            }
        }
        throw IllegalStateException("重定向次数过多")
    }

    class Result(
        val ok: Boolean,
        val message: String,
        val issues: List<ConfigIssue> = emptyList(),
        val override: ConfigOverride.Result? = null,
    )

    /** Validation issues of the generated file, with line numbers pointing back into the source. */
    fun mapIssues(v: ValidationResult, o: ConfigOverride.Result): ValidationResult =
        ValidationResult(v.valid, v.issues.map { it.copy(line = it.line?.let { l -> o.sourceLine(l) }) })

    /** Polls until honk runs and its API answers, up to [seconds]. */
    private fun waitForApi(api: Api, seconds: Int = 20): Status {
        var st = Root.status()
        repeat(seconds) {
            if (st.state == RootState.Running && runCatching { api.obj("/api/v1/runtime") }.isSuccess) return st
            Thread.sleep(1000)
            st = Root.status()
        }
        return st
    }

    private fun apiFor(status: Status) = Api().apply {
        base = status.settings.apiAddress
        secret = status.settings["SECRET"]
    }

    /**
     * Makes the engine run the config.dae on disk ([ConfigApply]): hot import through the API when honk runs,
     * else (or when only a restart can apply it) a restart, where honk.sh re-imports the changed file.
     * [allowRestart] false: only the hot import is tried. Returns the outcome and, for a bad config, its issues.
     */
    fun pushToEngine(allowRestart: Boolean = true): Result {
        val status = Root.status()
        if (status.state == RootState.NoRoot) return Result(false, "没有 Root 权限")
        val api = apiFor(status)
        var why = "引擎未运行"
        if (status.state == RootState.Running) {
            val r = api.importConfig()
            when (r.next) {
                ConfigApply.Next.Done -> {
                    Root.markApplied()
                    return Result(true, "已热更新，无需重启")
                }
                ConfigApply.Next.Invalid -> return Result(false, "配置未生效：" + r.message, r.issues)
                ConfigApply.Next.Restart -> why = r.message
            }
        }
        if (!allowRestart) return Result(false, "需要重启才能生效（$why）")
        Root.control("restart")
        val after = waitForApi(apiFor(Root.status()))
        if (after.state != RootState.Running) {
            val tail = Root.log(15).lines().takeLast(6).joinToString("\n")
            return Result(false, "已写入，但 honk 没能启动（可用「恢复备份」）\n$tail")
        }
        if (!after.configPending) return Result(true, "已更新并重启")
        Root.reseedError()?.let { return Result(false, "新配置没能加载，仍在用旧配置：$it") }
        // An older module (no re-import on start): the engine is up again, try the API once more.
        val r = apiFor(after).importConfig()
        if (r.next == ConfigApply.Next.Done) {
            Root.markApplied()
            return Result(true, "已更新并重启")
        }
        if (r.next == ConfigApply.Next.Invalid) return Result(false, "配置未生效：" + r.message, r.issues)
        return Result(false, "配置已写入，但当前模块重启后不会重新导入；请先「更新模块」并重启手机（$why）")
    }

    /**
     * [source] is the user's file. Generates the runnable config.dae from it ([ConfigOverride]), validates that
     * (API when the engine answers, else [basicConfigCheck]), backs up and writes both files, then makes the
     * engine run it ([pushToEngine]). An unchanged source is left alone unless [force] (or the engine does not run
     * it yet).
     */
    fun applyConfig(source: String, force: Boolean = true): Result {
        val status = Root.status()
        if (status.state == RootState.NoRoot) return Result(false, "没有 Root 权限")
        val src = (source.removePrefix("\uFEFF")).let { if (it.endsWith("\n")) it else it + "\n" }
        basicConfigCheck(src)?.let { return Result(false, it) }
        val o = ConfigOverride.apply(src)
        val unchanged = ConfigFile.read(ConfigFile.SOURCE) == src && ConfigFile.read() == o.text
        if (!force && unchanged && !status.configPending) return Result(true, "配置没有变化", override = o)
        val api = apiFor(status)
        var checked = "未校验（引擎未运行）"
        if (status.state == RootState.Running) {
            try {
                val v = mapIssues(api.validateConfig(o.text), o)
                if (!v.valid) {
                    val first = v.issues.firstOrNull { it.level == "error" }
                    return Result(false, "校验失败：" + (first?.let { (it.line?.let { l -> "第 $l 行 " } ?: "") + it.message } ?: "配置无效"), v.issues, o)
                }
                checked = "已校验"
            } catch (e: Exception) {
                checked = "未校验（API 不可用）"
            }
        }
        if (!unchanged) {
            val ws = ConfigFile.write(src, ConfigFile.SOURCE)
            if (ws.code != 0) return Result(false, "写入失败：" + ws.text.takeLast(120), override = o)
            val w = ConfigFile.write(o.text)
            if (w.code != 0) return Result(false, "写入失败：" + w.text.takeLast(120), override = o)
        }
        val r = pushToEngine()
        if (!r.ok && r.issues.isNotEmpty()) {
            // The engine refused the file itself: put the previous files back so disk matches what runs.
            if (!unchanged) Root.sh("cd '${Root.DIR}' && [ -f config.source.dae.bak ] && cp -p config.source.dae.bak config.source.dae; [ -f config.dae.bak ] && cp -p config.dae.bak config.dae; true")
            return Result(false, r.message, mapIssues(ValidationResult(false, r.issues), o).issues, o)
        }
        return Result(r.ok, if (r.ok) r.message + " · " + checked else r.message, override = o)
    }

    /** Downloads the config URL and applies it; records the outcome in [store]. */
    fun pull(store: ConfigSubStore, force: Boolean): Result {
        val url = store.url
        if (url.isBlank()) return Result(false, "还没有填配置链接")
        val r = try {
            applyConfig(download(url), force)
        } catch (e: Exception) {
            Result(false, "下载失败：" + (e.message ?: e.javaClass.simpleName))
        }
        store.lastTime = System.currentTimeMillis()
        store.record(r)
        return r
    }

    fun schedule(ctx: Context, hours: Int) {
        val wm = WorkManager.getInstance(ctx.applicationContext)
        if (hours <= 0) {
            wm.cancelUniqueWork(WORK)
            return
        }
        val req = PeriodicWorkRequestBuilder<ConfigSubWorker>(hours.toLong(), TimeUnit.HOURS)
            .setInitialDelay(hours.toLong(), TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    private const val WORK = "honk-config-sub"
}

/** Periodic pull of the config URL; only rewrites the files and restarts honk when the downloaded file changed. */
class ConfigSubWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val store = ConfigSubStore(applicationContext)
        if (store.interval <= 0 || store.url.isBlank()) return Result.success()
        ConfigPull.pull(store, force = false)
        return Result.success()
    }
}
