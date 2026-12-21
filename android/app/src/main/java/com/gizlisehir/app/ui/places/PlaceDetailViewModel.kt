package com.gizlisehir.app.ui.places

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gizlisehir.app.core.ImageUtils
import com.gizlisehir.app.core.LocationProvider
import com.gizlisehir.app.core.SessionManager
import com.gizlisehir.app.core.userMessage
import com.gizlisehir.app.data.model.PlaceDetail
import com.gizlisehir.app.data.model.ReviewRequest
import com.gizlisehir.app.data.repository.PlaceRepository
import com.gizlisehir.app.ui.components.UiState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class PlaceDetailViewModel(
    private val placeId: Int,
    private val repo: PlaceRepository,
    private val location: LocationProvider,
    val session: SessionManager,
) : ViewModel() {

    private val _state = MutableStateFlow<UiState<PlaceDetail>>(UiState.Loading)
    val state = _state.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            if (_state.value !is UiState.Ready) _state.value = UiState.Loading
            repo.detail(placeId)
                .onSuccess { _state.value = UiState.Ready(it) }
                .onFailure { _state.value = UiState.Error(it.userMessage) }
        }
    }

    private fun current(): PlaceDetail? = (_state.value as? UiState.Ready)?.data

    private fun action(successMessage: String?, block: suspend () -> Result<*>) {
        viewModelScope.launch {
            _busy.value = true
            block()
                .onSuccess {
                    successMessage?.let { _messages.tryEmit(it) }
                    load()
                }
                .onFailure { _messages.tryEmit(it.userMessage) }
            _busy.value = false
        }
    }

    fun toggleFavorite() {
        val d = current() ?: return
        // İyimser güncelleme: kalp hemen değişsin
        _state.update { UiState.Ready(d.copy(isFavorite = !d.isFavorite)) }
        action(if (d.isFavorite) "Favorilerden çıkarıldı" else "Favorilere eklendi") { repo.setFavorite(d.id, !d.isFavorite) }
    }

    fun saveReview(request: ReviewRequest) {
        val d = current() ?: return
        val mine = d.myReviewId
        action(if (mine == null) "Yorumun eklendi" else "Yorumun güncellendi") {
            if (mine == null) repo.createReview(d.id, request) else repo.updateReview(mine, request)
        }
    }

    fun deleteReview(id: Int) = action("Yorumun silindi") { repo.deleteReview(id) }

    fun deletePhoto(id: Int) = action("Fotoğraf silindi") { repo.deletePhoto(id) }

    /** Check-in: konum yalnızca 150 m kontrolü için gönderilir, kaydedilmez. */
    fun checkIn() {
        val d = current() ?: return
        viewModelScope.launch {
            _busy.value = true
            val here = location.current()
            if (here == null) {
                _messages.tryEmit("Konumun alınamadı. Check-in için konum gerekli.")
            } else {
                repo.checkIn(d.id, here.lat, here.lng)
                    .onSuccess { _messages.tryEmit("Check-in yapıldı! Yorumlarında artık \"Ziyaret etti\" rozeti görünecek.") ; load() }
                    .onFailure { _messages.tryEmit(it.userMessage) }
            }
            _busy.value = false
        }
    }

    fun uploadPhoto(context: Context, uri: Uri) {
        val d = current() ?: return
        viewModelScope.launch {
            _busy.value = true
            val bytes = ImageUtils.compressForUpload(context, uri)
            if (bytes == null) {
                _messages.tryEmit("Fotoğraf okunamadı.")
            } else {
                repo.uploadPhoto(d.id, bytes)
                    .onSuccess { _messages.tryEmit("Fotoğraf yüklendi"); load() }
                    .onFailure { _messages.tryEmit(it.userMessage) }
            }
            _busy.value = false
        }
    }
}
