package main

// 多路网络并行（v1.0.48 两路，v1.0.50 起最多三路；Windows + Mac）：电脑同时连着几路网络时（有线、Wi-Fi、
// 笔记本内置移动网络、手机 USB 共享），把订阅里的每个节点按路数复制，分别用 interface-name 绑到各块网卡上，
// 都放进地区自动组一起测速，哪一路、哪个节点快就用哪个；某一路断了，它那份节点测不通，自动只用其余几路。
// 只影响走代理的流量（EasyClash 连节点服务器的那条线），国内直连仍走系统默认出口，不改系统网络设置。
// 订阅里 proxy-providers 提供的节点不复制（只复制订阅直接写出的节点）。
// 只选最快的一路，不做「多路叠加带宽」（负载均衡）。

import (
	"context"
	"sort"
	"strings"
	"sync"
	"time"
)

// NetPath 一路可用的网络
type NetPath struct {
	Name  string // 网卡名称（内核 interface-name 用的名字，如「以太网」「WLAN」「en0」）
	Kind  string // 有线 / Wi-Fi / 移动网络 / 手机共享
	Addr  string // 本机 IPv4 地址（显示用）
	Label string // 复制出的节点名后缀
}

var (
	dualMu   sync.Mutex
	dualUsed []NetPath // 当前配置里实际用上的几路（没启用为空）
	dualSeen []NetPath // 最近一次检测到的可用网络
)

// pickNetPaths 从检测到的网络里挑出要并用的几路（最多 maxNetPaths 路）：同一块网卡只算一次，
// 先排有线和移动网络、再排 Wi-Fi（同类多块时按系统列出的顺序）；不到两路返回 nil（只有一路就照常单路）
const maxNetPaths = 3

func pickNetPaths(all []NetPath) []NetPath {
	order := map[string]int{"有线": 0, "移动网络": 1, "手机共享": 2, "Wi-Fi": 3}
	seen := map[string]bool{}
	var out []NetPath
	for _, p := range all {
		if !seen[p.Name] {
			seen[p.Name] = true
			out = append(out, p)
		}
	}
	sort.SliceStable(out, func(a, b int) bool { return order[out[a].Kind] < order[out[b].Kind] })
	if len(out) > maxNetPaths {
		out = out[:maxNetPaths]
	}
	if len(out) < 2 {
		return nil
	}
	count := map[string]int{}
	for _, p := range out {
		count[p.Kind]++
	}
	for i := range out {
		out[i].Label = out[i].Kind
		if count[out[i].Kind] > 1 { // 同类多块，用网卡名区分
			out[i].Label = out[i].Kind + "·" + out[i].Name
		}
	}
	return out
}

// dualCopies 按两路网络复制节点，返回新节点（追加到 proxies）和它们的名字（地区组用）
func dualCopies(proxies []any, paths []NetPath) (extra []any, names []string) {
	for _, p := range proxies {
		m := asMap(p)
		n := str(m["name"])
		if m == nil || n == "" {
			continue
		}
		for _, np := range paths {
			c := make(map[string]any, len(m)+1)
			for k, v := range m {
				c[k] = v
			}
			c["name"] = n + " ·" + np.Label
			c["interface-name"] = np.Name
			delete(c, "routing-mark")
			extra = append(extra, c)
			names = append(names, str(c["name"]))
		}
	}
	return
}

// dualNetSummary 界面上显示的当前状态
func dualNetSummary(st Settings) string {
	dualMu.Lock()
	used, seen := dualUsed, dualSeen
	dualMu.Unlock()
	if !st.DualNet {
		return ""
	}
	desc := func(ps []NetPath) string {
		var s []string
		for _, p := range ps {
			s = append(s, p.Kind+"「"+p.Name+"」"+p.Addr)
		}
		return strings.Join(s, "，")
	}
	if len(used) >= 2 {
		return "正在同时使用 " + itoa(len(used)) + " 路：" + desc(used)
	}
	if len(seen) == 0 {
		return "目前只检测到一路网络（或还没连接），先按单路使用；第二路连上后会自动加入"
	}
	return "目前只检测到一路网络：" + desc(seen) + "；第二路连上后会自动加入"
}

func pathKey(ps []NetPath) string {
	var k []string
	for _, p := range ps {
		k = append(k, p.Name)
	}
	sort.Strings(k)
	return strings.Join(k, "|")
}

// dualNetWatch 连接期间每 20 秒看一次网络：开着「多路网络并行」、而能用的几路和当前配置里的不同（新连上了一路，
// 或换了网卡）、且至少有两路时重载配置。少了一路不重载——它那一半节点测不通，自动只用另一路，免得来回重载断连接。
func (a *App) dualNetWatch(ctx context.Context, api *CoreAPI) {
	for {
		select {
		case <-ctx.Done():
			return
		case <-time.After(20 * time.Second):
		}
		if a.API() != api || !a.store.Settings().DualNet {
			continue
		}
		seen := detectNetPaths()
		dualMu.Lock()
		dualSeen = seen
		used := dualUsed
		dualMu.Unlock()
		want := pickNetPaths(seen)
		if len(want) >= 2 && pathKey(want) != pathKey(used) {
			appendLog("[APP] 多路网络并行：检测到可用网络有变化，重载配置")
			go a.Reload()
			return
		}
	}
}
