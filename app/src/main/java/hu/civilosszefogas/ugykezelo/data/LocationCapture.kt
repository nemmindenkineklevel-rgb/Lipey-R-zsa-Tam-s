package hu.civilosszefogas.ugykezelo.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.*
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume

object LocationCapture {
    suspend fun current(context: Context): Location = withTimeout(25000) {
        require(ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) { "A helymeghatározáshoz engedély szükséges." }
        val manager = context.getSystemService(LocationManager::class.java)
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val providers = listOfNotNull(LocationManager.GPS_PROVIDER.takeIf { fine }, LocationManager.NETWORK_PROVIDER).filter { manager.isProviderEnabled(it) }
        require(providers.isNotEmpty()) { "Kapcsold be a telefon helymeghatározását." }
        @Suppress("MissingPermission")
        suspendCancellableCoroutine { continuation ->
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    if (continuation.isActive) { manager.removeUpdates(this); continuation.resume(location) }
                }
                @Deprecated("Platform callback") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }
            continuation.invokeOnCancellation { manager.removeUpdates(listener) }
            providers.forEach { manager.requestLocationUpdates(it, 0, 0f, listener, Looper.getMainLooper()) }
        }
    }
}
