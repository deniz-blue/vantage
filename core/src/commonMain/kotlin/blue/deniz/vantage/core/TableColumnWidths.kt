package blue.deniz.vantage.core

object TableColumnWidths {
    fun fit(widest: List<Int>, narrowest: List<Int>, available: Int, widestScrolledColumn: Int): List<Int> {
        fun widthsCappedAt(cap: Int) = widest.zip(narrowest) { wide, narrow -> maxOf(narrow, minOf(wide, cap)) }
        if (widest.sum() <= available) return widest
        if (narrowest.sum() > available) return widthsCappedAt(widestScrolledColumn)
        var low = 0
        var high = widest.max()
        while (low < high) {
            val cap = (low + high + 1) / 2
            if (widthsCappedAt(cap).sum() <= available) low = cap else high = cap - 1
        }
        return widthsCappedAt(low)
    }
}
