package blue.deniz.vantage.app

import kotlin.test.Test
import kotlin.test.assertTrue

class NavigatorTest {
    @Test
    fun aNewProcessDoesNotReuseAnEarlierScreensId() {
        val beforeTheProcessDied = openedIds(Navigator())
        val afterwards = openedIds(Navigator())

        assertTrue(beforeTheProcessDied.intersect(afterwards).isEmpty(), "$beforeTheProcessDied then $afterwards")
    }

    private fun openedIds(navigator: Navigator): Set<Long> {
        navigator.open(Route.EditEvent("first"))
        navigator.open(Route.EditEvent("second"))
        return navigator.screens.map { it.openingId }.toSet()
    }
}
