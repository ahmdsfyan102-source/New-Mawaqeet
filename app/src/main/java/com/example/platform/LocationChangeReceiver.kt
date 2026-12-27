package com.example.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.Build

/**
 * Receives LocationManager PendingIntent updates and immediately hands their data to WorkManager.
 * The receiver does not perform Room, GeoNames, or timezone work within the broadcast timeout.
 */
class LocationChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val location = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(LocationManager.KEY_LOCATION_CHANGED, Location::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<Location>(LocationManager.KEY_LOCATION_CHANGED)
        } ?: return

        LocationUpdateWorker.enqueue(context.applicationContext, location)
    }
}
