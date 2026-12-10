package dev.honktun.clarity

import android.content.Context
import java.io.File
import java.util.zip.ZipInputStream

/** The honk_tun module zip that CI bundles into the APK (assets/honk_tun.zip), and installing it through the root manager. */
object ModuleInstaller {
    const val ASSET = "honk_tun.zip"
    private const val TMP = "/data/local/tmp/honk_tun.zip"

    class Bundled(val version: String, val code: Int)

    /** version / versionCode read from module.prop inside the bundled zip; null when the APK carries no module. */
    fun bundled(ctx: Context): Bundled? = runCatching {
        ctx.assets.open(ASSET).use { input ->
            val zip = ZipInputStream(input.buffered())
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.name.removePrefix("./") == "module.prop") {
                    val prop = zip.readBytes().toString(Charsets.UTF_8)
                    return@use Bundled(propValue(prop, "version") ?: "?", propValue(prop, "versionCode")?.toIntOrNull() ?: 0)
                }
            }
            null
        }
    }.getOrNull()

    /**
     * Copies the bundled zip to the app cache, then as root to /data/local/tmp and installs it with
     * KernelSU (ksud), APatch (apd) or Magisk, whichever is present. Blocking: call on Dispatchers.IO.
     */
    fun install(ctx: Context, onLine: (String) -> Unit): Root.Out {
        val cached = File(ctx.cacheDir, ASSET)
        try {
            onLine("- 解压内置模块到缓存…")
            ctx.assets.open(ASSET).use { input -> cached.outputStream().use { input.copyTo(it) } }
            onLine("- 模块大小 ${sizeText(cached.length())}")
        } catch (e: Exception) {
            return Root.Out(-3, "这个 APK 里没有内置模块：${e.message}")
        }
        val script = """
            SRC='${cached.absolutePath}'
            cp -f "${'$'}SRC" $TMP || { echo "! 复制到 $TMP 失败"; exit 2; }
            chmod 644 $TMP
            if [ -x /data/adb/ksud ]; then
              echo "- 检测到 KernelSU，ksud module install"
              /data/adb/ksud module install $TMP
            elif [ -x /data/adb/apd ]; then
              echo "- 检测到 APatch，apd module install"
              /data/adb/apd module install $TMP
            elif command -v magisk >/dev/null 2>&1; then
              echo "- 检测到 Magisk，magisk --install-module"
              magisk --install-module $TMP
            else
              echo "! 没有找到 Magisk / KernelSU / APatch 的命令行工具"
              rm -f $TMP
              exit 127
            fi
            rc=${'$'}?
            rm -f $TMP
            echo "- 退出码 ${'$'}rc"
            exit ${'$'}rc
        """.trimIndent()
        val out = Root.sh(script, 300, onLine)
        cached.delete()
        return out
    }

    fun reboot(): Root.Out = Root.sh("/system/bin/svc power reboot 2>/dev/null || reboot", 20)
}
