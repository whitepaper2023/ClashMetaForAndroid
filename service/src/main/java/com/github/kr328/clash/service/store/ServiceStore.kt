package com.github.kr328.clash.service.store

import android.content.Context
import com.github.kr328.clash.common.store.Store
import com.github.kr328.clash.common.store.asStoreProvider
import com.github.kr328.clash.service.PreferenceProvider
import com.github.kr328.clash.service.model.AccessControlMode
import java.util.*

class ServiceStore(context: Context) {
    private val store = Store(
        PreferenceProvider
            .createSharedPreferencesFromContext(context)
            .asStoreProvider()
    )

    var activeProfile: UUID? by store.typedString(
        key = "active_profile",
        from = { if (it.isBlank()) null else UUID.fromString(it) },
        to = { it?.toString() ?: "" }
    )

    var bypassPrivateNetwork: Boolean by store.boolean(
        key = "bypass_private_network",
        defaultValue = true
    )

    var accessControlMode: AccessControlMode by store.enum(
        key = "access_control_mode",
        defaultValue = AccessControlMode.AcceptAll,
        values = AccessControlMode.values()
    )

    var accessControlPackages by store.stringSet(
        key = "access_control_packages",
        defaultValue = emptySet()
    )

    // FEATURE-1 BEGIN: packages whose traffic is REJECTed via
    // auto-generated PROCESS-NAME rules at profile load time.
    var blockedPackages by store.stringSet(
        key = "blocked_packages",
        defaultValue = emptySet()
    )
    // FEATURE-1 END

    // FEATURE-2 BEGIN: per-app designated node/group. Stored as raw strings
    // "packageName=nodeOrGroupName" (split on the FIRST '=': node/group
    // names may themselves contain '='). The map helpers below are shared
    // by the UI (AppNodeActivity) and the loader (ConfigurationModule).
    var appNodeRules by store.stringSet(
        key = "app_node_rules",
        defaultValue = emptySet()
    )
    // FEATURE-APPNODE-PRIORITY BEGIN: per-app priority of the
    // designated node. Stored as raw strings "<profileUuid>=<package>"
    // (one entry per app that stays at the old fallback position,
    // i.e. just before MATCH). Apps NOT in this set are HIGH: their
    // PROCESS-NAME rule is inserted right after the last REJECT rule,
    // before the domain rules, so the designated node beats domain
    // rules and subscription rules (only REJECT still wins). Apps IN
    // this set are LOW (兜底): domain rules match first, the designated
    // node only catches what nothing else matched -- the old 2.11.49+
    // behaviour, kept for browsers. Default is HIGH (Boss 2026-12-09:
    // "将应用指定节点放在拉黑后面"); browsers are flipped to LOW by
    // the user in the app-node page. The set is per profile, like
    // appNodeRules, and rides the backup with it (BackupRestore).
    var appNodeLowPriority by store.stringSet(
        key = "app_node_low_priority",
        defaultValue = emptySet()
    )
    // FEATURE-APPNODE-PRIORITY END
    // FEATURE-2 END

    // FEATURE-DOMAINNODE BEGIN: per-profile domain/keyword designated
    // node. Stored as raw strings "<uuid>=<seq>|<TYPE>|<pattern>|<target>"
    // (TYPE is DOMAIN, DOMAIN-SUFFIX or DOMAIN-KEYWORD). The explicit
    // <seq> is REQUIRED: the store is a StringSet (HashSet), so
    // persistence loses insertion order, and "first-added wins within
    // a type" would otherwise degrade to hash order after a reload.
    // '|' separates the fields because a target may contain '='; a
    // target containing ',' is skipped at load time, as with
    // appNodeRules, because it cannot be expressed in a rule line.
    // Priority (decided by Lu 2026-11-02, changed by Boss 2026-12-09
    // FEATURE-APPNODE-PRIORITY): app block REJECT first, subscription
    // REJECT rules (ads) second, HIGH per-app node rules third
    // (inserted after the LAST REJECT rule, so they still beat the
    // domain rules below), domain rules fourth (inserted after the
    // LAST subscription REJECT rule, so they still beat the .cn/
    // GEOIP,CN DIRECT rules that sit near MATCH), remaining
    // subscription rules fifth, LOW per-app node rules as the fallback
    // before MATCH (the old position, kept for browsers so domain
    // rules match first), MATCH last. Within domain rules:
    // DOMAIN beats DOMAIN-SUFFIX beats DOMAIN-KEYWORD, and within one
    // type insertion order wins (first added wins).
    var domainNodeRules by store.stringSet(
        key = "domain_node_rules",
        defaultValue = emptySet()
    )
    // FEATURE-DOMAINNODE END

    // FEATURE-3 BEGIN: fault auto-restart marker. Set true on every    // explicit start; cleared only on a manual stop. The service is
    // START_STICKY while shouldRun is true (system kill -> recreated) and
    // START_NOT_STICKY otherwise (manual stop -> never comes back).
    // lastAutoRestartAt bounds fault restarts to one per 60 s so a
    // persistent fault (e.g. VPN permission revoked) cannot hot-loop.
    var shouldRun by store.boolean(
        key = "should_run",
        defaultValue = false
    )
    var lastAutoRestartAt by store.long(
        key = "last_auto_restart_at",
        defaultValue = 0L
    )
    // FEATURE-3 END

    // FEATURE-DIAG2 BEGIN: foreground-return death detection marker.
    // Set true after a foreground-return death record is written; cleared
    // whenever the :background service is found alive or shouldRun is
    // false. Prevents one record per foreground return while the service
    // stays dead and the user has not restarted it.
    var foregroundDeathReported by store.boolean(
        key = "foreground_death_reported",
        defaultValue = false
    )
    // FEATURE-DIAG2 END



    // FEATURE-5 BEGIN: per-profile proxy filter for the Proxy page.
    // Stored as one entry per (profile, node) pair, "<uuid>=<nodeName>";
    // a profile with no entries means "no filter, show all" (see
    // parseProxyFilterRules / encodeProxyFilterRules below). This is a
    // display-only filter: it never edits the config, it only hides rows
    // in ProxyActivity.
    var proxyFilterRules by store.stringSet(
        key = "proxy_filter_rules",
        defaultValue = emptySet()
    )
    // FEATURE-5 END

    // FEATURE-PASTE BEGIN: nodes pasted from share links, per profile.
    // Stored as one entry per node, "<uuid>=<base64 of the YAML block>".
    // The YAML block is opaque here: the UI parses the link once (see
    // PasteProxyParser) and the loader injects the block verbatim into
    // the staging config on every load, so a pasted node survives
    // subscription updates (the staging copy is rebuilt from the
    // imported originals each time). Base64 uses NO_WRAP, so an entry
    // never contains a newline; splitting on the FIRST '=' is safe (a
    // UUID never contains '=', padding '='s stay in the value part).
    var pastedProxies by store.stringSet(
        key = "pasted_proxies",
        defaultValue = emptySet()
    )
    // FEATURE-PASTE END

    var dnsHijacking by store.boolean(
        key = "dns_hijacking",
        defaultValue = true
    )

    var systemProxy by store.boolean(
        key = "system_proxy",
        defaultValue = true
    )

    var allowBypass by store.boolean(
        key = "allow_bypass",
        defaultValue = true
    )

    var allowIpv6 by store.boolean(
        key = "allow_ipv6",
        defaultValue = false
    )

    var tunStackMode by store.string(
        key = "tun_stack_mode",
        defaultValue = "mips"
    )

    var dynamicNotification by store.boolean(
        key = "dynamic_notification",
        defaultValue = true
    )
}

// FEATURE-2D BEGIN: app-node rules are stored PER PROFILE, not globally.
// Format: "<profileUuid>=<package>=<target>" (split with limit 3, so a
// target containing '=' survives; a UUID and a package name never
// contain '='). The old global format "<package>=<target>" is legacy:
// it is ignored on read and dropped on the next save, because a rule
// recorded under one subscription must never be injected into another
// subscription's config -- mihomo fails the whole load with
// "proxy [...] not found" and the service stops (reported 2026-10-29:
// AlipayHK -> instabox-2 survived a switch to a profile without that
// node and broke the load). Switching profiles therefore shows that
// profile's own picks (empty until the user picks for it) instead of
// carrying stale picks over.
fun parseAppNodeRulesForProfile(raw: Set<String>, uuid: java.util.UUID): Map<String, String> {
    val prefix = uuid.toString() + "="
    val result = LinkedHashMap<String, String>()
    for (entry in raw) {
        if (!entry.startsWith(prefix))
            continue
        val rest = entry.substring(prefix.length)
        val sep = rest.indexOf('=')
        if (sep <= 0 || sep == rest.length - 1)
            continue
        result[rest.substring(0, sep)] = rest.substring(sep + 1)
    }
    return result
}

fun encodeAppNodeRulesForProfile(
    raw: Set<String>,
    uuid: java.util.UUID,
    rules: Map<String, String>,
): Set<String> {
    val prefix = uuid.toString() + "="
    // Keep only new-format entries of OTHER profiles; legacy entries
    // (fewer than 3 parts, or a non-UUID first part) are dropped here.
    val kept = raw.filter { entry ->
        val parts = entry.split("=", limit = 3)
        parts.size == 3 && runCatching { java.util.UUID.fromString(parts[0]) }.isSuccess &&
            !entry.startsWith(prefix)
    }
    return (kept + rules.entries
        .filter { it.key.isNotBlank() && it.value.isNotBlank() }
        .map { "$prefix${it.key}=${it.value}" }).toSet()
}
// FEATURE-2D END

// FEATURE-APPNODE-PRIORITY BEGIN: the LOW-priority app set, per
// profile. Format "<profileUuid>=<package>" (package names never
// contain '=', so the split is safe). An entry only means something
// while the same profile also has a node rule for that package; the
// UI prunes orphan entries when it saves (rules.remove also removes
// the priority entry, and the stale-target prune drops it too).
fun parseAppNodeLowPriorityForProfile(raw: Set<String>, uuid: java.util.UUID): Set<String> {
    val prefix = uuid.toString() + "="
    val result = LinkedHashSet<String>()
    for (entry in raw) {
        if (!entry.startsWith(prefix))
            continue
        val pkg = entry.substring(prefix.length)
        if (pkg.isNotBlank() && '=' !in pkg)
            result.add(pkg)
    }
    return result
}

fun encodeAppNodeLowPriorityForProfile(
    raw: Set<String>,
    uuid: java.util.UUID,
    pkgs: Set<String>,
): Set<String> {
    val prefix = uuid.toString() + "="
    // Keep only well-formed entries of OTHER profiles; this profile's
    // old entries are replaced below. Malformed entries (blank package
    // or a second '=') are dropped here.
    val kept = raw.filter { entry ->
        if (entry.startsWith(prefix))
            return@filter false
        val sep = entry.indexOf('=')
        if (sep <= 0)
            return@filter false
        if (runCatching { java.util.UUID.fromString(entry.substring(0, sep)) }.isFailure)
            return@filter false
        val pkg = entry.substring(sep + 1)
        pkg.isNotBlank() && '=' !in pkg
    }
    return (kept + pkgs
        .filter { it.isNotBlank() && '=' !in it }
        .map { "$prefix$it" }).toSet()
}
// FEATURE-APPNODE-PRIORITY END

// FEATURE-DOMAINNODE BEGIN: domain-node rules are stored PER PROFILE,
// mirroring appNodeRules. Format: "<profileUuid>=<seq>|<TYPE>|<pattern>|<target>"
// (split on the FIRST '=', then limit 4 on '|', so a target
// containing '=' survives; '|' and newlines are rejected by the UI
// validator and dropped here as defence in depth, because they would
// break the field split / the staging YAML). Malformed entries, blank
// patterns, blank targets and unknown types are dropped on read;
// entries of other profiles are preserved verbatim by the encoder.
// Order is the explicit <seq> (insertion order): the loader sorts by
// type rank but keeps seq order within one type, so first-added wins
// there even after the StringSet round-trip.
data class DomainRule(
    val type: String,
    val pattern: String,
    val target: String,
    val seq: Int = 0,
)

val DOMAIN_NODE_TYPES = listOf("DOMAIN", "DOMAIN-SUFFIX", "DOMAIN-KEYWORD")

fun parseDomainNodeRulesForProfile(raw: Set<String>, uuid: java.util.UUID): List<DomainRule> {
    val prefix = uuid.toString() + "="
    val byKey = LinkedHashMap<String, DomainRule>()
    for (entry in raw) {
        if (!entry.startsWith(prefix))
            continue
        val rest = entry.substring(prefix.length)
        val parts = rest.split("|", limit = 4)
        if (parts.size != 4)
            continue
        val seq = parts[0].toIntOrNull() ?: continue
        val (type, pattern, target) = parts.subList(1, 4)
        if (type !in DOMAIN_NODE_TYPES || pattern.isBlank() || target.isBlank())
            continue
        // Defence in depth (the UI validator is not the last line:
        // a hand-edited backup import can smuggle entries past it).
        // A comma in the pattern would make a 4-field rule line that
        // fails the whole mihomo load; '|' breaks the field split;
        // newlines/tabs would break the staging YAML or silently
        // mismatch the target name.
        val badChars = listOf('|', ',', '\n', '\r', '\t')
        if (badChars.any { pattern.contains(it) || target.contains(it) })
            continue
        if (pattern != pattern.trim() || target != target.trim())
            continue
        // One rule per (type, pattern): the smallest seq wins, so a
        // duplicate add can never create two conflicting rules for the
        // same pattern.
        val key = "$type|$pattern"
        val existing = byKey[key]
        if (existing == null || seq < existing.seq)
            byKey[key] = DomainRule(type, pattern, target, seq)
    }
    return byKey.values.sortedBy { it.seq }
}

fun encodeDomainNodeRulesForProfile(
    raw: Set<String>,
    uuid: java.util.UUID,
    rules: List<DomainRule>,
): Set<String> {
    val prefix = uuid.toString() + "="
    // Keep only well-formed entries of OTHER profiles; malformed
    // entries (wrong part count, unknown type, blank fields) are
    // dropped here, as are this profile's old entries (replaced below).
    val kept = raw.filter { entry ->
        if (entry.startsWith(prefix))
            return@filter false
        val sep = entry.indexOf('=')
        if (sep <= 0)
            return@filter false
        if (runCatching { java.util.UUID.fromString(entry.substring(0, sep)) }.isFailure)
            return@filter false
        val parts = entry.substring(sep + 1).split("|", limit = 4)
        parts.size == 4 && parts[0].toIntOrNull() != null &&
            parts[1] in DOMAIN_NODE_TYPES &&
            parts[2].isNotBlank() && parts[3].isNotBlank()
    }
    // Preserve seq for rules that already existed (matched by
    // type+pattern, so editing only the target keeps its place);
    // a new or re-patterned rule takes the next seq, i.e. it goes
    // last within its type. Editing the pattern is therefore
    // delete+add, which is the honest semantics for an ordered rule.
    val oldSeqs = parseDomainNodeRulesForProfile(raw, uuid)
        .associate { "${it.type}|${it.pattern}" to it.seq }
    var nextSeq = (oldSeqs.values.maxOrNull() ?: -1) + 1
    val encoded = rules
        .filter { it.type in DOMAIN_NODE_TYPES && it.pattern.isNotBlank() && it.target.isNotBlank() }
        .map { rule ->
            val seq = oldSeqs["${rule.type}|${rule.pattern}"] ?: nextSeq++
            "$prefix$seq|${rule.type}|${rule.pattern}|${rule.target}"
        }
    return (kept + encoded).toSet()
}
// FEATURE-DOMAINNODE END

// FEATURE-5 BEGIN: encode/decode for proxyFilterRules. Format mirrors
// appNodeRules ("<uuid>=<nodeName>"), split on the FIRST '=' only: a UUID
// never contains '=', but a node name may, so everything after the first
// '=' is the node name. One entry per (profile, node) pair, so a profile
// maps to a SET of node names. Blank keys, blank node names and entries
// without '=' are dropped. An absent/empty set for a profile means "no
// filter for that profile" (ProxyActivity shows all rows).
fun parseProxyFilterRules(raw: Set<String>): Map<String, Set<String>> {
    val result = LinkedHashMap<String, MutableSet<String>>()
    for (entry in raw) {
        val sep = entry.indexOf('=')
        if (sep <= 0 || sep == entry.length - 1)
            continue
        val uuid = entry.substring(0, sep)
        val node = entry.substring(sep + 1)
        if (uuid.isBlank() || node.isBlank())
            continue
        result.getOrPut(uuid) { LinkedHashSet() }.add(node)
    }
    return result
}

fun encodeProxyFilterRules(rules: Map<String, Set<String>>): Set<String> {
    val result = LinkedHashSet<String>()
    for ((uuid, nodes) in rules) {
        if (uuid.isBlank())
            continue
        for (node in nodes) {
            if (node.isNotBlank())
                result.add("$uuid=$node")
        }
    }
    return result
}
// FEATURE-5 END


// FEATURE-PASTE BEGIN: encode/decode for pastedProxies. One entry is
// "<uuid>=<base64 of the YAML block>". decode returns (name, lines) per
// node of this profile; the name is read back from the block's first
// line ("- name: ...", double- or single-quoted, or bare). Entries of
// other profiles are kept verbatim; malformed entries (no '=', bad
// base64, no name line) are dropped on the next save, never on read.
data class PastedProxyEntry(
    val name: String,
    val yamlLines: List<String>,
)

fun parsePastedProxies(raw: Set<String>, uuid: java.util.UUID): List<PastedProxyEntry> {
    val prefix = uuid.toString() + "="
    val result = ArrayList<PastedProxyEntry>()
    for (entry in raw) {
        if (!entry.startsWith(prefix))
            continue
        val encoded = entry.substring(prefix.length)
        if (encoded.isEmpty())
            continue
        val text = try {
            String(
                android.util.Base64.decode(encoded, android.util.Base64.DEFAULT),
                Charsets.UTF_8
            )
        } catch (_: IllegalArgumentException) {
            continue
        }
        val lines = text.split("\n").filter { it.isNotEmpty() }
        if (lines.isEmpty() || !lines[0].startsWith("- name:"))
            continue
        val name = unquoteYamlName(lines[0].removePrefix("- name:").trim())
        if (name.isEmpty())
            continue
        result.add(PastedProxyEntry(name, lines))
    }
    return result
}

fun encodePastedProxies(
    raw: Set<String>,
    uuid: java.util.UUID,
    entries: List<PastedProxyEntry>,
): Set<String> {
    val prefix = uuid.toString() + "="
    val kept = raw.filter { entry ->
        val sep = entry.indexOf('=')
        if (sep <= 0) return@filter false
        val first = entry.substring(0, sep)
        runCatching { java.util.UUID.fromString(first) }.isSuccess && !entry.startsWith(prefix)
    }
    val encoded = entries.map { entry ->
        prefix + android.util.Base64.encodeToString(
            entry.yamlLines.joinToString("\n").toByteArray(Charsets.UTF_8),
            android.util.Base64.NO_WRAP
        )
    }
    return (kept + encoded).toSet()
}

private fun unquoteYamlName(raw: String): String {
    if (raw.length >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
        return raw.substring(1, raw.length - 1)
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
    }
    if (raw.length >= 2 && raw.startsWith("'") && raw.endsWith("'"))
        return raw.substring(1, raw.length - 1).replace("''", "'")
    return raw.substringBefore("#").trim()
}
// FEATURE-PASTE END
