// FEATURE-HOME-REDESIGN-3.0: Bash 3.0 home (rev6). Full rewrite of the
// old home (LargeActionCard running/proxy/profile cards +
// LargeActionLabel entries are gone from the layout; the components
// themselves stay, other pages still use them). This class owns the
// view only: top bar (config name + mode tabs), hero card (round
// power button, current node + chip + protocol, exit and traffic
// lines), group chips, node list (HomeNodeAdapter) and the 2x3 bottom
// grid. Data (groups, nodes, delays, mode) is pushed in from
// MainActivity; node taps and group taps go back out through the
// onHomeNodeClick / onHomeGroupClick callbacks, mode/columns/speed
// test through Request (they carry no payload -- Request is an enum).
// Everything here runs on the main thread: every setter switches to
// Dispatchers.Main, matching the old setters.
package com.github.kr328.clash.design

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.core.util.trafficTotal
import com.github.kr328.clash.design.adapter.HomeNodeAdapter
import com.github.kr328.clash.design.adapter.HomeNodeItem
import com.github.kr328.clash.design.adapter.HomeNodeItemDecoration
import com.github.kr328.clash.design.databinding.DesignMainBinding
import com.github.kr328.clash.design.util.layoutInflater
import com.github.kr328.clash.design.util.resolveThemedColor
import com.github.kr328.clash.design.util.root
import com.google.android.material.card.MaterialCardView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainDesign(context: Context) : Design<MainDesign.Request>(context) {
    enum class Request {
        ToggleStatus,
        OpenProxy,
        // FEATURE-2B BEGIN: homepage entry for per-app node picks.
        // (Kept: now reached from the bottom grid instead of a label.)
        OpenAppNodes,
        // FEATURE-2B END
        // FEATURE-1C BEGIN: homepage entry for the app blocklist.
        OpenBlockedApps,
        // FEATURE-DOMAINNODE BEGIN: homepage entry for domain/keyword
        // designated nodes.
        OpenDomainNodes,
        // FEATURE-DOMAINNODE END
        // FEATURE-1C END
        OpenProfiles,
        OpenSettings,
        // FEATURE-HOME-REDESIGN-3.0: mode tabs (no payload -- Request
        // is an enum, so one entry per mode) and the two payload-free
        // home actions. Node taps and group taps carry a name and go
        // through onHomeNodeClick / onHomeGroupClick instead.
        SetModeRule,
        SetModeGlobal,
        SetModeDirect,
        ToggleHomeColumns,
        TestHomeGroup,
    }

    private val binding = DesignMainBinding
        .inflate(context.layoutInflater, context.root, false)

    override val root: View
        get() = binding.root

    // FEATURE-HOME-REDESIGN-3.0: payload callbacks. Set by MainActivity
    // after construction; invoked on the main thread from click
    // listeners, so the activity launches its own coroutine for the
    // blocking core calls.
    var onHomeNodeClick: ((String) -> Unit)? = null
    var onHomeGroupClick: ((String) -> Unit)? = null

    private val green = ContextCompat.getColor(context, R.color.color_bash_green)
    private val greenDarkText =
        ContextCompat.getColor(context, R.color.color_bash_green_dark_text)
    private val secondary =
        ContextCompat.getColor(context, R.color.color_bash_secondary)
    private val powerOffBg =
        ContextCompat.getColor(context, R.color.color_bash_power_off_bg)
    private val powerOffIcon =
        ContextCompat.getColor(context, R.color.color_bash_power_off_icon)
    private val chipInactiveBg =
        ContextCompat.getColor(context, R.color.color_bash_chip_inactive_bg)
    // FEATURE-HOME-REDESIGN-3.0: named surfaceColor, not surface: the
    // base Design class already exposes a public `surface: Surface`
    // (insets for data binding), and a private Int field of the same
    // name hides it from the binding compiler -- kapt then fails with
    // no source error (same failure mode as the missing View import in
    // 2.11.38). `self.surface` in design_main.xml must keep resolving
    // to the inherited Surface.
    private val surfaceColor =
        context.resolveThemedColor(com.google.android.material.R.attr.colorSurface)
    private val white = ContextCompat.getColor(context, android.R.color.white)

    private val dotDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
    }

    private val nodeAdapter = HomeNodeAdapter(context) { name ->
        onHomeNodeClick?.invoke(name)
    }

    private var running: Boolean = false
    private var mode: TunnelState.Mode = TunnelState.Mode.Rule
    private var modeName: String = context.getString(R.string.rule_mode)
    private var currentNode: String? = null
    private var currentNodeType: String? = null
    private var exitIpType: String = ""
    private var exitIpAddr: String = ""
    private var speedTesting: Boolean = false

    suspend fun setProfileName(name: String?) {
        withContext(Dispatchers.Main) {
            binding.profileNameView.text = name ?: context.getString(R.string.not_selected)
        }
    }

    suspend fun setClashRunning(running: Boolean) {
        withContext(Dispatchers.Main) {
            // `this` here is the withContext CoroutineScope, and the
            // parameter shadows the field, so qualify the receiver.
            this@MainDesign.running = running
            applyRunningState()
        }
    }

    suspend fun setForwarded(value: Long) {
        withContext(Dispatchers.Main) {
            binding.heroTrafficLine.visibility = View.VISIBLE
            binding.heroTrafficLine.text =
                context.getString(R.string.home_forwarded_line, value.trafficTotal())
        }
    }

    // FEATURE-CURNODE: current node shown on the hero card. Unlike the
    // old card, the value is NOT cleared when stopped: the demo keeps
    // showing the last node greyed out, and the 1-second ticker only
    // refreshes it while running.
    suspend fun setCurrentNode(node: String?) {
        withContext(Dispatchers.Main) {
            currentNode = node
            updateHeroNodeRow()
        }
    }

    // FEATURE-HOME-REDESIGN-3.0: protocol of the current node
    // (Proxy.type, e.g. VLESS). Null/blank hides the protocol view;
    // a group `now` (isGroup) also yields null -- "Selector" is not a
    // protocol.
    suspend fun setCurrentNodeType(type: String?) {
        withContext(Dispatchers.Main) {
            currentNodeType = type
            updateHeroNodeRow()
        }
    }

    // FEATURE-RUNCARD-V2: the two egress-IP pieces. exitIpType is the
    // datacenter/residential word ("" when unknown -- the hero chip
    // then defaults to datacenter, see updateHeroChip); exitIpAddr is
    // "Country[/City] IP" ("" hides the exit line).
    suspend fun setExitIpType(type: String?) {
        withContext(Dispatchers.Main) {
            exitIpType = type ?: ""
            updateHeroChip()
        }
    }

    suspend fun setExitIpAddr(addr: String?) {
        withContext(Dispatchers.Main) {
            exitIpAddr = addr ?: ""
            if (exitIpAddr.isEmpty()) {
                binding.heroExitLine.visibility = View.GONE
            } else {
                binding.heroExitLine.visibility = View.VISIBLE
                binding.heroExitLine.text =
                    context.getString(R.string.home_exit_line, exitIpAddr)
            }
        }
    }

    suspend fun setMode(mode: TunnelState.Mode) {
        withContext(Dispatchers.Main) {
            // Same as setClashRunning: qualify the receiver, the
            // parameter shadows the field.
            this@MainDesign.mode = mode
            modeName = when (mode) {
                TunnelState.Mode.Direct -> context.getString(R.string.direct_mode)
                TunnelState.Mode.Global -> context.getString(R.string.global_mode)
                TunnelState.Mode.Rule -> context.getString(R.string.rule_mode)
                else -> context.getString(R.string.rule_mode)
            }
            updateSubtitle()
            updateModeTabs()
        }
    }

    // FEATURE-HOME-REDESIGN-3.0: group chips. Only the groups
    // MainActivity passes in are drawn -- the live Oracle /
    // 自动选择 / 故障转移 groups that really exist in the config.
    // An empty list hides the chip row (never crashes). The selected
    // chip is raised with green text; taps go out through
    // onHomeGroupClick.
    suspend fun setHomeGroups(groups: List<String>, selected: String?) {
        withContext(Dispatchers.Main) {
            val row = binding.groupChipRow
            row.removeAllViews()
            if (groups.isEmpty()) {
                row.visibility = View.GONE
                return@withContext
            }
            row.visibility = View.VISIBLE
            val touchHeight = context.resources
                .getDimensionPixelSize(R.dimen.home_control_touch_height)
            val visualHeight = context.resources
                .getDimensionPixelSize(R.dimen.home_control_visual_height)
            val chipGap = context.resources.getDimensionPixelSize(R.dimen.home_node_gap)
            val radius = context.resources
                .getDimensionPixelSize(R.dimen.home_control_radius).toFloat()
            for (name in groups) {
                val isSelected = name == selected
                val card = MaterialCardView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, visualHeight
                    )
                    // CardView has no cardCornerRadius setter (that
                    // name exists only as an XML attribute); corner
                    // radius is set via setRadius, which
                    // MaterialCardView overrides to update the shape
                    // drawable too.
                    setRadius(radius)
                    cardElevation = if (isSelected) 2f else 0f
                    setCardBackgroundColor(
                        if (isSelected) surfaceColor else chipInactiveBg
                    )
                }
                val label = TextView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    text = name
                    textSize = 16f
                    gravity = android.view.Gravity.CENTER
                    setPadding(
                        context.resources.getDimensionPixelSize(R.dimen.home_node_gap) * 2,
                        0,
                        context.resources.getDimensionPixelSize(R.dimen.home_node_gap) * 2,
                        0
                    )
                    setTextColor(if (isSelected) greenDarkText else secondary)
                    setTypeface(typeface, if (isSelected) android.graphics.Typeface.BOLD
                    else android.graphics.Typeface.NORMAL)
                }
                card.addView(label)
                val touch = FrameLayout(context).apply {
                    layoutParams = android.widget.LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, touchHeight
                    ).apply { marginEnd = chipGap }
                    setPadding(0, (touchHeight - visualHeight) / 2, 0,
                        (touchHeight - visualHeight) / 2)
                    isEnabled = running
                    setOnClickListener { onHomeGroupClick?.invoke(name) }
                }
                touch.addView(card)
                row.addView(touch)
            }
        }
    }

    // FEATURE-HOME-REDESIGN-3.0: node list. The count in the section
    // title is the live list size -- never a hardcoded number. An
    // empty list shows the proxy page's "no groups" empty text.
    suspend fun setHomeNodes(items: List<HomeNodeItem>) {
        withContext(Dispatchers.Main) {
            nodeAdapter.items = items
            binding.nodeListTitle.text =
                context.getString(R.string.home_node_list_title, items.size)
            binding.nodeListEmpty.visibility =
                if (items.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    // FEATURE-HOME-REDESIGN-3.0: 1/2 column preference. The button
    // always shows the TARGET state: "分列" while single-column,
    // "单列" while two-column.
    suspend fun setHomeColumns(columns: Int) {
        withContext(Dispatchers.Main) {
            (binding.nodeListView.layoutManager as? GridLayoutManager)
                ?.spanCount = columns
            nodeAdapter.columns = columns
            binding.viewModeButton.text = if (columns == 1)
                context.getString(R.string.home_split_columns)
            else
                context.getString(R.string.single)
        }
    }

    suspend fun setHomeSpeedTesting(testing: Boolean) {
        withContext(Dispatchers.Main) {
            speedTesting = testing
            binding.speedTestButton.text = if (testing)
                context.getString(R.string.home_speed_testing)
            else
                context.getString(R.string.home_speed_test)
            updateSpeedTestEnabled()
        }
    }

    private fun updateSubtitle() {
        binding.subtitleView.text = if (running)
            context.getString(R.string.home_subtitle_active, modeName)
        else
            context.getString(R.string.home_subtitle_inactive, modeName)
    }

    private fun updateModeTabs() {
        val tabs = listOf(
            Triple(binding.modeTabRuleCard, binding.modeTabRule, TunnelState.Mode.Rule),
            Triple(binding.modeTabGlobalCard, binding.modeTabGlobal, TunnelState.Mode.Global),
            Triple(binding.modeTabDirectCard, binding.modeTabDirect, TunnelState.Mode.Direct),
        )
        for ((card, label, tabMode) in tabs) {
            val active = tabMode == mode
            card.cardElevation = if (active) 2f else 0f
            card.setCardBackgroundColor(if (active) surfaceColor else chipInactiveBg)
            label.setTextColor(if (active) greenDarkText else secondary)
            label.setTypeface(label.typeface,
                if (active) android.graphics.Typeface.BOLD
                else android.graphics.Typeface.NORMAL)
        }
    }

    private fun updateHeroNodeRow() {
        if (currentNode.isNullOrBlank()) {
            binding.heroNodeRow.visibility = View.GONE
            return
        }
        binding.heroNodeRow.visibility = View.VISIBLE
        binding.heroNodeName.text = currentNode
        if (currentNodeType.isNullOrBlank()) {
            binding.heroNodeType.visibility = View.GONE
        } else {
            binding.heroNodeType.visibility = View.VISIBLE
            binding.heroNodeType.text = currentNodeType
        }
        updateHeroChip()
    }

    // FEATURE-HOME-REDESIGN-3.0: hero chip. exitIpType comes from the
    // ip-api hosting flag for the CURRENT node only; an empty value
    // defaults to datacenter (every live node is a datacenter node).
    // List rows always draw datacenter -- see HomeNodeAdapter.
    private fun updateHeroChip() {
        val residential = exitIpType.isNotEmpty() &&
            exitIpType == context.getString(R.string.exit_ip_residential)
        binding.heroChip.text = if (exitIpType.isEmpty())
            context.getString(R.string.exit_ip_datacenter) else exitIpType
        binding.heroChip.setBackgroundResource(
            if (residential) R.drawable.bg_chip_residential
            else R.drawable.bg_chip_datacenter
        )
        binding.heroChip.setTextColor(
            if (residential)
                ContextCompat.getColor(context, R.color.color_bash_chip_residential_text)
            else greenDarkText
        )
    }

    private fun updateSpeedTestEnabled() {
        // FEATURE-HOME-OFFLINE-PROBE-3.0.3: the button stays live
        // while stopped too -- it runs the direct TCP probe then
        // (TestHomeGroup branches on `running`), so the boss can pick
        // a node before starting the VPN.
        binding.speedTestTouch.isEnabled = !speedTesting
    }

    // FEATURE-HOME-REDESIGN-3.0: off state (demo .off). The power
    // button stays fully live; the top bar and hero rows grey (alpha
    // 0.45) because there is no live data while stopped.
    // (g) The bottom 6 entries are the exception to the old rev6 rule
    // of "grey the whole screen": they stay clickable while stopped
    // (the old labels opened their pages while stopped, so rules can
    // be filled in before starting -- FEATURE-1C/2B/DOMAINNODE), only
    // their look is dimmed via bottomGrid.alpha below. The walk in
    // setInteractiveEnabled skips the bottomGrid subtree. The column
    // toggle stays enabled while stopped too -- it is a pure display
    // preference (pref flip + setHomeColumns, no core call), and the
    // boss requires it adjustable any time ("分列可以调整为一列或2列，
    // 不是固定的"). The mode tabs stay enabled as well, but only to
    // give feedback: a stopped tap shows the "start the proxy first"
    // toast in MainActivity instead of patching the mode (patchHomeMode
    // needs the core running). Group chips stay disabled while stopped
    // (none exist then anyway -- setHomeGroups gets an empty list),
    // and the node rows stay under the adapter's own stopped logic
    // (item.clickable).
    // FEATURE-HOME-OFFLINE-PROBE-3.0.3: the node list area (section
    // header + control row + list frame) no longer greys while
    // stopped -- the speed test runs the direct probe then, so the
    // area is usable, not dead. Only the top bar and hero (no live
    // data) stay dimmed.
    private fun applyRunningState() {
        binding.powerButtonCard.setCardBackgroundColor(
            if (running) green else powerOffBg
        )
        binding.powerButtonIcon.setColorFilter(
            if (running) white else powerOffIcon
        )
        dotDrawable.setColor(if (running) green else powerOffIcon)
        updateSubtitle()
        updateSpeedTestEnabled()

        // FEATURE-HOME-STOPPED-DIM-3.0.3 (Boss 2026-12-09): while
        // stopped, only what can still be set stays black; the rest
        // goes grey. Black while stopped: power (starts the VPN),
        // speed test (offline probe), column toggle (display pref),
        // bottom 6 (they open their pages). Grey while stopped:
        // profile name + subtitle + mode tabs (nothing to set -- the
        // tabs only toast), hero rows (no live data), group chips
        // (a tap only moves the highlight, refreshHomeNodes is a
        // no-op while stopped so the list never follows), the list
        // title, and the node rows (a tap cannot switch nodes
        // without the core running).
        val dimmed = if (running) 1f else 0.45f
        binding.homeTopBar.alpha = dimmed
        binding.heroNodeRow.alpha = dimmed
        binding.heroExitLine.alpha = dimmed
        binding.heroTrafficLine.alpha = dimmed
        binding.groupChipRow.alpha = dimmed
        binding.viewModeTouch.alpha = 1f
        binding.nodeListTitle.alpha = dimmed
        binding.speedTestTouch.alpha = 1f
        binding.nodeListFrame.alpha = dimmed
        binding.bottomGrid.alpha = 1f

        setInteractiveEnabled(binding.homeContent, running)
    }

    private fun setInteractiveEnabled(view: View, enabled: Boolean) {
        if (view === binding.powerButtonCard) return
        if (view === binding.nodeListView) return
        // FEATURE-HOME-REDESIGN-3.0: (g) the bottom 6 entries stay
        // usable while stopped -- skip this whole subtree so the walk
        // never disables them. They also stay black while stopped
        // (FEATURE-HOME-STOPPED-DIM-3.0.3: bottomGrid.alpha is 1f).
        if (view === binding.bottomGrid) return
        // The speed test touch frame is owned by
        // updateSpeedTestEnabled (running && !testing); the walk must
        // not re-enable it mid-test.
        if (view === binding.speedTestTouch) return
        // FEATURE-HOME-REDESIGN-3.0: box test (3.0). The column
        // toggle is a pure display preference, so it stays usable
        // while stopped; the mode tabs stay enabled too, but only to
        // give feedback (a stopped tap shows the "start the proxy
        // first" toast in MainActivity instead of patching the mode).
        // The toggle stays black while stopped
        // (FEATURE-HOME-STOPPED-DIM-3.0.3); the mode tabs are grey
        // via homeTopBar.alpha.
        if (view === binding.viewModeTouch) return
        if (view === binding.modeTabRuleTouch) return
        if (view === binding.modeTabGlobalTouch) return
        if (view === binding.modeTabDirectTouch) return
        if (view.isClickable) view.isEnabled = enabled
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                setInteractiveEnabled(view.getChildAt(i), enabled)
            }
        }
    }

    init {
        binding.self = this

        // FEATURE-RUNCARD-V2: never leave the exit-IP pieces null (see
        // the variable comment in the old design_main.xml).
        binding.activeDotView.background = dotDrawable
        binding.heroExitLine.visibility = View.GONE
        // Traffic line stays hidden until the first setForwarded: the
        // 1-second ticker only runs while started, and an empty
        // "已转发 " would render with a dangling value.
        binding.heroTrafficLine.visibility = View.GONE

        binding.nodeListView.apply {
            layoutManager = GridLayoutManager(context, 1)
            adapter = nodeAdapter
            addItemDecoration(HomeNodeItemDecoration(context))
        }

        updateSubtitle()
        updateModeTabs()
        applyRunningState()
    }

    fun request(request: Request) {
        requests.trySend(request)
    }
}
