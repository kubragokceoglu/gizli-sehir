package com.gizlisehir.app.ui.places

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.RateReview
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.gizlisehir.app.core.AppContainer
import com.gizlisehir.app.core.Directions
import com.gizlisehir.app.core.ImageUtils
import com.gizlisehir.app.core.Tags
import com.gizlisehir.app.core.WebLinks
import com.gizlisehir.app.core.formatOpeningHours
import com.gizlisehir.app.core.formatRating
import com.gizlisehir.app.data.model.PlaceDetail
import com.gizlisehir.app.data.model.Review
import com.gizlisehir.app.ui.components.BadgePill
import com.gizlisehir.app.ui.components.CategoryBadge
import com.gizlisehir.app.ui.components.ErrorState
import com.gizlisehir.app.ui.components.LoadingState
import com.gizlisehir.app.ui.components.Pill
import com.gizlisehir.app.ui.components.RatingInline
import com.gizlisehir.app.ui.components.ScoreBar
import com.gizlisehir.app.ui.components.SecondaryAction
import com.gizlisehir.app.ui.components.SectionTitle
import com.gizlisehir.app.ui.components.UiState
import com.gizlisehir.app.ui.components.appViewModel
import com.gizlisehir.app.ui.components.rememberLocationRequest
import kotlinx.coroutines.launch
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaceDetailScreen(container: AppContainer, placeId: Int, onBack: () -> Unit) {
    val vm = appViewModel(key = "place-$placeId") {
        PlaceDetailViewModel(placeId, container.placeRepository, container.locationProvider, container.session)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var reviewDialog by remember { mutableStateOf<Review?>(null) }
    var showReviewDialog by remember { mutableStateOf(false) }
    var photoMenu by remember { mutableStateOf(false) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.uploadPhoto(context, uri)
    }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = pendingCameraUri
        if (ok && uri != null) vm.uploadPhoto(context, uri)
    }
    fun launchCamera() {
        val uri = ImageUtils.newCameraUri(context)
        pendingCameraUri = uri
        takePhoto.launch(uri)
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else scope.launch { snackbar.showSnackbar("Kamera izni verilmedi. Galeriden fotoğraf seçebilirsin.") }
    }
    val openLink: (String) -> Unit = { url ->
        if (!WebLinks.open(context, url)) scope.launch { snackbar.showSnackbar("Bağlantıyı açacak uygulama bulunamadı.") }
    }
    val requestCheckIn = rememberLocationRequest(
        container.locationProvider, onGranted = vm::checkIn,
        onDenied = { msg -> scope.launch { snackbar.showSnackbar(msg) } },
    )

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text((state as? UiState.Ready)?.data?.name ?: "Mekan", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Geri") } },
                actions = {
                    val d = (state as? UiState.Ready)?.data
                    if (d != null && d.status == "approved") {
                        IconButton(onClick = vm::toggleFavorite) {
                            Icon(
                                if (d.isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                contentDescription = if (d.isFavorite) "Favorilerden çıkar" else "Favorilere ekle",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        when (val s = state) {
            UiState.Loading -> LoadingState(modifier = Modifier.padding(padding))
            is UiState.Error -> ErrorState(s.message, onRetry = vm::load, modifier = Modifier.padding(padding))
            is UiState.Ready -> {
                val d = s.data
                LazyColumn(
                    Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
                ) {
                    if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    item { Header(d, container, openLink) }
                    item {
                        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { if (!Directions.open(context, d.lat, d.lng, d.name)) scope.launch { snackbar.showSnackbar("Harita uygulaması veya tarayıcı bulunamadı.") } },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.DirectionsWalk, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Yol tarifi")
                            }
                            if (d.status == "approved") {
                                SecondaryAction(
                                    if (d.visitedByMe) "Tekrar check-in" else "Check-in", onClick = requestCheckIn,
                                    icon = Icons.Outlined.CheckCircle, modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    item {
                        SecondaryAction(
                            "Google Haritalar'da gör",
                            onClick = { openLink(WebLinks.googleMapsUrl(d.name, d.districtName, d.provinceName)) },
                            icon = Icons.Outlined.Map, modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    item { InfoSection(d, openLink) }
                    item { RatingsSection(d) }
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SectionTitle("Fotoğraflar", Modifier.weight(1f))
                            Box {
                                TextButton(onClick = { photoMenu = true }) {
                                    Icon(Icons.Outlined.AddAPhoto, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Ekle")
                                }
                                DropdownMenu(expanded = photoMenu, onDismissRequest = { photoMenu = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Galeriden seç") },
                                        leadingIcon = { Icon(Icons.Outlined.PhotoLibrary, contentDescription = null) },
                                        onClick = {
                                            photoMenu = false
                                            pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Fotoğraf çek") },
                                        leadingIcon = { Icon(Icons.Outlined.PhotoCamera, contentDescription = null) },
                                        onClick = {
                                            photoMenu = false
                                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                                launchCamera()
                                            } else {
                                                cameraPermission.launch(Manifest.permission.CAMERA)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                        if (d.photos.isEmpty()) {
                            Text("Henüz fotoğraf yok. İlk fotoğrafı sen ekle!", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(d.photos, key = { it.id }) { photo ->
                                    Box {
                                        AsyncImage(
                                            model = container.absoluteUrl(photo.url), contentDescription = "Mekan fotoğrafı",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.size(width = 200.dp, height = 140.dp).clip(RoundedCornerShape(12.dp)),
                                        )
                                        if (photo.isMine) {
                                            IconButton(onClick = { vm.deletePhoto(photo.id) }, modifier = Modifier.align(Alignment.TopEnd)) {
                                                Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surface) {
                                                    Icon(Icons.Outlined.Delete, contentDescription = "Fotoğrafımı sil", modifier = Modifier.padding(4.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Text(
                            "JPEG, PNG veya WEBP · en fazla 5 MB · konum bilgisi silinerek yüklenir",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SectionTitle("Yorumlar (${d.reviews.size})", Modifier.weight(1f))
                            if (d.status == "approved") {
                                TextButton(onClick = {
                                    reviewDialog = d.reviews.firstOrNull { it.id == d.myReviewId }
                                    showReviewDialog = true
                                }) {
                                    Icon(if (d.myReviewId == null) Icons.Outlined.RateReview else Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (d.myReviewId == null) "Yorum yaz" else "Yorumumu düzenle")
                                }
                            }
                        }
                    }
                    if (d.reviews.isEmpty()) {
                        item {
                            Text(
                                "Henüz yorum yok. Bu mekan keşfedilmeyi bekliyor!",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    items(d.reviews, key = { it.id }) { r ->
                        ReviewItem(
                            r, isMine = r.id == d.myReviewId,
                            onEdit = { reviewDialog = r; showReviewDialog = true },
                            onDelete = { vm.deleteReview(r.id) },
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    if (showReviewDialog) {
        ReviewDialog(
            initial = reviewDialog,
            onDismiss = { showReviewDialog = false },
            onSave = { vm.saveReview(it); showReviewDialog = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(d: PlaceDetail, container: AppContainer, onOpenLink: (String) -> Unit) {
    Column {
        // Önce kullanıcı fotoğrafı; yoksa Wikimedia Commons fotoğrafı (yazar ve lisansıyla)
        val userPhoto = d.photos.firstOrNull()?.url
        val cover = userPhoto ?: d.wiki?.imageUrl
        if (cover != null) {
            AsyncImage(
                model = container.absoluteUrl(cover), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(16.dp)),
            )
            if (userPhoto == null && d.wiki != null) {
                SourceLink(d.wiki.imageCredit, d.wiki.imagePageUrl, onOpenLink)
            }
            Spacer(Modifier.height(12.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryBadge(d.category, 52)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(d.name, style = MaterialTheme.typography.headlineSmall)
                Text(
                    listOfNotNull(d.categoryName, d.districtName, d.provinceName).joinToString(" · "),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (d.status == "pending") Pill("Onay bekliyor", MaterialTheme.colorScheme.tertiaryContainer)
            if (d.status == "rejected") Pill("Reddedildi", MaterialTheme.colorScheme.errorContainer)
            BadgePill(d.badge)
            if (d.visitedByMe) Pill("✓ Ziyaret ettin")
            d.tags.forEach { Pill(if (it.slug in d.inferredTags) "${it.name} (tahmini)" else it.name) }
            d.derivedTags.forEach { Pill("${Tags.name(it)} (yorumlara göre)") }
        }
    }
}

@Composable
private fun InfoSection(d: PlaceDetail, onOpenLink: (String) -> Unit) {
    SectionTitle("Bilgiler")
    InfoRow("Adres", d.address)
    InfoRow("Çalışma saatleri", formatOpeningHours(d.openingHours))
    InfoRow("Web sitesi", d.website)
    val wiki = d.wiki
    if (d.description != null || wiki?.summary == null) InfoRow("Açıklama", d.description)
    InfoRow("Kaynak", if (d.source == "osm") "OpenStreetMap" else "Kullanıcı önerisi")
    if (wiki?.summary != null) {
        SectionTitle("Hakkında")
        Text(wiki.summary, style = MaterialTheme.typography.bodyMedium)
        SourceLink(listOfNotNull("Kaynak: Vikipedi", wiki.summaryLicense).joinToString(" · "), wiki.summaryUrl, onOpenLink)
    }
}

/** Kaynak/lisans satırı; adres varsa dokununca açılır. */
@Composable
private fun SourceLink(text: String, url: String?, onOpenLink: (String) -> Unit) {
    Text(
        text, style = MaterialTheme.typography.bodySmall,
        color = if (url != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.then(if (url != null) Modifier.clickable { onOpenLink(url) } else Modifier).padding(vertical = 6.dp),
    )
}

@Composable
private fun InfoRow(label: String, value: String?) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(130.dp))
        Text(
            value ?: "Bilgi yok", style = MaterialTheme.typography.bodyMedium,
            color = if (value == null) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun RatingsSection(d: PlaceDetail) {
    SectionTitle("Puanlar")
    val r = d.ratings
    if (r.count == 0) {
        Text("Henüz puan yok.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(formatRating(r.average), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(8.dp))
        Text("/ 5 · ${r.count} yorum", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    ScoreBar("Ortam", r.ambiance)
    ScoreBar("Fiyat", r.price)
    ScoreBar("Sessizlik", r.quietness)
    ScoreBar("Hizmet", r.service)
    d.hiddenScore?.let {
        Text(
            "Gizli mekan skoru: ${(it * 100).toInt()} / 100 (bu ilçedeki mekanlara göre)",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewItem(r: Review, isMine: Boolean, onEdit: () -> Unit, onDelete: () -> Unit) {
    var confirmDelete by remember { mutableStateOf(false) }
    Column(Modifier.padding(vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(r.userName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            RatingInline(r.average, 1)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 4.dp)) {
            if (r.visited) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Verified, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(16.dp))
                    Text(" Ziyaret etti", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                }
            }
            if (r.isDemo) Pill("Demo verisi", MaterialTheme.colorScheme.surfaceVariant)
            Text(formatDate(r.createdAt), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            "Ortam ${r.ambiance} · Fiyat ${r.price} · Sessizlik ${r.quietness} · Hizmet ${r.service}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        r.comment?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp)) }
        if (isMine) {
            Row {
                TextButton(onClick = onEdit) { Text("Düzenle") }
                TextButton(onClick = { confirmDelete = true }) { Text("Sil", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Yorum silinsin mi?") },
            text = { Text("Bu işlem geri alınamaz.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Sil") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Vazgeç") } },
        )
    }
}

private fun formatDate(iso: String): String = try {
    OffsetDateTime.parse(iso).format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("tr")))
} catch (e: Exception) {
    iso.take(10)
}
