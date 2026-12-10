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

/** config.dae on disk, read and written through `su` as base64 so every byte survives the shell. Blocking. */
object ConfigFile {
    const val PATH = "${Root.DIR}/config.dae"
    const val BAK = "$PATH.bak"
    const val SUB_CONF = "${Root.DIR}/config_sub.conf"

    /** Whole file, or null when missing or unreadable. */
    fun read(path: String = PATH): String? {
        val out = Root.sh("if [ -f '$path' ]; then echo HONK_OK; base64 '$path'; else echo HONK_MISSING; fi", 30)
        if (out.code != 0 || !out.text.startsWith("HONK_OK")) return null
        val b64 = out.text.removePrefix("HONK_OK")
        return runCatching { String(Base64.getMimeDecoder().decode(b64), Charsets.UTF_8) }.getOrNull()
    }

    fun hasBackup(): Boolean = Root.sh("[ -f '$BAK' ] && echo YES", 15).text.contains("YES")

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

    /** Copies `.bak` over config.dae, keeping the replaced file as `.bak` in turn. */
    fun restoreBackup(): Root.Out = Root.sh(
        "[ -f '$BAK' ] || { echo '没有备份'; exit 4; }\n" +
            "cp -p '$BAK' '$PATH.swap' && { [ -f '$PATH' ] && cp -p '$PATH' '$BAK'; mv -f '$PATH.swap' '$PATH'; }",
        30,
    )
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

    /** A dae tag from what the user typed: letters, digits, `_`, `-`; empty when nothing usable is left. */
    fun cleanName(name: String): String = name.trim().replace(Regex("\\s+"), "_").filter { it.isLetterOrDigit() && it.code < 128 || it == '_' || it == '-' }

    private fun render(entries: List<SubEntry>): String = buildString {
        append("subscription {\n")
        entries.forEach { e ->
            val url = e.url.trim().replace("'", "%27")
            if (e.name.isBlank()) append("    '").append(url).append("'\n")
            else append("    ").append(e.name).append(": '").append(url).append("'\n")
        }
        append("}")
    }

    /** [text] with only its subscription block replaced; a config without one gets the block before `group {` or at the end. */
    fun replace(text: String, entries: List<SubEntry>): String {
        val block = find(text)
        val rendered = render(entries)
        if (block != null) return text.substring(0, block.start) + rendered + text.substring(block.end)
        val g = Regex("(?m)^group\\s*\\{").find(text)
        return if (g != null) text.substring(0, g.range.first) + rendered + "\n\n" + text.substring(g.range.first)
        else text.trimEnd('\n') + "\n\n" + rendered + "\n"
    }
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

// ---- 配置订阅: whole-config URLs ----

data class ConfigSub(val name: String, val url: String)

/** The saved config URLs in app prefs, mirrored to /data/adb/honk/config_sub.conf for module scripts. */
class ConfigSubStore(ctx: Context) {
    private val prefs = ctx.applicationContext.getSharedPreferences("config_sub", Context.MODE_PRIVATE)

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

    /** Hours between automatic pulls; 0 is off. */
    var interval: Int
        get() = prefs.getInt("interval", 0)
        set(v) = prefs.edit().putInt("interval", v).apply()

    var lastTime: Long
        get() = prefs.getLong("last_time", 0)
        set(v) = prefs.edit().putLong("last_time", v).apply()

    var lastResult: String
        get() = prefs.getString("last_result", "") ?: ""
        set(v) = prefs.edit().putString("last_result", v).apply()

    var lastOk: Boolean
        get() = prefs.getBoolean("last_ok", false)
        set(v) = prefs.edit().putBoolean("last_ok", v).apply()

    fun current(): ConfigSub? = list.getOrNull(active)

    /** Writes config_sub.conf (KEY='VALUE' lines) through su. */
    fun mirror(): Root.Out {
        val sub = current()
        fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"
        val text = buildString {
            append("# Honk Box 配置订阅（App 写入；模块脚本可读取）\n")
            append("CONFIG_NAME=").append(q(sub?.name ?: "")).append('\n')
            append("CONFIG_URL=").append(q(sub?.url ?: "")).append('\n')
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

    class Result(val ok: Boolean, val message: String, val issues: List<ConfigIssue> = emptyList())

    /**
     * Validates [text] (API when the engine answers, else [basicConfigCheck]), backs up and writes config.dae,
     * then restarts honk. An unchanged file is left alone unless [force].
     */
    fun applyConfig(text: String, force: Boolean = true): Result {
        val status = Root.status()
        if (status.state == RootState.NoRoot) return Result(false, "没有 Root 权限")
        val normalized = if (text.endsWith("\n")) text else text + "\n"
        val old = ConfigFile.read()
        if (!force && old == normalized) return Result(true, "配置没有变化")
        basicConfigCheck(normalized)?.let { return Result(false, it) }
        val api = Api().apply {
            base = status.settings.apiAddress
            secret = status.settings["SECRET"]
        }
        var checked = "未校验（引擎未运行）"
        if (status.state == RootState.Running) {
            try {
                val v = api.validateConfig(normalized)
                if (!v.valid) {
                    val first = v.issues.firstOrNull { it.level == "error" }
                    return Result(false, "校验失败：" + (first?.let { (it.line?.let { l -> "第 $l 行 " } ?: "") + it.message } ?: "配置无效"), v.issues)
                }
                checked = "已校验"
            } catch (e: Exception) {
                checked = "未校验（API 不可用）"
            }
        }
        val w = ConfigFile.write(normalized)
        if (w.code != 0) return Result(false, "写入失败：" + w.text.takeLast(120))
        Root.control("restart")
        val after = Root.status()
        if (after.state != RootState.Running) {
            val tail = Root.log(15).lines().takeLast(6).joinToString("\n")
            return Result(false, "已写入，但 honk 没能启动（可用「恢复备份」）\n$tail")
        }
        val warn = if (!normalized.contains("native_api")) "；注意：新配置没有 native_api，App 将读不到状态" else ""
        return Result(true, "已更新并重启 · $checked$warn")
    }

    /** Downloads the active config subscription and applies it; records the outcome in [store]. */
    fun pull(store: ConfigSubStore, force: Boolean): Result {
        val sub = store.current() ?: return Result(false, "还没有配置订阅")
        val r = try {
            applyConfig(download(sub.url), force)
        } catch (e: Exception) {
            Result(false, "下载失败：" + (e.message ?: e.javaClass.simpleName))
        }
        store.lastTime = System.currentTimeMillis()
        store.lastOk = r.ok
        store.lastResult = r.message.lineSequence().first()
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

/** Periodic 配置订阅 pull; only rewrites config.dae and restarts honk when the downloaded file changed. */
class ConfigSubWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val store = ConfigSubStore(applicationContext)
        if (store.interval <= 0 || store.current() == null) return Result.success()
        ConfigPull.pull(store, force = false)
        return Result.success()
    }
}
