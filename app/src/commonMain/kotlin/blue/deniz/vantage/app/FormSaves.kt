package blue.deniz.vantage.app

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Stable
class FormSaves(private val scope: CoroutineScope, private val navigator: Navigator) {
    private val saving = mutableStateMapOf<Long, Boolean>()
    private val problems = mutableStateMapOf<Long, String>()

    fun isSaving(form: Long) = saving[form] == true

    fun problemOf(form: Long): String? = problems[form]

    fun save(form: Long, onLostDraft: () -> Unit, store: suspend () -> Route?) {
        if (isSaving(form)) return
        saving[form] = true
        problems.remove(form)
        scope.launch {
            try {
                navigator.leave(form, store())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (navigator.holds(form)) problems[form] = error.message ?: "Couldn't save the event" else onLostDraft()
            } finally {
                saving.remove(form)
            }
        }
    }
}
