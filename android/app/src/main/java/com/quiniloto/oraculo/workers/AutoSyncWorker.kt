package com.quiniloto.oraculo.workers

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.quiniloto.oraculo.core.network.QuiniLotoSyncManager
import com.quiniloto.oraculo.data.local.AppPrefsStore
import com.quiniloto.oraculo.data.local.QuiniLotoDatabase
import java.util.concurrent.TimeUnit

class AutoSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = AppPrefsStore(applicationContext)
        if (!prefs.loadConfig().autoUpdateEnabled) return Result.success()
        val db = QuiniLotoDatabase.getInstance(applicationContext)
        val outcome = QuiniLotoSyncManager(db).syncAll()
        prefs.saveLastSyncText(outcome.mensaje)
        return if (outcome.offline) Result.retry() else Result.success()
    }

    companion object {
        private const val WORK_NAME = "quini_loto_auto_sync"

        fun schedule(context: Context, enabled: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!enabled) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<AutoSyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }
}
