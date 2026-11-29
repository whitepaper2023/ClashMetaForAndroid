package com.github.kr328.clash.design.store

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.github.kr328.clash.common.store.Store
import com.github.kr328.clash.common.store.asStoreProvider
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.design.model.AppInfoSort
import com.github.kr328.clash.design.model.DarkMode

class UiStore(context: Context) {
    private val store = Store(
        context
            .getSharedPreferences(PREFERENCE_NAME, Context.MODE_PRIVATE)
            .asStoreProvider()
    )

    var enableVpn: Boolean by store.boolean(
        key = "enable_vpn",
        defaultValue = true
    )

    var darkMode: DarkMode by store.enum(
        key = "dark_mode",
        defaultValue = DarkMode.Auto,
        values = DarkMode.values()
    )

    var hideAppIcon: Boolean by store.boolean(
        key = "hide_app_icon",
        defaultValue = context.packageManager.getComponentEnabledSetting(context.mainActivityAlias)
            .let { state ->
                state != PackageManager.COMPONENT_ENABLED_STATE_ENABLED &&
                        state != PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            },
    )

    var hideFromRecents: Boolean by store.boolean(
        key = "hide_from_recents",
        defaultValue = false,
    )

    // FEATURE-HOME-REDESIGN-3.0: home node list columns (rev6).
    // 1 = single column (4 rows per screen), 2 = two columns
    // (8 cards per screen). Default 1.
    var homeColumns: Int by store.int(
        key = "home_columns",
        defaultValue = 1,
    )

    // FEATURE-PROXY-VIEWMODE BEGIN: proxy node grid columns, parallel
    // to homeColumns and kept in sync with proxyLine: the ⋮ menu writes
    // both on 1/2/3 selection, the header toggle writes both via
    // ProxyActivity. The grid starts from this value on page entry;
    // 3 is reachable only through the menu and counts as multi-column
    // for the toggle button. Default 2.
    var proxyColumns: Int by store.int(
        key = "proxy_columns",
        defaultValue = 2,
    )
    // FEATURE-PROXY-VIEWMODE END

    var proxyExcludeNotSelectable by store.boolean(
        key = "proxy_exclude_not_selectable",
        defaultValue = false,
    )

    var proxyLine: Int by store.int(
        key = "proxy_line",
        defaultValue = 2
    )

    var proxySort: ProxySort by store.enum(
        key = "proxy_sort",
        defaultValue = ProxySort.Default,
        values = ProxySort.values()
    )

    var proxyLastGroup: String by store.string(
        key = "proxy_last_group",
        defaultValue = ""
    )

    var accessControlSort: AppInfoSort by store.enum(
        key = "access_control_sort",
        defaultValue = AppInfoSort.Label,
        values = AppInfoSort.values(),
    )

    var accessControlReverse: Boolean by store.boolean(
        key = "access_control_reverse",
        defaultValue = false
    )

    var accessControlSystemApp: Boolean by store.boolean(
        key = "access_control_system_app",
        defaultValue = false,
    )

    // FEATURE-SYSTEM-MARK: designated-node page's system-apps toggle.
    // Default true so the page keeps listing system apps out of the box
    // (same as the blocklist page since 2.11.42); unchecking hides them.
    var appNodeSystemApp: Boolean by store.boolean(
        key = "app_node_system_app",
        defaultValue = true,
    )

    // FEATURE-BACKUP-IMPORT-BG: last backup import result, written by
    // BackupImportRunner. Empty = no import has run yet (or the note
    // was cleared). The Settings page shows this string persistently
    // under the backup entry, so the result survives leaving the page
    // and does not depend on a transient toast.
    var lastBackupImportResult: String by store.string(
        key = "last_backup_import_result",
        defaultValue = "",
    )

    // FEATURE-PROFORDER: profile card order, as comma-separated UUIDs.
    // Profiles missing from this list (e.g. newly created) sort last in
    // their original order; the list is rewritten on every drag reorder.
    var profileOrder: String by store.string(
        key = "profile_order",
        defaultValue = "",
    )

    companion object {
        private const val PREFERENCE_NAME = "ui"

        val Context.mainActivityAlias: ComponentName
            get() = ComponentName(this, "com.github.kr328.clash.MainActivityAlias")
    }
}