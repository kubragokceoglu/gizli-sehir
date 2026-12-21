package com.gizlisehir.app.ui.components

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.gizlisehir.app.core.LocationProvider

const val LOCATION_DENIED_MESSAGE =
    "Konum izni verilmedi. Uygulamayı kullanmaya devam edebilirsin; il ve ilçeyi elle seçebilirsin."

/**
 * Konum izni ister. Önce KVKK uyumlu kısa bir açıklama gösterir; izin reddedilirse
 * uygulama çökmez, [onDenied] ile Türkçe mesaj verilir.
 * Dönen fonksiyon çağrıldığında: izin varsa hemen [onGranted], yoksa açıklama + sistem izni.
 */
@Composable
fun rememberLocationRequest(
    locationProvider: LocationProvider,
    onGranted: () -> Unit,
    onDenied: (String) -> Unit,
): () -> Unit {
    var showRationale by remember { mutableStateOf(false) }
    val granted by rememberUpdatedState(onGranted)
    val denied by rememberUpdatedState(onDenied)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) granted() else denied(LOCATION_DENIED_MESSAGE)
    }
    if (showRationale) {
        AlertDialog(
            onDismissRequest = { showRationale = false },
            title = { Text("Konum izni") },
            text = {
                Text(
                    "Konumun; bulunduğun il ve ilçeyi seçmek, yakındaki mekanları göstermek ve check-in " +
                        "için kullanılır. Anlık konumun hiçbir yerde kaydedilmez.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showRationale = false
                    launcher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                }) { Text("Devam") }
            },
            dismissButton = {
                TextButton(onClick = { showRationale = false; denied(LOCATION_DENIED_MESSAGE) }) { Text("Şimdi değil") }
            },
        )
    }
    return {
        if (locationProvider.hasPermission()) granted() else showRationale = true
    }
}
