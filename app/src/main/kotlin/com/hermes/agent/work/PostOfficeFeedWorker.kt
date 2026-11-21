package com.hermes.agent.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.hermes.agent.data.postoffice.PostOfficeFeedFetcher
import com.hermes.agent.data.postoffice.PostOfficeFeedStore
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import timber.log.Timber
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import com.jeeves.core.util.runCatchingCancellable

/**
 * Periodic Post Office mail pull. Failures are recorded in the settings "last result" line by
 * the fetcher and never retried or surfaced here: the next period simply tries again.
 */
@HiltWorker
class PostOfficeFeedWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val fetcher: PostOfficeFeedFetcher,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        runCatchingCancellable { fetcher.fetchNow() }
            .onFailure { Timber.tag("PostOfficeFeed").w(it, "periodic fetch failed") }
        return Result.success()
    }

    companion object {
        const val UNIQUE_WORK_NAME = "post_office_feed_worker"
        const val INTERVAL_MINUTES = 15L
    }
}

/** Enqueues or cancels the periodic pull to match the "Fetch Post Office mail" toggle. */
@Singleton
class PostOfficeFeedScheduler @Inject constructor(
    private val workManager: WorkManager,
    private val store: PostOfficeFeedStore,
) {
    /** Re-applies the stored toggle (cold start). */
    fun apply() = updateSchedule(store.enabled)

    fun updateSchedule(enabled: Boolean) {
        if (enabled) {
            val request = PeriodicWorkRequestBuilder<PostOfficeFeedWorker>(
                PostOfficeFeedWorker.INTERVAL_MINUTES, TimeUnit.MINUTES,
            )
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            workManager.enqueueUniquePeriodicWork(
                PostOfficeFeedWorker.UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        } else {
            workManager.cancelUniqueWork(PostOfficeFeedWorker.UNIQUE_WORK_NAME)
        }
    }
}
