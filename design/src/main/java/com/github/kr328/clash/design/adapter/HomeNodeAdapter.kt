// FEATURE-HOME-REDESIGN-3.0: Bash 3.0 home node list adapter (rev6).
// One adapter, two view types: single-column rows
// (adapter_home_node.xml) and two-column cards
// (adapter_home_node_grid.xml). Rows are 64dp; the list viewport is
// 268dp, so one screen shows exactly 4 rows / 8 cards. The chip on
// every row is the datacenter chip: the core Proxy object carries no
// server/host, so a per-node datacenter/residential lookup is
// impossible, and every node in the live subscription is a datacenter
// node. The residential chip style (bg_chip_residential) is kept for
// later use. Delay text follows the ProxyViewState tri-state rules
// ("未测" / "-1" / "Nms"); offline rows carry "—" instead.
package com.github.kr328.clash.design.adapter

import android.content.Context
import android.graphics.Rect
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.github.kr328.clash.design.R
import com.google.android.material.card.MaterialCardView

data class HomeNodeItem(
    val name: String,
    val type: String,
    val delayText: String,
    val selected: Boolean,
    // FEATURE-HOME-SELECT-3.0.3: true for every row while the core is
    // running -- a tap patches the effective group, so the viewed
    // group's type no longer gates it. False for every row while
    // stopped / offline (switching needs the core).
    val clickable: Boolean,
    // True for nested-group rows. Their type is "Selector", which is
    // not a protocol: MainActivity hides the hero protocol when the
    // current node is a group.
    val isGroup: Boolean = false,
)

class HomeNodeAdapter(
    context: Context,
    private val onNodeClick: (String) -> Unit,
) : RecyclerView.Adapter<HomeNodeAdapter.Holder>() {
    class Holder(val card: MaterialCardView) : RecyclerView.ViewHolder(card) {
        val nameView: TextView = card.findViewById(R.id.node_name_view)
        val typeView: TextView = card.findViewById(R.id.node_type_view)
        val latencyView: TextView = card.findViewById(R.id.node_latency_view)
    }

    private val inflater = LayoutInflater.from(context)
    private val green = ContextCompat.getColor(context, R.color.color_bash_green)
    // FEATURE-HOME-REDESIGN-3.0 BEGIN: delay color follows the same
    // tri-state rule as ProxyViewState.delayColor -- only a live
    // measured delay ("Nms") is dark green; "未测" / "-1" / "—" stay
    // muted, so a failed node never reads as a good result.
    private val delayAlive =
        ContextCompat.getColor(context, R.color.color_bash_green_dark_text)
    private val delayMuted =
        ContextCompat.getColor(context, R.color.color_bash_muted)
    // FEATURE-HOME-REDESIGN-3.0 END

    var columns: Int = 1
        set(value) {
            if (field != value) {
                field = value
                notifyDataSetChanged()
            }
        }

    var items: List<HomeNodeItem> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    override fun getItemViewType(position: Int): Int = columns

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val layout = if (viewType == 2) R.layout.adapter_home_node_grid
        else R.layout.adapter_home_node
        val card = inflater.inflate(layout, parent, false) as MaterialCardView
        return Holder(card)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]

        holder.nameView.text = item.name
        if (item.type.isBlank()) {
            holder.typeView.visibility = View.GONE
        } else {
            holder.typeView.visibility = View.VISIBLE
            holder.typeView.text = item.type
        }
        holder.latencyView.text = item.delayText
        // FEATURE-HOME-REDESIGN-3.0: delay color follows the text
        // (see the fields above); set on every bind so recycled rows
        // can never leak the other state's color.
        holder.latencyView.setTextColor(
            if (item.delayText.endsWith("ms")) delayAlive else delayMuted
        )

        // Selected row/card: green 2dp stroke; unselected: no stroke.
        // getStrokeColor() returns @ColorInt Int, so the Kotlin
        // strokeColor property is Int -- pass the color directly;
        // setStrokeColor(int) wraps it in a ColorStateList itself.
        if (item.selected) {
            holder.card.strokeWidth =
                holder.card.resources.getDimensionPixelSize(R.dimen.home_node_stroke_width)
            holder.card.strokeColor = green
        } else {
            holder.card.strokeWidth = 0
        }

        holder.card.isClickable = item.clickable
        holder.card.isFocusable = item.clickable
        holder.card.setOnClickListener {
            if (item.clickable) onNodeClick(item.name)
        }
    }

    override fun getItemCount(): Int = items.size
}

// FEATURE-HOME-REDESIGN-3.0: gaps between home node rows/cards.
// Vertical gap 4dp between rows (never after the last row, so 4 rows
// of 64dp + 3 gaps = exactly the 268dp viewport); horizontal gap 6dp
// between the two grid columns (left column gets a right offset,
// right column a left offset).
class HomeNodeItemDecoration(context: Context) : RecyclerView.ItemDecoration() {
    private val verticalGap =
        context.resources.getDimensionPixelSize(R.dimen.home_node_gap)
    private val horizontalGap =
        context.resources.getDimensionPixelSize(R.dimen.home_node_grid_gap_horizontal)

    override fun getItemOffsets(
        outRect: Rect,
        view: View,
        parent: RecyclerView,
        state: RecyclerView.State,
    ) {
        val position = parent.getChildAdapterPosition(view)
        val count = state.itemCount
        if (position < 0 || count == 0) return

        val spanCount = (parent.layoutManager as? androidx.recyclerview.widget.GridLayoutManager)
            ?.spanCount ?: 1

        if (position < count - spanCount) {
            outRect.bottom = verticalGap
        }
        if (spanCount > 1) {
            if (position % spanCount == 0) {
                outRect.right = horizontalGap / 2
            } else {
                outRect.left = horizontalGap / 2
            }
        }
    }
}
