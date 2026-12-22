package io.github.ahmetdurmus1218.jarvis.android

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import io.github.ahmetdurmus1218.jarvis.core.map.Fix
import io.github.ahmetdurmus1218.jarvis.core.map.LatLon
import io.github.ahmetdurmus1218.jarvis.ui.LocationSource

/** The phone's position from Android itself (no Google library); it stays in the app's memory. */
class AndroidLocation(private val app: Context, private val activity: () -> MainActivity?) : LocationSource {
    private val manager = app.getSystemService(LocationManager::class.java)
    private var listener: LocationListener? = null
    private var fusedAt = 0L

    private fun given(p: String) = ContextCompat.checkSelfPermission(app, p) == PackageManager.PERMISSION_GRANTED
    override val permitted: Boolean get() = given(Manifest.permission.ACCESS_FINE_LOCATION) || given(Manifest.permission.ACCESS_COARSE_LOCATION)

    override suspend fun request(): Boolean = permitted || activity()?.ensureLocation() == true

    @SuppressLint("MissingPermission") // permitted is checked first
    override fun start(onFix: (Fix) -> Unit): String? {
        if (!permitted) return "Konum izni verilmedi."
        val m = manager ?: return "Bu cihazda konum yok."
        if (!m.isLocationEnabled) return "Telefonun konum ayarı kapalı. Açınca yerinizi gösterebilirim."
        stop()
        val l = object : LocationListener {
            override fun onLocationChanged(x: Location) {
                val now = SystemClock.elapsedRealtime()
                // The fused position (satellites, steps and Wi-Fi together) is steadier; the plain GPS only fills in while it is silent.
                if (x.provider == LocationManager.FUSED_PROVIDER) fusedAt = now else if (now - fusedAt < 4_000) return
                onFix(Fix(
                    LatLon(x.latitude, x.longitude), System.currentTimeMillis() - (now - x.elapsedRealtimeNanos / 1_000_000).coerceIn(0, 60_000),
                    if (x.hasAccuracy()) x.accuracy.toDouble() else 30.0, if (x.hasSpeed()) x.speed.toDouble() else null, if (x.hasBearing()) x.bearing.toDouble() else null,
                ))
            }
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }
        var any = false
        for (p in listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) runCatching {
            if (p == LocationManager.NETWORK_PROVIDER && any) return@runCatching
            if (m.hasProvider(p)) { m.requestLocationUpdates(p, 1_000L, 0f, l, Looper.getMainLooper()); any = true }
        }.onFailure { Log.w("RickMap", "$p: ${it.message}") } // the rough permission alone does not open the GPS
        if (!any) return "Bu cihaz konum veremiyor."
        listener = l
        // Where the phone was a moment ago, until the first new position comes.
        listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER).firstNotNullOfOrNull { p -> runCatching { m.getLastKnownLocation(p) }.getOrNull() }
            ?.takeIf { SystemClock.elapsedRealtime() - it.elapsedRealtimeNanos / 1_000_000 < 120_000 }?.let { l.onLocationChanged(it); fusedAt = 0 }
        return null
    }

    override fun stop() { listener?.let { l -> runCatching { manager?.removeUpdates(l) } }; listener = null; fusedAt = 0 }

    override fun openSettings() {
        val i = if (permitted) Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS) else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", app.packageName, null))
        runCatching { app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    override fun keepDriving(text: String?) = NavigationService.keep(app, activity(), text)
}
