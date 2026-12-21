package net.kravos.adblock.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import net.kravos.adblock.App
import net.kravos.adblock.data.ListManager
import java.util.concurrent.TimeUnit

/** Refreshes blocklists once a day (conditional requests, so usually almost no traffic). */
class ListWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as App
        ListManager.updateAll(applicationContext, app.prefs, force = false)
        return Result.success()
    }

    companion object {
        fun schedule(ctx: Context, wifiOnly: Boolean) {
            val c = Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()
            val req = PeriodicWorkRequestBuilder<ListWorker>(24, TimeUnit.HOURS).setConstraints(c).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("lists", ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }
}
