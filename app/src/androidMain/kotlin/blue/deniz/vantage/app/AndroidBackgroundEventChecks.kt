package blue.deniz.vantage.app

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import blue.deniz.vantage.app.screens.loadCatching
import blue.deniz.vantage.core.SHORTEST_REFRESH_INTERVAL
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

const val EVENT_ID_EXTRA = "blue.deniz.vantage.EVENT_ID"
const val MARKER_ID_EXTRA = "blue.deniz.vantage.MARKER_ID"
private const val EVENT_CHECKS_WORK = "event-checks"

interface AppStateOwner {
    val appState: AppState
}

class AndroidBackgroundEventChecks(private val context: Context) : BackgroundEventChecks {
    override fun schedule() {
        val request = PeriodicWorkRequestBuilder<EventChecksWorker>(SHORTEST_REFRESH_INTERVAL.inWholeMinutes, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(EVENT_CHECKS_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    override fun cancel() {
        WorkManager.getInstance(context).cancelUniqueWork(EVENT_CHECKS_WORK)
    }
}

class EventChecksWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val state = (applicationContext as AppStateOwner).appState
        state.store.refreshDueRemoteEvents()
        loadCatching { withContext(Dispatchers.Main) { state.calendars.syncDue() } }
        loadCatching { state.eventNotifications?.update() }
        return Result.success()
    }
}
