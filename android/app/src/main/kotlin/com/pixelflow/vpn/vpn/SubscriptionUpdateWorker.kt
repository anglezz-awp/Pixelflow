package com.pixelflow.vpn.vpn

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pixelflow.vpn.PixelflowApp
import com.pixelflow.vpn.data.LogBuffer
import java.util.concurrent.TimeUnit

class SubscriptionUpdateWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    companion object {
        private const val WORK_NAME = "pixelflow_sub_auto_update"

        fun schedule(context: Context, intervalHours: Int) {
            val wm = WorkManager.getInstance(context)
            if (intervalHours <= 0) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            val hours = intervalHours.coerceAtLeast(1).toLong()
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<SubscriptionUpdateWorker>(hours, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                req,
            )
        }
    }

    override suspend fun doWork(): Result {
        val app = applicationContext as? PixelflowApp ?: return Result.success()
        val store = app.repository.getCurrentStore()
        if (store.subscriptions.isEmpty()) return Result.success()

        for (sub in store.subscriptions) {
            runCatching {
                val (updatedGroup, nodes) = app.networkManager.fetchSubscription(
                    url = sub.url,
                    subId = sub.id,
                    fallbackName = sub.name,
                    globalSpoof = store.config.deviceSpoof,
                    overrideSpoof = sub.overrideSpoof,
                )
                app.repository.upsertSubscription(updatedGroup, nodes)
            }.onFailure {
                LogBuffer.warn("[AutoUpdate] Ошибка обновления «${sub.name}»: ${it.message}")
            }
        }
        return Result.success()
    }
}
