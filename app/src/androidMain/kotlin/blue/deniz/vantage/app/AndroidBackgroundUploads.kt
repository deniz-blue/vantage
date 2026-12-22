package blue.deniz.vantage.app

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters

private const val PENDING_UPLOADS_WORK = "pending-uploads"

class AndroidBackgroundUploads(private val context: Context) : BackgroundUploads {
    override fun uploadWhenConnected() {
        val request = OneTimeWorkRequestBuilder<PendingUploadsWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(PENDING_UPLOADS_WORK, ExistingWorkPolicy.KEEP, request)
    }
}

class PendingUploadsWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val store = (applicationContext as AppStateOwner).appState.store
        store.uploadPending()
        return if (store.hasUploadsToRetry()) Result.retry() else Result.success()
    }
}
