// FEATURE-2 BEGIN (whole file): row adapter for the per-app node page.
// Row tap opens the node picker (it does NOT toggle a checkbox like
// AppAdapter): the checkbox only reflects "this app has a node rule".
package com.github.kr328.clash.design.adapter

import android.content.Context
import android.graphics.Typeface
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
) : RecyclerView.Adapter<AppNodeAdapter.Holder>() {
    class Holder(val binding: AdapterAppNodeBinding) : RecyclerView.ViewHolder(binding.root)

    var apps: List<AppInfo> = emptyList()
    var rules: Map<String, String> = emptyMap()
    var blocked: Set<String> = emptySet()
    var blockedNote: String = ""
    var unspecifiedText: String = ""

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
        holder.binding.root.setOnClickListener {
            onPick(current.packageName)
        }
    }

    override fun getItemCount(): Int {
        return apps.size
    }
}
// FEATURE-2 END
