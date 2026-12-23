package com.gizlisehir.app.ui.map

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddLocationAlt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gizlisehir.app.core.AppContainer
import com.gizlisehir.app.core.Categories
import com.gizlisehir.app.core.Tags
import com.gizlisehir.app.data.repository.PlaceFilter
import com.gizlisehir.app.ui.components.EmptyState
import com.gizlisehir.app.ui.components.ErrorState
import com.gizlisehir.app.ui.components.OfflineBanner
import com.gizlisehir.app.ui.components.PlaceCard
import com.gizlisehir.app.ui.components.appViewModel
import com.gizlisehir.app.ui.components.rememberLocationRequest
import com.gizlisehir.app.ui.location.RegionPickerSheet
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExploreScreen(
    container: AppContainer,
    contentPadding: PaddingValues,
    retainedMap: RetainedMap,
    onOpenPlace: (Int) -> Unit,
    onSuggestPlace: () -> Unit,
) {
    val vm = appViewModel { ExploreViewModel(container.geoRepository, container.placeRepository, container.locationProvider) }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showRegionPicker by remember { mutableStateOf(false) }
    var showFilters by remember { mutableStateOf(false) }
    val scaffoldState = rememberBottomSheetScaffoldState()

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    val requestLocation = rememberLocationRequest(
        container.locationProvider,
        onGranted = vm::useMyLocation,
        onDenied = { msg -> scope.launch { snackbar.showSnackbar(msg) } },
    )
    LaunchedEffect(Unit) { vm.onOpened(askPermission = requestLocation) }

    val items = (state.content as? PlacesContent.Ready)?.items.orEmpty()

    val peekHeight = 132.dp + contentPadding.calculateBottomPadding()
    BottomSheetScaffold(
        scaffoldState = scaffoldState,
        sheetPeekHeight = peekHeight,
        snackbarHost = { SnackbarHost(snackbar) },
        sheetContent = {
            SheetContent(
                state = state,
                bottomPadding = contentPadding.calculateBottomPadding(),
                onOpenPlace = onOpenPlace,
                onRetry = vm::retry,
                imageUrl = { container.absoluteUrl(it) },
            )
        },
    ) { inner ->
        Box(Modifier.fillMaxSize().padding(bottom = inner.calculateBottomPadding() - contentPadding.calculateBottomPadding())) {
            PlacesMap(
                modifier = Modifier.fillMaxSize(),
                places = items,
                provinces = state.provinces,
                cameraTarget = state.cameraTarget,
                userLocation = state.userLocation,
                onPlaceClick = onOpenPlace,
                onProvinceClick = vm::onProvinceClicked,
                bottomInset = 132.dp,
                topInset = 150.dp,
                retained = retainedMap,
            )
            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp)) {
                // Bölge seçici: "Ankara / Çankaya"
                Surface(
                    onClick = { showRegionPicker = true },
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.primary,
                    shadowElevation = 4.dp,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            state.region?.label ?: "Bölge seç",
                            color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Icon(Icons.Outlined.ExpandMore, contentDescription = "Bölge değiştir", tint = MaterialTheme.colorScheme.onPrimary)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Surface(shape = RoundedCornerShape(16.dp), shadowElevation = 4.dp, color = MaterialTheme.colorScheme.surface) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextField(
                            value = state.filter.query, onValueChange = vm::setQuery, singleLine = true,
                            placeholder = { Text("Bu bölgede mekan ara") },
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                            trailingIcon = if (state.filter.query.isNotEmpty()) {
                                { IconButton(onClick = { vm.setQuery("") }) { Icon(Icons.Outlined.Close, contentDescription = "Aramayı temizle") } }
                            } else {
                                null
                            },
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { showFilters = true }, modifier = Modifier.size(48.dp)) {
                            BadgedBox(badge = { if (state.filter.activeCount > 0) Badge { Text("${state.filter.activeCount}") } }) {
                                Icon(Icons.Outlined.Tune, contentDescription = "Filtreler")
                            }
                        }
                    }
                }
            }
            Column(
                Modifier.align(Alignment.CenterEnd).padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SmallFloatingActionButton(onClick = requestLocation, containerColor = MaterialTheme.colorScheme.surface) {
                    if (state.locating) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Outlined.MyLocation, contentDescription = "Konumumu kullan")
                    }
                }
                SmallFloatingActionButton(onClick = vm::showWholeTurkey, containerColor = MaterialTheme.colorScheme.surface) {
                    Icon(Icons.Outlined.Public, contentDescription = "Tüm Türkiye")
                }
                SmallFloatingActionButton(onClick = onSuggestPlace, containerColor = MaterialTheme.colorScheme.primaryContainer) {
                    Icon(Icons.Outlined.AddLocationAlt, contentDescription = "Mekan öner")
                }
            }
        }
    }

    if (showRegionPicker) {
        RegionPickerSheet(container, onDismiss = { showRegionPicker = false }, onSelected = vm::selectRegion)
    }
    if (showFilters) {
        FilterSheet(
            initial = state.filter, hasLocation = state.userLocation != null,
            onDismiss = { showFilters = false },
            onApply = { vm.applyFilter(it); showFilters = false },
        )
    }
}

@Composable
private fun SheetContent(
    state: ExploreState,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onOpenPlace: (Int) -> Unit,
    onRetry: () -> Unit,
    imageUrl: (String?) -> String?,
) {
    Column(Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 640.dp)) {
        val header = when (val c = state.content) {
            is PlacesContent.Ready -> if (c.truncated) "${c.items.size} / ${c.total} mekan gösteriliyor" else "${c.total} mekan"
            is PlacesContent.Preparing -> "Hazırlanıyor"
            is PlacesContent.Failed -> "Bir sorun oluştu"
            PlacesContent.Loading -> "Yükleniyor…"
        }
        Text(header, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        Text(
            state.region?.label ?: "", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp),
        )
        Spacer(Modifier.height(8.dp))
        when (val c = state.content) {
            PlacesContent.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(20.dp))
            is PlacesContent.Preparing -> Column(Modifier.padding(20.dp)) {
                Text("Bu ilçenin mekanları ilk kez hazırlanıyor", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "${c.districtName} için OpenStreetMap verisi indiriliyor. Bir sonraki seferde anında açılacak.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            is PlacesContent.Failed -> ErrorState(c.message, onRetry = onRetry, modifier = Modifier.heightIn(max = 320.dp))
            is PlacesContent.Ready -> {
                if (c.fromCache) OfflineBanner()
                if (c.items.isEmpty()) {
                    EmptyState(
                        "Mekan bulunamadı",
                        if (state.filter.activeCount > 0 || state.filter.query.isNotBlank()) {
                            "Filtreleri veya aramayı değiştirmeyi dene."
                        } else {
                            "Bu bölgede OpenStreetMap'te kayıtlı kafe veya kültürel nokta yok. Bildiğin bir yeri önerebilirsin."
                        },
                        modifier = Modifier.heightIn(max = 320.dp),
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPadding + 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(c.items, key = { it.id }) { p ->
                            PlaceCard(p, onClick = { onOpenPlace(p.id) }, imageUrl = imageUrl(p.photoUrl))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(initial: PlaceFilter, hasLocation: Boolean, onDismiss: () -> Unit, onApply: (PlaceFilter) -> Unit) {
    var f by remember { mutableStateOf(initial) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Text("Filtreler", style = MaterialTheme.typography.titleLarge)
            FilterGroup("Kategori") {
                Categories.all.forEach { c ->
                    FilterChip(
                        selected = c in f.categories,
                        onClick = { f = f.copy(categories = if (c in f.categories) f.categories - c else f.categories + c) },
                        label = { Text("${Categories.emoji(c)} ${Categories.name(c)}") },
                    )
                }
            }
            FilterGroup("Etiket") {
                Tags.names.forEach { (slug, name) ->
                    FilterChip(
                        selected = slug in f.tags,
                        onClick = { f = f.copy(tags = if (slug in f.tags) f.tags - slug else f.tags + slug) },
                        label = { Text(name) },
                    )
                }
            }
            FilterGroup("En düşük puan") {
                listOf(null to "Hepsi", 3.0 to "3+", 4.0 to "4+", 4.5 to "4,5+").forEach { (v, label) ->
                    FilterChip(selected = f.minRating == v, onClick = { f = f.copy(minRating = v) }, label = { Text(label) })
                }
            }
            FilterGroup("Fiyat") {
                listOf(null to "Hepsi", 3.5 to "Uygun fiyatlı", 4.5 to "Çok uygun").forEach { (v, label) ->
                    FilterChip(selected = f.minPriceScore == v, onClick = { f = f.copy(minPriceScore = v) }, label = { Text(label) })
                }
            }
            FilterGroup("Mesafe" + if (!hasLocation) " (önce konumunu kullan)" else "") {
                listOf(null to "Hepsi", 500.0 to "500 m", 1000.0 to "1 km", 3000.0 to "3 km").forEach { (v, label) ->
                    FilterChip(
                        selected = f.maxDistanceM == v, enabled = hasLocation || v == null,
                        onClick = { f = f.copy(maxDistanceM = v) }, label = { Text(label) },
                    )
                }
            }
            FilterGroup("Sıralama") {
                listOf("name" to "Ada göre", "distance" to "Yakınlık", "rating" to "Puan", "hidden" to "Gizli skor").forEach { (v, label) ->
                    FilterChip(
                        selected = f.sort == v, enabled = v != "distance" || hasLocation,
                        onClick = { f = f.copy(sort = v) }, label = { Text(label) },
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { f = PlaceFilter(query = initial.query) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text("Temizle")
                }
                Button(onClick = { onApply(f) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Uygula") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterGroup(title: String, content: @Composable () -> Unit) {
    Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    Spacer(Modifier.width(1.dp))
}
