# EasyClash

一个极简的 Clash（mihomo 内核）客户端，有安卓、Windows、macOS 三个版本。**只做必要的事，每个按钮旁边都有一句人话说明。**

| 平台 | 下载 | 说明 |
|---|---|---|
| 安卓 | [⬇️ EasyClash.apk](../../releases/latest/download/EasyClash.apk) | arm64，安卓 8.0 以上；装不上请先允许「安装未知应用」 |
| Windows | [⬇️ EasyClash-Windows.zip](../../releases/latest/download/EasyClash-Windows.zip) | 解压后双击 `EasyClash.exe`，免安装，Windows 10 / 11 |
| macOS | [⬇️ EasyClash-macOS.dmg](../../releases/latest/download/EasyClash-macOS.dmg) | Intel 和 M 系列芯片通用，macOS 12 以上；第一次打开见[说明](desktop/README.md#macos-第一次打开) |

以上链接永远指向最新版本，历史版本见 [Releases](../../releases)。安装包全部由 GitHub Actions 在云端编译；装好以后在 App 里就能一键升级，订阅和设置都保留。

## 为什么又做一个 Clash 客户端

现有的客户端功能很强，但对普通用户门槛不低：覆写、YAML、策略组……想做一件简单的事，得先学一堆名词。EasyClash 把常用操作压缩成五个页面（首页、订阅、节点、应用、高级），复杂的东西收进「高级」页，看不懂的地方点 ⓘ 就有解释。

更重要的是，它把很多「本该自动做好」的事情做成了默认：AI 服务不漏直连、出口国家不乱跳、测速不白白浪费、两条网络一起用。下面逐条说明。

## 独特功能

### 1. 锁定出口国家，所有走代理的流量都留在这个国家

很多服务（Claude、ChatGPT 等 AI 服务、绑定地区的账号、流媒体、支付工具）要求出口 IP 稳定在同一个国家，突然换国家容易触发风控。

EasyClash 按节点名自动把订阅里的节点分成「🇯🇵 日本」「🇸🇬 新加坡」等地区组。首页点一下国家，**所有走代理的流量**——包括订阅里给 Claude、ChatGPT、Netflix 等单独设的分流组——都固定从这个国家出去，并在该国节点里自动挑最快的。节点坏了只会换同国的另一个，不会跳到别的国家；「全局」模式下也一样生效。

### 2. 国际 AI 服务强制走代理，绝不直连（默认开）

ChatGPT、Claude、Gemini、Perplexity、Grok、Copilot 等网站的连接一律走代理（就是首页锁定的出口国家）。不管订阅规则怎么写、策略组里选没选直连，万一某条连接要直连，都会被改走代理；代理不可用就直接打不开，**绝不退回直连暴露真实 IP**。App 和浏览器里用都受保护，只按域名判断，不拖慢网速。

### 3. 按需测速：网速好时少测，慢了才测（v1.0.46 起）

不再每隔几分钟把整个地区的节点测一遍：

- 平时每 30 秒只测一下**当前在用**的节点。Windows 开着悬浮球时，直接用悬浮球的检测结果，不重复测。
- 当前节点超时或慢于 3 秒时，**立即**重测整个地区，换到最快的节点。
- 连续两次重测，最快的节点也慢于 3 秒，说明是网络本身慢（比如晚高峰的校园网），多测也没用，改为按「网速慢时的测速间隔」测，测出快节点就恢复。

### 4. 两条网络一起用

- **电脑版：两路网络并行。** 有线和 Wi-Fi 同时连着时（Mac 上也可以是 iPhone USB 共享），每个节点两路都试，自动用更快的那一路；一路断了自动只用另一路，新连上的一路 20 秒内自动加入。不改系统网络设置，也不需要管理员权限。
- **安卓版：移动、Wi-Fi 双网并联。** 同时连着 Wi-Fi 和移动数据时两路都用上：Wi-Fi 优先，Wi-Fi 那一路不通或太慢时，才用移动数据兜底；Wi-Fi 恢复后自动切回。节点名带「·移动网络」时，说明正在耗移动流量。

### 5. 出境直连失败自动转代理（默认开）

有些境外网站按规则是直连的（例如微软服务，或订阅规则没覆盖到的境外地址），偶尔会连不上。直连失败时自动改走代理再试一次，同一网站失败一次就记住、之后直接走代理。国内网站和局域网不重试。

方向只有「直连 → 代理」：**代理连不上时，绝不偷偷改用直连。**

### 6. 微软服务走国内（含必应国内版，默认开）

微软的服务在国内都能直连，而且直连更快更稳：必应、Office / Microsoft 365、Outlook、OneDrive、Teams、Windows 更新、微软商店、Xbox 等一律直连，切换出口国家也不会变成当地版必应。Copilot（国内不提供服务）和 GitHub（国内直连不稳）除外，照常走代理。

### 7. 解决 Google Play 下载一直「等待中」（默认开）

Play 页面能打开、一下载就卡在「等待中」——原因是下载优先走 QUIC（UDP 443），很多线路对 UDP 支持不好。EasyClash 默认拦截 QUIC，让它回退到普通 TCP，装上就好。

### 8. 分流规则与地理数据库：装上即用

- 订阅自带的分流规则原样使用；订阅引用的在线规则集**固定经代理下载**（它们大多放在国外网站上，直连常常下载失败、规则形同虚设）。
- 订阅没带规则时，自动补一套基础分流：局域网、国内网站、国内 IP 直连，其余走代理。
- GeoIP / GeoSite / ASN 地理数据库已打包在安装包里，默认每 7 天自动检查更新，也可在「高级」页手动更新。
- 界面上香港、澳门、台湾一律显示为中国香港、中国澳门、中国台湾。

## 各平台的小工具

### 安卓

- **常驻通知**：标题是当前节点；延迟前带彩色圆点（🟢 150 ms 内、🟡 150～300 ms、🔴 更慢或超时、⚪ 未测），还有一个圆里写着毫秒数的变色图标，锁屏上也能一眼看出线路好坏；带「测速」按钮。
- **「打开 Claude」桌面图标**：从它进 Claude 前，先弹出检查卡片，显示 EasyClash 是否连接、Claude 会走哪条线路、当前出口 IP 和所在地；没连接、不经代理、出口在 Claude 不服务的地区（如中国大陆、香港、澳门、俄罗斯）时会提醒。
- **Claude 联网前先确认**（默认关）：平时挡住 Claude 的网络连接，看过检查卡片、点了「打开」才放行，放行时长可选。可选的无障碍服务只接收「哪个 App 到了前台」，不读屏幕内容。
- **后台常驻**：检测电池优化和「始终开启的 VPN」，一键跳到对应系统设置，并按手机品牌提示「自启动」在哪里开；被系统杀掉后自动重连。
- 下拉菜单磁贴一键开关；长按桌面图标直接「连接」「断开」。

### Windows

- **系统代理或 TUN 虚拟网卡**两种接管方式；TUN 能接管不读系统代理的程序（例如一些用 Go 写的程序）。
- **网络状态悬浮球**（默认关）：桌面小球显示出口 IP 所在地和网速，双击展开看当前线路和节点；没走 EasyClash 时显示「未使用代理」或「其他代理软件（地址）」，同时开着别的代理软件时一眼就能分清。
- 托盘常驻、分程序代理、开机自启。

### macOS

- 常驻菜单栏，控制面板在浏览器里打开；系统代理模式（会设置 Wi-Fi、以太网等每个网络服务）。
- 每个版本发布前都在 GitHub 的云端 Mac 上自动测试一遍：连接、系统代理、断开恢复、异常退出恢复、`clash://` 链接等。

电脑版的详细说明见 [desktop/README.md](desktop/README.md)。

## 功能一览

| 页面 | 功能 |
|---|---|
| 首页 | 一键连接 / 断开；规则 / 全局 / 直连；按国家锁定出口；单地区或全部地区测速；实时速度 |
| 订阅 | 添加机场链接（支持 `clash://` 一键导入、剪贴板、本地 .yaml）；更新、重命名、删除；流量与到期显示 |
| 节点 | 树状显示策略组（主组 → 子组 → 节点），测速，手动切换 |
| 应用 | 安卓分应用代理、电脑分程序代理：全部 / 仅选中 / 排除选中 |
| 高级 | 分流规则与地理数据库状态；国际 AI 服务强制走代理、微软服务走国内、出境直连失败自动转代理、拦截 QUIC、两路网络并行（电脑）/ 移动、Wi-Fi 双网并联（安卓）、网速慢时的测速间隔、IPv6、DNS、TUN、本地代理端口；附加规则、YAML 覆写；日志与连接；版本与更新 |

## 升级与安装须知

- **App 内一键升级**：「高级」页 →「版本与更新」，有新版本时首页也会提醒。升级包从 GitHub 下载，请保持能连上 GitHub（建议先连接 EasyClash）。
- 安卓版 v1.0.25 起使用固定签名，之后的版本都能直接覆盖升级；从 v1.0.24 或更早升级时需要先卸载旧版一次。
- 本软件**不含任何节点**，所有线路来自你自己的订阅。

## 隐私

- 出口 IP 查询（安卓「打开 Claude」卡片、Windows 悬浮球）会访问 ipwho.is，失败再用 ip-api.com，这两个网站会看到你的出口 IP。除此之外，软件自己只访问 GitHub（检查更新）、订阅里写的规则集下载地址，以及地理数据库的更新地址。
- 不收集、不上传任何使用数据，也不调用任何 AI 服务。
- 电脑版的界面服务只监听本机，并要求启动时随机生成的令牌。

## 技术说明

- 内核：[mihomo](https://github.com/MetaCubeX/mihomo) v1.19.33。安卓版用 gomobile 编成 `core.aar`，在 App 进程内运行，TUN 由 VpnService 建立后交给内核；电脑版是纯 Go 程序，内核以库的形式在进程内运行。
- 界面：安卓 Kotlin + Jetpack Compose；电脑版是内嵌网页（Windows 用 WebView2 窗口，macOS 用浏览器）。查询和控制都走内核自带的 REST 接口。
- 「出境直连失败转代理」和「AI 服务禁止直连」在内核的直连出口处实现（`core/fallback.go`、`desktop/fallback.go`），对规则直连、策略组选直连、兜底直连都有效。
- 安卓的移动网络兜底需要内核把节点的 `interface-name` 交给 App 绑定网络，编译时由 `core/patch_mihomo.py` 给 mihomo 打一个小补丁。
- 安卓只打包 arm64。

## 自己编译

### GitHub Actions（推荐）

Fork 后在 Actions 里手动运行 **Build**，产物（APK、Windows zip、macOS dmg）在 Artifacts 里。没配发布密钥时，云端编出的 APK 用临时 debug 签名，只能用来自测。

### Windows 本机一键脚本（安卓版）

1. 克隆本仓库到不含中文和空格的路径（如 `D:\EasyClash`）。
2. 右键 `setup-windows.ps1` → **使用 PowerShell 运行**。首次约 20～40 分钟（下载 JDK、Android SDK/NDK、Go），之后 `.\setup-windows.ps1 -BuildOnly` 只编译。
3. 产物是根目录的 `EasyClash.apk`。工具都装在 `%USERPROFILE%\easyclash-tools`，删掉即卸载。

电脑版的编译方法见 [desktop/README.md](desktop/README.md#编译)。

### 发布新版本（维护者）

改 `app/build.gradle.kts` 里的 `versionCode` / `versionName`，可选写一份 `release-notes/v版本号.md`，推到 main 即可：Actions 编译三个平台（macOS 版还会自动测试），用仓库 Secrets 里的发布密钥给 APK 签名并核对证书指纹，全部通过后自动发布 Release。版本号没变的推送只编译、不发布。开发约定见 [CLAUDE.md](CLAUDE.md)。

- 发布密钥在仓库 Secrets（`ANDROID_KEYSTORE_B64` 等四项），原件在维护者本机。**丢了密钥就再也发不出能覆盖升级的版本，务必异地备份。**

### 要点

- 安卓内核必须带 `-tags with_gvisor,cmfa` 编译：`cmfa` 是 mihomo 为非 root 安卓客户端准备的开关，没有它 TUN 启动必失败（表现为「已连接但所有流量为 0」）。
- gomobile 最新版要求 Go ≥ 1.26，并要求 `golang.org/x/mobile` 在模块依赖里：用 `go get -tool golang.org/x/mobile/cmd/gobind@latest` 登记。
- 中文 Windows：`.ps1` 脚本需保存为 UTF-8 BOM；javac 需 `-encoding UTF-8`。

## 许可

GPL-3.0。内核 mihomo 为 GPL-3.0，本项目随之采用同一许可。

## 致谢

[mihomo](https://github.com/MetaCubeX/mihomo) · [sing-tun](https://github.com/SagerNet/sing-tun) · [meta-rules-dat](https://github.com/MetaCubeX/meta-rules-dat) · [Twemoji Country Flags](https://github.com/talkjs/country-flag-emoji-polyfill)
