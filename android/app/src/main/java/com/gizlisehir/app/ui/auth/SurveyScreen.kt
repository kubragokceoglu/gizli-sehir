package com.gizlisehir.app.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.gizlisehir.app.core.AppContainer
import com.gizlisehir.app.core.Categories
import com.gizlisehir.app.core.Tags
import com.gizlisehir.app.core.userMessage
import com.gizlisehir.app.data.model.SelectedRegion
import com.gizlisehir.app.data.model.SurveyRequest
import com.gizlisehir.app.data.repository.AuthRepository
import com.gizlisehir.app.data.repository.GeoRepository
import com.gizlisehir.app.ui.components.appViewModel
import com.gizlisehir.app.ui.location.RegionPickerContent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SurveyState(
    val step: Int = 0,
    val interests: Set<String> = emptySet(),
    val placeTypes: Set<String> = emptySet(),
    val atmosphere: String? = null,
    val budget: String? = null,
    val home: SelectedRegion? = null,
    val busy: Boolean = false,
    val error: String? = null,
)

class SurveyViewModel(private val auth: AuthRepository, private val geo: GeoRepository) : ViewModel() {
    private val _state = MutableStateFlow(SurveyState())
    val state = _state.asStateFlow()

    fun toggleInterest(slug: String) = _state.update { it.copy(interests = it.interests.toggle(slug)) }
    fun togglePlaceType(c: String) = _state.update { it.copy(placeTypes = it.placeTypes.toggle(c)) }
    fun setAtmosphere(v: String) = _state.update { it.copy(atmosphere = v) }
    fun setBudget(v: String) = _state.update { it.copy(budget = v) }
    fun setHome(r: SelectedRegion) = _state.update { it.copy(home = r) }
    fun back() = _state.update { it.copy(step = (it.step - 1).coerceAtLeast(0), error = null) }

    fun next(onDone: () -> Unit) {
        val s = _state.value
        if (s.step == 0 && s.interests.isEmpty()) {
            _state.update { it.copy(error = "En az bir ilgi alanı seç.") }
            return
        }
        if (s.step < STEPS - 1) {
            _state.update { it.copy(step = it.step + 1, error = null) }
            return
        }
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val request = SurveyRequest(
                interests = s.interests.toList(), placeTypes = s.placeTypes.toList(),
                atmosphere = s.atmosphere, budget = s.budget, homeDistrictId = s.home?.districtId,
            )
            auth.submitSurvey(request)
                .onSuccess {
                    // Yaşanılan ilçe, keşif ekranının başlangıç bölgesi olsun
                    s.home?.let { geo.select(it) }
                    _state.update { st -> st.copy(busy = false) }
                    onDone()
                }
                .onFailure { e -> _state.update { it.copy(busy = false, error = e.userMessage) } }
        }
    }

    private fun Set<String>.toggle(v: String) = if (v in this) this - v else this + v

    companion object {
        const val STEPS = 5
    }
}

/** En fazla 5 adımlık ilgi alanı anketi. Cevaplar başlangıç tercih profilini oluşturur. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SurveyScreen(container: AppContainer, onDone: () -> Unit) {
    val vm = appViewModel { SurveyViewModel(container.authRepository, container.geoRepository) }
    val s by vm.state.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(16.dp))
        Text("Adım ${s.step + 1} / ${SurveyViewModel.STEPS}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        LinearProgressIndicator(
            progress = { (s.step + 1f) / SurveyViewModel.STEPS },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        )
        val title = listOf(
            "Neler ilgini çeker?",
            "Hangi tür mekanlara gidersin?",
            "Nasıl bir ortam seversin?",
            "Bütçen genelde nasıl?",
            "Nerede yaşıyorsun?",
        )[s.step]
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(vertical = 8.dp))

        Column(Modifier.weight(1f).let { if (s.step < 4) it.verticalScroll(rememberScrollState()) else it }) {
            when (s.step) {
                0 -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Tags.names.forEach { (slug, name) ->
                        FilterChip(
                            selected = slug in s.interests, onClick = { vm.toggleInterest(slug) },
                            label = { Text(name) }, modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
                1 -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Categories.all.forEach { c ->
                        FilterChip(
                            selected = c in s.placeTypes, onClick = { vm.togglePlaceType(c) },
                            label = { Text("${Categories.emoji(c)} ${Categories.name(c)}") }, modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
                2 -> RadioGroup(
                    options = listOf("quiet" to "Sakin ve sessiz", "lively" to "Canlı ve sosyal", "nature" to "Açık hava ve manzara"),
                    selected = s.atmosphere, onSelect = vm::setAtmosphere,
                )
                3 -> RadioGroup(
                    options = listOf("low" to "Ekonomik olsun", "medium" to "Orta", "high" to "Fark etmez"),
                    selected = s.budget, onSelect = vm::setBudget,
                )
                else -> {
                    Text(
                        s.home?.let { "Seçilen: ${it.label}" } ?: "İsteğe bağlı: atlayabilirsin.",
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary,
                    )
                    RegionPickerContent(container, onSelected = vm::setHome, allowAllDistricts = false, modifier = Modifier.weight(1f))
                }
            }
        }
        s.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 4.dp)) }
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (s.step > 0) {
                OutlinedButton(onClick = vm::back, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text("Geri") }
            }
            Button(
                onClick = { vm.next(onDone) }, enabled = !s.busy,
                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
            ) { Text(if (s.step == SurveyViewModel.STEPS - 1) "Bitir" else "İleri") }
        }
    }
}

@Composable
private fun RadioGroup(options: List<Pair<String, String>>, selected: String?, onSelect: (String) -> Unit) {
    Column {
        options.forEach { (value, label) ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .selectable(selected = selected == value, onClick = { onSelect(value) }, role = Role.RadioButton),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = selected == value, onClick = null)
                Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
            }
        }
    }
}
