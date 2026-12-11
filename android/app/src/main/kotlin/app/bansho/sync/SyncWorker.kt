package app.bansho.sync

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.bansho.BanshoApp
import java.util.concurrent.TimeUnit

/**
 * Syncs while Bansho is not on screen: what was changed just before it was
 * left, and now and then what other devices sent, so a notebook is already
 * up to date when it is opened. Scheduled only while an account is connected.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as BanshoApp).container
        return if (container.cloudSync.syncInBackground()) Result.success() else Result.retry()
    }

    companion object {
        private const val TAG = "BanshoSync"
        private const val PERIODIC = "bansho-sync"
        private const val SOON = "bansho-sync-soon"

        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** Every few hours, while connected to a network and the battery is not low. */
        fun schedule(context: Context) = workManager(context)?.enqueueUniquePeriodicWork(
            PERIODIC,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(3, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build(),
                )
                .build(),
        )

        /** Once, as soon as there is a network: for changes made just before Bansho was left. */
        fun soon(context: Context) = workManager(context)?.enqueueUniqueWork(
            SOON,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(online)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build(),
        )

        fun cancel(context: Context) {
            workManager(context)?.apply {
                cancelUniqueWork(PERIODIC)
                cancelUniqueWork(SOON)
            }
        }

        private fun workManager(context: Context): WorkManager? = try {
            WorkManager.getInstance(context)
        } catch (notReady: IllegalStateException) {
            Log.w(TAG, "Background work is not available", notReady)
            null
        }
    }
}
