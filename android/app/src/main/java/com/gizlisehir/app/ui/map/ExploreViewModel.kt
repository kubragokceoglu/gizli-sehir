package com.gizlisehir.app.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gizlisehir.app.core.LatLngValue
import com.gizlisehir.app.core.LocationProvider
import com.gizlisehir.app.core.userMessage
import com.gizlisehir.app.data.model.PlaceSummary
import com.gizlisehir.app.data.model.Province
import com.gizlisehir.app.data.model.SelectedRegion
import com.gizlisehir.app.data.repository.GeoRepository
import com.gizlisehir.app.data.repository.PlaceFilter
import com.gizlisehir.app.data.repository.PlaceRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Liste/harita içerik durumu. */
sealed interface PlacesContent {
    data object Loading : PlacesContent
    /** İlçe ilk kez seçildi; backend Overpass'tan mekanları çekiyor. */
    data class Preparing(val districtName: String) : PlacesContent
    data class Failed(val message: String, val districtLoadFailed: Boolean) : PlacesContent
    data class Ready(val items: List<PlaceSummary>, val total: Int, val truncated: Boolean, val fromCache: Boolean) : PlacesContent
}

data class ExploreState(
    val region: SelectedRegion? = null,
    val provinces: List<Province> = emptyList(),
    val content: PlacesContent = PlacesContent.Loading,
    val filter: PlaceFilter = PlaceFilter(),
    val userLocation: LatLngValue? = null,
    val cameraTarget: CameraTarget? = null,
    val locating: Boolean = false,
)

class ExploreViewModel(
    private val geo: GeoRepository,
    private val places: PlaceRepository,
    private val location: LocationProvider,
) : ViewModel() {

    private val _state = MutableStateFlow(ExploreState())
    val state = _state.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            geo.provinces().onSuccess { list -> _state.update { it.copy(provinces = list) } }
        }
        viewModelScope.launch {
            if (geo.ensureRegion() == null) {
                _state.update { it.copy(content = PlacesContent.Failed("Sunucuya ulaşılamadı. Backend çalışıyor mu?", false)) }
            }
        }
        viewModelScope.launch {
            geo.selectedRegion.filterNotNull().distinctUntilChanged().collect { region ->
                _state.update { it.copy(region = region, cameraTarget = region.toCamera()) }
                reload()
            }
        }
    }

    fun selectRegion(region: SelectedRegion) {
        viewModelScope.launch { geo.select(region) }
    }

    fun onProvinceClicked(provinceId: Int) {
        val p = _state.value.provinces.firstOrNull { it.id == provinceId } ?: return
        selectRegion(SelectedRegion.of(p, null))
    }

    fun setQuery(q: String) {
        _state.update { it.copy(filter = it.filter.copy(query = q)) }
        // Yazarken her harfte istek atmamak için kısa bekleme
        reload(debounceMs = 400)
    }

    fun applyFilter(filter: PlaceFilter) {
        _state.update { it.copy(filter = filter.copy(query = it.filter.query)) }
        reload()
    }

    fun retry() {
        val region = _state.value.region ?: run {
            viewModelScope.launch { geo.ensureRegion() }
            return
        }
        val content = _state.value.content
        if (content is PlacesContent.Failed && content.districtLoadFailed && region.districtId != null) {
            viewModelScope.launch {
                geo.startLoading(region.districtId)
                reload()
            }
        } else {
            reload()
        }
    }

    fun recenter() {
        _state.value.region?.let { r -> _state.update { it.copy(cameraTarget = r.toCamera()) } }
    }

    fun showWholeTurkey() = _state.update { it.copy(cameraTarget = null) }

    /** "Konumumu kullan": il ve ilçeyi konumdan seçer. Türkiye dışındaysa Ankara gösterilir. */
    fun useMyLocation() {
        geo.takeAutoLocate() // bölge zaten konumdan seçiliyor; açılış seçimi sonradan tekrarlanmasın
        _state.update { it.copy(locating = true) }
        viewModelScope.launch {
            val here = location.current()
            if (here == null) {
                _state.update { it.copy(locating = false) }
                _messages.tryEmit("Konum alınamadı. Konum servisinin açık olduğundan emin ol.")
                return@launch
            }
            _state.update { it.copy(userLocation = here) }
            geo.locate(here.lat, here.lng)
                .onSuccess { res ->
                    val p = res.province
                    if (p != null) geo.select(SelectedRegion.of(p, res.district))
                    res.message?.let { _messages.tryEmit(it) }
                }
                .onFailure { _messages.tryEmit(it.userMessage) }
            _state.update { it.copy(locating = false) }
            reload()
        }
    }

    /**
     * Ekran açılınca: izin varsa konumu günceller ve uygulama açılışında bir kez il/ilçeyi konumdan seçer.
     * İzin hiç sorulmadıysa [askPermission] çağrılır.
     */
    fun onOpened(askPermission: () -> Unit) {
        viewModelScope.launch {
            if (!location.hasPermission()) {
                if (geo.takeLocationPrompt()) askPermission()
                return@launch
            }
            val selectRegion = geo.takeAutoLocate()
            val before = geo.selectedRegion.first()
            val here = location.current() ?: return@launch
            _state.update { it.copy(userLocation = here) }
            if (selectRegion) {
                val res = geo.locate(here.lat, here.lng).getOrNull()
                val province = res?.province
                // Türkiye dışındaysa ya da kullanıcı bu sırada elle seçim yaptıysa bölge değişmez
                val now = geo.selectedRegion.first()
                val untouched = before == null || (now?.provinceId == before.provinceId && now?.districtId == before.districtId)
                if (res != null && province != null && res.inTurkey && untouched) {
                    geo.select(SelectedRegion.of(province, res.district))
                }
            }
            reload() // uzaklıklar yeni konuma göre hesaplansın
        }
    }

    private fun reload(debounceMs: Long = 0) {
        val region = _state.value.region ?: return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            if (debounceMs > 0) delay(debounceMs)
            if (_state.value.content !is PlacesContent.Ready) _state.update { it.copy(content = PlacesContent.Loading) }
            // İlçe henüz hazırlanmadıysa backend'den yüklemesini iste ve hazır olana kadar bekle
            val districtId = region.districtId
            if (districtId != null) {
                var district = geo.district(districtId).getOrNull()
                if (district != null && district.loadStatus != "loaded") {
                    if (!waitForDistrict(districtId, region.districtName ?: "", district.loadStatus)) return@launch
                    district = geo.district(districtId).getOrNull()
                }
                // Sunucu, ilçe yüklenince merkezi mekanların medyanına taşır; kayıtlı bölgeyi güncelle
                if (district != null && (district.lat != region.centerLat || district.lng != region.centerLng)) {
                    geo.select(region.copy(centerLat = district.lat, centerLng = district.lng))
                }
            }
            val here = _state.value.userLocation
            places.places(region, _state.value.filter, here?.lat, here?.lng)
                .onSuccess { cached ->
                    val page = cached.data
                    _state.update {
                        it.copy(content = PlacesContent.Ready(page.items, page.total, page.truncated, cached.fromCache))
                    }
                }
                .onFailure { e -> _state.update { it.copy(content = PlacesContent.Failed(e.userMessage, false)) } }
        }
    }

    /** true: ilçe hazır; false: başarısız (durum Failed yapıldı). */
    private suspend fun waitForDistrict(id: Int, name: String, initialStatus: String): Boolean {
        _state.update { it.copy(content = PlacesContent.Preparing(name)) }
        if (initialStatus != "loading") geo.startLoading(id)
        repeat(90) { // en fazla ~3 dakika
            delay(2000)
            val status = geo.district(id).getOrNull()?.loadStatus
            when (status) {
                "loaded" -> return true
                "failed" -> {
                    _state.update {
                        it.copy(content = PlacesContent.Failed("Bu ilçenin mekanları hazırlanamadı. Harita servisi şu an yanıt vermiyor olabilir.", true))
                    }
                    return false
                }
            }
        }
        _state.update { it.copy(content = PlacesContent.Failed("Hazırlık çok uzun sürdü.", true)) }
        return false
    }

    private fun SelectedRegion.toCamera() = CameraTarget(minLat, minLng, maxLat, maxLng)
}
