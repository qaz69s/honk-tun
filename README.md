# honk TUN 模块（Magisk / KernelSU / APatch）

把 doona-android 里的 honk 引擎拿出来，用 root 直接跑在内核 TUN 上，不走 Android VpnService。

- 不需要 6.12 内核（不用 eBPF），只要有 /dev/tun，arm64 + Android 12+
- 不占 VPN 槽位、没有钥匙图标，可以和别的 VPN 共存
- 支持分应用（黑/白名单，含应用分身）、热点共享流量、IPv6
- 配置就是 honk/dae 语法，和 doona App 通用

> ⚠️ 这是骨架代码，还没在真机上编译和测试过。honk 本身也是 early alpha。

## 目录
| 路径 | 作用 |
|---|---|
| `daemon/` | Rust 守护进程 honk-tund：开 TUN、跑引擎、SO_MARK 防回环、/proc/net 查应用 UID、在 127.0.0.1:9090 提供 native API |
| `module/` | 模块本体：安装脚本、开机启动、「操作」按钮开关、路由脚本 |
| `module/scripts/honk.sh` | start / stop / restart / status / log，负责 ip rule、路由表、守护进程崩溃自动重启 |
| `module/config/` | 默认 config.dae（国内直连模板）和 settings.conf |
| `.github/workflows/build.yml` | GitHub Actions：先编译模块 zip，再编译内置这个 zip 的 Honk Box APK |
| `app-android/` | Honk Box 控制面板 App（Compose），APK 里自带模块 |

## 怎么编译
最省事：把这个文件夹推到你自己的 GitHub 仓库，Actions（`build`）会自动跑，完成后在 Artifacts 里下载：
- `honkbox-apk`：Honk Box App，**APK 里已经内置了同一次编译出的模块**（`assets/honk_tun.zip`），装 App 就够了
- `honk_tun-arm64`：单独的模块 zip，想在 Magisk / KernelSU 里手动刷时用

本地编译需要：Rust 1.100.0 + aarch64-linux-android target、NDK 30、cargo-ndk 4.1.2、cmake、libclang：
```
cd daemon
cargo ndk -t arm64-v8a --platform 31 build --release --bin honk-tund
```

## 怎么用
1. 装 Honk Box，授予 Root，首页点「一键安装模块」（自动识别 Magisk / KernelSU / APatch），装完**重启手机生效**；也可以照旧在 Magisk / KernelSU 里手动刷入 zip 再重启
2. 编辑 `/data/adb/honk/config.dae`，把 `subscription` 里的链接换成你的订阅
3. `su -c /data/adb/modules/honk_tun/scripts/honk.sh restart`，或者在模块列表点「操作」
4. 日志：`su -c /data/adb/modules/honk_tun/scripts/honk.sh log`
5. 设置（分应用、IPv6、热点、API 端口、secret）在 `/data/adb/honk/settings.conf`

## Honk Box 安卓 App（可选）
`app-android/` 是配套的 Jetpack Compose 控制面板（包名 `dev.honktun.clarity`，Android 12+）。Actions 的 `build` 会编译出 `honkbox-apk`（debug 签名的 release 包），**APK 里内置模块 zip**。

- 一键安装模块：没装模块时首页显示「一键安装模块」；内置模块的 versionCode 比已装的新时显示「更新模块」。App 把内置 zip 复制到 `/data/local/tmp/honk_tun.zip`，按 KernelSU（`/data/adb/ksud module install`）→ APatch（`/data/adb/apd module install`）→ Magisk（`magisk --install-module`）的顺序找到可用的管理器安装，弹出进度和输出日志；完成后提示**需要重启手机生效**（立即重启 / 稍后）。更新时保留 `/data/adb/honk/` 里的 `config.dae`、`settings.conf` 和规则数据
- 设置 → 关于：honk-tund 版本、已装模块版本、待生效版本、App 内置模块版本、重新安装模块

- 首页：一键启停（`su` 调 `honk.sh start/stop`）、本次流量、连接数/内存、实时速率、出站模式（规则/全局/直连）、当前出口节点
- 节点：按策略组切换节点、一键测速（honk `/api/v1/probes`）
- 连接：活动连接列表，可按代理/直连筛选、单条关闭
- 设置：更新订阅、分应用代理（黑/白名单，改完自动重启）、热点共享、IPv6、开机自启（`/data/adb/honk/no_autostart`）、日志
- 订阅管理：增删改 `config.dae` 里 `subscription { }` 的链接（支持粘贴），保存时只改这一段，旧文件备份为 `config.dae.bak` 并重启；首页在只有示例链接时提示添加
- 配置订阅：保存一个或多个「完整 dae 配置」链接，选一个拉取 → 校验（引擎在跑时用 `/api/v1/config/validate`）→ 备份 → 写入 → 重启；可设每 6/24 小时自动拉取（WorkManager，内容没变不重启），链接同步写到 `/data/adb/honk/config_sub.conf`（`CONFIG_URL` / `CONFIG_SUB_INTERVAL`）；也可从本地文件导入
- 配置编辑器：等宽全文编辑 `config.dae`（行号、换行开关），校验 / 保存并重启 / 还原 / 恢复备份，校验错误显示行号
- 需要 Root 授权；数据来自 honk-tund 的 native API（`settings.conf` 里的 `API` / `SECRET`）

> ⚠️ App 只在 CI 里编译通过，还没有在真机上跑过。

## 路由原理
- 守护进程给自己的出站 socket 打 `fwmark 0x40020000`（低 16 位留给 netd），带这个标记的包直连
- 其余流量：`ip rule pref 8910 lookup 2024` → `default dev honk0`
- 局域网/保留地址、黑名单应用用 `goto 8920`（nop）跳过，交回 Android 原本的路由
- 规则优先级 8900–8920，排在 netd（10000+）前面

## 已知待办
- 首次真机编译可能要修小的类型/API 错误（honk 的 embed API 随版本变化）
- Web 面板：API 已开在 127.0.0.1:9090（Bearer secret 可选），还没内置 doona 网页静态文件；可以后续加 KernelSU WebUI
- 私人 DNS（DoT）建议关掉，交给 honk 的 DNS 规则
- 切换 Wi-Fi/移动数据时还没调用 `network_changed` 刷新兜底 DNS

## 许可证
基于 doona-android（AGPL-3.0）和 honk（GPL-3.0），本模块按 AGPL-3.0 发布；分发 zip 时请附上源码。
