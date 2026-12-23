package com.gizlisehir.app.ui.routes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.gizlisehir.app.core.AppContainer
import com.gizlisehir.app.core.Categories
import com.gizlisehir.app.core.LatLngValue
import com.gizlisehir.app.core.LocationProvider
import com.gizlisehir.app.core.Tags
import com.gizlisehir.app.core.formatDistance
import com.gizlisehir.app.core.formatMinutes
import com.gizlisehir.app.core.userMessage
import com.gizlisehir.app.data.model.RoutePlan
import com.gizlisehir.app.data.model.RouteRequest
import com.gizlisehir.app.data.model.SelectedRegion
import com.gizlisehir.app.data.repository.GeoRepository
import com.gizlisehir.app.data.repository.RecommendationRepository
import com.gizlisehir.app.ui.components.EmptyState
import com.gizlisehir.app.ui.components.appViewModel
import com.gizlisehir.app.ui.components.rememberLocationRequest
import com.gizlisehir.app.ui.map.CameraTarget
import com.gizlisehir.app.ui.map.PlacesMap
import com.gizlisehir.app.ui.map.RouteLine
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class RouteState(
    val region: SelectedRegion? = null,
    val stopCount: Int = 10,
    val fromMyLocation: Boolean = false,
    val tags: Set<String> = emptySet(),
    val categories: Set<String> = emptySet(),
    val busy: Boolean = false,
    val plan: RoutePlan? = null,
    // Rotanın gerçekten hesaplandığı yer (seçili bölgeden farklı olabilir)
    val planLabel: String? = null,
    val start: LatLngValue? = null,
    val camera: CameraTarget? = null,
)

class RouteViewModel(
    private val repo: RecommendationRepository,
    private val geo: GeoRepository,
    private val location: LocationProvider,
) : ViewModel() {
    // Konum izni varsa rota kişinin bulunduğu yerden başlar
    private val _state = MutableStateFlow(RouteState(fromMyLocation = location.hasPermission()))
    val state = _state.asStateFlow()
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 2)
    val messages = _messages.asSharedFlow()

    init {
        viewModelScope.launch {
            geo.selectedRegion.filterNotNull().collect { r ->
                _state.update { it.copy(region = r, plan = null, camera = CameraTarget(r.minLat, r.minLng, r.maxLat, r.maxLng)) }
            }
        }
    }

    fun setStopCount(n: Int) = _state.update { it.copy(stopCount = n) }
    fun setFromMyLocation(v: Boolean) = _state.update { it.copy(fromMyLocation = v) }
    fun toggleTag(t: String) = _state.update { it.copy(tags = if (t in it.tags) it.tags - t else it.tags + t) }
    fun toggleCategory(c: String) = _state.update { it.copy(categories = if (c in it.categories) it.categories - c else it.categories + c) }
    fun reset() = _state.update { it.copy(plan = null) }

    fun plan() {
        val s = _state.value
        val region = s.region ?: return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            val here = if (s.fromMyLocation) location.current() else null
            // Seçili bölge başka bir il olabilir: mekanlar kişinin gerçekten bulunduğu ilden seçilir
            val found = here?.let { geo.locate(it.lat, it.lng).getOrNull() }?.takeIf { it.inTurkey }
            val province = found?.province
            val district = found?.district
            val start = here.takeIf { province != null }
            if (s.fromMyLocation && start == null) {
                _messages.tryEmit(
                    if (here == null) "Konum alınamadı; bölge merkezinden başlanıyor."
                    else "Konumun Türkiye'de bulunamadı; bölge merkezinden başlanıyor.",
                )
            }
            if (start != null && district != null && district.loadStatus != "loaded") {
                geo.startLoading(district.id)
                _messages.tryEmit("${district.name} mekanları ilk kez hazırlanıyor. Birkaç dakika sonra tekrar dene.")
            }
            val origin = start ?: LatLngValue(region.centerLat, region.centerLng)
            val body = RouteRequest(
                districtId = if (province != null) district?.id else region.districtId,
                provinceId = if (province != null) province.id.takeIf { district == null } else region.provinceId.takeIf { region.districtId == null },
                stopCount = s.stopCount, startLat = origin.lat, startLng = origin.lng,
                tagSlugs = s.tags.toList(), categories = s.categories.toList(),
            )
            repo.planRoute(body)
                .onSuccess { plan ->
                    val pts = listOf(origin) + plan.stops.map { LatLngValue(it.place.lat, it.place.lng) }
                    val camera = CameraTarget(
                        // Küçük pay: duraklar birbirine çok yakın olabilir, harita yeterince yakınlaşsın
                        pts.minOf { it.lat } - 0.0003, pts.minOf { it.lng } - 0.0003,
                        pts.maxOf { it.lat } + 0.0003, pts.maxOf { it.lng } + 0.0003,
                    )
                    val label = if (province != null) "Konumun: " + SelectedRegion.of(province, district).label else region.label
                    _state.update { it.copy(busy = false, plan = plan, planLabel = label, start = origin, camera = camera) }
                }
                .onFailure { e ->
                    _state.update { it.copy(busy = false) }
                    _messages.tryEmit(e.userMessage)
                }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RouteScreen(container: AppContainer, contentPadding: PaddingValues, onOpenPlace: (Int) -> Unit) {
    val vm = appViewModel { RouteViewModel(container.recommendationRepository, container.geoRepository, container.locationProvider) }
    val s by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    val askLocation = rememberLocationRequest(
        container.locationProvider,
        onGranted = { vm.setFromMyLocation(true) },
        onDenied = { msg -> vm.setFromMyLocation(false); scope.launch { snackbar.showSnackbar(msg) } },
    )

    Box(Modifier.fillMaxSize().padding(bottom = contentPadding.calculateBottomPadding())) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text("Akıllı Rota", style = MaterialTheme.typography.headlineMedium)
                Text((if (s.plan != null) s.planLabel else null) ?: s.region?.label ?: "", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val route = s.plan?.let { p ->
                RouteLine(
                    points = listOfNotNull(s.start) + p.stops.map { LatLngValue(it.place.lat, it.place.lng) },
                    stops = p.stops.map { it.order to LatLngValue(it.place.lat, it.place.lng) },
                )
            }
            PlacesMap(
                // Rota varken harita ve durak listesi ekranı yaklaşık yarı yarıya paylaşır
                modifier = Modifier.fillMaxWidth().then(if (s.plan == null) Modifier.height(200.dp) else Modifier.weight(1.1f)),
                cameraTarget = s.camera,
                userLocation = s.start,
                route = route,
                onPlaceClick = onOpenPlace,
            )
            val scroll = rememberScrollState()
            // Yeni rota gelince liste 1. duraktan başlasın (formdaki kaydırma konumu taşınmasın)
            LaunchedEffect(s.plan) { scroll.scrollTo(0) }
            Column(Modifier.weight(1f).verticalScroll(scroll).padding(20.dp)) {
                val plan = s.plan
                if (plan == null) {
                    Text("Kaç durak? ${s.stopCount}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Başlangıca yakın (en fazla 3 km) yerler seçilir; seçtiğin ilgi alanlarına uyanlar öne çıkar.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(
                        value = s.stopCount.toFloat(), onValueChange = { vm.setStopCount(it.roundToInt()) },
                        valueRange = 3f..10f, steps = 6,
                    )
                    Text("Başlangıç", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        SegmentedButton(
                            selected = !s.fromMyLocation, onClick = { vm.setFromMyLocation(false) },
                            shape = SegmentedButtonDefaults.itemShape(0, 2),
                        ) { Text("Bölge merkezi") }
                        SegmentedButton(
                            selected = s.fromMyLocation, onClick = askLocation,
                            shape = SegmentedButtonDefaults.itemShape(1, 2),
                        ) { Text("Konumum") }
                    }
                    Text("İlgi alanı (isteğe bağlı)", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Tags.names.forEach { (slug, name) ->
                            FilterChip(selected = slug in s.tags, onClick = { vm.toggleTag(slug) }, label = { Text(name) })
                        }
                    }
                    Text("Mekan türü (isteğe bağlı)", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Categories.all.forEach { c ->
                            FilterChip(selected = c in s.categories, onClick = { vm.toggleCategory(c) }, label = { Text(Categories.name(c)) })
                        }
                    }
                    Button(
                        onClick = vm::plan, enabled = !s.busy && s.region != null,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(top = 16.dp),
                    ) {
                        if (s.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("Rota oluştur")
                    }
                } else {
                    if (plan.stops.isEmpty()) {
                        EmptyState("Rota oluşturulamadı", plan.note, modifier = Modifier.heightIn(max = 300.dp))
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.AutoMirrored.Outlined.DirectionsWalk, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "${plan.stops.size} durak · ${formatMinutes(plan.totalMin)} · ${formatDistance(plan.totalWalkM)} yürüyüş",
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Text(
                            "Mavi nokta başlangıç; numaralar yürüme sırası.",
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp),
                        )
                        Text(plan.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
                        plan.stops.forEach { stop ->
                            Row(
                                Modifier.fillMaxWidth().clickable { onOpenPlace(stop.place.id) }.padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(32.dp)) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text("${stop.order}", color = MaterialTheme.colorScheme.onSecondary, textAlign = TextAlign.Center)
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(stop.place.name, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${Categories.name(stop.place.category)} · ${formatDistance(stop.walkM)} yürü (${formatMinutes(stop.walkMin)}) · ${stop.visitMin} dk kal",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    matchLine(stop.matchedTags, stop.missingTags, stop.inferredTags)?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                    OutlinedButton(onClick = vm::reset, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 12.dp)) {
                        Text("Yeni rota")
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

/** "Kitap ve okuma ✓ · Manzaralı: bilgi yok" — hangi ilgi alanının bu mekanda doğrulandığını açıkça gösterir. */
internal fun matchLine(matched: List<String>, missing: List<String>, inferred: List<String> = emptyList()): String? {
    val parts = matched.map { if (it in inferred) "${Tags.name(it)} ✓ (tahmini)" else "${Tags.name(it)} ✓" } +
        missing.map { "${Tags.name(it)}: bilgi yok" }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}
