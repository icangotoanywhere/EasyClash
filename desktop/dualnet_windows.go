package main

import (
	"net"
	"strings"
	"unsafe"

	"golang.org/x/sys/windows"
)

// detectNetPaths 列出正在工作、有默认网关的物理网卡（有线、Wi-Fi、笔记本内置移动网络、手机 USB 共享），排除虚拟网卡
func detectNetPaths() []NetPath {
	var size uint32 = 15000
	var buf []byte
	for i := 0; i < 3; i++ {
		buf = make([]byte, size)
		err := windows.GetAdaptersAddresses(windows.AF_INET, windows.GAA_FLAG_INCLUDE_GATEWAYS|windows.GAA_FLAG_SKIP_ANYCAST|windows.GAA_FLAG_SKIP_MULTICAST,
			0, (*windows.IpAdapterAddresses)(unsafe.Pointer(&buf[0])), &size)
		if err == nil {
			break
		}
		if err != windows.ERROR_BUFFER_OVERFLOW {
			return nil
		}
		buf = nil
	}
	if buf == nil {
		return nil
	}
	var out []NetPath
	for aa := (*windows.IpAdapterAddresses)(unsafe.Pointer(&buf[0])); aa != nil; aa = aa.Next {
		if aa.OperStatus != windows.IfOperStatusUp || aa.FirstGatewayAddress == nil || aa.FirstUnicastAddress == nil {
			continue
		}
		desc := windows.UTF16PtrToString(aa.Description)
		name := windows.UTF16PtrToString(aa.FriendlyName)
		low := strings.ToLower(desc + " " + name)
		virtual := false
		for _, w := range []string{"virtual", "vmware", "hyper-v", "vethernet", "virtualbox", "tap-", "wintun", "wireguard", "tun", "meta", "easyclash", "loopback", "bluetooth", "vpn", "zerotier", "tailscale"} {
			if strings.Contains(low, w) {
				virtual = true
				break
			}
		}
		if virtual {
			continue
		}
		kind := ""
		switch aa.IfType {
		case 71: // IF_TYPE_IEEE80211
			kind = "Wi-Fi"
		case 243, 244: // IF_TYPE_WWANPP / WWANPP2：笔记本内置的 4G/5G 移动网络模块
			kind = "移动网络"
		case 6: // IF_TYPE_ETHERNET_CSMACD
			kind = "有线"
			if strings.Contains(low, "apple mobile device") || strings.Contains(low, "rndis") || strings.Contains(low, "remote ndis") {
				kind = "手机共享"
			}
		default:
			continue
		}
		addr := ""
		if sa := aa.FirstUnicastAddress.Address.IP(); sa != nil {
			addr = sa.String()
		}
		if ip := net.ParseIP(addr); ip == nil || ip.IsLinkLocalUnicast() {
			continue
		}
		out = append(out, NetPath{Name: name, Kind: kind, Addr: addr})
	}
	return out
}
