package com.github.kr328.clash

import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.lifecycleScope
import com.github.kr328.clash.common.constants.Intents
import com.github.kr328.clash.common.util.intent
import com.github.kr328.clash.common.util.ticker
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.core.model.Proxy
import com.github.kr328.clash.design.MainDesign
import com.github.kr328.clash.design.adapter.HomeNodeItem
import com.github.kr328.clash.design.ui.ToastDuration
import com.github.kr328.clash.util.startClashService
import com.github.kr328.clash.util.stopClashService
import com.github.kr328.clash.util.withClash
import com.github.kr328.clash.util.withProfile
import com.github.kr328.clash.core.bridge.*
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.service.remote.IClashManager
import com.github.kr328.clash.service.util.importedDir
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import com.github.kr328.clash.design.R as DesignR

class MainActivity : BaseActivity<MainDesign>() {
    // FEATURE-CURNODE: cached first-Selector group name, so the 1-second
    // ticker only queries one group per tick and rescans only when the
    // cached group stops being a Selector (e.g. after a profile switch).
    private var currentNodeGroup: String? = null

    // FEATURE-EXITIP: egress-IP pieces on the running card.
    // FEATURE-RUNCARD-V2 splits the old single line in two: exitIpType
    // is the datacenter/residential word shown after the node name,
    // exitIpAddr is "Country[/City] IP" on its own line. Either is null
    // when its piece is not shown. Refresh triggers: node change, a
    // failed lookup retried after 60 s, and a successful lookup refreshed
    // after 10 min. The lookup itself runs in lifecycleScope so the 1 s
    // ticker never stalls on the 5 s network timeouts.
    private var exitIpType: String? = null
    private var exitIpAddr: String? = null
    private var exitIpNode: String? = null
    private var exitIpLastAttemptMs: Long = 0L
    private var exitIpLastSuccessMs: Long = 0L
    private var exitIpFetching: Boolean = false

    // FEATURE-HOME-REDESIGN-3.0: home node list state. The chips show
    // only the groups that really exist in the config, from this fixed
    // set; anything else in the config (GLOBAL, other selectors) is
    // not a home group. Default group is the first Selector among
    // them, the same rule resolveCurrentNode uses. lastHomeItems is
    // the last list pushed to the design: the 1 s ticker re-queries
    // the group but only re-submits when something actually changed,
    // so the RecyclerView never flickers on a no-op tick.
    private var homeGroupNames: List<String> = emptyList()
    private var homeSelectedGroup: String? = null
    private var lastHomeItems: List<HomeNodeItem> = emptyList()
    private var homeSpeedTesting: Boolean = false
    private var lastCurrentNode: String? = null

    override suspend fun main() {
        val design = MainDesign(this)

        setContentDesign(design)

        // FEATURE-HOME-REDESIGN-3.0: payload callbacks (Request is an
        // enum and cannot carry a name). Both run their core calls in
        // lifecycleScope: a tap must never block the UI thread on a
        // remote call.
        design.onHomeNodeClick = { name ->
            lifecycleScope.launch {
                if (!clashRunning) return@launch
                val tapped = lastHomeItems.find { it.name == name } ?: return@launch
                // FEATURE-HOME-SELECT-3.0.3: a home tap always patches
                // the *effective* group -- GLOBAL in global mode, the
                // first Selector in rule mode (the same rule
                // resolveCurrentNode reads the hero from). Patching the
                // viewed group was wrong twice over: a url-test /
                // fallback group cannot be patched at all, and in
                // global mode the viewed group is not what routes
                // traffic. If the effective group does not contain the
                // tapped node, say so instead of failing silently.
                val patched = patchEffectiveGroup(name)
                if (patched) {
                    // The patched group is the one the hero reads
                    // from, so update it right away; otherwise the
                    // 1 s ticker picks the change up. A group row
                    // has no protocol.
                    lastCurrentNode = name
                    design.setCurrentNode(name)
                    design.setCurrentNodeType(
                        if (tapped.isGroup) null else tapped.type
                    )
                    design.refreshHomeNodes()
                } else {
                    design.showToast(DesignR.string.home_node_not_in_group, ToastDuration.Long)
                }
            }
        }
        design.onHomeGroupClick = { name ->
            lifecycleScope.launch {
                homeSelectedGroup = name
                design.setHomeGroups(homeGroupNames, name)
                design.refreshHomeNodes()
            }
        }

        design.fetch()

        val ticker = ticker(TimeUnit.SECONDS.toMillis(1))

        while (isActive) {
            select<Unit> {
                events.onReceive {
                    when (it) {
                        Event.ActivityStart,
                        Event.ServiceRecreated,
                        Event.ClashStop, Event.ClashStart,
                        Event.ProfileLoaded, Event.ProfileChanged -> design.fetch()
                        else -> Unit
                    }
                }
                design.requests.onReceive {
                    when (it) {
                        MainDesign.Request.ToggleStatus -> {
                            if (clashRunning)
                                stopClashService()
                            else
                                design.startClash()
                        }
                        MainDesign.Request.OpenProxy ->
                            startActivity(ProxyActivity::class.intent)
                        // FEATURE-2B BEGIN: homepage entry for per-app nodes.
                        MainDesign.Request.OpenAppNodes ->
                            startActivity(AppNodeActivity::class.intent)
                        // FEATURE-2B END
                        // FEATURE-1C BEGIN: homepage entry for app blocklist.
                        MainDesign.Request.OpenBlockedApps ->
                            startActivity(BlockedAppsActivity::class.intent)
                        // FEATURE-DOMAINNODE BEGIN: homepage entry.
                        MainDesign.Request.OpenDomainNodes ->
                            startActivity(DomainNodeActivity::class.intent)
                        // FEATURE-DOMAINNODE END
                        // FEATURE-1C END
                        MainDesign.Request.OpenProfiles ->
                            startActivity(ProfilesActivity::class.intent)
                        MainDesign.Request.OpenSettings ->
                            startActivity(SettingsActivity::class.intent)
                        // FEATURE-HOME-REDESIGN-3.0 BEGIN: mode tabs
                        // (same session-override mechanism as
                        // ProxyActivity's PatchMode -- no new API),
                        // columns toggle and whole-group speed test.
                        MainDesign.Request.SetModeRule ->
                            design.patchHomeModeOrToast(TunnelState.Mode.Rule)
                        MainDesign.Request.SetModeGlobal ->
                            design.patchHomeModeOrToast(TunnelState.Mode.Global)
                        MainDesign.Request.SetModeDirect ->
                            design.patchHomeModeOrToast(TunnelState.Mode.Direct)
                        MainDesign.Request.ToggleHomeColumns -> {
                            uiStore.homeColumns =
                                if (uiStore.homeColumns == 1) 2 else 1
                            design.setHomeColumns(uiStore.homeColumns)
                        }
                        MainDesign.Request.TestHomeGroup -> {
                            if (!homeSpeedTesting) {
                                if (clashRunning) {
                                    val group = homeSelectedGroup
                                    if (group != null) {
                                        homeSpeedTesting = true
                                        design.setHomeSpeedTesting(true)
                                        launch {
                                            try {
                                                withClash {
                                                    healthCheck(group)
                                                }
                                            } catch (e: Exception) {
                                                Log.w("bash-home", "healthCheck failed", e)
                                            } finally {
                                                homeSpeedTesting = false
                                                design.setHomeSpeedTesting(false)
                                                design.refreshHomeNodes()
                                            }
                                        }
                                    }
                                } else {
                                    // FEATURE-HOME-OFFLINE-PROBE-3.0.3:
                                    // the core is not running, so the
                                    // url-test cannot run either. Probe
                                    // the offline nodes directly (TCP
                                    // connect to server:port) instead of
                                    // leaving the button dead -- the boss
                                    // wants to pick a node *before*
                                    // starting the VPN.
                                    homeSpeedTesting = true
                                    design.setHomeSpeedTesting(true)
                                    launch {
                                        try {
                                            design.probeOfflineNodes()
                                        } catch (e: Exception) {
                                            Log.w("bash-home", "offline probe failed", e)
                                        } finally {
                                            homeSpeedTesting = false
                                            design.setHomeSpeedTesting(false)
                                        }
                                    }
                                }
                            }
                        }
                        // FEATURE-HOME-REDESIGN-3.0 END
                    }
                }
                if (clashRunning) {
                    ticker.onReceive {
                        design.fetchTraffic()
                    }
                }
            }
        }
    }

    private suspend fun MainDesign.fetch() {
        // FEATURE-CURNODE-CACHE BEGIN: the running-card node cache must
        // not survive a profile switch. fetch() runs on ActivityStart,
        // ServiceRecreated, ClashStart/Stop, ProfileLoaded and
        // ProfileChanged, so clearing here re-scans the first Selector
        // group on the next traffic tick. Without this, switching from
        // a config whose first Selector is openworld to one whose first
        // Selector is instabox left currentNodeGroup = "openworld" (still
        // a Selector, so the old rescan condition never fired), and the
        // home card kept showing openworld's node even after the user
        // selected instabox-4 in the instabox group, until the app or
        // VPN was restarted. Node selection itself (patchSelector) was
        // not the failing part; the card was querying the wrong group.
        currentNodeGroup = null
        // FEATURE-HOME-SELECT-3.0.3: same for the row highlight --
        // refreshHomeNodes marks the lastCurrentNode row, and a stale
        // name from the old profile could match a new-profile node
        // for one tick.
        lastCurrentNode = null
        // FEATURE-CURNODE-CACHE END
        setClashRunning(clashRunning)

        val state = withClash {
            queryTunnelState()
        }

        setMode(state.mode)
        setHomeColumns(uiStore.homeColumns)

        withProfile {
            setProfileName(queryActive()?.name)
        }

        // FEATURE-HOME-REDESIGN-3.0: home groups/nodes. Running loads
        // the live groups; stopped parses the node names off disk
        // (see loadHomeOffline). Providers no longer has a home entry
        // -- it lives in the proxy page overflow menu now -- so
        // queryProviders is not called here any more.
        if (clashRunning) {
            loadHomeLive()
        } else {
            loadHomeOffline()
        }
    }

    private suspend fun MainDesign.fetchTraffic() {
        val (node, type) = withClash {
            setForwarded(queryTrafficTotal())
            resolveCurrentNode()
        }
        lastCurrentNode = node
        setCurrentNode(node)
        setCurrentNodeType(type)
        refreshHomeNodes()
        refreshExitIpIfNeeded(node)
    }

    // FEATURE-HOME-REDESIGN-3.0: live home groups. Chips are every
    // proxy group in the config; the default is the effective group
    // (GLOBAL in global mode, first Selector in rule mode -- the same
    // rule resolveCurrentNode uses), else the first one present. A
    // group the user already picked survives a re-fetch (rotation,
    // profile reload); only a group that no longer exists falls back
    // to the default.
    // FEATURE-HOME-SELECT-3.0.3: the old hardcoded three names
    // (Oracle / 自动选择 / 故障转移) only fit the myvps subscription,
    // so any other subscription fell back to a url-test group whose
    // rows could never be tapped.
    private suspend fun MainDesign.loadHomeLive() {
        val names = withClash {
            queryProxyGroupNames(false)
        }
        homeGroupNames = names
        if (names.isEmpty()) {
            homeSelectedGroup = null
            setHomeGroups(emptyList(), null)
            lastHomeItems = emptyList()
            setHomeNodes(emptyList())
            return
        }
        val effective = withClash {
            effectiveGroupName()
        }
        homeSelectedGroup = homeSelectedGroup?.takeIf { it in names }
            ?: (effective ?: names.first())
        setHomeGroups(names, homeSelectedGroup)
        refreshHomeNodes()
    }

    // FEATURE-HOME-SELECT-3.0.3: the group the hero reads from --
    // GLOBAL in global mode, first Selector otherwise. Shared by
    // loadHomeLive (default chip) and patchEffectiveGroup (tap
    // target); resolveCurrentNode uses the same rule.
    private suspend fun IClashManager.effectiveGroupName(): String? {
        return when (queryTunnelState().mode) {
            TunnelState.Mode.Global -> "GLOBAL"
            TunnelState.Mode.Direct -> null
            else -> currentNodeGroup?.takeIf {
                queryProxyGroup(it, ProxySort.Default).type == "Selector"
            } ?: firstSelectorGroup()
        }
    }

    private suspend fun IClashManager.firstSelectorGroup(): String? {
        for (name in queryProxyGroupNames(false)) {
            if (name == "GLOBAL")
                continue
            if (queryProxyGroup(name, ProxySort.Default).type == "Selector") {
                currentNodeGroup = name
                return name
            }
        }
        return null
    }

    // FEATURE-HOME-SELECT-3.0.3: patch the tapped node into the
    // effective group. Returns false when there is no effective group
    // (direct mode, or a config without any Selector) or the group
    // does not contain the node.
    private suspend fun patchEffectiveGroup(name: String): Boolean {
        return withClash {
            val target = effectiveGroupName() ?: return@withClash false
            val group = queryProxyGroup(target, ProxySort.Default)
            if (group.proxies.none { it.name == name }) return@withClash false
            patchSelector(target, name)
        }
    }

    // FEATURE-HOME-REDESIGN-3.0: re-query the selected home group and
    // push the rows. Runs on the 1 s ticker (same cadence as the old
    // resolveCurrentNode query) and after every select / speed test.
    // Only re-submits when the mapped list changed, so a no-op tick
    // never disturbs the RecyclerView. Usage display rows (📊/📈 fake
    // socks5 entries) are left out: tapping one would patchSelector
    // onto a fake node.
    private suspend fun MainDesign.refreshHomeNodes() {
        if (!clashRunning) return
        val groupName = homeSelectedGroup ?: return
        val group = withClash {
            queryProxyGroup(groupName, uiStore.proxySort)
        }
        val items = group.proxies
            .filter { !it.name.startsWith("📊") && !it.name.startsWith("📈") }
            .map {
                HomeNodeItem(
                    name = it.name,
                    type = it.type,
                    delayText = delayTextOf(it),
                    // FEATURE-HOME-SELECT-3.0.3: the highlight marks
                    // the node actually in use (the hero's node), not
                    // the viewed group's own `now` -- in global mode
                    // those differ (GLOBAL's now vs a url-test
                    // group's auto-pick).
                    selected = it.name == lastCurrentNode,
                    // FEATURE-HOME-SELECT-3.0.3: every running row is
                    // a tap-to-switch picker. The tap patches the
                    // *effective* group (GLOBAL / first Selector),
                    // not the group being viewed, so the viewed
                    // group's type no longer gates clickability -- a
                    // url-test group's rows used to be dead even
                    // though they are the list the boss actually
                    // reads delays from.
                    clickable = true,
                    isGroup = it.isGroup,
                )
            }
        if (items != lastHomeItems) {
            lastHomeItems = items
            setHomeNodes(items)
        }
    }

    // FEATURE-HOME-REDESIGN-3.0: stopped home list. Node names come
    // off disk (config.yaml `proxies:` plus every downloaded provider
    // file), the same line parser DomainNodeActivity uses for its
    // target list, restricted to the `proxies:` section so group names
    // never leak in as rows. Delays read "—" and rows are not
    // clickable. A provider-backed config whose provider files were
    // never downloaded yields an empty list and the empty-state text.
    private suspend fun MainDesign.loadHomeOffline() {
        homeSelectedGroup = null
        homeSpeedTesting = false
        setHomeSpeedTesting(false)
        setHomeGroups(emptyList(), null)
        val items = loadOfflineNodes()
        lastHomeItems = items
        setHomeNodes(items)
    }

    // FEATURE-HOME-OFFLINE-PROBE-3.0.3: server:port per offline node
    // (name -> host to port), filled by loadOfflineNodes from the same
    // disk parse. The stopped-state probe dials these directly.
    private var offlineEndpoints: Map<String, Pair<String, Int>> = emptyMap()

    private suspend fun loadOfflineNodes(): List<HomeNodeItem> {
        val uuid = withProfile { queryActive()?.uuid } ?: return emptyList()
        return withContext(Dispatchers.IO) {
            val seen = LinkedHashSet<String>()
            val items = ArrayList<HomeNodeItem>()
            val endpoints = HashMap<String, Pair<String, Int>>()
            fun offer(proxy: OfflineProxy) {
                if (proxy.name.isNotBlank() && seen.add(proxy.name)) {
                    items.add(
                        HomeNodeItem(
                            name = proxy.name,
                            type = proxy.type,
                            delayText = "—",
                            selected = proxy.name == lastCurrentNode,
                            clickable = false,
                        )
                    )
                    val server = proxy.server
                    val port = proxy.port
                    if (!server.isNullOrBlank() && port != null) {
                        endpoints[proxy.name] = server to port
                    }
                }
            }
            val dir = importedDir.resolve(uuid.toString())
            val config = dir.resolve("config.yaml")
            if (config.exists()) {
                runCatching { parseDiskProxies(config.readLines()) }
                    .getOrNull()?.forEach { offer(it) }
            }
            val providersDir = dir.resolve("providers")
            if (providersDir.exists()) {
                providersDir.listFiles()
                    ?.filter {
                        it.isFile &&
                            (it.name.endsWith(".yaml") || it.name.endsWith(".yml"))
                    }
                    ?.sortedBy { it.name }
                    ?.forEach { file ->
                        runCatching { parseDiskProxies(file.readLines()) }
                            .getOrNull()?.forEach { offer(it) }
                    }
            }
            offlineEndpoints = endpoints
            items
        }
    }

    // FEATURE-HOME-OFFLINE-PROBE-3.0.3: direct reachability probe for
    // the stopped-state list. No core, no VPN: a plain TCP connect to
    // each node's server:port (3 s timeout, 16 at a time). The number
    // is the direct-path RTT, not the full proxy delay -- it answers
    // "is this node alive and roughly how far", which is what picking
    // a node before starting needs. -1 means connect failed / timeout.
    private suspend fun MainDesign.probeOfflineNodes() {
        val endpoints = offlineEndpoints.toMap()
        if (endpoints.isEmpty() || lastHomeItems.isEmpty()) return
        val results = withContext(Dispatchers.IO) {
            lastHomeItems.chunked(16).flatMap { chunk ->
                chunk.map { item ->
                    async {
                        val ep = endpoints[item.name]
                        val ms = if (ep == null) null else probeTcp(ep.first, ep.second)
                        item.name to ms
                    }
                }.awaitAll()
            }.toMap()
        }
        val updated = lastHomeItems.map { item ->
            val ms = results[item.name]
            if (ms == null) item
            else item.copy(delayText = if (ms < 0) "-1" else "${ms}ms")
        }
        // Only apply while still stopped: if the user started the VPN
        // mid-probe, fetch() already rebuilt the live list and this
        // stale offline snapshot must not clobber it.
        if (updated != lastHomeItems && !clashRunning) {
            lastHomeItems = updated
            setHomeNodes(updated)
        }
    }

    private fun probeTcp(host: String, port: Int): Int {
        return try {
            val start = SystemClock.elapsedRealtime()
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), 3000)
            }
            (SystemClock.elapsedRealtime() - start).toInt().coerceAtLeast(1)
        } catch (e: Exception) {
            -1
        }
    }

    // FEATURE-HOME-REDESIGN-3.0: `proxies:`-section names (+type)
    // from a config or provider YAML file. Line-based, mirroring
    // DomainNodeActivity.parseConfigNodeNames: block style
    // (`- name:` followed by an indented `type:`) and flow style
    // (`- {name: X, type: vless, ...}`). Anything outside the
    // `proxies:` section (notably `proxy-groups:` names) is ignored.
    // FEATURE-HOME-OFFLINE-PROBE-3.0.3: one disk-parsed proxy, with
    // its server:port for the stopped-state direct probe.
    private data class OfflineProxy(
        val name: String,
        val type: String,
        val server: String?,
        val port: Int?,
    )

    private fun parseDiskProxies(lines: List<String>): List<OfflineProxy> {
        val values = ArrayList<OfflineProxy>()
        var section = ""
        var current: String? = null
        var currentType = ""
        var currentServer: String? = null
        var currentPort: Int? = null
        fun flush() {
            val name = current
            if (name != null) {
                values.add(OfflineProxy(name, currentType, currentServer, currentPort))
            }
            current = null
            currentType = ""
            currentServer = null
            currentPort = null
        }
        for (raw in lines) {
            if (raw.isBlank()) continue
            val trimmed = raw.trimStart()
            if (trimmed.startsWith("#")) continue
            if (!raw.startsWith(" ") && !raw.startsWith("\t") &&
                !trimmed.startsWith("- ")
            ) {
                val colon = trimmed.indexOf(':')
                section = if (colon > 0) trimmed.substring(0, colon) else ""
                continue
            }
            if (section != "proxies") continue
            if (trimmed.startsWith("- name:")) {
                flush()
                var name = trimmed.removePrefix("- name:").trim()
                name = if (name.startsWith("\"") || name.startsWith("'"))
                    name.trim('"', '\'').trim()
                else
                    name.substringBefore("#").trim()
                current = name
            } else if (trimmed.startsWith("- {")) {
                flush()
                val name = extractFlowField(trimmed, "name:")
                val type = extractFlowField(trimmed, "type:") ?: ""
                val server = extractFlowField(trimmed, "server:")
                val port = extractFlowField(trimmed, "port:")?.toIntOrNull()
                if (name != null) values.add(OfflineProxy(name, type, server, port))
            } else if (current != null && trimmed.startsWith("type:")) {
                currentType = trimmed.removePrefix("type:").trim()
                    .substringBefore("#").trim()
            } else if (current != null && trimmed.startsWith("server:")) {
                currentServer = trimmed.removePrefix("server:").trim()
                    .substringBefore("#").trim().trim('"', '\'').trim().ifBlank { null }
            } else if (current != null && trimmed.startsWith("port:")) {
                currentPort = trimmed.removePrefix("port:").trim()
                    .substringBefore("#").trim().toIntOrNull()
            }
        }
        flush()
        return values
    }

    // Same field-boundary match as DomainNodeActivity
    // .extractFlowMappingName, generalized to any field: a bare
    // indexOf("name:") would also match the "name:" inside `username:`.
    private fun extractFlowField(item: String, field: String): String? {
        var searchFrom = 0
        while (true) {
            val idx = item.indexOf(field, searchFrom)
            if (idx < 0) return null
            val before = if (idx == 0) ' ' else item[idx - 1]
            if (before != '{' && before != ' ' && before != ',' && before != '"') {
                searchFrom = idx + field.length
                continue
            }
            var rest = item.substring(idx + field.length).trim()
            if (rest.isEmpty()) return null
            if (rest[0] == '"' || rest[0] == '\'') {
                val quote = rest[0]
                val end = rest.indexOf(quote, 1)
                if (end <= 0) return null
                return rest.substring(1, end)
            }
            return rest.substringBefore(",").substringBefore("}").trim()
                .substringBefore("#").trim().ifBlank { null }
        }
    }

    // FEATURE-HOME-REDESIGN-3.0: box test (3.0). The mode tabs stay
    // enabled while stopped so a tap can give feedback instead of
    // going dead. patchHomeMode needs the core running (withClash
    // override read/write), so a stopped tap only shows the toast.
    private suspend fun MainDesign.patchHomeModeOrToast(mode: TunnelState.Mode) {
        if (clashRunning) patchHomeMode(mode)
        else showToast(DesignR.string.home_mode_needs_running, ToastDuration.Long)
    }

    // FEATURE-HOME-REDESIGN-3.0: mode switch from the home tabs. Same
    // session-override mechanism as ProxyActivity's PatchMode (read
    // override, set mode, write back) -- no new API. The toast is the
    // same "only valid for this session" note the proxy page shows.
    // Tabs update optimistically; the next fetch() re-reads the tunnel
    // state. Clearing currentNodeGroup re-scans the node source group:
    // Global mode reads GLOBAL, Rule mode the first Selector.
    private suspend fun MainDesign.patchHomeMode(mode: TunnelState.Mode) {
        showToast(DesignR.string.mode_switch_tips, ToastDuration.Long)
        withClash {
            val o = queryOverride(Clash.OverrideSlot.Session)
            o.mode = mode
            patchOverride(Clash.OverrideSlot.Session, o)
        }
        setMode(mode)
        currentNodeGroup = null
    }

    // FEATURE-HOME-REDESIGN-3.0: delay text for a home row, same
    // tri-state as ProxyViewState (Delay alone is 0xffff for both
    // untested and failed): never tested -> "未测", tested and failed
    // -> "-1", tested and alive -> "Nms".
    private fun delayTextOf(proxy: Proxy): String = when {
        !proxy.tested -> "未测"
        !proxy.alive -> "-1"
        proxy.delay in 0..Short.MAX_VALUE -> "${proxy.delay}ms"
        else -> "-1"
    }

    // FEATURE-EXITIP: decides whether the egress-IP line needs a (re)fetch
    // and launches it. The app's own traffic always goes through the
    // tunnel — TunService never disallows its own package, in any
    // access-control mode — so the lookup returns the node's egress IP,
    // never the phone's real IP. Direct mode has no node, so the line is
    // hidden there: a direct real IP is never presented as an exit IP.
    private fun MainDesign.refreshExitIpIfNeeded(node: String?) {
        if (node == null) {
            if (exitIpType != null || exitIpAddr != null) {
                exitIpType = null
                exitIpAddr = null
                exitIpNode = null
                lifecycleScope.launch {
                    setExitIpType(null)
                    setExitIpAddr(null)
                }
            }
            return
        }
        val now = System.currentTimeMillis()
        val stale = exitIpAddr != null && now - exitIpLastSuccessMs > 600_000
        val retryDue = exitIpAddr == null && now - exitIpLastAttemptMs > 60_000
        if (!exitIpFetching && (node != exitIpNode || stale || retryDue)) {
            val nodeChanged = node != exitIpNode
            exitIpFetching = true
            exitIpLastAttemptMs = now
            exitIpNode = node
            lifecycleScope.launch {
                // Never show the previous node's IP while the new lookup
                // is in flight; the lines reappear once it succeeds.
                if (nodeChanged) {
                    exitIpType = null
                    exitIpAddr = null
                    setExitIpType(null)
                    setExitIpAddr(null)
                }
                val info = fetchExitIpInfo()
                if (info != null) exitIpLastSuccessMs = System.currentTimeMillis()
                exitIpType = info?.first
                exitIpAddr = info?.second
                exitIpFetching = false
                setExitIpType(exitIpType)
                setExitIpAddr(exitIpAddr)
            }
        }
    }

    // FEATURE-EXITIP: one lookup of the tunnel's egress IP, its country,
    // city and hosting flag, via ip-api's free endpoint (HTTP-only tier;
    // the request travels inside the VPN tunnel). This HTTP call only
    // works because network_security_config.xml permits cleartext for
    // ip-api.com alone (FEATURE-EXITIP-CLEARTEXT); without that entry
    // Android 9+ blocks it and every lookup fails. Country prefers the
    // localized name (lang=zh-CN); when the service ignores the language
    // and returns an ASCII name, the country code is used instead.
    // FEATURE-RUNCARD-V2: returns (type, addr), where type is the
    // datacenter/residential word (or null when hosting is unknown)
    // and addr is "Country[/City] IP", "Country IP", or just "IP". Any
    // failure yields null and the card simply shows no IP lines.
    private suspend fun fetchExitIpInfo(): Pair<String?, String?>? = withContext(Dispatchers.IO) {
        val conn = URL("http://ip-api.com/json?fields=status,query,country,countryCode,city,regionName,hosting&lang=zh-CN")
            .openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            if (json.optString("status") != "success") return@withContext null
            val ip = json.optString("query").takeIf { it.isNotEmpty() } ?: return@withContext null
            val countryRaw = json.optString("country")
            val country = when {
                countryRaw.any { it.code > 127 } -> countryRaw
                json.optString("countryCode").isNotEmpty() -> json.optString("countryCode")
                else -> null
            }
            val city = json.optString("city").takeIf { it.isNotEmpty() }
                ?: json.optString("regionName").takeIf { it.isNotEmpty() }
            // FEATURE-HOME-REDESIGN-3.0: (h) demo order is country
            // first, IP last ("新加坡 129.221.185.227"); the city sits
            // between country and IP and is dropped when it repeats
            // the country (e.g. Singapore city in Singapore).
            val addr = when {
                country != null && city != null && !city.equals(country, ignoreCase = true) -> "$country/$city $ip"
                country != null -> "$country $ip"
                else -> ip
            }
            val hosting = if (json.has("hosting")) json.optBoolean("hosting") else null
            val type = hosting?.let {
                getString(if (it) DesignR.string.exit_ip_datacenter else DesignR.string.exit_ip_residential)
            }
            type to addr
        } catch (e: Exception) {
            // FEATURE-EXITIP-CLEARTEXT: log the reason instead of
            // swallowing it, so a future failure (e.g. cleartext still
            // blocked) is diagnosable from logcat instead of silently
            // missing lines. The card still just hides the IP lines.
            Log.w("bash-exitip", "fetchExitIpInfo failed", e)
            null
        } finally {
            conn.disconnect()
        }
    }

    // FEATURE-CURNODE: the node shown on the hero card, plus its
    // protocol. Global mode shows GLOBAL's current node; rule mode
    // shows the current node of the first manually-selectable
    // (Selector) group, which is the main selector in this app's
    // configs; direct mode and configs without a Selector show no
    // node. Blank `now` means nothing selected yet. The protocol is
    // the Proxy.type of that node; a group `now` yields null (a
    // "Selector" is not a protocol and the protocol view hides).
    private suspend fun IClashManager.resolveCurrentNode(): Pair<String?, String?> {
        fun typeOf(group: com.github.kr328.clash.core.model.ProxyGroup, now: String?): String? {
            val proxy = now?.let { n -> group.proxies.find { it.name == n } } ?: return null
            return if (proxy.isGroup) null else proxy.type.takeIf { it.isNotBlank() }
        }
        return when (queryTunnelState().mode) {
            TunnelState.Mode.Direct -> null to null
            TunnelState.Mode.Global -> {
                val group = queryProxyGroup("GLOBAL", ProxySort.Default)
                val now = group.now.takeIf { it.isNotBlank() }
                now to typeOf(group, now)
            }
            else -> {
                currentNodeGroup?.let { name ->
                    val group = queryProxyGroup(name, ProxySort.Default)
                    if (group.type == "Selector") {
                        val now = group.now.takeIf { it.isNotBlank() }
                        return now to typeOf(group, now)
                    }
                    currentNodeGroup = null
                }
                for (name in queryProxyGroupNames(false)) {
                    if (name == "GLOBAL")
                        continue
                    val group = queryProxyGroup(name, ProxySort.Default)
                    if (group.type == "Selector") {
                        currentNodeGroup = name
                        val now = group.now.takeIf { it.isNotBlank() }
                        return now to typeOf(group, now)
                    }
                }
                null to null
            }
        }
    }

    private suspend fun MainDesign.startClash() {
        val active = withProfile { queryActive() }

        if (active == null || !active.imported) {
            showToast(DesignR.string.no_profile_selected, ToastDuration.Long) {
                setAction(DesignR.string.profiles) {
                    startActivity(ProfilesActivity::class.intent)
                }
            }

            return
        }

        val vpnRequest = startClashService()

        try {
            if (vpnRequest != null) {
                val result = startActivityForResult(
                    ActivityResultContracts.StartActivityForResult(),
                    vpnRequest
                )

                if (result.resultCode == RESULT_OK)
                    startClashService()
            }
        } catch (e: Exception) {
            design?.showToast(DesignR.string.unable_to_start_vpn, ToastDuration.Long)
        }
    }

    private suspend fun queryAppVersionName(): String {
        return withContext(Dispatchers.IO) {
            packageManager.getPackageInfo(packageName, 0).versionName + "\n" + Bridge.nativeCoreVersion().replace("_", "-")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val requestPermissionLauncher =
                registerForActivityResult(RequestPermission()
                ) { isGranted: Boolean ->
                }
            if (ContextCompat.checkSelfPermission(
                    this,
                    android.Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED) {
                requestPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        setupShortcuts()
    }

    private fun setupShortcuts() {
        // Skip dynamic shortcut setup when the app icon is hidden.
        if (uiStore.hideAppIcon) return

        val flags = Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or
            Intent.FLAG_ACTIVITY_NO_ANIMATION

        val toggle = ShortcutInfoCompat.Builder(this, "toggle_clash")
            .setShortLabel(getString(DesignR.string.shortcut_toggle_short))
            .setLongLabel(getString(DesignR.string.shortcut_toggle_long))
            .setIcon(IconCompat.createWithResource(this, R.drawable.ic_toggle_all))
            .setIntent(
                Intent(Intents.ACTION_TOGGLE_CLASH)
                    .setClassName(this, ExternalControlActivity::class.java.name)
                    .addFlags(flags)
            )
            .setRank(0)
            .build()

        val start = ShortcutInfoCompat.Builder(this, "start_clash")
            .setShortLabel(getString(DesignR.string.shortcut_start_short))
            .setLongLabel(getString(DesignR.string.shortcut_start_long))
            .setIcon(IconCompat.createWithResource(this, R.drawable.ic_toggle_on))
            .setIntent(
                Intent(Intents.ACTION_START_CLASH)
                    .setClassName(this, ExternalControlActivity::class.java.name)
                    .addFlags(flags)
            )
            .setRank(1)
            .build()

        val stop = ShortcutInfoCompat.Builder(this, "stop_clash")
            .setShortLabel(getString(DesignR.string.shortcut_stop_short))
            .setLongLabel(getString(DesignR.string.shortcut_stop_long))
            .setIcon(IconCompat.createWithResource(this, R.drawable.ic_toggle_off))
            .setIntent(
                Intent(Intents.ACTION_STOP_CLASH)
                    .setClassName(this, ExternalControlActivity::class.java.name)
                    .addFlags(flags)
            )
            .setRank(2)
            .build()

        ShortcutManagerCompat.setDynamicShortcuts(this, listOf(toggle, start, stop))
    }
}
