package main

import (
	"net"
	"os/exec"
	"strings"
)

// detectNetPaths 按「系统设置」里的硬件端口列出 Wi-Fi、有线、iPhone USB 共享，只留已连上（有 IPv4 地址）的
func detectNetPaths() []NetPath {
	b, err := exec.Command("/usr/sbin/networksetup", "-listallhardwareports").Output()
	if err != nil {
		return nil
	}
	var out []NetPath
	port := ""
	for _, line := range strings.Split(string(b), "\n") {
		line = strings.TrimSpace(line)
		if strings.HasPrefix(line, "Hardware Port:") {
			port = strings.TrimSpace(strings.TrimPrefix(line, "Hardware Port:"))
			continue
		}
		if !strings.HasPrefix(line, "Device:") || port == "" {
			continue
		}
		dev := strings.TrimSpace(strings.TrimPrefix(line, "Device:"))
		lp := strings.ToLower(port)
		kind := ""
		switch {
		case lp == "wi-fi" || lp == "airport":
			kind = "Wi-Fi"
		case strings.Contains(lp, "iphone") || strings.Contains(lp, "ipad"):
			kind = "手机共享"
		case strings.Contains(lp, "bridge"):
			kind = ""
		case strings.Contains(lp, "ethernet") || strings.Contains(lp, "lan"):
			kind = "有线"
		}
		port = ""
		if kind == "" {
			continue
		}
		ifc, err := net.InterfaceByName(dev)
		if err != nil || ifc.Flags&net.FlagUp == 0 {
			continue
		}
		addrs, _ := ifc.Addrs()
		for _, a := range addrs {
			if ipn, ok := a.(*net.IPNet); ok && ipn.IP.To4() != nil && !ipn.IP.IsLinkLocalUnicast() {
				out = append(out, NetPath{Name: dev, Kind: kind, Addr: ipn.IP.String()})
				break
			}
		}
	}
	return out
}
