package com.tunemate.app.notifications

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.tunemate.app.TuneMateApp
import com.tunemate.app.core.auth.SessionState
import com.tunemate.app.core.net.ApiException
import java.util.concurrent.TimeUnit

/**
 * Sends one reminder feedback ("dismissed") to the server outside the broadcast that recorded it:
 * a BroadcastReceiver must finish within seconds, while a request to a sleeping server can take
 * minutes (timeout + wake + retry). Runs when a network is available; offline or waking answers
 * are retried a few times with backoff, anything else is dropped (the metric is best effort).
 */
class FeedbackWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val hobbyId = inputData.getLong(KEY_HOBBY, 0L)
        val action = inputData.getString(KEY_ACTION).orEmpty()
        if (hobbyId <= 0 || action.isBlank()) return Result.success()
        val container = (applicationContext as TuneMateApp).container
        if (container.session.awaitLoaded() !is SessionState.SignedIn) return Result.success()
        return try {
            container.api.notificationFeedback(hobbyId, action)
            Result.success()
        } catch (e: ApiException) {
            if ((e.isOffline || e.isWaking || e.code == ApiException.SERVER_DOWN) && runAttemptCount < MAX_ATTEMPTS) Result.retry()
            else Result.success()
        }
    }

    companion object {
        private const val KEY_HOBBY = "hobbyId"
        private const val KEY_ACTION = "action"
        private const val MAX_ATTEMPTS = 3

        /** Queues [action] for [hobbyId]; a newer feedback for the same hobby replaces a waiting one. */
        fun enqueue(context: Context, hobbyId: Long, action: String) {
            val request = OneTimeWorkRequestBuilder<FeedbackWorker>()
                .setInputData(workDataOf(KEY_HOBBY to hobbyId, KEY_ACTION to action))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("tm-feedback-$hobbyId", ExistingWorkPolicy.REPLACE, request)
        }

        fun cancelAll(context: Context) {
            WorkManager.getInstance(context).cancelAllWorkByTag(FeedbackWorker::class.java.name)
        }
    }
}
