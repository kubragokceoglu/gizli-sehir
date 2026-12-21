package com.gizlisehir.app.ui.recommendations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Casino
import androidx.compose.material.icons.outlined.WbCloudy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.gizlisehir.app.core.AppContainer
import com.gizlisehir.app.core.LatLngValue
import com.gizlisehir.app.core.LocationProvider
import com.gizlisehir.app.core.userMessage
import com.gizlisehir.app.data.model.Recommendation
import com.gizlisehir.app.data.model.RecommendationPage
import com.gizlisehir.app.data.model.SelectedRegion
import com.gizlisehir.app.data.repository.GeoRepository
import com.gizlisehir.app.data.repository.RecommendationRepository
import com.gizlisehir.app.ui.components.EmptyState
import com.gizlisehir.app.ui.components.ErrorState
import com.gizlisehir.app.ui.components.LoadingState
import com.gizlisehir.app.ui.components.PlaceCard
import com.gizlisehir.app.ui.components.SecondaryAction
import com.gizlisehir.app.ui.components.UiState
import com.gizlisehir.app.ui.components.appViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ForYouState(
    val tab: Int = 0,
    val mood: String? = null,
    val region: SelectedRegion? = null,
    val content: UiState<RecommendationPage> = UiState.Loading,
    val surprise: Recommendation? = null,
    val surpriseError: String? = null,
)

class ForYouViewModel(
    private val repo: RecommendationRepository,
    private val geo: GeoRepository,
    private val location: LocationProvider,
) : ViewModel() {
    private val _state = MutableStateFlow(ForYouState())
    val state = _state.asStateFlow()
    private var here: LatLngValue? = null
    private var job: Job? = null

    init {
        viewModelScope.launch { geo.ensureRegion() }
        viewModelScope.launch {
            geo.selectedRegion.filterNotNull().distinctUntilChanged().collect { r ->
                _state.update { it.copy(region = r) }
                load()
            }
        }
    }

    fun setTab(tab: Int) {
        _state.update { it.copy(tab = tab) }
        load()
    }

    fun setMood(mood: String?) {
        _state.update { it.copy(mood = if (it.mood == mood) null else mood) }
        load()
    }

    fun load() {
        val region = _state.value.region ?: return
        job?.cancel()
        job = viewModelScope.launch {
            _state.update { it.copy(content = UiState.Loading) }
            // Konum izni varsa yakınlık için kullanılır; kaydedilmez
            if (here == null && location.hasPermission()) here = location.current()
            val result = if (_state.value.tab == 0) {
                repo.forYou(region, here?.lat, here?.lng, _state.value.mood)
            } else {
                repo.hidden(region, here?.lat, here?.lng)
            }
            _state.update {
                it.copy(content = result.fold({ p -> UiState.Ready(p) }, { e -> UiState.Error(e.userMessage) }))
            }
        }
    }

    fun surprise() {
        val region = _state.value.region ?: return
        viewModelScope.launch {
            repo.surprise(region, here?.lat, here?.lng)
                .onSuccess { r -> _state.update { it.copy(surprise = r, surpriseError = null) } }
                .onFailure { e -> _state.update { it.copy(surpriseError = e.userMessage) } }
        }
    }

    fun clearSurprise() = _state.update { it.copy(surprise = null, surpriseError = null) }
}

private val MOODS = listOf("focus" to "🎧 Odaklan", "relax" to "🌿 Dinlen", "inspire" to "✨ İlham al")

@Composable
fun ForYouScreen(container: AppContainer, contentPadding: PaddingValues, onOpenPlace: (Int) -> Unit) {
    val vm = appViewModel { ForYouViewModel(container.recommendationRepository, container.geoRepository, container.locationProvider) }
    val s by vm.state.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().statusBarsPadding().padding(bottom = contentPadding.calculateBottomPadding())) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Sana Özel", style = MaterialTheme.typography.headlineMedium)
                Text(s.region?.label ?: "", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SecondaryAction("Sürpriz", onClick = vm::surprise, icon = Icons.Outlined.Casino)
        }
        PrimaryTabRow(selectedTabIndex = s.tab, modifier = Modifier.padding(top = 8.dp)) {
            Tab(selected = s.tab == 0, onClick = { vm.setTab(0) }, text = { Text("Sana Özel") })
            Tab(selected = s.tab == 1, onClick = { vm.setTab(1) }, text = { Text("Gizli Mekanlar") })
        }
        if (s.tab == 0) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(MOODS) { (code, label) ->
                    FilterChip(selected = s.mood == code, onClick = { vm.setMood(code) }, label = { Text(label) }, modifier = Modifier.heightIn(min = 48.dp))
                }
            }
        }
        when (val c = s.content) {
            UiState.Loading -> LoadingState(message = "Öneriler hesaplanıyor…")
            is UiState.Error -> ErrorState(c.message, onRetry = vm::load)
            is UiState.Ready -> {
                val page = c.data
                if (page.items.isEmpty()) {
                    EmptyState(
                        if (s.tab == 0) "Henüz öneri yok" else "Henüz gizli mekan yok",
                        page.message ?: "Bu bölgede yeterli veri yok. Keşfet sekmesinden başka bir ilçe seçebilirsin.",
                        icon = Icons.Outlined.AutoAwesome,
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item { InfoLine(page, s.tab) }
                        items(page.items, key = { it.place.id }) { rec ->
                            PlaceCard(
                                rec.place, onClick = { onOpenPlace(rec.place.id) },
                                imageUrl = container.absoluteUrl(rec.place.photoUrl),
                                explanation = rec.explanation,
                            )
                            ScoreLine(rec)
                        }
                    }
                }
            }
        }
    }

    s.surprise?.let { r ->
        AlertDialog(
            onDismissRequest = vm::clearSurprise,
            icon = { Icon(Icons.Outlined.Casino, contentDescription = null) },
            title = { Text("Sürpriz: ${r.place.name}") },
            text = { Text(r.explanation) },
            confirmButton = { TextButton(onClick = { vm.clearSurprise(); onOpenPlace(r.place.id) }) { Text("Mekana git") } },
            dismissButton = { TextButton(onClick = vm::surprise) { Text("Başka bir tane") } },
        )
    }
    s.surpriseError?.let { msg ->
        AlertDialog(
            onDismissRequest = vm::clearSurprise,
            title = { Text("Sürpriz bulunamadı") },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = vm::clearSurprise) { Text("Tamam") } },
        )
    }
}

@Composable
private fun InfoLine(page: RecommendationPage, tab: Int) {
    Column {
        page.weather?.let { w ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.WbCloudy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("${w.description}, ${w.temperature.toInt()}°C: öneriler havaya göre ayarlandı", style = MaterialTheme.typography.bodyMedium)
            }
        }
        val note = when {
            tab == 1 -> "Gizli skor = kalite × (1 − popülerlik) × güven. Yorumu olmayan mekanlar burada yer almaz."
            !page.usedLocation -> "Konumun seçili bölgede olmadığı (ya da izin verilmediği) için yakınlık hesaba katılmadı."
            else -> null
        }
        note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        page.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
    }
}

private val COMPONENT_NAMES = mapOf("interest" to "İlgi", "hidden" to "Gizlilik", "proximity" to "Yakınlık", "context" to "Bağlam")

/** Skor bileşenlerini şeffaf gösterir (hocaya açıklanabilirlik). */
@Composable
private fun ScoreLine(rec: Recommendation) {
    Column(Modifier.padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Uyum ${(rec.score * 100).toInt()}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(8.dp))
            LinearProgressIndicator(progress = { rec.score.toFloat().coerceIn(0f, 1f) }, modifier = Modifier.weight(1f).height(6.dp))
        }
        Text(
            rec.components.entries.joinToString("  ·  ") { (k, v) ->
                "${COMPONENT_NAMES[k] ?: k}: " + (v?.let { "${(it * 100).toInt()}" } ?: "yok")
            },
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
