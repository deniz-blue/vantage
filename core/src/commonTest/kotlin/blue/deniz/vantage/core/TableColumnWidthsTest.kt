package blue.deniz.vantage.core

import kotlin.test.Test
import kotlin.test.assertEquals

class TableColumnWidthsTest {
    @Test
    fun columnsThatFitKeepTheirWidestCell() {
        assertEquals(listOf(40, 200), TableColumnWidths.fit(widest = listOf(40, 200), narrowest = listOf(30, 60), available = 300, widestScrolledColumn = 100))
    }

    @Test
    fun onlyTheWiderColumnsWrapToFit() {
        assertEquals(listOf(40, 160), TableColumnWidths.fit(widest = listOf(40, 300), narrowest = listOf(30, 60), available = 200, widestScrolledColumn = 100))
        assertEquals(listOf(40, 80, 80), TableColumnWidths.fit(widest = listOf(40, 300, 120), narrowest = listOf(30, 60, 50), available = 200, widestScrolledColumn = 100))
    }

    @Test
    fun noColumnWrapsNarrowerThanItsLongestUnbreakableRun() {
        assertEquals(listOf(30, 120), TableColumnWidths.fit(widest = listOf(40, 300), narrowest = listOf(30, 120), available = 150, widestScrolledColumn = 100))
    }

    @Test
    fun aTableThatHasToScrollWrapsOnlyItsLongestCells() {
        assertEquals(listOf(40, 100, 90), TableColumnWidths.fit(widest = listOf(40, 300, 90), narrowest = listOf(30, 60, 90), available = 150, widestScrolledColumn = 100))
    }
}
