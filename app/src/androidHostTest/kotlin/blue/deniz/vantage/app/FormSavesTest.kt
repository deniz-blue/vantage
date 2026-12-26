package blue.deniz.vantage.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class FormSavesTest {
    private val navigator = Navigator()
    private val saves = FormSaves(CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), navigator)
    private val answer = CompletableDeferred<Route?>()
    private var draftsGivenBack = 0

    private fun openForm(): Long {
        navigator.open(Route.CreateEvent())
        return navigator.screens.last().openingId
    }

    private fun save(form: Long) = saves.save(form, onLostDraft = { draftsGivenBack++ }) { answer.await() }

    @Test
    fun aSaveInProgressIsKnownToARecreatedFormAndNotStartedTwice() {
        val form = openForm()
        var started = 0
        repeat(2) {
            saves.save(form, onLostDraft = {}) {
                started++
                answer.await()
            }
        }

        assertTrue(saves.isSaving(form))
        assertEquals(1, started)

        answer.complete(Route.EventDetails("saved"))

        assertFalse(saves.isSaving(form))
        assertEquals(listOf(Route.Home, Route.EventDetails("saved")), navigator.entries)
    }

    @Test
    fun aSaveThatFinishesAfterTheFormWasClosedLeavesTheScreensAlone() {
        val form = openForm()
        save(form)
        navigator.goBack()
        navigator.open(Route.About)

        answer.complete(null)

        assertEquals(listOf(Route.Home, Route.About), navigator.entries)
        assertEquals(0, draftsGivenBack)
    }

    @Test
    fun aSaveThatFinishesUnderAnotherScreenReplacesItsOwnForm() {
        val form = openForm()
        save(form)
        navigator.open(Route.About)

        answer.complete(Route.EventDetails("saved"))

        assertEquals(listOf(Route.Home, Route.EventDetails("saved"), Route.About), navigator.entries)
    }

    @Test
    fun aFailedSaveIsShownOnItsForm() {
        val form = openForm()
        save(form)

        answer.completeExceptionally(IllegalStateException("Folio said no"))

        assertEquals("Folio said no", saves.problemOf(form))
        assertFalse(saves.isSaving(form))
        assertEquals(listOf(Route.Home, Route.CreateEvent()), navigator.entries)
        assertEquals(0, draftsGivenBack)
    }

    @Test
    fun aSaveThatFailsAfterTheFormWasClosedGivesTheDraftBack() {
        val form = openForm()
        save(form)
        navigator.goBack()

        answer.completeExceptionally(IllegalStateException("Folio said no"))

        assertEquals(1, draftsGivenBack)
    }
}
