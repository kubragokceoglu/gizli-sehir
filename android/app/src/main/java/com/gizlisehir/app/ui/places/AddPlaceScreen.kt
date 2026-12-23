package com.gizlisehir.app.ui.places

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.gizlisehir.app.core.Categories
import com.gizlisehir.app.core.ImageUtils
import com.gizlisehir.app.core.LatLngValue
import com.gizlisehir.app.core.Tags
import com.gizlisehir.app.core.AppContainer
import com.gizlisehir.app.core.userMessage
import com.gizlisehir.app.data.model.PlaceCreate
import com.gizlisehir.app.data.model.SimilarPlace
import com.gizlisehir.app.data.repository.GeoRepository
import com.gizlisehir.app.data.repository.PlaceRepository
import com.gizlisehir.app.ui.components.appViewModel
import com.gizlisehir.app.ui.map.CameraTarget
import com.gizlisehir.app.ui.map.PlacesMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AddPlaceState(
    val camera: CameraTarget? = null,
    val center: LatLngValue? = null,
    val busy: Boolean = false,
    val error: String? = null,
    val similar: List<SimilarPlace> = emptyList(),
    val done: Boolean = false,
)

class AddPlaceViewModel(private val places: PlaceRepository, geo: GeoRepository) : ViewModel() {
    private val _state = MutableStateFlow(AddPlaceState())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            geo.selectedRegion.first()?.let { r ->
                // İlçenin ortasına yakın başla
                val dLat = (r.maxLat - r.minLat) / 6
                val dLng = (r.maxLng - r.minLng) / 6
                _state.update {
                    it.copy(camera = CameraTarget(r.centerLat - dLat, r.centerLng - dLng, r.centerLat + dLat, r.centerLng + dLng))
                }
            }
        }
    }

    fun onCenter(c: LatLngValue) = _state.update { it.copy(center = c) }
    fun dismissSimilar() = _state.update { it.copy(similar = emptyList()) }

    /** Önce yakında benzer isimli mekan var mı bakar; varsa uyarır. */
    fun submit(context: Context, form: PlaceCreate, photo: Uri?, force: Boolean) {
        val center = _state.value.center
        when {
            form.name.trim().length < 2 -> return _state.update { it.copy(error = "Mekan adı en az 2 karakter olmalı.") }
            form.category.isEmpty() -> return _state.update { it.copy(error = "Mekanın türünü seç.") }
            center == null -> return _state.update { it.copy(error = "Haritayı kaydırarak konumu seç.") }
        }
        val body = form.copy(name = form.name.trim(), lat = center!!.lat, lng = center.lng)
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            if (!force) {
                val similar = places.similar(body.name, body.lat, body.lng).getOrNull().orEmpty()
                if (similar.isNotEmpty()) {
                    _state.update { it.copy(busy = false, similar = similar) }
                    return@launch
                }
            }
            places.suggest(body)
                .onSuccess { created ->
                    if (photo != null) {
                        ImageUtils.compressForUpload(context, photo)?.let { places.uploadPhoto(created.id, it) }
                    }
                    _state.update { it.copy(busy = false, done = true, similar = emptyList()) }
                }
                .onFailure { e -> _state.update { it.copy(busy = false, error = e.userMessage, similar = emptyList()) } }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddPlaceScreen(container: AppContainer, onBack: () -> Unit) {
    val vm = appViewModel { AddPlaceViewModel(container.placeRepository, container.geoRepository) }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") } // boş: kullanıcı türü kendisi seçmeli
    var description by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf(setOf<String>()) }
    var photo by remember { mutableStateOf<Uri?>(null) }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { photo = it }
    fun form() = PlaceCreate(name, category, 0.0, 0.0, description.ifBlank { null }, address.ifBlank { null }, tags.toList())

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Mekan öner") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Geri") } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().height(280.dp)) {
                PlacesMap(
                    modifier = Modifier.fillMaxSize(),
                    cameraTarget = state.camera,
                    onCameraIdle = { c, _ -> vm.onCenter(c) },
                )
                // Haritanın ortası seçilen konumdur
                Icon(
                    Icons.Filled.Place, contentDescription = "Seçilen konum", tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.Center).padding(bottom = 36.dp).size(44.dp),
                )
            }
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Haritayı kaydırarak iğneyi mekanın üstüne getir. İlçe konumdan otomatik bulunur; öneri yönetici onayından sonra herkese görünür.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Mekan adı") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Mekan türü (birini seç)", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Kütüphane ve tiyatrolar için \"Kültür merkezi\"ni seç.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Categories.all.forEach { c ->
                        FilterChip(selected = category == c, onClick = { category = c }, label = { Text("${Categories.emoji(c)} ${Categories.name(c)}") })
                    }
                }
                Text("Etiketler", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Tags.names.forEach { (slug, label) ->
                        FilterChip(selected = slug in tags, onClick = { tags = if (slug in tags) tags - slug else tags + slug }, label = { Text(label) })
                    }
                }
                OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Adres (isteğe bağlı)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = description, onValueChange = { if (it.length <= 1000) description = it },
                    label = { Text("Neden özel? (isteğe bağlı)") }, minLines = 3, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    onClick = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(if (photo == null) "Fotoğraf ekle (isteğe bağlı)" else "Fotoğrafı değiştir") }
                photo?.let {
                    AsyncImage(model = it, contentDescription = "Seçilen fotoğraf", modifier = Modifier.size(120.dp).clip(RoundedCornerShape(12.dp)))
                }
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(
                    onClick = { vm.submit(context, form(), photo, force = false) }, enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                ) {
                    if (state.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("Öneriyi gönder")
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (state.similar.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = vm::dismissSimilar,
            title = { Text("Benzer bir mekan var") },
            text = {
                Column {
                    Text("Yakında benzer isimli mekan(lar) bulundu:")
                    state.similar.forEach { Text("• ${it.name} (${it.distanceM.toInt()} m)", modifier = Modifier.padding(top = 4.dp)) }
                    Text("Aynı yer değilse yine de gönderebilirsin.", modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = { TextButton(onClick = { vm.submit(context, form(), photo, force = true) }) { Text("Yine de gönder") } },
            dismissButton = { TextButton(onClick = vm::dismissSimilar) { Text("Vazgeç") } },
        )
    }
    if (state.done) {
        AlertDialog(
            onDismissRequest = onBack,
            title = { Text("Teşekkürler!") },
            text = { Text("Önerin yönetici onayına gönderildi. Durumunu Profil > Önerdiğim mekanlar bölümünden izleyebilirsin.") },
            confirmButton = { TextButton(onClick = onBack) { Text("Tamam") } },
        )
    }
}
