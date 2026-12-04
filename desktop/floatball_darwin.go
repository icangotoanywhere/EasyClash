package main

import "time"

// Mac 版暂不提供网络状态悬浮球（菜单栏图标已能看到连接状态）
const floatBallSupported = false

func applyFloatBall(a *App) {}

// floatProbe Mac 版没有悬浮球，按需测速自己测当前节点
func (a *App) floatProbe() (delayMs int, at time.Time, usable bool) { return 0, time.Time{}, false }
