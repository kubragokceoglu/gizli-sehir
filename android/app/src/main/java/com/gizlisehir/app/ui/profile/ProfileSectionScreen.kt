package com.gizlisehir.app.ui.profile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.RateReview
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.gizlisehir.app.core.AppContainer
import com.gizlisehir.app.core.Categories
import com.gizlisehir.app.core.userMessage
import com.gizlisehir.app.data.model.CheckIn
import com.gizlisehir.app.data.model.Passport
import com.gizlisehir.app.data.model.PlaceSummary
import com.gizlisehir.app.data.model.Review
import com.gizlisehir.app.ui.components.EmptyState
import com.gizlisehir.app.ui.components.ErrorState
import com.gizlisehir.app.ui.components.LoadingState
import com.gizlisehir.app.ui.components.OfflineBanner
import com.gizlisehir.app.ui.components.PlaceCard
import com.gizlisehir.app.ui.components.UiState
import kotlinx.coroutines.launch

private sealed interface SectionData {
    data class Places(val items: List<PlaceSummary>, val offline: Boolean) : SectionData
    data class Visits(val items: List<CheckIn>) : SectionData
    data class Reviews(val items: List<Review>) : SectionData
    data class PassportData(val passport: Passport) : SectionData
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSectionScreen(container: AppContainer, section: String, onBack: () -> Unit, onOpenPlace: (Int) -> Unit) {
    var state by remember { mutableStateOf<UiState<SectionData>>(UiState.Loading) }
    var reload by remember { mutableIntStateOf(0) }
    var withdrawing by remember { mutableStateOf<PlaceSummary?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val title = when (section) {
        "favorites" -> "Favorilerim"
        "checkins" -> "Gezdiğim yerler"
        "passport" -> "Keşif pasaportu"
        "reviews" -> "Yorumlarım"
        else -> "Önerdiğim mekanlar"
    }

    LaunchedEffect(section, reload) {
        state = UiState.Loading
        val result: Result<SectionData> = when (section) {
            "favorites" -> container.placeRepository.favorites().map { SectionData.Places(it.data, it.fromCache) }
            "checkins" -> container.profileRepository.checkins().map { SectionData.Visits(it) }
            "passport" -> container.profileRepository.passport().map { SectionData.PassportData(it) }
            "reviews" -> container.profileRepository.myReviews().map { SectionData.Reviews(it) }
            else -> container.profileRepository.mySuggestions().map { SectionData.Places(it, false) }
        }
        state = result.fold({ UiState.Ready(it) }, { UiState.Error(it.userMessage) })
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Geri") } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when (val s = state) {
                UiState.Loading -> LoadingState()
                is UiState.Error -> ErrorState(s.message, onRetry = { reload++ })
                is UiState.Ready -> when (val d = s.data) {
                    is SectionData.Places -> {
                        if (d.offline) OfflineBanner()
                        if (d.items.isEmpty()) {
                            EmptyState(
                                if (section == "favorites") "Henüz favorin yok" else "Henüz mekan önermedin",
                                if (section == "favorites") "Beğendiğin mekanlarda kalbe dokun." else "Keşfet ekranındaki + düğmesiyle bildiğin bir yeri önerebilirsin.",
                                icon = Icons.Outlined.Favorite,
                            )
                        } else {
                            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(d.items, key = { it.id }) { p ->
                                    val statusText = when (p.status) {
                                        "pending" -> "Onay bekliyor"
                                        "rejected" -> "Reddedildi"
                                        else -> null
                                    }
                                    Column {
                                        PlaceCard(
                                            p.copy(badge = statusText ?: p.badge), onClick = { onOpenPlace(p.id) },
                                            imageUrl = container.absoluteUrl(p.photoUrl),
                                        )
                                        // Onaylanan mekan artık herkesindir; yalnızca onaylanmamış öneri geri çekilir
                                        if (section == "suggestions" && p.status != "approved") {
                                            TextButton(onClick = { withdrawing = p }) {
                                                Text("Öneriyi geri çek", color = MaterialTheme.colorScheme.error)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    is SectionData.Visits -> if (d.items.isEmpty()) {
                        EmptyState("Henüz check-in yok", "Bir mekandayken detay sayfasındaki Check-in düğmesine dokun (150 m içinde olmalısın).", icon = Icons.Outlined.Place)
                    } else {
                        LazyColumn {
                            items(d.items, key = { it.id }) { c ->
                                ListItem(
                                    headlineContent = { Text(c.placeName) },
                                    supportingContent = { Text("${Categories.name(c.category)} · ${c.createdAt.take(10)}") },
                                    leadingContent = { Text(Categories.emoji(c.category)) },
                                    modifier = Modifier.clickable { onOpenPlace(c.placeId) },
                                )
                                HorizontalDivider()
                            }
                        }
                    }
                    is SectionData.Reviews -> if (d.items.isEmpty()) {
                        EmptyState("Henüz yorumun yok", "Gittiğin mekanları puanla; öneriler de buna göre gelişir.", icon = Icons.Outlined.RateReview)
                    } else {
                        LazyColumn {
                            items(d.items, key = { it.id }) { r ->
                                ListItem(
                                    headlineContent = { Text("Puan ${"%.1f".format(r.average)}") },
                                    supportingContent = { Text(r.comment ?: "Yorum metni yok") },
                                    modifier = Modifier.clickable { onOpenPlace(r.placeId) },
                                )
                                HorizontalDivider()
                            }
                        }
                    }
                    is SectionData.PassportData -> PassportView(d.passport)
                }
            }
        }
    }

    withdrawing?.let { place ->
        WithdrawDialog(
            place,
            onDismiss = { withdrawing = null },
            onConfirm = {
                withdrawing = null
                scope.launch {
                    container.profileRepository.withdrawSuggestion(place.id)
                        .onSuccess {
                            reload++
                            snackbar.showSnackbar("Önerin geri çekildi.")
                        }
                        .onFailure { snackbar.showSnackbar(it.userMessage) }
                }
            },
        )
    }
}

@Composable
private fun WithdrawDialog(place: PlaceSummary, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Öneri geri çekilsin mi?") },
        text = { Text("\"${place.name}\" önerin silinir. Bu işlem geri alınamaz.") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Geri çek", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PassportView(p: Passport) {
    LazyColumn(contentPadding = PaddingValues(20.dp)) {
        item {
            Text(
                "${p.stats.total} check-in · ${p.stats.places} mekan · ${p.stats.districts} ilçe",
                style = MaterialTheme.typography.titleMedium,
            )
            Text("Rozetler", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                p.badges.forEach { b ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (b.earned) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.width(150.dp),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Icon(
                                Icons.Outlined.WorkspacePremium, contentDescription = null,
                                tint = if (b.earned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            )
                            Text(b.title, style = MaterialTheme.typography.titleSmall)
                            Text(b.description, style = MaterialTheme.typography.bodySmall)
                            Text(
                                if (b.earned) "Kazanıldı" else "Henüz değil",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (b.earned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            Text("İlçe damgaları", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
            if (p.stamps.isEmpty()) {
                Text("Check-in yaptıkça ziyaret ettiğin ilçeler burada damgalanır.", color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Start)
            }
        }
        items(p.stamps, key = { it.districtId }) { s ->
            ListItem(
                headlineContent = { Text("${s.province} / ${s.district}") },
                supportingContent = { Text("${s.visits} mekan") },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
