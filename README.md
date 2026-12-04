# EasyClash

一个极简的 Clash（mihomo 内核）客户端，安卓、Windows、macOS 都有：**只做必要的事，每个按钮旁边都有一句人话说明。**

| 平台 | 下载 | 说明 |
|---|---|---|
| 安卓 | [⬇️ EasyClash.apk](../../releases/latest/download/EasyClash.apk) | arm64，安卓 8.0 以上；装不上请先允许"未知来源" |
| Windows | [⬇️ EasyClash-Windows.zip](../../releases/latest/download/EasyClash-Windows.zip) | 解压后双击 `EasyClash.exe`，免安装，Windows 10 以上 |
| macOS | [⬇️ EasyClash-macOS.dmg](../../releases/latest/download/EasyClash-macOS.dmg) | Intel 和 M 系列芯片通用，macOS 12 以上；第一次打开要在「隐私与安全性」里点「仍要打开」，见[说明](desktop/README.md#macos-第一次打开) |

以上链接永远指向最新版本；历史版本见 [Releases](../../releases)。所有文件由 GitHub Actions 在云端自动编译；安卓版从 v1.0.25 起用固定的发布密钥签名，可直接覆盖升级。

## 为什么又做一个 Clash 客户端

市面上的客户端功能强大，但对普通用户来说门槛不低：覆写、YAML、策略组……名词一堆，想干一件简单的事得先学半天。EasyClash 把常用操作压缩成五个页面，复杂的东西收进「高级」页，看不懂的地方点 ⓘ 就有解释。

## 三个特别之处

**1. 锁定出口国家，自动用该国最快节点**
很多服务（账号绑定地区的网站、流媒体、支付工具）要求你的出口 IP 稳定在同一个国家。EasyClash 按节点名自动把订阅里的节点分成「🇸🇬 新加坡」「🇯🇵 日本」等地区组，首页点一下国家，所有走代理的流量（包括订阅里单独分流的 Claude、ChatGPT、Gemini、Netflix 等）就都固定在那个国家内自动挑最快的节点——节点坏了换同国的另一个，不会跳到别的国家去。（Claude用户狂喜）还能单独对当前地区手动测速、立即切换。

锁定后每隔几分钟自动重测一次该地区的节点，始终用最快的那个；间隔（分钟）在高级页可改。

**2. 解决 Google Play 下载一直"等待中"**
国内用户常见的怪事：Google Play 页面能打开，一下载 App 就卡在"等待中"，关掉代理反而能下。原因是 Play 下载优先走 QUIC（UDP 443），很多线路对 UDP 支持不好。EasyClash 默认拦截 QUIC 让它回退到普通 TCP，顺手把 Play 的下载域名直连——装上就好，不用改规则。

**3. 微软服务走国内（含必应国内版）**
微软的服务在国内都能直连，而且直连更快更稳。开启这个选项后必应、Office / Microsoft 365、Outlook、OneDrive、Teams、Windows 更新、微软商店、Xbox 等一律直连，切换代理国家也不会变成当地版本的必应。Copilot（国内不提供服务）和 GitHub（国内直连不稳）除外，照常走代理。默认开启，想用国际版必应关掉即可。

另外还有一道保险：**出境直连失败自动转代理**。有些境外网站按规则是直连的（例如微软服务，或订阅规则没覆盖到、说不清会不会被墙的境外地址），万一直连连不上，自动改走代理再试一次，同一个网站失败过一次就记住、之后直接走代理。国内网站不重试；也只会"直连→代理"，代理连不上时绝不偷偷改用直连，不会暴露你的真实 IP。默认开启。

还有一道：**国际 AI 服务强制走代理**。ChatGPT、Claude、Gemini、Perplexity、Grok 等网站的连接一律走代理（首页选的出口地区），绝不直连——不管订阅规则怎么写，万一要直连也会改走代理，代理不可用就直接打不开，不会暴露你的真实 IP。App 和浏览器里用都受保护，只按域名判断，不拖慢网速。默认开启。

## 功能一览

| 页面 | 功能 |
|---|---|
| 首页 | 一键连接/断开；规则 / 全局 / 直连；按国家锁定出口；单地区或全部地区测速；实时速度 |
| 订阅 | 添加机场链接（支持 `clash://` 一键导入、剪贴板、本地 .yaml）；更新、重命名、删除；流量与到期显示 |
| 节点 | 树状显示策略组（主组 → 子组 → 节点），延迟测速，手动切换 |
| 应用 | 全部 / 仅选中 / 排除选中 三种分应用代理模式 |
| 高级 | 分流规则与地理数据库状态（生效规则数、规则集下载情况、数据库日期）；拦截 QUIC、IPv6、DNS、TUN 栈、本地代理端口、微软服务走国内、出境直连失败自动转代理、国际 AI 服务强制走代理、网速慢时的测速间隔；附加规则；YAML 覆写；内核日志与连接查看 |

另外：系统下拉菜单磁贴一键开关；长按桌面图标直接「连接」「断开」；常驻通知、「打开 Claude」小工具、后台常驻等见下文「安卓版的通知与小工具」。

### 分流规则与地理数据库：装上即用

- **规则**：订阅自带的分流规则原样使用；订阅引用的在线规则集（Netflix、ChatGPT、广告拦截、国内网站列表等）由内核自动下载、定期更新，并且**固定经代理下载**——这些规则集大多放在国外网站上，直连常常下载失败、规则集等于没有。订阅没带规则时，自动补一套基础分流（局域网、国内网站、国内 IP 直连，其余走代理）。
- **地理数据库**：GeoIP（IP 归属国家）、GeoSite（网站分类）、ASN（IP 所属运营商）已打包在安装包里，和其他 Clash 客户端里的 GeoIP 功能是同一套东西。默认每 7 天自动检查更新（只更新当前规则用得到的），也可在「高级」页手动更新。

## 安卓版的通知与小工具

### 常驻通知：延迟好坏一眼看清

连接后通知栏里一直有一条 EasyClash 通知，锁屏上也能看到：

- **标题**是当前正在用的节点（锁定了出口地区时，前面带地区名，如「日本 · 节点名」）。
- **延迟前面有一个彩色圆点**：🟢 150 ms 以内，🟡 150～300 ms，🔴 更慢或超时，⚪ 还没测过；后面是实时上传 / 下载速度。
- **按延迟变色的圆形图标**：圆里写着当前延迟的毫秒数，颜色和上面的圆点一致，一眼就能看出线路好不好。直连 / 拒绝时不显示。（v1.0.42 起）
- **「测速」按钮**：锁定了出口地区时，重测该地区所有节点并自动切到最快的；没锁定就只测当前节点。「断开」按钮默认隐藏，免得误触，想要可以在高级页打开。

整张通知卡片的背景色是系统画的，很多手机系统不允许应用修改，所以用图标和圆点来表示好坏。

### 「打开 Claude」小工具

在高级页「通知与快捷开关」里点一下，就能在桌面创建一个「打开 Claude」图标（图标就是你手机上 Claude 自己的图标）。以后从它进 Claude，会先弹出一张检查卡片：

- EasyClash **有没有连接**；
- Claude 的流量**会走哪条线路**；
- 当前**出口 IP 和所在地**（连接时通过 ipwho.is 查询，失败再用 ip-api.com；这两个查询网站会看到你的出口 IP）；
- 出现这些情况会**提醒**：没连接、不经过代理、Claude 被「应用」页排除了、出口地区 Claude 不提供服务（如中国大陆、香港、澳门、俄罗斯等）。

确认没问题，点「打开」才会拉起 Claude；没装 Claude 就跳到应用商店。部分手机（例如荣耀）需要先允许「创建桌面快捷方式」权限。

**Claude 联网前先确认**（默认关，桌面上有「打开 Claude」图标后才能打开）：平时按域名挡住 Claude 的网络连接，看过检查卡片、点了「打开」才放行，放行时长可选「直到锁屏」「30 分钟」「2 小时」，到时自动重新挡住。只在「规则」模式下起作用。

**可选的无障碍服务**：打开后，不管从多任务、Claude 原图标还是通知进入 Claude，只要它还在被挡着，就会立刻弹出检查卡片。这个服务只接收「哪个 App 来到了前台」的通知，不读取屏幕内容，也不收集、不上传任何信息；需要你在系统「无障碍」里手动打开，高级页有按钮直达和步骤说明。

### 后台常驻

高级页「后台常驻」会检测电池优化和「始终开启的 VPN」，一键跳到对应的系统设置，并按手机品牌提示「自启动」在哪里开。被系统杀掉后会自动重新拉起并重连。

## 电脑版（Windows / macOS）

同一套思路的电脑版，两个平台共用 `desktop/` 里的一份 Go 源码，功能（锁定出口地区、分程序代理、微软服务走国内……）与安卓版一致：

- **Windows**：独立窗口（WebView2），系统代理或 TUN 模式，托盘常驻；另有「网络状态悬浮球」，见下文。
- **macOS**：常驻顶部菜单栏，控制面板在浏览器里打开，系统代理模式。每个版本发布前都会在 GitHub 的云端 Mac 上自动测试一遍（连接、系统代理、断开恢复、异常退出恢复、`clash://` 链接等）。

详见 [desktop/README.md](desktop/README.md)。自己编译：Windows 运行 `desktop\build-windows.ps1`，macOS 运行 `desktop/build-macos.sh`。

### Windows 网络状态悬浮球

在「高级」页打开「网络状态悬浮球」（默认关闭），桌面上会出现一个可以拖动的小球，随时告诉你现在上网走的是什么线路：

- **平时**：小球上显示出口 IP 所在地和实时网速。
- **双击展开**：多显示「线路」和「节点」两行。EasyClash 已连接时，显示当前走的线路和节点；没有走 EasyClash 时，显示「未使用代理」，或者「其他代理软件（地址）」——比如你同时开着别的代理软件时，一眼就能分清现在到底是谁在代理。
- **右键「隐藏悬浮球」**即关闭，下次要用再到高级页打开；小球的位置会记住。
- 出口 IP 通过 ipwho.is 查询，失败再用 ip-api.com。macOS 版没有这个功能。

这个悬浮球最早是作者的独立小工具 NetGateShow，现在已经并入 EasyClash。

## 升级与安装须知

- **App 内一键升级（v1.0.31 起，三个版本都支持）**：「高级」页 →「版本与更新」，有新版本时首页也会提醒。升级从 GitHub 下载，请保持能连上 GitHub（建议先连接 EasyClash）；订阅和设置都会保留。v1.0.30 及更早的版本需要手动下载安装一次 v1.0.31。
- **安卓版从 v1.0.24 或更早版本升级到 v1.0.25 时，需要先卸载旧版再安装**（安装包换了固定签名，订阅和设置需要重新添加）；之后的版本都可以直接覆盖升级。

## 技术说明

- 内核：[mihomo](https://github.com/MetaCubeX/mihomo)，通过 gomobile 编成 `core.aar` 在 App 进程内运行，TUN 由 VpnService 建立后把文件描述符交给内核。
- 界面：Kotlin + Jetpack Compose，所有查询和控制走内核自带的 RESTful 接口。Go 侧只有一个文件（`core/core.go`，启动/停止/重载/保护套接字），升级内核几乎不用改代码。
- 只打包 arm64。
- 本软件不含任何节点，所有线路来自你自己的订阅。

## 自己编译

### Windows 一键脚本

1. 克隆或下载本仓库到一个不含中文和空格的路径（如 `D:\EasyClash`）。
2. 右键 `setup-windows.ps1` → **使用 PowerShell 运行**。首次约 20～40 分钟（下载 JDK、Android SDK/NDK、Go），之后 `.\setup-windows.ps1 -BuildOnly` 只编译。
3. 产物：根目录 `EasyClash.apk`。所有工具装在 `%USERPROFILE%\easyclash-tools`，删掉即卸载。

### GitHub Actions

Fork 后在 Actions 里手动运行 **Build**，产物（APK、Windows zip、macOS dmg）在 Artifacts。没配发布密钥时，云端编出的 APK 用临时 debug 签名，只用来检查能否编译。

### 发布新版本（维护者）

改 `app/build.gradle.kts` 里的 `versionCode` / `versionName`，可选地写一份 `release-notes/v版本号.md` 作为发布说明，推到 main 即可：GitHub Actions 编译三个平台（macOS 版还会自动测试），安卓版用仓库 Secrets 里的发布密钥签名并核对证书指纹，全部通过后自动发布 Release。版本号没变的推送只编译、不发布。

- 发布密钥：仓库 Secrets `ANDROID_KEYSTORE_B64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD`；原件在维护者本机 `D:\EasyClash\signing`。**丢了密钥就再也发不出能覆盖升级的版本，务必异地备份。**
- 本机编译时，`app/build.gradle.kts` 会自动读 `D:\EasyClash\signing\keystore.properties`（或环境变量 `EASYCLASH_KEYSTORE_PROPS` 指向的文件）用同一把密钥签名。

### 要点

- 内核必须带 `-tags with_gvisor,cmfa` 编译：`cmfa` 是 mihomo 为非 root 安卓客户端准备的开关，没有它 TUN 启动必失败（表现为"已连接但所有流量为 0"）。
- 中文 Windows：脚本需 UTF-8 BOM；javac 需 `-encoding UTF-8`；下载用系统 `curl.exe`。
- gomobile 最新版要求 Go ≥ 1.26，并要求 `golang.org/x/mobile` 在模块依赖里：用 `go get -tool golang.org/x/mobile/cmd/gobind@latest` 登记，否则 `go mod tidy` 会把它删掉、`gomobile bind` 报 missing golang.org/x/mobile。

## 许可

GPL-3.0。内核 mihomo 为 GPL-3.0，本项目随之采用同一许可。

## 致谢

[mihomo](https://github.com/MetaCubeX/mihomo) · [sing-tun](https://github.com/SagerNet/sing-tun) · [meta-rules-dat](https://github.com/MetaCubeX/meta-rules-dat)
