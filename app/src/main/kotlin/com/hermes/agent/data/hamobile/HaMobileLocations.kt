package com.hermes.agent.data.hamobile

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import androidx.core.content.ContextCompat
import com.hermes.agent.receiver.HaMobileReceiver
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Location for the Home Assistant device, from the platform [LocationManager] (the app has no Play
 * Services dependency). Two jobs: wake the app on real movement ([startUpdates], a system-held
 * PendingIntent that costs nothing while the phone sits still), and read one trustworthy fix on
 * demand ([freshFix]). No coordinate is ever logged.
 */
@Singleton
class HaMobileLocations @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val lm: LocationManager? get() = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    fun hasFine(): Boolean = granted(Manifest.permission.ACCESS_FINE_LOCATION)

    fun hasBackground(): Boolean = granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    private fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    /**
     * Asks the system to poke [HaMobileReceiver] after about [MIN_DISTANCE_M] of movement (network
     * provider) and to relay anyone else's fixes (passive provider). Registering again replaces
     * the earlier request. Needs the fine-location permission; a no-op without it.
     */
    @SuppressLint("MissingPermission")
    fun startUpdates() {
        val lm = lm ?: return
        if (!hasFine()) return
        val pi = updatesIntent(create = true) ?: return
        runCatching {
            if (LocationManager.NETWORK_PROVIDER in lm.allProviders) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, MIN_TIME_MS, MIN_DISTANCE_M, pi)
            }
            lm.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, 0L, MIN_DISTANCE_M, pi)
        }.onFailure { Timber.tag(TAG).w("could not request location updates: ${it.javaClass.simpleName}") }
    }

    fun stopUpdates() {
        val lm = lm ?: return
        val pi = updatesIntent(create = false) ?: return
        runCatching { lm.removeUpdates(pi) }
        pi.cancel()
    }

    /** Mutable because the system adds the fix to the intent; explicit, which Android 14+ requires of mutable ones. */
    private fun updatesIntent(create: Boolean): PendingIntent? {
        val intent = Intent(context, HaMobileReceiver::class.java).setAction(HaMobileReceiver.ACTION_LOCATION)
        val flags = PendingIntent.FLAG_MUTABLE or
            if (create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE
        return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags)
    }

    /**
     * The best fix that passes [HaLocationGate] at [now]: a recent cached one if there is one,
     * otherwise a fresh single fix from the fused, network then GPS provider. Null when none does.
     */
    @SuppressLint("MissingPermission")
    suspend fun freshFix(now: () -> Long = System::currentTimeMillis): HaFix? {
        val lm = lm ?: return null
        if (!hasFine()) return null
        val cached = runCatching {
            lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.map(::toFix)
                .filter { HaLocationGate.acceptable(it, now()) }
                .minByOrNull { it.accuracyM }
        }.getOrNull()
        if (cached != null) return cached
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= 31 && "fused" in lm.allProviders) add("fused")
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
        }.filter { it in lm.allProviders && lm.isProviderEnabled(it) }
        for (provider in providers) {
            val fix = withTimeoutOrNull(SINGLE_FIX_TIMEOUT_MS) { single(lm, provider) }?.let(::toFix)
            if (fix != null && HaLocationGate.acceptable(fix, now())) return fix
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private suspend fun single(lm: LocationManager, provider: String): Location? =
        suspendCancellableCoroutine { cont ->
            runCatching {
                if (Build.VERSION.SDK_INT >= 30) {
                    val signal = CancellationSignal()
                    cont.invokeOnCancellation { signal.cancel() }
                    lm.getCurrentLocation(provider, signal, ContextCompat.getMainExecutor(context)) { cont.resume(it) }
                } else {
                    val listener = LocationListener { cont.resume(it) }
                    cont.invokeOnCancellation { lm.removeUpdates(listener) }
                    @Suppress("DEPRECATION")
                    lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                }
            }.onFailure { if (cont.isActive) cont.resume(null) }
        }

    private fun toFix(l: Location) = HaFix(
        latitude = l.latitude,
        longitude = l.longitude,
        accuracyM = if (l.hasAccuracy()) l.accuracy else Float.MAX_VALUE,
        timeMs = l.time,
        altitudeM = if (l.hasAltitude()) l.altitude else null,
        speedMps = if (l.hasSpeed()) l.speed else null,
        bearingDeg = if (l.hasBearing()) l.bearing else null,
        verticalAccuracyM = if (Build.VERSION.SDK_INT >= 26 && l.hasVerticalAccuracy()) l.verticalAccuracyMeters else null,
    )

    companion object {
        private const val TAG = "HaMobile"
        const val MIN_DISTANCE_M = 100f
        private const val MIN_TIME_MS = 60_000L
        private const val SINGLE_FIX_TIMEOUT_MS = 15_000L
        private const val REQUEST_CODE = 9021
    }
}
