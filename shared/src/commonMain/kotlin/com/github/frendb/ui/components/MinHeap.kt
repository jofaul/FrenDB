package com.github.frendb.ui.components

/** A minimal binary min-heap (multiplatform stand-in for java.util.PriorityQueue). */
internal class MinHeap<T>(private val comparator: Comparator<in T>) {
    private val items = ArrayList<T>()

    fun isNotEmpty(): Boolean = items.isNotEmpty()

    fun add(item: T) {
        items.add(item)
        var i = items.lastIndex
        while (i > 0) {
            val parent = (i - 1) / 2
            if (comparator.compare(items[i], items[parent]) >= 0) break
            swap(i, parent)
            i = parent
        }
    }

    /** Removes and returns the smallest item. */
    fun poll(): T {
        val top = items.first()
        val last = items.removeAt(items.lastIndex)
        if (items.isNotEmpty()) {
            items[0] = last
            var i = 0
            while (true) {
                val l = 2 * i + 1
                val r = l + 1
                var smallest = i
                if (l < items.size && comparator.compare(items[l], items[smallest]) < 0) smallest = l
                if (r < items.size && comparator.compare(items[r], items[smallest]) < 0) smallest = r
                if (smallest == i) break
                swap(i, smallest)
                i = smallest
            }
        }
        return top
    }

    private fun swap(a: Int, b: Int) {
        val t = items[a]; items[a] = items[b]; items[b] = t
    }
}
