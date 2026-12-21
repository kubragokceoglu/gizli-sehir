package com.gizlisehir.app.ui.places

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gizlisehir.app.data.model.Review
import com.gizlisehir.app.data.model.ReviewRequest

/** Dört boyutlu puanlama (1-5): ortam, fiyat, sessizlik, hizmet + isteğe bağlı yorum. */
@Composable
fun ReviewDialog(initial: Review?, onDismiss: () -> Unit, onSave: (ReviewRequest) -> Unit) {
    var ambiance by remember { mutableIntStateOf(initial?.ambiance ?: 0) }
    var price by remember { mutableIntStateOf(initial?.price ?: 0) }
    var quietness by remember { mutableIntStateOf(initial?.quietness ?: 0) }
    var service by remember { mutableIntStateOf(initial?.service ?: 0) }
    var comment by remember { mutableStateOf(initial?.comment.orEmpty()) }
    val complete = listOf(ambiance, price, quietness, service).all { it in 1..5 }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Yorum yaz" else "Yorumunu düzenle") },
        text = {
            Column {
                StarRow("Ortam", ambiance) { ambiance = it }
                StarRow("Fiyat", price, hint = "5 = çok uygun") { price = it }
                StarRow("Sessizlik", quietness) { quietness = it }
                StarRow("Hizmet", service) { service = it }
                OutlinedTextField(
                    value = comment, onValueChange = { if (it.length <= 1000) comment = it },
                    label = { Text("Yorum (isteğe bağlı)") }, minLines = 3,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                if (!complete) {
                    Text("Dört puanın hepsini seç.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = complete,
                onClick = { onSave(ReviewRequest(ambiance, price, quietness, service, comment.trim().ifBlank { null })) },
            ) { Text("Kaydet") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

@Composable
private fun StarRow(label: String, value: Int, hint: String? = null, onChange: (Int) -> Unit) {
    Column(Modifier.padding(vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(80.dp))
            (1..5).forEach { i ->
                IconButton(onClick = { onChange(i) }, modifier = Modifier.size(40.dp)) {
                    Icon(
                        if (i <= value) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                        contentDescription = "$label: $i / 5",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
        if (hint != null) Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
