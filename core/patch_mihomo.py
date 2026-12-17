"""给安卓版内核（CMFA 构建）打的小补丁：把节点配置里的 interface-name 交给 App 的 socket 钩子。

CMFA 构建里只要设了 dialer.DefaultSocketHook，内核就完全忽略 interface-name（安卓 App 不能自己绑网卡）。
EasyClash 的「移动网络兜底」需要让「·移动网络」那一份节点的连接从移动数据出去：
补丁新增 dialer.IfaceSocketHook，节点写了 interface-name 时改调它，并带上网卡名，
由 App 用 Network.bindSocket 绑到移动网络（见 core/core.go 的 SetProtector、安卓 CellularPath.kt）。
用法：python3 patch_mihomo.py <mihomo 模块目录>（CI 里复制出模块后再打）。
"""
import sys, pathlib

root = pathlib.Path(sys.argv[1]) / "component" / "dialer"

hook = root / "socket_hook.go"
s = hook.read_text(encoding="utf-8")
if "IfaceSocketHook" not in s:
    s += '''
// IfaceSocketHook EasyClash 补丁：节点写了 interface-name 时，CMFA 下改调这个钩子并带上网卡名
var IfaceSocketHook func(iface, network, address string, conn syscall.RawConn) error

func socketHookToToDialerIface(dialer *net.Dialer, iface string) {
	if iface == "" || IfaceSocketHook == nil {
		socketHookToToDialer(dialer)
		return
	}
	addControlToDialer(dialer, func(ctx context.Context, network, address string, c syscall.RawConn) error {
		return IfaceSocketHook(iface, network, address, c)
	})
}

func socketHookToListenConfigIface(lc *net.ListenConfig, iface string) {
	if iface == "" || IfaceSocketHook == nil {
		socketHookToListenConfig(lc)
		return
	}
	addControlToListenConfig(lc, func(ctx context.Context, network, address string, c syscall.RawConn) error {
		return IfaceSocketHook(iface, network, address, c)
	})
}
'''
    hook.write_text(s, encoding="utf-8")

d = root / "dialer.go"
s = d.read_text(encoding="utf-8")
for old, new in [("\t\tsocketHookToToDialer(dialer)\n", "\t\tsocketHookToToDialerIface(dialer, opt.interfaceName)\n"),
                 ("\t\tsocketHookToListenConfig(lc)\n", "\t\tsocketHookToListenConfigIface(lc, opt.interfaceName)\n")]:
    if new in s:
        continue
    n = s.count(old)
    assert n == 1, f"dialer.go: 期望找到 1 处 {old.strip()!r}，实际 {n} 处（内核版本变了？）"
    s = s.replace(old, new)
d.write_text(s, encoding="utf-8")
print("mihomo patched:", root)
