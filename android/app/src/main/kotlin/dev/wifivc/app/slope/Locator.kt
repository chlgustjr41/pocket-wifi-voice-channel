package dev.wifivc.app.slope

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.app.core.may
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** One answer of the GPS. [atMs] counts from the start of the phone. */
data class Answer(val fix: Fix, val speedMps: Float?, val atMs: Long)

/** The only place that uses the GPS. It works while somebody collects [answers], and keeps nothing. */
@Singleton
class Locator @Inject constructor(@ApplicationContext private val context: Context) {
    private val manager = context.getSystemService(LocationManager::class.java)

    /** Why there can be no answer, or null. */
    fun problem(): SlopeProblem? = when {
        !context.may(Manifest.permission.ACCESS_FINE_LOCATION) -> SlopeProblem.NoPermission
        !LocationManagerCompat.isLocationEnabled(manager) -> SlopeProblem.LocationOff
        else -> null
    }

    /** One answer each second. Without internet the first can take minutes. Look at [problem] before. */
    @SuppressLint("MissingPermission")
    fun answers(): Flow<Answer> = callbackFlow {
        val listener = LocationListenerCompat { trySend(it.toAnswer()) }
        try {
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, EVERY_MS, 0f, listener, Looper.getMainLooper())
        } catch (_: SecurityException) {
            // The rider has just taken the permission back.
        }
        awaitClose { manager.removeUpdates(listener) }
    }

    private fun Location.toAnswer() = Answer(
        Fix(
            latitude,
            longitude,
            errorM = if (hasAccuracy()) accuracy.toDouble() else Double.MAX_VALUE,
            altitude = altitude.takeIf { hasAltitude() },
            altitudeErrorM = if (hasVerticalAccuracy()) verticalAccuracyMeters.toDouble() else null,
        ),
        speed.takeIf { hasSpeed() },
        elapsedRealtimeNanos / NANOS_PER_MS,
    )

    private companion object {
        const val EVERY_MS = 1_000L
        const val NANOS_PER_MS = 1_000_000L
    }
}
