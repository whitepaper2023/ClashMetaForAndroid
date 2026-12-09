// FEATURE-2 BEGIN (whole file): row adapter for the per-app node page.
// Row tap opens the node picker (it does NOT toggle a checkbox like
// AppAdapter): the checkbox only reflects "this app has a node rule".
package com.github.kr328.clash.design.adapter

import android.content.Context
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.github.kr328.clash.design.R
import com.github.kr328.clash.design.databinding.AdapterAppNodeBinding
import com.github.kr328.clash.design.model.AppInfo
import com.github.kr328.clash.design.util.layoutInflater
import com.github.kr328.clash.design.util.root

class AppNodeAdapter(
    private val context: Context,
    private val onPick: (String) -> Unit,
    private val onTogglePriority: (String) -> Unit,
) : RecyclerView.Adapter<AppNodeAdapter.Holder>() {
    class Holder(val binding: AdapterAppNodeBinding) : RecyclerView.ViewHolder(binding.root)

    var apps: List<AppInfo> = emptyList()
    var rules: Map<String, String> = emptyMap()
    // FEATURE-APPNODE-PRIORITY: packages whose node rule is LOW
    // (兜底); every other rule is HIGH (优先) by default.
    var lowPriority: Set<String> = emptySet()
    var blocked: Set<String> = emptySet()
    var blockedNote: String = ""
    var unspecifiedText: String = ""
    var priorityHighText: String = ""
    var priorityLowText: String = ""

    // FEATURE-HOME-REDESIGN-3.0 BEGIN: node-line colours (demo
    // inner-app-node.html): a set node shows dark green + bold, anything
    // else (blocked note / 未指定) stays muted, normal weight. Both
    // branches set colour and weight on every bind, so recycled rows can
    // never leak the selected style. Display-only; the bound text, the
    // rules lookup and the row tap are untouched. Runs on Main
    // (onBindViewHolder), no background thread touches any View.
    private val nodeSelectedColor: Int by lazy {
        ContextCompat.getColor(context, R.color.color_bash_green_dark_text)
    }
    private val nodeDefaultColor: Int by lazy {
        ContextCompat.getColor(context, R.color.color_bash_muted)
    }
    // FEATURE-HOME-REDESIGN-3.0 END

    // FEATURE-APPNODE-PRIORITY BEGIN: priority pill colours (same
    // two greens/greys as the node line: HIGH reads as the set state,
    // LOW reads as muted). Both branches set background, colour and
    // weight on every bind, so recycled rows can never leak the other
    // state's style.
    private val priorityHighColor: Int by lazy {
        ContextCompat.getColor(context, R.color.color_bash_green_dark_text)
    }
    private val priorityLowColor: Int by lazy {
        ContextCompat.getColor(context, R.color.color_bash_muted)
    }
    // FEATURE-APPNODE-PRIORITY END

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        return Holder(
            AdapterAppNodeBinding
                .inflate(context.layoutInflater, context.root, false)
        )
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val current = apps[position]
        val node = rules[current.packageName]

        holder.binding.app = current
        holder.binding.selected = node != null
        holder.binding.node = when {
            current.packageName in blocked -> blockedNote
            node != null -> node
            else -> unspecifiedText
        }
        // FEATURE-HOME-REDESIGN-3.0 BEGIN: style the node line to match
        // the text above (blocked first, then set node, then 未指定).
        holder.binding.nodeView.apply {
            if (current.packageName in blocked || node == null) {
                setTextColor(nodeDefaultColor)
                typeface = Typeface.DEFAULT
            } else {
                setTextColor(nodeSelectedColor)
                setTypeface(Typeface.DEFAULT_BOLD)
            }
        }
        // FEATURE-HOME-REDESIGN-3.0 END
        // FEATURE-APPNODE-PRIORITY BEGIN: priority pill. Shown only
        // when this app has a node rule and is not blocked (a blocked
        // app's node rule never fires, so its priority is meaningless
        // and the pill would lie). HIGH = green bold pill, LOW = muted
        // pill. The pill has its own click listener (it is clickable,
        // the row tap still opens the picker everywhere else).
        holder.binding.priorityView.apply {
            val showPill = node != null && current.packageName !in blocked
            visibility = if (showPill) View.VISIBLE else View.GONE
            if (showPill) {
                val low = current.packageName in lowPriority
                text = if (low) priorityLowText else priorityHighText
                setBackgroundResource(
                    if (low) R.drawable.appnode_priority_low_tag
                    else R.drawable.blocked_system_tag
                )
                if (low) {
                    setTextColor(priorityLowColor)
                    typeface = Typeface.DEFAULT
                } else {
                    setTextColor(priorityHighColor)
                    typeface = Typeface.DEFAULT_BOLD
                }
                setOnClickListener {
                    onTogglePriority(current.packageName)
                }
            } else {
                setOnClickListener(null)
            }
        }
        // FEATURE-APPNODE-PRIORITY END
        holder.binding.root.setOnClickListener {
            onPick(current.packageName)
        }
    }

    override fun getItemCount(): Int {
        return apps.size
    }
}
// FEATURE-2 END
