package com.gizlisehir.app.ui.profile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gizlisehir.app.core.AppContainer
import com.gizlisehir.app.core.userMessage
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** KVKK aydınlatma metni (taslak), verilerimi gör ve hesabımı sil. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyScreen(container: AppContainer, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var exportSummary by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Gizlilik ve KVKK") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Geri") } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp)) {
            Text("Aydınlatma metni (taslak)", style = MaterialTheme.typography.titleLarge)
            Paragraph(
                "Bu uygulama bir üniversite bitirme projesidir. 6698 sayılı KVKK kapsamında aşağıdaki verileri, " +
                    "yalnızca uygulamanın çalışması için işleriz:",
            )
            Bullet("Hesap bilgileri: ad, e-posta ve parolanın geri çözülemez özeti (Argon2id). Parolanın kendisi saklanmaz.")
            Bullet("Tercihler: ankette seçtiğin ilgi alanları ve yaşadığın il/ilçe.")
            Bullet("Etkileşimler: favoriler, yorumlar, puanlar, check-in kayıtları (mekan ve zaman).")
            Bullet("Fotoğraflar: yüklediğin fotoğraflar; konum ve cihaz bilgisi (EXIF) silinerek kaydedilir.")
            Text("Konum", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
            Paragraph(
                "Anlık konumun yalnızca o anki işlem için kullanılır: il/ilçe seçmek, yakınlığı hesaplamak ve check-in " +
                    "için 150 m kontrolü. Konumun ne telefonda ne de sunucuda kaydedilir. Konum izni vermesen de uygulamayı kullanabilirsin.",
            )
            Text("Telefonda tutulanlar", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
            Paragraph(
                "Oturum anahtarı (JWT) Android Keystore ile şifrelenerek saklanır. Son seçtiğin bölge ve çevrimdışı " +
                    "kullanım için mekan listesi önbelleği (Room) cihazda tutulur. Çıkış yapınca oturum anahtarı ve favori önbelleği silinir.",
            )
            Text("Hakların", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
            Paragraph("Verilerini görebilir ve hesabını tüm kişisel verilerinle birlikte silebilirsin. Önerdiğin mekanlar anonim olarak kalır.")

            OutlinedButton(
                onClick = {
                    scope.launch {
                        container.profileRepository.export()
                            .onSuccess { data ->
                                fun count(key: String) = (data[key] as? JsonArray)?.size ?: 0
                                val user = data["user"] as? JsonObject
                                exportSummary = "Hesap: ${user?.get("email")}\n" +
                                    "Tercih: ${count("preferences")}, favori: ${count("favorites")}, " +
                                    "check-in: ${count("checkins")}, yorum: ${count("reviews")}\n\n" +
                                    "Anlık konumun hiçbir zaman kaydedilmez."
                            }
                            .onFailure { error = it.userMessage }
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 16.dp),
            ) { Text("Hakkımdaki verileri göster") }

            Button(
                onClick = { confirmDelete = true },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 8.dp),
            ) { Text("Hesabımı ve verilerimi sil") }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
        }
    }

    exportSummary?.let {
        AlertDialog(
            onDismissRequest = { exportSummary = null },
            title = { Text("Hakkındaki veriler") },
            text = { Text(it) },
            confirmButton = { TextButton(onClick = { exportSummary = null }) { Text("Tamam") } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Hesap silinsin mi?") },
            text = { Text("Hesabın, tercihlerin, favorilerin, yorumların, check-in kayıtların ve fotoğrafların kalıcı olarak silinir. Bu işlem geri alınamaz.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch { container.authRepository.deleteAccount().onFailure { error = it.userMessage } }
                }) { Text("Kalıcı olarak sil", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Vazgeç") } },
        )
    }
}

@Composable
private fun Paragraph(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun Bullet(text: String) {
    Text("•  $text", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp, top = 4.dp))
}
