package com.gizlisehir.app.ui.admin

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DoNotDisturbOn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import com.gizlisehir.app.core.AppContainer
import com.gizlisehir.app.core.Categories
import com.gizlisehir.app.core.userMessage
import com.gizlisehir.app.data.model.AdminOverview
import com.gizlisehir.app.data.model.PlaceSummary
import com.gizlisehir.app.data.model.ProvinceStat
import com.gizlisehir.app.data.model.Review
import com.gizlisehir.app.ui.components.EmptyState
import com.gizlisehir.app.ui.components.ErrorState
import com.gizlisehir.app.ui.components.LoadingState
import com.gizlisehir.app.ui.components.UiState
import kotlinx.coroutines.launch

/** Yönetici paneli. Yetki backend'de kontrol edilir; normal kullanıcı bu uçlardan 403 alır. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminScreen(container: AppContainer, onBack: () -> Unit, onOpenPlace: (Int) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var reload by remember { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val repo = container.adminRepository

    fun act(message: String, block: suspend () -> Result<*>) {
        scope.launch {
            block().onSuccess { snackbar.showSnackbar(message); reload++ }.onFailure { snackbar.showSnackbar(it.userMessage) }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Yönetici paneli") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Geri") } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Onay") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Yorumlar") })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("İstatistik") })
            }
            when (tab) {
                0 -> PendingTab(container, reload, onOpenPlace) { id, status ->
                    act(if (status == "approved") "Mekan onaylandı" else "Mekan reddedildi") { repo.setStatus(id, status) }
                }
                1 -> ReviewsTab(container, reload) { id -> act("Yorum silindi") { repo.deleteReview(id) } }
                else -> StatsTab(container, reload)
            }
        }
    }
}

@Composable
private fun PendingTab(container: AppContainer, reload: Int, onOpenPlace: (Int) -> Unit, onDecide: (Int, String) -> Unit) {
    var state by remember { mutableStateOf<UiState<List<PlaceSummary>>>(UiState.Loading) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload, retry) {
        state = container.adminRepository.places("pending").fold({ UiState.Ready(it) }, { UiState.Error(it.userMessage) })
    }
    when (val s = state) {
        UiState.Loading -> LoadingState()
        is UiState.Error -> ErrorState(s.message, onRetry = { retry++ })
        is UiState.Ready -> if (s.data.isEmpty()) {
            EmptyState("Onay bekleyen mekan yok", "Kullanıcılar mekan önerdiğinde burada görünür.", icon = Icons.Outlined.CheckCircle)
        } else {
            LazyColumn {
                items(s.data, key = { it.id }) { p ->
                    ListItem(
                        headlineContent = { Text(p.name) },
                        supportingContent = { Text("${Categories.name(p.category)} · ${"%.5f".format(p.lat)}, ${"%.5f".format(p.lng)}") },
                        trailingContent = {
                            Row {
                                IconButton(onClick = { onDecide(p.id, "approved") }) {
                                    Icon(Icons.Outlined.CheckCircle, contentDescription = "Onayla", tint = MaterialTheme.colorScheme.secondary)
                                }
                                IconButton(onClick = { onDecide(p.id, "rejected") }) {
                                    Icon(Icons.Outlined.DoNotDisturbOn, contentDescription = "Reddet", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        },
                        modifier = Modifier.clickable { onOpenPlace(p.id) },
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun ReviewsTab(container: AppContainer, reload: Int, onDelete: (Int) -> Unit) {
    var includeDemo by remember { mutableStateOf(false) }
    var state by remember { mutableStateOf<UiState<List<Review>>>(UiState.Loading) }
    LaunchedEffect(reload, includeDemo) {
        state = container.adminRepository.reviews(includeDemo).fold({ UiState.Ready(it) }, { UiState.Error(it.userMessage) })
    }
    Column {
        FilterChip(
            selected = includeDemo, onClick = { includeDemo = !includeDemo },
            label = { Text("Demo yorumları da göster") }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        when (val s = state) {
            UiState.Loading -> LoadingState()
            is UiState.Error -> ErrorState(s.message, onRetry = null)
            is UiState.Ready -> if (s.data.isEmpty()) {
                EmptyState("Yorum yok", "Kullanıcı yorumları burada listelenir.")
            } else {
                LazyColumn {
                    items(s.data, key = { it.id }) { r ->
                        ListItem(
                            headlineContent = { Text("${r.userName} · ${"%.1f".format(r.average)}" + if (r.isDemo) " · Demo" else "") },
                            supportingContent = { Text(r.comment ?: "(yorum metni yok)") },
                            trailingContent = {
                                IconButton(onClick = { onDelete(r.id) }) { Icon(Icons.Outlined.Delete, contentDescription = "Yorumu sil") }
                            },
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun StatsTab(container: AppContainer, reload: Int) {
    var overview by remember { mutableStateOf<AdminOverview?>(null) }
    var state by remember { mutableStateOf<UiState<List<ProvinceStat>>>(UiState.Loading) }
    var expanded by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(reload) {
        overview = container.adminRepository.overview().getOrNull()
        state = container.adminRepository.stats(null).fold({ UiState.Ready(it) }, { UiState.Error(it.userMessage) })
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        overview?.let { o ->
            item {
                Text("Genel", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${o.users} kullanıcı · ${o.places} onaylı mekan · ${o.pendingPlaces} bekleyen\n" +
                        "${o.reviews} yorum (${o.demoReviews} demo) · ${o.loadedDistricts} hazır ilçe",
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
        }
        when (val s = state) {
            UiState.Loading -> item { LoadingState() }
            is UiState.Error -> item { ErrorState(s.message, onRetry = null) }
            is UiState.Ready -> {
                item { Text("İl / ilçe bazında", style = MaterialTheme.typography.titleMedium) }
                items(s.data, key = { it.provinceId }) { p ->
                    Column(Modifier.fillMaxWidth().clickable { expanded = if (expanded == p.provinceId) null else p.provinceId }.padding(vertical = 8.dp)) {
                        Text(p.provinceName, style = MaterialTheme.typography.titleSmall)
                        Text("${p.places} mekan · ${p.pending} bekleyen · ${p.reviews} yorum · ${p.users} kullanıcı", style = MaterialTheme.typography.bodySmall)
                        if (expanded == p.provinceId) {
                            p.districts.forEach { d ->
                                Text(
                                    "   ${d.districtName}: ${d.places} mekan, ${d.reviews} yorum, ${d.pending} bekleyen",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}
