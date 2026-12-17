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
 * 开着「两路网络并行」（Wi-Fi + 移动网络）时另有一套 Wi-Fi 优先的规则，见 dualPath。
 *
 * 地区自动组在配置里的测速间隔设成一天（ConfigBuilder.REGION_GROUP_INTERVAL），只保留内核启动时那一次。
 * 没在用地区组时（直接用订阅自己的组），订阅自己的自动组照旧按订阅的间隔测，这里什么都不做。
 */
class SmartTest(
    private val ctx: android.content.Context,
    private val api: CoreApi,
    private val onChanged: suspend () -> Unit,
) {
    private var slow = false            // 处于「网络本身慢」状态：按用户设定的间隔测
    private var badStreak = 0           // 连续几次整组重测最快的仍然慢
    private var lastGroup = 0L
    private var lastRegion: String? = null
    private var cellTriedAt = 0L        // 上次因 Wi-Fi 偏慢（但没超时 / 没慢过 3 秒）唤醒移动网络的时间
    private var releaseCellAt = 0L      // 切回 Wi-Fi 后，到这个时间释放移动网络（让已有连接收尾）

    suspend fun step() {
        val s = EasyClashApp.instance.store.settings.value
        val region = activeRegion(s.lockedRegion, s.mode)
        if (s.mode == ProxyMode.DIRECT || region == null) { slow = false; badStreak = 0; lastRegion = null; CellularPath.stop(ctx); return }
        if (region.code != lastRegion) { slow = false; badStreak = 0; lastRegion = region.code }
        val label = "${region.flag} ${region.displayName}"

        // 两路网络并行（Wi-Fi + 移动网络）：地区组下面是「·Wi-Fi」「·移动网络」两个子组，见 ConfigBuilder
        val wifiGroup = region.groupName + ConfigBuilder.WIFI_SUFFIX
        val cellGroup = region.groupName + ConfigBuilder.CELL_SUFFIX
        val regionNow = api.proxy(region.groupName)
        val dual = regionNow?.all?.contains(cellGroup) == true
        if (!dual) { CellularPath.stop(ctx); singlePath(region, label, s); return }
        dualPath(region, label, s, wifiGroup, cellGroup, regionNow?.now == cellGroup)
    }

    /** 只有一路：当前节点超时或慢于 3 秒才整组重测 */
    private suspend fun singlePath(region: Region, label: String, s: com.easyclash.data.Settings) {
        val leaf = leafOf(region.groupName)
        if (leaf != null && leaf != region.groupName) {
            val d = api.delay(leaf)
            if (d in 1..SLOW_MS) {
                if (slow) VpnState.appendLog("[APP] 按需测速：「$leaf」恢复到 $d ms，回到按需测速")
                slow = false; badStreak = 0
                return
            }
        }
        if (slow && System.currentTimeMillis() - lastGroup < ConfigBuilder.testIntervalSec(s) * 1000L) return
        lastGroup = System.currentTimeMillis()
        groupResult(label, leaf, best(api.groupDelay(region.groupName)), region.groupName, s)
    }

    /**
     * Wi-Fi + 移动网络，Wi-Fi 优先。移动网络平时不唤醒（CellularPath 不申请，系统照常挂起），只在 Wi-Fi 那一路不行时才申请：
     *  - Wi-Fi 那一路「不行」= 整组全部超时，或最快的也在 WIFI_BAD_MS（200 ms）以上；
     *  - 这时才唤醒移动网络、测移动那一组，比 Wi-Fi 快才切过去，否则留在 Wi-Fi 并放回移动网络；
     *  - Wi-Fi 只是偏慢（200 ms～3 秒）而移动网络也不更快时，按「网速慢时的测速间隔」才再试，免得每 30 秒唤醒一次；
     *  - 用着移动网络时，每次都顺带测 Wi-Fi 那一组（不耗移动流量），最快的回到 200 ms 以内就切回，一分钟后释放移动网络。
     */
    private suspend fun dualPath(region: Region, label: String, s: com.easyclash.data.Settings, wifiGroup: String, cellGroup: String, onCell: Boolean) {
        val now = System.currentTimeMillis()
        val interval = ConfigBuilder.testIntervalSec(s) * 1000L
        if (!onCell && releaseCellAt in 1..now) { releaseCellAt = 0; CellularPath.stop(ctx) }

        if (onCell) {
            // 用着移动网络：先看 Wi-Fi 好了没有
            val bw = best(api.groupDelay(wifiGroup))
            if (bw in 1..WIFI_BAD_MS) {
                api.select(region.groupName, wifiGroup)
                releaseCellAt = now + 60_000
                VpnState.appendLog("[APP] 两路网络：Wi-Fi 那一路恢复了（最快 $bw ms），切回 Wi-Fi，一分钟后放回移动网络")
                slow = false; badStreak = 0
                onChanged(); return
            }
            val leaf = leafOf(region.groupName)
            val d = if (leaf != null && leaf != region.groupName) api.delay(leaf) else 0
            if (d in 1..SLOW_MS) { slow = false; badStreak = 0; return }
            // 移动网络这一路也慢了：重测两组，用更快的
            if (slow && now - lastGroup < interval) return
            lastGroup = now
            CellularPath.ensure(ctx)
            val bc = best(api.groupDelay(cellGroup))
            val pick = if (bc > 0 && (bw == 0 || bc <= bw)) cellGroup else wifiGroup
            if (pick == wifiGroup) {
                api.select(region.groupName, wifiGroup); releaseCellAt = now + 60_000
                VpnState.appendLog("[APP] 两路网络：移动网络那一路也不行，切回 Wi-Fi")
            }
            groupResult(label, leaf, if (pick == cellGroup) bc else bw, region.groupName, s)
            return
        }

        // 用着 Wi-Fi：当前节点在 200 ms 以内就什么都不做
        val leaf = leafOf(region.groupName)
        val d = if (leaf != null && leaf != region.groupName) api.delay(leaf) else 0
        if (d in 1..WIFI_BAD_MS) {
            if (slow) VpnState.appendLog("[APP] 按需测速：「$leaf」恢复到 $d ms，回到按需测速")
            slow = false; badStreak = 0
            return
        }
        // 当前节点偏慢但没超时、没慢过 3 秒：最近试过移动网络且它不更快，就按间隔再试
        val mild = d in 1..SLOW_MS
        if (mild && now - cellTriedAt < interval) return
        if (!mild && slow && now - lastGroup < interval) return
        lastGroup = now

        val bw = best(api.groupDelay(wifiGroup))
        if (bw in 1..WIFI_BAD_MS) {   // Wi-Fi 那一路还行，只是刚才那个节点慢，内核已换到组里最快的
            groupResult(label, leaf, bw, region.groupName, s)
            return
        }
        // Wi-Fi 那一路不行（全部超时，或最快的也在 200 ms 以上）：这时才唤醒移动网络
        cellTriedAt = now
        val up = CellularPath.ensure(ctx)
        val bc = if (up) best(api.groupDelay(cellGroup)) else 0
        if (bc > 0 && (bw == 0 || bc < bw)) {
            api.select(region.groupName, cellGroup)
            releaseCellAt = 0
            VpnState.appendLog("[APP] 两路网络：Wi-Fi 那一路${if (bw > 0) "偏慢（最快 $bw ms）" else "全部超时"}，改走移动网络（最快 $bc ms）")
            groupResult(label, leaf, bc, region.groupName, s)
        } else {
            CellularPath.stop(ctx)
            if (bw > 0) VpnState.appendLog("[APP] 两路网络：Wi-Fi 那一路偏慢（最快 $bw ms），移动网络${if (!up) "没能唤醒" else if (bc > 0) "也不更快（最快 $bc ms）" else "也不通"}，留在 Wi-Fi")
            groupResult(label, leaf, bw, region.groupName, s)
        }
    }

    /** 整组重测之后：最快的在 3 秒以内就算恢复；否则累计，连续两次进入「网络本身慢」状态 */
    private suspend fun groupResult(label: String, leaf: String?, bestMs: Int, group: String, s: com.easyclash.data.Settings) {
        if (bestMs in 1..SLOW_MS) {
            delay(1500)   // 内核对自动组的「最快」结果有几秒缓存，稍等再取最终选择
            val after = leafOf(group) ?: leaf
            if (slow || after != leaf) VpnState.appendLog("[APP] 按需测速：已重测「$label」，现用「$after」（最快 $bestMs ms）")
            slow = false; badStreak = 0
            onChanged()
            return
        }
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
        const val WIFI_BAD_MS = 200          // 两路网络时，Wi-Fi 那一路最快的也慢于这个（或全部超时）就算「不行」
    }
}
