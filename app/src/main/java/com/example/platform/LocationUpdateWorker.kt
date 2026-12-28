package com.example.platform

import android.content.Context
import android.location.Location
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/**
 * Durable processing for a received location transition.
 *
 * The manifest receiver only enqueues this work and returns immediately. Room queries, nearest
 * settlement resolution, and timezone polygon matching run in WorkManager's worker execution
 * window instead of the short BroadcastReceiver lifetime.
 */
class LocationUpdateWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val latitude = inputData.getDouble(KEY_LATITUDE, Double.NaN)
        val longitude = inputData.getDouble(KEY_LONGITUDE, Double.NaN)
        val locationTime = inputData.getLong(KEY_LOCATION_TIME, 0L)
        val accuracy = inputData.getFloat(KEY_ACCURACY, -1f)
        val foregroundRefresh = inputData.getBoolean(KEY_FOREGROUND_REFRESH, false)

        if (!latitude.isFinite() || latitude !in -90.0..90.0 ||
            !longitude.isFinite() || locationTime <= 0L
        ) {
            return Result.failure()
        }

        val location = Location("mawaqeet-workmanager").apply {
            this.latitude = latitude
            this.longitude = longitude
            time = locationTime
            if (accuracy >= 0f) setAccuracy(accuracy)
        }

        return try {
            LocationUpdateProcessor.process(applicationContext, location, foregroundRefresh)
            Result.success()
        } catch (error: Exception) {
            Log.e(TAG, "Smart city update work failed; WorkManager will retry.", error)
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "MawaqeetLocation"
        private const val UNIQUE_WORK_NAME = "mawaqeet-smart-city-location-update"
        private const val KEY_LATITUDE = "latitude"
        private const val KEY_LONGITUDE = "longitude"
        private const val KEY_LOCATION_TIME = "location_time"
        private const val KEY_ACCURACY = "accuracy"
        private const val KEY_FOREGROUND_REFRESH = "foreground_refresh"

        fun enqueue(context: Context, location: Location, foregroundRefresh: Boolean = false) {
            val request = OneTimeWorkRequestBuilder<LocationUpdateWorker>()
                .setInputData(
                    workDataOf(
                        KEY_LATITUDE to location.latitude,
                        KEY_LONGITUDE to location.longitude,
                        KEY_LOCATION_TIME to location.time,
                        KEY_ACCURACY to if (location.hasAccuracy()) location.accuracy else -1f,
                        KEY_FOREGROUND_REFRESH to foregroundRefresh
                    )
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15L, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}
