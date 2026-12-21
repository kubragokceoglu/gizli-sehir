package com.gizlisehir.app.core

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class LatLngValue(val lat: Double, val lng: Double)

/**
 * FusedLocationProviderClient ile tek seferlik konum. Konum yalnızca o anki hesap için
 * kullanılır; cihazda veya sunucuda saklanmaz.
 */
class LocationProvider(private val context: Context) {

    private val client = LocationServices.getFusedLocationProviderClient(context)

    private fun hasFinePermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** İzin yoksa, konum kapalıysa veya 10 sn içinde bulunamazsa null. */
    @SuppressLint("MissingPermission")
    suspend fun current(): LatLngValue? {
        if (!hasPermission()) return null
        return withTimeoutOrNull(10_000) {
            suspendCancellableCoroutine { cont ->
                val cts = CancellationTokenSource()
                // Hassas izin varsa GPS (check-in 150 m kontrolü için gerekli; kapalı alanda ve emülatörde
                // ağ tabanlı konum boş dönebiliyor). Yalnızca yaklaşık izin varsa ağ tabanlı konum.
                val priority = if (hasFinePermission()) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY
                client.getCurrentLocation(priority, cts.token)
                    .addOnSuccessListener { loc ->
                        if (loc != null) {
                            cont.resume(LatLngValue(loc.latitude, loc.longitude))
                        } else {
                            client.lastLocation
                                .addOnSuccessListener { last -> cont.resume(last?.let { LatLngValue(it.latitude, it.longitude) }) }
                                .addOnFailureListener { cont.resume(null) }
                        }
                    }
                    .addOnFailureListener { cont.resume(null) }
                cont.invokeOnCancellation { cts.cancel() }
            }
        }
    }
}
