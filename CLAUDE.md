# EasyClash 开发约定（给维护者和 AI 助手）

极简 Clash 客户端，mihomo 内核，安卓 + Windows + macOS。面向普通用户：每个按钮旁边都有一句人话说明。
用户文档见 `README.md`、`desktop/README.md`；本文件只写**改代码、发版本时必须遵守的约定**。

## 架构

| 部分 | 目录 | 技术 |
|---|---|---|
| 安卓 App | `app/src/main/kotlin/com/easyclash/` | Kotlin + Jetpack Compose。`core/` 配置生成与地区逻辑，`data/` 设置与订阅，`ui/` 界面，`vpn/` VpnService |
| 安卓内核 | `core/`（`core.go`、`fallback.go`） | gomobile 把 mihomo 编成 `app/libs/core.aar`，App 进程内运行；编译必须带 `-tags with_gvisor,cmfa` |
| 电脑版 | `desktop/` | 纯 Go，一份源码同时编 Windows 和 macOS；平台代码在 `*_windows.go` / `*_darwin.go`；界面是内嵌网页 `desktop/ui/`（`app.js`、`style.css`） |
| CI / 发布 | `.github/workflows/build.yml` | 三个平台云端编译，macOS 版在云端 Mac 上跑 `desktop/macos/ci-test.sh` 冒烟测试 |

App 与内核之间：启动时生成完整的 mihomo YAML，之后切节点、测速、看日志都走内核的 REST 接口（安卓 `CoreApi.kt`，电脑版 `coreapi.go`）。

## 最重要的约定：两边同步改

业务逻辑在 **Kotlin（安卓）和 Go（电脑版）里各实现了一遍**，改一个功能必须两边一起改：

| 功能 | 安卓 | 电脑版 |
|---|---|---|
| 配置生成（地区组、规则、DNS、TUN） | `core/ConfigBuilder.kt` | `config.go` |
| 地区表与节点归属 | `core/Regions.kt` | `regions.go` |
| 锁定出口地区 | `core/RegionLock.kt`、`vpn/EasyClashVpnService.kt` | `app.go` |
| 设置项（含默认值、JSON 字段名） | `data/Models.kt` | `store.go`（`server.go` 的设置白名单也要同步） |
| 界面文字 | `ui/screens/*.kt` | `desktop/ui/app.js` |
| 出境直连失败转代理 + 国际 AI 服务禁止直连 | `core/fallback.go` | `desktop/fallback.go`（**逐字相同，只有包名不同**） |
| 国际 AI 服务强制走代理的域名表 | `core/ConfigBuilder.kt` 的 `AI_DOMAINS` | `config.go` 的 `aiDomains`（界面说明用的副本在 `ui/app.js` 的 `AI_DOMAINS`） |

删功能时，在全仓库 grep 相关字段名、函数名和中文说明文字，确认两边、界面、README 都清干净。v1.0.25 删除「优先 / 备用」分级时，就因为漏改了 `server.go` 里的一处调用，导致编译失败。

## 发布

- **只在云端发布。** 改 `app/build.gradle.kts` 里的 `versionCode`（每次 +1）和 `versionName`（三段数字，如 `1.0.26`），可选写 `release-notes/v<版本>.md`，推到 `main`。CI 会编译三个平台、测试 macOS 版、给 APK 签名并核对指纹，全部通过后自动打 tag、发布 Release，并更新 README 里「最新版」直链指向的文件。
- **版本号没变的推送只编译、不发布**，不会覆盖已发布的版本。所以只改文档可以放心推 main。
- `main` 以外的分支只编译，产物在 Actions 的 Artifacts 里。
- 判断「发布了没有」以 GitHub 上实际存在的 tag 和 Release 为准（`git ls-remote origin refs/tags/v<版本>`）。经过代理调用 Actions 接口时，进度可能是缓存的旧数据。
- CI 日志另存在 `ci-logs-windows`、`ci-logs-macos` 分支，不登录也能 `git fetch` 下来看。

## 安卓签名（不能换）

- 所有版本都用同一把发布密钥签名，证书 SHA-256：`ada95c194e88ce73bf7bea727b02a8231496fa96ec87935e50c3860321b5a861`。**换了密钥，用户就无法覆盖升级**（必须卸载重装，丢失设置）。
- 云端：仓库 Secrets 里有 `ANDROID_KEYSTORE_B64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD`。CI 签完会用 apksigner 核对指纹（`build.yml` 里的 `RELEASE_CERT_SHA256`），不一致就不发布。
- 本机：`app/build.gradle.kts` 依次查找 `EASYCLASH_KEYSTORE_PROPS` 环境变量、仓库根目录的 `keystore.properties`、`D:/EasyClash/signing/keystore.properties`；都没有时退回 debug 签名，这种包只能自测。
- 密钥文件（`*.jks`、`keystore.properties`）绝不能进仓库，已写入 `.gitignore`。
- 历史：v1.0.24 及更早的版本是 CI 用临时 debug 密钥签的，每版签名都不同；从 v1.0.25 起固定。

## 关键设计决定（改之前先想清楚）

- **地区自动组**：`url-test`，测速地址 `https://www.gstatic.com/generate_204`，`tolerance: 20`，`lazy: true`。规则是：当前节点测速失败，或者比最快的节点慢超过 20 ms，才切换。2026-11 评估过「连续两轮失败才切」「多次采样取中位数」，决定不做。
- **按需测速（v1.0.46，三端；v1.0.47 起 Windows 开着悬浮球时用悬浮球结果）**：地区组在内核里的定时间隔设成一天（`REGION_GROUP_INTERVAL` / `regionGroupInterval`；内核不允许填 0，0 会被当成 300），平时由 App 驱动（安卓 `vpn/SmartTest.kt`，挂在 `startNodeMonitor` 的循环里；电脑版 `smarttest.go`，由 `startMaintenance` 启动）：每 30 秒只测当前在用的节点（**Windows 上开着悬浮球、且它这次检测经过 EasyClash 时，直接用悬浮球的结果**——`floatball.Last()` / `App.floatProbe()`，间隔跟悬浮球的刷新间隔走，不再另测，避免两套测速重复；悬浮球测的是经代理访问 ipwho.is 的整条路径耗时，失败算超时），超时或 > 3000 ms 立即整组重测；连续 2 次整组重测最快的也 > 3000 ms（或全超时）进入「网络本身慢」状态，改按用户设的间隔（高级页「网速慢时的测速间隔」，字段仍叫 `testIntervalMin`）测，测出 ≤ 3000 ms 就恢复。管的是「正在用的地区组」：锁定的地区，或沿主组 / GLOBAL 找到的第一个地区组；都不是时不管（订阅自己的组按订阅的间隔）。起因：维护者在校园网，晚高峰除中转外的节点都超时，固定间隔测速白白浪费。
- **多路网络并行（v1.0.48 两路；v1.0.50 起界面名「多路网络并行」，最多 `maxNetPaths`=3 路，按有线 > 移动网络 > 手机共享 > Wi-Fi 排序截取；电脑版，设置 `dualNet`，v1.0.49 起默认开，旧设置靠 `netDefaultsV2` 标记打开一次）**：`desktop/dualnet.go`（共用逻辑）+ `dualnet_windows.go`（`GetAdaptersAddresses`：在线、有网关、IfType 6 有线 / 71 Wi-Fi / 243、244 笔记本内置移动网络（v1.0.50），按描述排除虚拟网卡，Apple Mobile Device / RNDIS 记为「手机共享」）/ `dualnet_darwin.go`（`networksetup -listallhardwareports` + 有 IPv4）。`buildConfig` 把订阅直接写出的每个节点复制成两份（名字加 ` ·有线` / ` ·Wi-Fi`，`interface-name` 绑网卡），**地区组只收复制出的节点**；原节点留给订阅自己的组。`proxy-providers` 的节点不复制。`dualNetWatch` 每 20 秒检测：可用两路和配置里不一致且够两路才重载（少一路不重载，那一半节点自然测不通）。状态里 `dualNetInfo` 给界面显示。只选更快的一路，不做负载均衡。安卓对应的是另一种做法，见下一条。
- **安卓的两路网络并行：Wi-Fi + 移动网络（v1.0.48；界面名 v1.0.49 起由「加入走移动网络的节点」改为「两路网络并行（Wi-Fi 优先）」，和电脑版同名，仅安卓，设置 `cellularBackup`，v1.0.49 起默认开（同上，`netDefaultsV2`），维护者要求「Wi-Fi 优先、移动网络兜底」）**：CMFA 下内核忽略 `interface-name`（`DefaultSocketHook` 非空时），所以 CI 编安卓内核前用 `core/patch_mihomo.py` 给 mihomo 打补丁（复制模块到 `$RUNNER_TEMP/mihomo` 再 `go mod edit -replace`），新增 `dialer.IfaceSocketHook`，节点写了 `interface-name` 时带网卡名回调；`core.go` 转给 Kotlin 的 `SocketProtector.protectIface`，网卡名 `easyclash-cellular` 时由 `vpn/CellularPath.kt` 用 `Network.bindSocket` 绑到移动网络（v1.0.50 起**按需**：平时不申请，`SmartTest.dualPath` 判断 Wi-Fi 不行时才 `CellularPath.ensure` → `requestNetwork(TRANSPORT_CELLULAR)`，切回 Wi-Fi 一分钟后 `stop`；需要 `CHANGE_NETWORK_STATE` 权限）。`ConfigBuilder` 把每个地区组改成手动组 `<地区组>`（`·Wi-Fi` / `·移动网络` 两个 url-test 子组二选一，移动那份节点名加 ` ·移动网络`），这些手动组**不能挂「地区选择」**（会成环，`dualRegionGroups` 排除）。选哪一路由 `SmartTest.dualPath` 决定（v1.0.50，维护者定的标准）：用着 Wi-Fi 时当前节点 ≤200 ms（`WIFI_BAD_MS`）就不动；否则测 Wi-Fi 子组，最快 ≤200 ms 就留在 Wi-Fi；Wi-Fi 子组全超时或最快 >200 ms 才唤醒移动网络测移动子组，比 Wi-Fi 快才切；Wi-Fi 只是偏慢（200 ms～3 秒）而移动不更快时，按「网速慢时的测速间隔」才再试（`cellTriedAt`）。用着移动网络时每 30 秒测 Wi-Fi 子组，最快回到 ≤200 ms 就切回。只有一路时仍是 3000 ms 那套（`singlePath`）。**升级 mihomo 版本时要确认补丁还能打上**（脚本找不到要改的那行会直接让 CI 失败）。
- **`unified-delay: true`**：只计连接建好后的第二次请求，各协议的握手开销不计入，让 SS / Trojan / VLESS / Hysteria2 等不同协议之间的比较公平。不要关。
- **v1.0.25 去掉了「备用节点关键字 / 优先·备用分级」**（原本用来把「中转」节点降级），判断为没有必要。旧版本保存的 `backupKeyword`、`backupPenaltyMs` 设置会被忽略。
- **「全局」模式与 GLOBAL 组（v1.0.44）**：内核自动生成的 `GLOBAL` 组第一项是 DIRECT，锁定逻辑（`lockTargets` / `RegionLock.targets`）又特意跳过它，结果 v1.0.43 及以前「全局」模式全部直连、暴露真实 IP。现在由 `syncGlobal`（电脑版 `app.go`、安卓 `RegionLock.kt`）把 GLOBAL 指向「🌍 地区选择」（已锁定）或主组（未锁定），在连接 / 重载（`applyRegionLock` 末尾）、切模式、锁定 / 解除、手动改主组后都调用。GLOBAL 在节点页不显示，用户不能手选，所以每次直接覆盖。
- **连接后节点检查**：电脑版 `CheckNodes`（首页提示），安卓 v1.0.44 起 `EasyClashVpnService.connectNodeCheck`（只写日志）：锁定了地区就测该地区组，首次全不通隔 2 秒再确认。
- **系统代理模式的局限**：Go 写的程序（如 Antigravity 的 `language_server.exe`）不读 Windows 系统代理，只认 `HTTPS_PROXY` 环境变量，会绕过 EasyClash 直连（2026-11 维护者遇到 Antigravity 客户端登录失败）。办法是 TUN 模式，或给该程序单独设环境变量。
- **出境直连失败自动转代理**：只做「直连 → 代理」这一个方向，代理失败绝不改走直连（避免暴露真实 IP）。
- **国际 AI 服务强制走代理（v1.0.29，默认开）**：`AI_DOMAINS` 里的域名有 `DOMAIN-SUFFIX` 规则指向主组，并写进配置 `easyclash-proxy-only`（`via` 主组、`domains`），由 `fallback.go` 在 DIRECT 出口处拦截：万一要直连就改走主组，主组当前也是直连 / 拒绝就拒绝。只比域名，不查连接属于哪个 App。规则顺序：屏蔽 QUIC → 用户附加规则 → 国际 AI 服务 → 微软走国内 → …… → 订阅规则（电脑版分程序规则在最前）。
- **教训：不要按连接查所属 App。** v1.0.28 做过「每个 App 三选一（仅直连 / 按规则 / 仅代理）+ 一键推荐」，「仅代理」靠 `find-process-mode: always` 和规则最前面的 `PROCESS-NAME`，每条连接都要跨进程问一次安卓系统，用户反馈手机变卡；维护者决定 v1.0.29 整体退回 1.0.27 的分应用方式（全部 / 仅选中 / 排除选中），只保留按域名的「国际 AI 服务强制走代理」。1.0.28 保存的设置在 `Models.kt` / `store.go` 里换算回来（仅直连 → 排除名单）。以后若再做按 App 的强制代理，只能在准备直连时按需查，并先在真机上确认不卡。
- **后台常驻（v1.0.30，仅安卓）**：前台服务 + 常驻通知 + `START_STICKY`（被杀后系统重新拉起，`onStartCommand` 收到空 intent 会自动重连）；支持系统「始终开启的 VPN」（action 为 `VpnService.SERVICE_INTERFACE`）。`vpn/KeepAlive.kt` 负责检测电池优化、跳转系统设置、按品牌提示自启动菜单；高级页「后台常驻」卡片 + 首次连接成功后提醒一次（`keepAliveAsked`）。**`onRevoke` 不自动重连**：那是用户手动断开或被另一个 VPN 顶替，此时已无 VPN 权限，抢回只会互相打架。不建议用户勾「屏蔽未使用 VPN 的连接」（排除的 App 会断网）。
- **检查更新与原地升级（v1.0.31，三端）**：读 GitHub Releases 接口最近 3 个版本（`?per_page=3`），按**安装包文件名**找本平台的包——`EasyClash-v<版本>.apk`、`EasyClash-Windows-v<版本>.zip`（内含 `EasyClash.exe`）、`EasyClash-macOS-v<版本>.dmg`（根目录是 `EasyClash.app`）。**改 `build.yml` 里的产物命名或打包结构会让旧版本没法自动升级。**
  - 安卓 `data/Updater.kt`：下载 APK 后经 FileProvider（`${applicationId}.files`，`res/xml/file_paths.xml`）交给系统安装器覆盖安装；需要「安装未知应用」授权。本应用流量不进 VPN 隧道，所以连接时经内核本地端口下载，失败再直连。
  - 电脑版 `updater.go`（共用）+ `update_windows.go`（运行中的 exe 改名为 `.old`，新 exe 放回原名）/ `update_darwin.go`（挂载 dmg，`ditto` 复制 `.app` 后换下旧的）；`UI.RestartForUpdate` 断开后用 `--wait-instance` 启动新版本；启动时 `cleanupAfterUpdate` 删旧文件。线路同下载订阅（`subRoutes`）。
  - 自动检查：安卓打开 App 20 秒后、连接成功后（之前没查到时）；电脑版启动 1 分钟后、之后每 12 小时。失败都静默，手动检查才报错。所有失败提示都要带「需要能连上 GitHub，建议先连接 EasyClash」。
- **网络状态悬浮球（v1.0.32，仅 Windows）**：来自维护者的独立小工具 NetGateShow（`D:\NetGateShow`），代码搬进 `desktop/floatball/`（`ball.go` 窗口与绘制、`net.go` 查出口 IP，ipwho.is 优先、ip-api.com 兜底、`win32.go` 系统调用），由 `floatball_windows.go` 按设置 `floatBall`（默认关）启停；macOS 的 `floatball_darwin.go` 是空实现，界面按状态里的 `floatBallSupported` 隐藏开关。展开后的「线路」「节点」两行（`Node.Text` / `Node.Detail`）每 5 秒调 `App.floatNode()`：EasyClash 已连接且（TUN 开着或系统代理指向本软件的端口）才显示节点；否则显示「未使用代理」或「其他代理软件（地址）」。右键「隐藏悬浮球」会把设置关掉。悬浮球自己的位置等存在数据目录的 `floatball.json`。**`floatball/win32.go` 的 `call()` 必须带 `//go:uintptrescapes`**：参数里有 `uintptr(unsafe.Pointer(&局部变量))`，少了这条指令，栈搬家后 Windows 会写进已释放的旧栈、破坏别的 goroutine（v1.0.32 就因此崩溃，崩溃记录是 `adjustpointers` / `invalid pointer found on stack`）。以后自己包装 Windows 接口调用都要这样做。安卓没有这个功能，不用同步。
- **教训：状态栏图标和通知颜色不要指望。** v1.0.34 做过「状态栏小图标轮换显示国家 / 延迟 + 通知卡片按延迟上色」，维护者的荣耀手机（MagicOS）两样都不显示：状态栏用的是 App 的彩色桌面图标，`setColorized` 也被忽略。v1.0.35 整个删掉了（旧设置 `statusIconCycle`、`statusIconSeconds` 会被忽略）。钥匙形的 VPN 图标是系统画的，App 改不了。
  - **v1.0.42 的替代做法（仅安卓）**：既然整张卡片的背景色改不了，就在通知上放一个**按延迟变色的圆形大图标**（`EasyClashVpnService.delayIcon`：≤150 ms 绿、≤300 ms 黄、更慢或超时红、未测灰，圆里写毫秒数；直连 / 拒绝不画，位图按颜色和数字缓存），同时通知标题里**不再显示国旗**（地区名前不加旗帜，节点名里的旗帜 emoji 由 `stripFlags` 去掉，日志里的地区名不动）。大图标在荣耀 MagicOS 上能不能显示，要在真机上确认；延迟文字前同时带 🟢🟡🔴⚪ 圆点（`delayDot`，分档与图标一致），图标不显示时也能看出好坏；不要再换回 `setColorized`。
- **桌面「打开 Claude」图标（v1.0.36，仅安卓）**：高级页「通知与快捷开关」里的按钮用 `ShortcutManagerCompat.requestPinShortcut` 创建固定快捷方式（图标就是手机上 Claude App 自己的图标，**不要自己加角标**：桌面本身会给 App 创建的快捷方式叠上该 App 的小标，v1.0.36 自己加了一个，结果出现两个错开的小标，v1.0.37 去掉；打开 App 时 `refreshPinned` 会用 `updateShortcuts` 把已放在桌面上的图标刷新），指向 `ui/ClaudeGateActivity`（透明窗口 + 居中卡片）：显示 EasyClash 状态、Claude 会走的线路（开着「国际 AI 服务强制走代理」时从主组往下找，否则按首页模式）、出口 IP（连接时经内核本地端口查 ipwho.is，失败用 ip-api.com，和电脑版悬浮球相同），并提醒：没连接、不经代理、Claude 被「应用」页排除、出口在 Claude 不服务的地区（`UNSUPPORTED`：CN、HK、MO、RU 等）。「打开」用 `getLaunchIntentForPackage("com.anthropic.claude")`，没装就跳应用商店。荣耀等系统要用户允许「创建桌面快捷方式」权限。
- **教训：查询服务的「IP 所在地」不可靠，不要据此自动切节点。** v1.0.38 做过「锁定地区时先经候选节点查出口 IP，国家对得上才切」，起因是看到标「日本」的节点被查成香港。实测（2026-11，经该节点测到 AWS 东京 / 香港 / 新加坡的延迟）证明节点实际在日本，是 ip-api.com 按 IP 登记信息（APNIC 登记为 HK）报错了；各家结果也不一致（ip-api、ipapi.co、IP2Location 报香港，ipwho.is、ip.sb 报日本）。v1.0.39 把这个功能整个去掉，出口查询改成 **ipwho.is 优先、ip-api.com 兜底**（安卓 `ClaudeGateActivity.queryExit`、电脑版 `floatball/net.go`）。v1.0.38 钉住的节点会被内核记到以后的连接，所以 `applyRegionLock` 每次连接都对所有地区组 `unfix`（`DELETE /proxies/组`）。真要判断节点实际位置，可靠的办法是经节点测到各地已知机房的延迟，而不是查 IP 库。
- **Claude 联网前先确认（v1.0.40，仅安卓，默认关）**：只有设置 `claudeConfirm` 开着、**并且桌面上有「打开 Claude」固定快捷方式**（`ClaudeGateActivity.isPinned`，没有放行入口就不看管 Claude）时才生效。配置里加选择组 `EasyClash·Claude 放行`（REJECT / 主组，界面不显示），`CLAUDE_DOMAINS`（claude.ai、claude.com、anthropic.com、claudeusercontent.com、clau.de）的 `DOMAIN-SUFFIX` 规则指向它，排在国际 AI 服务规则前；平时选 REJECT，检查卡片点「打开」后 `ClaudeGuard.allow` 切到主组，到时（`claudeAllowMinutes`：0 = 直到锁屏，30，120）`lock` 切回 REJECT 并断开已有的 Claude 连接。按域名挡、不分 App，只在规则模式起作用。服务每 20 秒检查：图标被删就放行并停止看管；开了但还没图标，等图标出现后自动重载生效。另外服务运行时监听 Claude 安装 / 升级，`refreshPinned` 让「打开 Claude」图标跟着换。**v1.0.41 加可选无障碍服务 `vpn/ClaudeWatchService`**（和 To Claude 的 `GateService` 同一做法：只收窗口切换事件、只看包名、不读内容）：看管生效（`ClaudeGuard.active`）且当前挡住时，Claude 一到前台（多任务、原版图标、通知）就带 `EXTRA_INTERCEPT` 弹 `ClaudeGateActivity`：「打开」= 放行并 finish 露出 Claude，「取消」/返回 = 回桌面。原因：后台 VPN 服务不能弹界面（安卓后台启动 Activity 限制）。v1.0.40 的「被挡住时发通知」在 v1.0.41 去掉（维护者决定只留无障碍方式）；没开无障碍时只能从「打开 Claude」图标进去放行。
- 一键推荐之类的功能**不接任何 AI**（维护者决定：不上传用户的 App 列表）。
- **内核版本**：mihomo 固定为 `v1.19.33`（`build.yml` 的 `MIHOMO_VERSION`、`desktop/go.mod`）。电脑版的 `core.go` 用到了它的地理数据库更新接口，升级内核要两边一起测。`core/go.mod` 里写的 v1.19.12 已经过时，编译时会被 CI 覆盖。

## 验证

- 唯一的自动测试是 macOS 冒烟测试（CI 里）。安卓版和 Windows 版只能保证编译通过，功能要装到真机上看。
- 本地快速检查：`node --check desktop/ui/app.js`；`gofmt -l desktop core`。
- 中文 Windows 上，`.ps1` 脚本必须保存为 UTF-8 BOM。

## 维护者与环境

- 仓库：`icangotoanywhere/EasyClash`，默认分支 `main`。界面文字和文档都用中文。
- 维护者本机 Windows 的 `D:\EasyClash` 里有签名密钥原件（`signing\`）和完整的交接文档（`项目交接文档.md`）。
- 维护者的偏好：发布全部走云端；AI 在维护者电脑上只通过文件后台操作，不用鼠标点桌面。
