package com.arc.downloadmanager.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.arc.downloadmanager.engine.DownloadEngine
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Wakes the process when connectivity returns so offline-parked downloads resume without
 * the user opening the app.
 *
 * While the process is alive the engine's own network callbacks handle the resume; this
 * worker covers the case where the process was killed while tasks sat in WAITING_NETWORK —
 * WorkManager relaunches it the moment the constraint is satisfied (Android 12+ even defers
 * the launch until the network is actually usable). Recovering is idempotent: it reconciles
 * temp state, requeues interrupted tasks and re-pumps the queue.
 */
@HiltWorker
class NetworkRecoveryWorker
    @AssistedInject
    constructor(
        @Assisted appContext: Context,
        @Assisted params: WorkerParameters,
        private val engine: DownloadEngine,
    ) : CoroutineWorker(appContext, params) {
        override suspend fun doWork(): Result {
            engine.recover()
            return Result.success()
        }

        companion object {
            private const val UNIQUE_CONNECTED = "network_recovery_connected"
            private const val UNIQUE_UNMETERED = "network_recovery_unmetered"

            /**
             * Idempotent scheduling (KEEP): while work is pending the call is a no-op.
             * [needsUnmetered] additionally arms a Wi-Fi-class worker for tasks held by
             * "Wi-Fi only" mode, which a mere CONNECTED worker would not satisfy.
             */
            fun ensureScheduled(
                context: Context,
                needsUnmetered: Boolean,
            ) {
                val workManager = WorkManager.getInstance(context)

                fun enqueue(
                    name: String,
                    networkType: NetworkType,
                ) {
                    val request =
                        OneTimeWorkRequestBuilder<NetworkRecoveryWorker>()
                            .setConstraints(
                                Constraints.Builder().setRequiredNetworkType(networkType).build(),
                            )
                            .build()
                    workManager.enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, request)
                }
                enqueue(UNIQUE_CONNECTED, NetworkType.CONNECTED)
                if (needsUnmetered) enqueue(UNIQUE_UNMETERED, NetworkType.UNMETERED)
            }
        }
    }
