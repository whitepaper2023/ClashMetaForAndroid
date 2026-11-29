package com.github.kr328.clash.design

import android.content.Context
import android.content.res.ColorStateList
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.viewpager2.widget.ViewPager2
import com.github.kr328.clash.core.model.Proxy
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.design.adapter.ProxyAdapter
import com.github.kr328.clash.design.adapter.ProxyPageAdapter
import com.github.kr328.clash.design.component.ProxyMenu
import com.github.kr328.clash.design.component.ProxyViewConfig
import com.github.kr328.clash.design.databinding.DesignProxyBinding
import com.github.kr328.clash.design.model.ProxyState
import com.github.kr328.clash.design.store.UiStore
import com.github.kr328.clash.design.util.applyFrom
import com.github.kr328.clash.design.util.layoutInflater
import com.github.kr328.clash.design.util.resolveThemedColor
import com.github.kr328.clash.design.util.root
import com.google.android.material.tabs.TabLayoutMediator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ProxyDesign(
    context: Context,
    overrideMode: TunnelState.Mode?,
    groupNames: List<String>,
    uiStore: UiStore,
) : Design<ProxyDesign.Request>(context) {
    sealed class Request {
        object ReloadAll : Request()
        object ReLaunch : Request()
        // FEATURE-PASTE: open the paste-a-node dialog.
        object PasteProxy : Request()
        // FEATURE-HOME-REDESIGN-3.0 BEGIN: open the Providers page. The 3.0
        // home rev6 buttons have no Providers entry, so it lives in this
        // page's overflow menu instead of being dropped.
        object OpenProviders : Request()
        // FEATURE-HOME-REDESIGN-3.0 END
        // FEATURE-PROXY-VIEWMODE BEGIN: 1/2 column toggle for the proxy
        // node grid, mirroring the home page's ToggleHomeColumns: the
        // activity flips uiStore.proxyColumns, applies the new column
        // count on the design and reloads rows the same way the ⋮ menu
        // does (config.proxyLine + ReloadAll).
        object ToggleProxyColumns : Request()
        // FEATURE-PROXY-VIEWMODE END

        data class PatchMode(val mode: TunnelState.Mode?) : Request()
        data class Reload(val index: Int) : Request()
        data class Select(val index: Int, val name: String) : Request()
        data class UrlTest(val index: Int) : Request()
        // FEATURE-4: long-press single test (isGroup rows test the group).
        data class TestProxy(val index: Int, val name: String, val isGroup: Boolean) : Request()
        // FEATURE-USAGE-REFRESH: long-press on a display-only usage node
        // refreshes the active subscription instead of testing it.
        data class RefreshProfile(val index: Int) : Request()
    }

    private val binding = DesignProxyBinding
        .inflate(context.layoutInflater, context.root, false)

    // FEATURE-PROXY-VIEWMODE BEGIN: the grid starts from the saved
    // proxyColumns preference (kept in sync with uiStore.proxyLine by
    // the ⋮ menu and the header toggle; the ⋮ menu can also reach 3).
    private var config = ProxyViewConfig(
        context,
        uiStore.proxyColumns.coerceIn(1, 3),
    )
    // FEATURE-PROXY-VIEWMODE END

    private val menu: ProxyMenu by lazy {
        ProxyMenu(context, binding.menuView, overrideMode, uiStore, requests) {
            config.proxyLine = uiStore.proxyLine

            // FEATURE-PROXY-VIEWMODE: the ⋮ menu can change columns too;
            // refresh the header toggle's label so it always shows the
            // TARGET state (e.g. picking 单列 must flip the button to 分列).
            updateProxyViewModeButton()
        }
    }

    private val adapter: ProxyPageAdapter
        get() = binding.pagesView.adapter!! as ProxyPageAdapter

    private var horizontalScrolling = false
    private val verticalBottomScrolled: Boolean
        get() = adapter.states[binding.pagesView.currentItem].bottom
    private var urlTesting: Boolean
        get() = adapter.states[binding.pagesView.currentItem].urlTesting
        set(value) {
            adapter.states[binding.pagesView.currentItem].urlTesting = value
        }

    // FEATURE-HOME-REDESIGN-3.0 BEGIN: live per-group row counts for the
    // "节点列表（N）" header (never a hardcoded number: groups reload,
    // filters hide rows, and pasted nodes add rows).
    private val groupCounts = IntArray(groupNames.size)

    private fun updateProxyListHeader() {
        val count = groupCounts.getOrElse(binding.pagesView.currentItem) { 0 }

        binding.proxyListTitleView.text =
            context.getString(R.string.proxy_node_list_count, count)
    }

    // FEATURE-HOME-REDESIGN-3.0: TabLayout exposes no textSize attribute
    // and styles.xml is owned by the home agent, so the 15sp group-tab
    // text size from inner-proxy.html is set on the tab TextViews
    // directly. Defensive traversal: if the Material internals change,
    // this silently no-ops instead of crashing.
    private fun applyProxyTabTextSize() {
        val strip = binding.tabLayoutView.getChildAt(0) as? ViewGroup ?: return

        for (i in 0 until strip.childCount) {
            val tabView = strip.getChildAt(i) as? ViewGroup ?: continue

            for (j in 0 until tabView.childCount) {
                (tabView.getChildAt(j) as? TextView)?.textSize = 15f
            }
        }
    }
    // FEATURE-HOME-REDESIGN-3.0 END

    override val root: View = binding.root

    suspend fun updateGroup(
        position: Int,
        proxies: List<Proxy>,
        selectable: Boolean,
        parent: ProxyState,
        links: Map<String, ProxyState>
    ) {
        adapter.updateAdapter(position, proxies, selectable, parent, links)

        adapter.states[position].urlTesting = false

        // FEATURE-HOME-REDESIGN-3.0 BEGIN: remember this group's live row
        // count for the "节点列表（N）" header; refresh the header only
        // when this is the page on screen.
        groupCounts[position] = proxies.size

        if (position == binding.pagesView.currentItem)
            updateProxyListHeader()
        // FEATURE-HOME-REDESIGN-3.0 END

        updateUrlTestButtonStatus()
    }

    suspend fun requestRedrawVisible() {
        withContext(Dispatchers.Main) {
            adapter.requestRedrawVisible()
        }
    }

    suspend fun showModeSwitchTips() {
        withContext(Dispatchers.Main) {
            Toast.makeText(context, R.string.mode_switch_tips, Toast.LENGTH_LONG).show()
        }
    }

    init {
        binding.self = this

        binding.activityBarLayout.applyFrom(context)

        // FEATURE-PROXY-VIEWMODE BEGIN: sync the toggle button's initial
        // text with the saved column state (the XML default only covers
        // the default 2-column case).
        updateProxyViewModeButton()
        // FEATURE-PROXY-VIEWMODE END

        binding.menuView.setOnClickListener {
            menu.show()
        }

        if (groupNames.isEmpty()) {
            binding.emptyView.visibility = View.VISIBLE

            binding.urlTestView.visibility = View.GONE
            binding.tabLayoutView.visibility = View.GONE
            binding.elevationView.visibility = View.GONE
            binding.pagesView.visibility = View.GONE
            binding.urlTestFloatView.visibility = View.GONE
            // FEATURE-HOME-REDESIGN-3.0 BEGIN
            binding.proxyListHeaderView.visibility = View.GONE
            // FEATURE-HOME-REDESIGN-3.0 END
        } else {
            binding.urlTestFloatView.supportImageTintList = ColorStateList.valueOf(
                context.resolveThemedColor(com.google.android.material.R.attr.colorOnPrimary)
            )

            binding.pagesView.apply {
                adapter = ProxyPageAdapter(
                    surface,
                    config,
                    List(groupNames.size) { index ->
                        ProxyAdapter(config, { name ->
                            requests.trySend(Request.Select(index, name))
                        }) { proxy ->
                            // FEATURE-USAGE-REFRESH: a display-only usage
                            // node (📊 InstaBox / 📈 Oracle-OW name prefix)
                            // is a fake socks5 127.0.0.1:1 entry whose label
                            // IS the usage figure. Testing it always yields
                            // -1 and can never update its label, so a
                            // long-press refreshes the active subscription
                            // instead; the re-downloaded file carries the
                            // latest usage in the node name. Real nodes
                            // and groups keep the FEATURE-4 single test.
                            if (proxy.name.startsWith("📊") || proxy.name.startsWith("📈"))
                                requests.trySend(Request.RefreshProfile(index))
                            else
                                // FEATURE-4: long-press single test.
                                requests.trySend(Request.TestProxy(index, proxy.name, proxy.isGroup))
                        }
                    }
                ) {
                    if (it == currentItem)
                        updateUrlTestButtonStatus()
                }

                registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                    override fun onPageScrollStateChanged(state: Int) {
                        horizontalScrolling = state != ViewPager2.SCROLL_STATE_IDLE

                        updateUrlTestButtonStatus()
                    }

                    override fun onPageSelected(position: Int) {
                        uiStore.proxyLastGroup = groupNames[position]

                        // FEATURE-HOME-REDESIGN-3.0 BEGIN: the header count
                        // follows the page on screen.
                        updateProxyListHeader()
                        // FEATURE-HOME-REDESIGN-3.0 END
                    }
                })
            }

            TabLayoutMediator(binding.tabLayoutView, binding.pagesView) { tab, index ->
                tab.text = groupNames[index]
            }.attach()

            // FEATURE-HOME-REDESIGN-3.0 BEGIN: 15sp group-tab text (the tabs
            // exist synchronously once the mediator is attached) and the
            // initial header count (0 until the first updateGroup lands).
            applyProxyTabTextSize()
            updateProxyListHeader()
            // FEATURE-HOME-REDESIGN-3.0 END

            val initialPosition = groupNames.indexOf(uiStore.proxyLastGroup)

            binding.pagesView.post {
                if (initialPosition > 0)
                    binding.pagesView.setCurrentItem(initialPosition, false)
            }
        }
    }

    fun requestUrlTesting() {
        urlTesting = true

        requests.trySend(Request.UrlTest(binding.pagesView.currentItem))

        updateUrlTestButtonStatus()
    }

    // FEATURE-PROXY-VIEWMODE BEGIN: header toggle tap -> activity flips
    // the preference and applies it (setProxyColumns + ReloadAll, the
    // ⋮ menu's path), so the grid columns never get a second driver.
    fun requestToggleProxyColumns() {
        requests.trySend(Request.ToggleProxyColumns)
    }

    // FEATURE-PROXY-VIEWMODE: 1/2 column preference. The button always
    // shows the TARGET state: "分列" while single-column, "单列" while
    // multi-column (2 or 3 columns from the ⋮ menu).
    suspend fun setProxyColumns(columns: Int) {
        withContext(Dispatchers.Main) {
            config.proxyLine = columns

            updateProxyViewModeButton()
        }
    }

    private fun updateProxyViewModeButton() {
        binding.proxyViewModeButton.text = if (config.proxyLine == 1)
            context.getString(R.string.home_split_columns)
        else
            context.getString(R.string.single)
    }
    // FEATURE-PROXY-VIEWMODE END

    private fun updateUrlTestButtonStatus() {
        if (verticalBottomScrolled || horizontalScrolling || urlTesting) {
            binding.urlTestFloatView.hide()
        } else {
            binding.urlTestFloatView.show()
        }

        if (urlTesting) {
            binding.urlTestView.visibility = View.GONE
            binding.urlTestProgressView.visibility = View.VISIBLE
            // FEATURE-HOME-REDESIGN-3.0 BEGIN: the header speed-test button
            // hides while a test runs, mirroring the top-bar icon; the
            // top-bar progress spinner is the running indicator.
            binding.proxySpeedTestView.visibility = View.GONE
            // FEATURE-HOME-REDESIGN-3.0 END
        } else {
            binding.urlTestView.visibility = View.VISIBLE
            binding.urlTestProgressView.visibility = View.GONE
            // FEATURE-HOME-REDESIGN-3.0 BEGIN
            binding.proxySpeedTestView.visibility = View.VISIBLE
            // FEATURE-HOME-REDESIGN-3.0 END
        }
    }
}