package com.bunker.urltest

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class UrlTestWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (isStopped) return@withContext Result.failure()

        val targets = UrlChecker.targets(applicationContext)
        val results = UrlChecker.checkAll(targets)
        AvailabilityHistoryStore.record(applicationContext, results)
        if (isStopped) return@withContext Result.failure()

        UrlTestWidget.render(applicationContext, results)
        Result.success()
    }
}
