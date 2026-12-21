package com.gizlisehir.app.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gizlisehir.app.core.AppContainer
import com.gizlisehir.app.core.userMessage
import com.gizlisehir.app.data.repository.AuthRepository
import com.gizlisehir.app.ui.components.appViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle

data class AuthUiState(
    val registerMode: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
)

class AuthViewModel(private val repo: AuthRepository) : ViewModel() {
    private val _state = MutableStateFlow(AuthUiState())
    val state = _state.asStateFlow()

    fun setMode(register: Boolean) = _state.update { it.copy(registerMode = register, error = null) }

    /** Kullanıcı alanı düzeltmeye başlayınca eski hata mesajı kalmasın. */
    fun clearError() {
        if (_state.value.error != null) _state.update { it.copy(error = null) }
    }

    fun submit(name: String, email: String, password: String) {
        val s = _state.value
        val error = validate(s.registerMode, name, email, password)
        if (error != null) {
            _state.update { it.copy(error = error) }
            return
        }
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val result = if (s.registerMode) repo.register(name, email, password) else repo.login(email, password)
            // Başarılıysa SessionManager durumu değişir ve gezinme otomatik olur
            _state.update { it.copy(busy = false, error = result.exceptionOrNull()?.userMessage) }
        }
    }

    companion object {
        private val EMAIL = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

        fun validate(register: Boolean, name: String, email: String, password: String): String? = when {
            register && name.trim().length < 2 -> "Ad en az 2 karakter olmalı."
            !EMAIL.matches(email.trim()) -> "Geçerli bir e-posta adresi girin."
            password.isEmpty() -> "Parola boş olamaz."
            register && password.length < 8 -> "Parola en az 8 karakter olmalı."
            register && (password.all { it.isDigit() } || password.all { it.isLetter() }) -> "Parola hem harf hem rakam içermeli."
            else -> null
        }
    }
}

@Composable
fun AuthScreen(container: AppContainer) {
    val vm = appViewModel { AuthViewModel(container.authRepository) }
    val state by vm.state.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    val notice by container.session.notice.collectAsStateWithLifecycle()

    Column(
        Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Spacer(Modifier.height(32.dp))
        Text("Gizli Şehir", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
        Text(
            "Sana uygun, az bilinen kafeleri ve kültürel noktaları keşfet.",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        notice?.let {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                Text(it, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.height(16.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = !state.registerMode, onClick = { vm.setMode(false) },
                shape = SegmentedButtonDefaults.itemShape(0, 2),
            ) { Text("Giriş yap") }
            SegmentedButton(
                selected = state.registerMode, onClick = { vm.setMode(true) },
                shape = SegmentedButtonDefaults.itemShape(1, 2),
            ) { Text("Kayıt ol") }
        }
        if (state.registerMode) {
            OutlinedTextField(
                value = name, onValueChange = { name = it; vm.clearError() }, label = { Text("Ad") }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next), modifier = Modifier.fillMaxWidth(),
            )
        }
        OutlinedTextField(
            value = email, onValueChange = { email = it; vm.clearError() }, label = { Text("E-posta") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password, onValueChange = { password = it; vm.clearError() }, label = { Text("Parola") }, singleLine = true,
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            supportingText = if (state.registerMode) ({ Text("En az 8 karakter, harf ve rakam") }) else null,
            trailingIcon = {
                IconButton(onClick = { showPassword = !showPassword }) {
                    Icon(
                        if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = if (showPassword) "Parolayı gizle" else "Parolayı göster",
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        Button(
            onClick = { vm.submit(name, email, password) }, enabled = !state.busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) {
            if (state.busy) {
                CircularProgressIndicator(Modifier.height(20.dp), strokeWidth = 2.dp)
            } else {
                Text(if (state.registerMode) "Hesap oluştur" else "Giriş yap")
            }
        }
        TextButton(onClick = { vm.setMode(!state.registerMode) }, modifier = Modifier.fillMaxWidth()) {
            Text(if (state.registerMode) "Zaten hesabın var mı? Giriş yap" else "Hesabın yok mu? Kayıt ol")
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Parolan sunucuda Argon2id ile hash'lenir; oturum anahtarı telefonda Android Keystore ile şifrelenerek saklanır.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
