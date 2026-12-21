package com.gizlisehir.app.ui.location

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gizlisehir.app.core.AppContainer
import com.gizlisehir.app.core.normalizeTr
import com.gizlisehir.app.core.userMessage
import com.gizlisehir.app.data.model.District
import com.gizlisehir.app.data.model.Province
import com.gizlisehir.app.data.model.SelectedRegion
import com.gizlisehir.app.ui.components.ErrorState
import com.gizlisehir.app.ui.components.LoadingState
import kotlinx.coroutines.launch

/**
 * İl ve ilçe seçici. Önce il listesi, sonra ilçe listesi ("Tüm ilçeler" dahil).
 * Arama Türkçe karakterlere duyarsız: "cankaya" = "Çankaya".
 */
@Composable
fun RegionPickerContent(
    container: AppContainer,
    onSelected: (SelectedRegion) -> Unit,
    modifier: Modifier = Modifier,
    allowAllDistricts: Boolean = true,
) {
    val scope = rememberCoroutineScope()
    var provinces by remember { mutableStateOf<List<Province>?>(null) }
    var districts by remember { mutableStateOf<List<District>?>(null) }
    var province by remember { mutableStateOf<Province?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(reload) {
        error = null
        container.geoRepository.provinces().onSuccess { provinces = it }.onFailure { error = it.userMessage }
    }
    LaunchedEffect(province, reload) {
        val p = province ?: return@LaunchedEffect
        districts = null
        container.geoRepository.districts(p.id).onSuccess { districts = it }.onFailure { error = it.userMessage }
    }

    Column(modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                if (province != null) {
                    IconButton(onClick = { province = null; query = "" }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "İl listesine dön")
                    }
                }
                Text(
                    province?.let { "${it.name}: ilçe seç" } ?: "İl seç",
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                placeholder = { Text(if (province == null) "İl ara (ör. istanbul)" else "İlçe ara (ör. cankaya)") },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
        }
        when {
            error != null -> ErrorState(error!!, onRetry = { reload++ }, modifier = Modifier.heightIn(max = 400.dp))
            province == null && provinces == null -> LoadingState(Modifier.heightIn(max = 300.dp), message = "İller yükleniyor…")
            province != null && districts == null -> LoadingState(Modifier.heightIn(max = 300.dp), message = "İlçeler yükleniyor…")
            province == null -> {
                val q = normalizeTr(query)
                val list = provinces!!.filter { q.isEmpty() || normalizeTr(it.name).contains(q) }
                LazyColumn(Modifier.fillMaxWidth()) {
                    items(list, key = { it.id }) { p ->
                        ListItem(
                            headlineContent = { Text(p.name) },
                            supportingContent = {
                                Text("${p.districtCount} ilçe" + if (p.loadedDistrictCount > 0) " · ${p.loadedDistrictCount} hazır" else "")
                            },
                            trailingContent = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null) },
                            modifier = Modifier.clickable { province = p; query = "" },
                        )
                        HorizontalDivider()
                    }
                }
            }
            else -> {
                val p = province!!
                val q = normalizeTr(query)
                val list = districts!!.filter { q.isEmpty() || normalizeTr(it.name).contains(q) }
                LazyColumn(Modifier.fillMaxWidth()) {
                    if (allowAllDistricts && q.isEmpty()) {
                        item {
                            ListItem(
                                headlineContent = { Text("Tüm ilçeler") },
                                supportingContent = { Text("Yalnızca mekanları hazırlanmış ilçeler gösterilir") },
                                modifier = Modifier.clickable { scope.launch { onSelected(SelectedRegion.of(p, null)) } },
                            )
                            HorizontalDivider()
                        }
                    }
                    items(list, key = { it.id }) { d ->
                        ListItem(
                            headlineContent = { Text(d.name) },
                            supportingContent = {
                                Text(
                                    when (d.loadStatus) {
                                        "loaded" -> "Mekanlar hazır"
                                        "loading" -> "Hazırlanıyor…"
                                        "failed" -> "Hazırlanamadı, tekrar denenebilir"
                                        else -> "İlk seçimde hazırlanacak"
                                    },
                                )
                            },
                            modifier = Modifier.clickable { onSelected(SelectedRegion.of(p, d)) },
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegionPickerSheet(container: AppContainer, onDismiss: () -> Unit, onSelected: (SelectedRegion) -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        RegionPickerContent(
            container = container,
            onSelected = { onSelected(it); onDismiss() },
            modifier = Modifier.fillMaxHeight(0.9f),
        )
    }
}
