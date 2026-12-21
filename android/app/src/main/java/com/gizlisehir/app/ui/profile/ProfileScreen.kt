package com.gizlisehir.app.ui.profile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.AddLocationAlt
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Interests
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.RateReview
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.gizlisehir.app.core.AppContainer
import com.gizlisehir.app.core.userMessage
import com.gizlisehir.app.data.model.Profile
import com.gizlisehir.app.ui.components.ErrorState
import com.gizlisehir.app.ui.components.LoadingState
import com.gizlisehir.app.ui.components.Pill
import com.gizlisehir.app.ui.components.UiState
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen(
    container: AppContainer,
    contentPadding: PaddingValues,
    onOpenSection: (String) -> Unit,
    onEditInterests: () -> Unit,
    onOpenAdmin: () -> Unit,
    onOpenPrivacy: () -> Unit,
) {
    var state by remember { mutableStateOf<UiState<Profile>>(UiState.Loading) }
    var reload by remember { mutableIntStateOf(0) }
    var confirmLogout by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(reload) {
        state = UiState.Loading
        container.profileRepository.profile().fold(
            { p -> container.session.updateUser(p.user); state = UiState.Ready(p) },
            { e -> state = UiState.Error(e.userMessage) },
        )
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().padding(bottom = contentPadding.calculateBottomPadding())) {
        when (val s = state) {
            UiState.Loading -> LoadingState()
            is UiState.Error -> ErrorState(s.message, onRetry = { reload++ })
            is UiState.Ready -> Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
                val p = s.data
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text(p.user.name, style = MaterialTheme.typography.headlineMedium)
                    Text(p.user.email, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        p.user.homeDistrict?.let { "Yaşadığın yer: ${it.provinceName} / ${it.name}" } ?: "Yaşadığın yer seçilmedi",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Stat("${p.favoriteCount}", "favori")
                        Stat("${p.checkinCount}", "check-in")
                        Stat("${p.reviewCount}", "yorum")
                    }
                    Text("İlgi profilin", style = MaterialTheme.typography.titleMedium)
                    if (p.preferences.isEmpty()) {
                        Text("Henüz tercih yok. Anketi doldurarak önerileri kişiselleştir.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                            p.preferences.forEach { Pill("${it.name} ${(it.weight * 100).toInt()}%") }
                        }
                        Text(
                            "Favori eklediğinde, yüksek puan verdiğinde ve check-in yaptığında profil kendiliğinden güncellenir.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                MenuRow(Icons.Outlined.Interests, "İlgi alanlarımı güncelle", onEditInterests)
                MenuRow(Icons.Outlined.Favorite, "Favorilerim", { onOpenSection("favorites") })
                MenuRow(Icons.Outlined.Place, "Gezdiğim yerler", { onOpenSection("checkins") })
                MenuRow(Icons.Outlined.WorkspacePremium, "Keşif pasaportu ve rozetler", { onOpenSection("passport") })
                MenuRow(Icons.Outlined.RateReview, "Yorumlarım", { onOpenSection("reviews") })
                MenuRow(Icons.Outlined.AddLocationAlt, "Önerdiğim mekanlar", { onOpenSection("suggestions") })
                if (p.user.isAdmin) MenuRow(Icons.Outlined.AdminPanelSettings, "Yönetici paneli", onOpenAdmin)
                MenuRow(Icons.Outlined.PrivacyTip, "Gizlilik, KVKK ve hesap", onOpenPrivacy)
                MenuRow(Icons.AutoMirrored.Outlined.Logout, "Çıkış yap", { confirmLogout = true })
            }
        }
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("Çıkış yapılsın mı?") },
            text = { Text("Oturum anahtarın bu telefondan silinecek. Verilerin sunucuda kalır; tekrar giriş yapınca geri gelir.") },
            confirmButton = {
                TextButton(onClick = { confirmLogout = false; scope.launch { container.authRepository.logout() } }) { Text("Çıkış yap") }
            },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Vazgeç") } },
        )
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column {
        Text(value, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun MenuRow(icon: ImageVector, title: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null) },
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    )
}
