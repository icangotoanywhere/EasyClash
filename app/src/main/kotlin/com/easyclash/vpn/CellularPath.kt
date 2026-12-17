package com.easyclash.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.ParcelFileDescriptor

/**
 * 两路网络并行（Wi-Fi + 移动网络）：需要时让移动数据在连着 Wi-Fi 时也在线，供「·移动网络」那一份节点使用。
 * v1.0.50 起按需申请：平时不申请（系统照常挂起移动数据），SmartTest 判断 Wi-Fi 那一路不行时才 ensure，切回 Wi-Fi 后 stop。
 *
 * 安卓平时连上 Wi-Fi 就会把移动数据挂起；用 requestNetwork 要一条移动网络，系统就会让它保持可用（和很多手机的
 * 「双通道加速」同一个接口）。内核建立「·移动网络」节点的连接时，经补丁接口回调到这里（core/core.go 的
 * ProtectIface），用 Network.bindSocket 把 socket 绑到移动网络上。没要到移动网络时绑定失败，那一份节点就不通，
 * 按需测速（SmartTest）会继续用 Wi-Fi 那一份。
 */
object CellularPath {
    const val IFACE = "easyclash-cellular"

    @Volatile var network: Network? = null
        private set
    private var callback: ConnectivityManager.NetworkCallback? = null

    fun start(ctx: Context) {
        if (callback != null) return
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) {
                network = n
                VpnState.appendLog("[APP] 移动网络兜底：移动网络已就绪")
            }
            override fun onLost(n: Network) {
                if (network == n) network = null
                VpnState.appendLog("[APP] 移动网络兜底：移动网络断开")
            }
        }
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { cm.requestNetwork(req, cb); callback = cb }
            .onFailure { VpnState.appendLog("[APP] 移动网络兜底：申请移动网络失败：${it.message}") }
    }

    /** 按需唤醒：申请移动网络并等它就绪（最多 6 秒）。返回是否拿到了 */
    suspend fun ensure(ctx: Context, timeoutMs: Long = 6000): Boolean {
        network?.let { return true }
        start(ctx)
        var waited = 0L
        while (network == null && waited < timeoutMs) { kotlinx.coroutines.delay(200); waited += 200 }
        return network != null
    }

    fun stop(ctx: Context) {
        val cb = callback ?: return
        callback = null
        network = null
        runCatching { ctx.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) }
    }

    /** 把内核的 socket 绑到移动网络。fd 归内核所有，这里复制一份来绑（同一个 socket），用完关掉副本 */
    fun bind(fd: Int): Boolean {
        val n = network ?: return false
        return runCatching {
            ParcelFileDescriptor.fromFd(fd).use { n.bindSocket(it.fileDescriptor) }
            true
        }.getOrDefault(false)
    }
}
