package com.omersusin.geckorium.core

import com.omersusin.geckorium.core.capability.TransferCategory

/** Life of one category inside a transfer. */
enum class StepState { PENDING, ACTIVE, DONE, PARTIAL, FAILED, SKIPPED }

/**
 * What happened to one category. [moved] and [skipped] are real counters that
 * come from the engine. They stay at -1 while the engine has not reported a
 * number, so the UI can never show an invented one.
 */
data class CategoryTally(
    val category: TransferCategory,
    val state: StepState = StepState.PENDING,
    val moved: Long = UNKNOWN,
    val skipped: Long = UNKNOWN,
    val note: String = "",
    /** Items that the target already had. They are neither moved nor lost. */
    val there: Long = UNKNOWN
) {
    val hasCount: Boolean get() = moved >= 0

    companion object {
        const val UNKNOWN = -1L
    }
}

/**
 * Collects structured results while an engine works.
 *
 * The engine calls [begin], [moved], [skipped], [failed] and [finish]. Nobody
 * has to parse log text to learn how many cookies were copied. All methods are
 * thread safe because engines run on Dispatchers.IO.
 */
class TransferLedger(
    categories: Collection<TransferCategory> = emptyList(),
    private val onChange: (List<CategoryTally>) -> Unit = {}
) {
    private val lock = Any()
    private val rows = LinkedHashMap<TransferCategory, CategoryTally>().apply {
        categories.forEach { put(it, CategoryTally(it)) }
    }

    fun begin(category: TransferCategory) = update(category) {
        if (it.state == StepState.PENDING) it.copy(state = StepState.ACTIVE) else it
    }

    /** Adds to the counters; call it once per database or once per batch. */
    fun moved(category: TransferCategory, moved: Long, skipped: Long = 0, there: Long = 0) = update(category) {
        it.copy(
            state = if (it.state == StepState.PENDING) StepState.ACTIVE else it.state,
            moved = it.moved.coerceAtLeast(0) + moved.coerceAtLeast(0),
            skipped = it.skipped.coerceAtLeast(0) + skipped.coerceAtLeast(0),
            there = it.there.coerceAtLeast(0) + there.coerceAtLeast(0)
        )
    }

    fun finish(category: TransferCategory) = update(category) {
        when (it.state) {
            StepState.PENDING, StepState.ACTIVE ->
                it.copy(state = if (it.skipped > 0) StepState.PARTIAL else StepState.DONE)
            else -> it
        }
    }

    fun failed(category: TransferCategory, note: String) = update(category) {
        it.copy(state = StepState.FAILED, note = note.take(300))
    }

    fun partial(category: TransferCategory, note: String = "") = update(category) {
        if (it.state == StepState.FAILED) it
        else it.copy(state = StepState.PARTIAL, note = note.take(300).ifBlank { it.note })
    }

    fun skipped(category: TransferCategory, note: String) = update(category) {
        it.copy(state = StepState.SKIPPED, note = note.take(300))
    }

    /** Closes every open row when the engine is done. */
    fun close(success: Boolean) {
        val copy = synchronized(lock) {
            for ((key, row) in rows.toMap()) {
                rows[key] = when (row.state) {
                    StepState.ACTIVE, StepState.PENDING -> row.copy(
                        state = when {
                            !success -> StepState.FAILED
                            row.skipped > 0 -> StepState.PARTIAL
                            else -> StepState.DONE
                        }
                    )
                    else -> row
                }
            }
            rows.values.toList()
        }
        onChange(copy)
    }

    fun snapshot(): List<CategoryTally> = synchronized(lock) { rows.values.toList() }

    private inline fun update(category: TransferCategory, block: (CategoryTally) -> CategoryTally) {
        val copy = synchronized(lock) {
            val before = rows[category] ?: return
            val after = block(before)
            if (after == before) return
            rows[category] = after
            rows.values.toList()
        }
        onChange(copy)
    }
}
