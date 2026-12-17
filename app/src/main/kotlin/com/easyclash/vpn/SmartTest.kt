package com.easyclash.vpn

import com.easyclash.EasyClashApp
import com.easyclash.core.ConfigBuilder
import com.easyclash.core.CoreApi
import com.easyclash.core.Region
import com.easyclash.data.ProxyItem
import com.easyclash.data.ProxyMode
import kotlinx.coroutines.delay

/**
 * 按需测速（与电脑版 desktop/smarttest.go 逻辑一致）
 *
 * 正在用某个地区自动组时（锁定了地区，或在节点页手动选了地区组），不再按固定间隔把整个地区测一遍，而是：
 *  1. 每 30 秒只测一下当前在用的那个节点（通知里显示的延迟就是这个结果）；
 *  2. 它超时或慢于 3000 ms，立即重测整个地区，内核会换到其中最快的节点；
 *  3. 连续两次重测，最快的也慢于 3000 ms（或全部超时），说明是网络本身慢（比如晚高峰的校园网），
 *     多测也没用，改回按用户设定的「自动测速间隔」测；哪次测出 3000 ms 以内的节点，就回到第 1 步。
 *
 * 地区自动组在配置里的测速间隔设成一天（ConfigBuilder.REGION_GROUP_INTERVAL），只保留内核启动时那一次。
 * 没在用地区组时（直接用订阅自己的组），订阅自己的自动组照旧按订阅的间隔测，这里什么都不做。
 */
class SmartTest(private val api: CoreApi, private val onChanged: suspend () -> Unit) {
    private var slow = false            // 处于「网络本身慢」状态：按用户设定的间隔测
    private var badStreak = 0           // 连续几次整组重测最快的仍然慢
    private var lastGroup = 0L
    private var lastRegion: String? = null

    suspend fun step() {
        val s = EasyClashApp.instance.store.settings.value
        val region = activeRegion(s.lockedRegion, s.mode)
        if (s.mode == ProxyMode.DIRECT || region == null) { slow = false; badStreak = 0; lastRegion = null; return }
        if (region.code != lastRegion) { slow = false; badStreak = 0; lastRegion = region.code }
        val label = "${region.flag} ${region.displayName}"

        // 移动网络兜底：地区组下面是「·Wi-Fi」「·移动网络」两个子组，Wi-Fi 优先（见 ConfigBuilder）
        val wifiGroup = region.groupName + ConfigBuilder.WIFI_SUFFIX
        val cellGroup = region.groupName + ConfigBuilder.CELL_SUFFIX
        val regionNow = api.proxy(region.groupName)
        val dual = regionNow?.all?.contains(cellGroup) == true
        val onCell = dual && regionNow?.now == cellGroup

        // 第 1 步：测当前节点
        val leaf = leafOf(region.groupName)
        if (leaf != null && leaf != region.groupName) {
            val d = api.delay(leaf)
            if (d in 1..SLOW_MS) {
                if (slow) VpnState.appendLog("[APP] 按需测速：「$leaf」恢复到 $d ms，回到按需测速")
                slow = false; badStreak = 0
                // 正在用移动网络兜底：看看 Wi-Fi 那一路好了没有，好了就切回来（测 Wi-Fi 不耗移动流量）
                if (onCell) {
                    val bw = best(api.groupDelay(wifiGroup))
                    if (bw in 1..SLOW_MS) {
                        api.select(region.groupName, wifiGroup)
                        VpnState.appendLog("[APP] 移动网络兜底：Wi-Fi 那一路恢复了（最快 $bw ms），切回 Wi-Fi")
                        onChanged()
                    }
                }
                return
            }
        }

        // 「网络本身慢」：按用户设定的间隔才整组重测
        if (slow && System.currentTimeMillis() - lastGroup < ConfigBuilder.testIntervalSec(s) * 1000L) return

        // 第 2 步：整组重测（两路时先测 Wi-Fi，不行再测移动网络）
        lastGroup = System.currentTimeMillis()
        var bestMs = 0
        if (dual) {
            val bw = best(api.groupDelay(wifiGroup))
            if (bw in 1..SLOW_MS) {
                if (onCell) { api.select(region.groupName, wifiGroup); VpnState.appendLog("[APP] 移动网络兜底：Wi-Fi 那一路可用（最快 $bw ms），切回 Wi-Fi") }
                bestMs = bw
            } else {
                val bc = best(api.groupDelay(cellGroup))
                if (bc in 1..SLOW_MS) {
                    if (!onCell) {
                        api.select(region.groupName, cellGroup)
                        VpnState.appendLog("[APP] 移动网络兜底：Wi-Fi 那一路${if (bw > 0) "太慢（最快 $bw ms）" else "不通"}，改走移动网络（最快 $bc ms）")
                    }
                    bestMs = bc
                } else bestMs = listOf(bw, bc).filter { it > 0 }.minOrNull() ?: 0
            }
        } else {
            bestMs = best(api.groupDelay(region.groupName))
        }
        if (bestMs in 1..SLOW_MS) {
            delay(1500)   // 内核对自动组的「最快」结果有几秒缓存，稍等再取最终选择
            val after = leafOf(region.groupName) ?: leaf
            if (slow || after != leaf) VpnState.appendLog("[APP] 按需测速：当前节点超时或太慢，已重测「$label」，现用「$after」（最快 $bestMs ms）")
            slow = false; badStreak = 0
            onChanged()
            return
        }
        // 第 3 步：最快的也慢
        badStreak++
        if (!slow && badStreak >= SLOW_AFTER) {
            slow = true
            VpnState.appendLog("[APP] 按需测速：「$label」的节点连续 $badStreak 次重测都慢于 $SLOW_MS ms 或超时，网络本身较慢，改为每 ${ConfigBuilder.testIntervalSec(s) / 60} 分钟测一次，恢复后自动回到按需测速")
        }
        onChanged()
    }

    private fun best(res: Map<String, Int>) = res.values.filter { it > 0 }.minOrNull() ?: 0

    /** 正在用的地区自动组：锁定的地区优先；否则沿主组（全局模式沿 GLOBAL）往下找，途经的第一个地区组 */
    private suspend fun activeRegion(locked: String?, mode: ProxyMode): Region? {
        val regions = VpnState.regionGroups
        regions.firstOrNull { it.code == locked }?.let { return it }
        val byGroup = regions.associateBy { it.groupName }
        var cur = if (mode == ProxyMode.GLOBAL) "GLOBAL" else VpnState.mainGroup
        repeat(8) {
            byGroup[cur]?.let { return it }
            cur = api.proxy(cur)?.now ?: return null
        }
        return null
    }

    private suspend fun leafOf(group: String): String? {
        var cur = group
        repeat(8) {
            val p: ProxyItem = api.proxy(cur) ?: return cur
            cur = p.now ?: return cur
        }
        return cur
    }

    companion object {
        const val PROBE_EVERY_MS = 30_000L   // 测当前节点的间隔
        const val SLOW_MS = 3000             // 慢于这个（毫秒）就算「慢」
        const val SLOW_AFTER = 2             // 连续几次整组重测仍然慢，进入「网络本身慢」状态
    }
}
