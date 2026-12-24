package com.omersusin.geckorium.ui.kit

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.AttrRes
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.R as M
import com.omersusin.geckorium.R

/** One line of a [GroupedList]. */
sealed interface ListEntry {
    /** Stable identity, so the list can animate moves. */
    val key: Any

    /** Title above the next rows. */
    data class Title(val text: String) : ListEntry {
        override val key get() = text
    }

    /**
     * A [RowView]. [state] must change whenever the row should look different;
     * [bind] fills the view and must set everything it uses.
     */
    class Row(override val key: Any, val state: Any?, val bind: RowView.() -> Unit) : ListEntry {
        override fun equals(other: Any?) = other is Row && other.key == key && other.state == state
        override fun hashCode() = key.hashCode() * 31 + state.hashCode()
    }
}

/**
 * Long lists in the same look as [GroupLayout]: rows that follow each other
 * share one outer shape. Use it whenever a list can grow past ten rows.
 *
 * ```
 * val list = GroupedList(binding.list)
 * list.submit(records.map { ListEntry.Row(it.id, it) { title = it.title } })
 * ```
 */
class GroupedList(view: RecyclerView, @AttrRes rowColor: Int = M.attr.colorSurfaceContainer) {

    private val adapter = Adapter(view.attrColor(rowColor))

    init {
        view.layoutManager = LinearLayoutManager(view.context)
        view.adapter = adapter
        // Rows only fade; the default change animation flashes on every update.
        (view.itemAnimator as? androidx.recyclerview.widget.SimpleItemAnimator)?.supportsChangeAnimations = false
        if (!Motion.enabled(view.context)) view.itemAnimator = null
    }

    fun submit(entries: List<ListEntry>, done: (() -> Unit)? = null) {
        val placed = entries.mapIndexed { index, entry ->
            Placed(
                entry,
                first = entries.getOrNull(index - 1) !is ListEntry.Row,
                last = entries.getOrNull(index + 1) !is ListEntry.Row
            )
        }
        adapter.submitList(placed) { done?.invoke() }
    }

    private data class Placed(val entry: ListEntry, val first: Boolean, val last: Boolean)

    private class Holder(view: View) : RecyclerView.ViewHolder(view)

    private class Adapter(private val color: Int) : ListAdapter<Placed, Holder>(object : DiffUtil.ItemCallback<Placed>() {
        override fun areItemsTheSame(old: Placed, new: Placed) =
            old.entry.javaClass == new.entry.javaClass && old.entry.key == new.entry.key

        override fun areContentsTheSame(old: Placed, new: Placed) = old == new
    }) {
        override fun getItemViewType(position: Int) = if (getItem(position).entry is ListEntry.Row) ROW else TITLE

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = if (viewType == ROW) RowView(parent.context) else TextView(parent.context).apply {
                setTextAppearance(R.style.Text_Section)
                setPaddingRelative(dp(8), dp(24), dp(8), dp(10))
                ViewCompat.setAccessibilityHeading(this, true)
            }
            view.layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            return Holder(view)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val placed = getItem(position)
            val view = holder.itemView
            when (val entry = placed.entry) {
                is ListEntry.Title -> (view as TextView).text = entry.text
                is ListEntry.Row -> {
                    val row = view as RowView
                    entry.bind(row)
                    (row.layoutParams as RecyclerView.LayoutParams).topMargin = if (placed.first) 0 else row.dp(2)
                    GroupLayout.applySegment(
                        row,
                        color,
                        top = row.dp(if (placed.first) 28f else 4f),
                        bottom = row.dp(if (placed.last) 28f else 4f),
                        pressed = row.dp(20f)
                    )
                }
            }
        }
    }

    private companion object {
        const val TITLE = 0
        const val ROW = 1
    }
}
