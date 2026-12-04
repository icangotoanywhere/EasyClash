package main

// 按需测速（与安卓版 vpn/SmartTest.kt 逻辑一致）
//
// 锁定了出口地区时，不再按固定间隔把整个地区测一遍，而是：
//  1. 只看当前在用的那个节点快不快：Windows 上开着悬浮球、且它测的就是经过 EasyClash 的线路时，直接用悬浮球
//     每次的检测结果（间隔就是悬浮球右键菜单里设的刷新间隔），不另外再测；否则每 30 秒经内核测一次当前节点；
//  2. 它超时或慢于 3000 ms，立即重测整个锁定地区，内核会换到其中最快的节点；
//  3. 连续两次重测，最快的也慢于 3000 ms（或全部超时），说明是网络本身慢（比如晚高峰的校园网），
//     多测也没用，改回按用户设定的「自动测速间隔」测；哪次测出 3000 ms 以内的节点，就回到第 1 步。
//
// 地区自动组在配置里的测速间隔设成一天（见 config.go 的 regionGroupInterval），只保留内核启动时那一次，
// 平时由这里驱动。管的是「正在用的地区组」：锁定的地区，或者没锁定但在节点页手动选了某个地区组。
// 都不是时（直接用订阅自己的组），订阅自己的自动组照旧按订阅的间隔测，这里什么都不做。

import (
	"context"
	"fmt"
	"time"
)

const (
	smartProbeEvery = 30 * time.Second // 自己测当前节点的间隔（不用悬浮球结果时）
	smartTick       = 5 * time.Second  // 检查有没有新的悬浮球结果的间隔
	smartSlowMs     = 3000             // 慢于这个（毫秒）就算「慢」
	smartSlowAfter  = 2                // 连续几次整组重测仍然慢，进入「网络本身慢」状态
)

func (a *App) smartTestLoop(ctx context.Context, api *CoreAPI) {
	slow := false  // 处于「网络本身慢」状态：按用户设定的间隔测
	badStreak := 0 // 连续几次整组重测最快的仍然慢
	var lastGroup, lastProbe, lastFloat time.Time
	lastRegion := ""

	for {
		select {
		case <-ctx.Done():
			return
		case <-time.After(smartTick):
		}
		if a.API() != api {
			return
		}
		// 当前节点快不快：有新的悬浮球结果就用它；否则每 30 秒自己测一次（先占位，下面拿到节点名再测）
		d, selfTest := 0, false
		if fd, at, ok := a.floatProbe(); ok {
			if !at.After(lastFloat) {
				continue // 悬浮球还没出新结果
			}
			lastFloat, d = at, fd
		} else {
			if time.Since(lastProbe) < smartProbeEvery {
				continue
			}
			lastProbe, selfTest = time.Now(), true
		}

		st := a.store.Settings()
		px, err := api.Proxies()
		if err != nil {
			continue
		}
		region := a.activeRegion(st, px)
		if st.Mode == "direct" || region == nil {
			slow, badStreak, lastRegion = false, 0, ""
			continue
		}
		if region.Code != lastRegion { // 换了锁定地区，重新开始
			slow, badStreak, lastRegion = false, 0, region.Code
		}
		label := region.Flag + " " + region.DisplayName()

		// 第 1 步
		leaf := resolveLeaf(px, region.GroupName())
		if selfTest && leaf != "" && leaf != region.GroupName() {
			d = api.Delay(leaf)
		}
		if leaf != "" && leaf != region.GroupName() {
			if d > 0 && d <= smartSlowMs {
				if slow {
					appendLog(fmt.Sprintf("[APP] 按需测速：「%s」恢复到 %d ms，回到按需测速", leaf, d))
				}
				slow, badStreak = false, 0
				continue
			}
		}

		// 「网络本身慢」：按用户设定的间隔才整组重测
		if slow && time.Since(lastGroup) < time.Duration(testIntervalSec(st))*time.Second {
			continue
		}

		// 第 2 步：整组重测
		res := api.GroupDelay(region.GroupName())
		lastGroup = time.Now()
		best := 0
		for _, d := range res {
			if d > 0 && (best == 0 || d < best) {
				best = d
			}
		}
		if best > 0 && best <= smartSlowMs {
			time.Sleep(1500 * time.Millisecond) // 内核对自动组的「最快」结果有几秒缓存，稍等再取最终选择
			after := leaf
			if px, err := api.Proxies(); err == nil {
				after = resolveLeaf(px, region.GroupName())
			}
			if slow || after != leaf {
				appendLog(fmt.Sprintf("[APP] 按需测速：当前节点超时或太慢，已重测「%s」，现用「%s」（最快 %d ms）", label, after, best))
			}
			slow, badStreak = false, 0
			a.changed()
			continue
		}
		// 第 3 步：最快的也慢
		badStreak++
		if !slow && badStreak >= smartSlowAfter {
			slow = true
			appendLog(fmt.Sprintf("[APP] 按需测速：「%s」的节点连续 %d 次重测都慢于 %d ms 或超时，网络本身较慢，改为每 %d 分钟测一次，恢复后自动回到按需测速",
				label, badStreak, smartSlowMs, testIntervalSec(st)/60))
		}
		a.changed()
	}
}

// activeRegion 正在用的地区自动组：锁定的地区优先；否则沿主组（全局模式沿 GLOBAL）往下找，途经的第一个地区组
func (a *App) activeRegion(st Settings, px map[string]ProxyItem) *Region {
	mainGroup, regions := a.runtime()
	byGroup := map[string]*Region{}
	for _, r := range regions {
		if st.LockedRegion != "" && r.Code == st.LockedRegion {
			return r
		}
		byGroup[r.GroupName()] = r
	}
	cur := mainGroup
	if st.Mode == "global" {
		cur = "GLOBAL"
	}
	for i := 0; i < 8; i++ {
		if r, ok := byGroup[cur]; ok {
			return r
		}
		p, ok := px[cur]
		if !ok || p.Now == "" {
			return nil
		}
		cur = p.Now
	}
	return nil
}
