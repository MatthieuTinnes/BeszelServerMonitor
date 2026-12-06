package app.matthieu.beszelservermonitor.ui.screens.login

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.matthieu.beszelservermonitor.R
import app.matthieu.beszelservermonitor.data.BeszelRepository
import app.matthieu.beszelservermonitor.data.local.SessionStore
import app.matthieu.beszelservermonitor.data.remote.HubException
import app.matthieu.beszelservermonitor.ui.appViewModel
import app.matthieu.beszelservermonitor.ui.components.BentoCard
import app.matthieu.beszelservermonitor.ui.theme.BentoType
import app.matthieu.beszelservermonitor.ui.theme.LocalBento
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class LoginViewModel(private val repo: BeszelRepository, private val store: SessionStore) : ViewModel() {
    var hubUrl by mutableStateOf("")
    var email by mutableStateOf("")
    var password by mutableStateOf("")
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** null = network error (message shown as is), otherwise an HTTP status. */
    var errorStatus by mutableStateOf<Int?>(null)
        private set

    init {
        viewModelScope.launch {
            val (url, mail) = store.lastLogin.first()
            if (hubUrl.isEmpty()) hubUrl = url
            if (email.isEmpty()) email = mail
        }
    }

    val canSubmit get() = hubUrl.isNotBlank() && email.isNotBlank() && password.isNotEmpty() && !loading

    fun submit() {
        if (!canSubmit) return
        loading = true
        error = null
        viewModelScope.launch {
            try {
                repo.login(hubUrl, email, password)
            } catch (e: HubException) {
                errorStatus = e.status
                error = e.message
            } catch (e: Exception) {
                errorStatus = 0
                error = e.message ?: e.javaClass.simpleName
            } finally {
                loading = false
            }
        }
    }
}

@Composable
fun LoginScreen() {
    val vm = appViewModel { LoginViewModel(it.repository, it.store) }
    val bento = LocalBento.current
    var showPassword by rememberSaveable { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(bento.bg)) {
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.padding(start = 4.dp, top = 26.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.login_kicker), style = BentoType.small, color = bento.mute)
                Text(stringResource(R.string.login_title), style = BentoType.display(30.sp), color = bento.ink)
            }

            BentoCard(Modifier.fillMaxWidth(), background = bento.hero) {
                Text(stringResource(R.string.login_hero_title), style = BentoType.title(17.sp), color = androidx.compose.ui.graphics.Color.White)
                Text(stringResource(R.string.login_hero_body), style = BentoType.small, color = bento.heroMute, modifier = Modifier.padding(top = 4.dp))
            }

            BentoCard(Modifier.fillMaxWidth()) {
                Field(
                    label = stringResource(R.string.login_hub_url),
                    value = vm.hubUrl,
                    onChange = { vm.hubUrl = it },
                    placeholder = "https://beszel.example.com",
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next, autoCorrectEnabled = false),
                )
                if (vm.hubUrl.trim().startsWith("http://")) {
                    Text(stringResource(R.string.login_http_warning), style = BentoType.small, color = bento.warmStroke, modifier = Modifier.padding(top = 6.dp))
                }
                Field(
                    label = stringResource(R.string.login_email),
                    value = vm.email,
                    onChange = { vm.email = it },
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next, autoCorrectEnabled = false),
                )
                Field(
                    label = stringResource(R.string.login_password),
                    value = vm.password,
                    onChange = { vm.password = it },
                    password = !showPassword,
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                    actions = KeyboardActions(onGo = { vm.submit() }),
                )
                Text(
                    stringResource(if (showPassword) R.string.login_hide_password else R.string.login_show_password),
                    style = BentoType.smallStrong,
                    color = bento.mute,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Checkbox) { showPassword = !showPassword }
                        .padding(vertical = 8.dp, horizontal = 2.dp),
                )
            }

            vm.error?.let { message ->
                BentoCard(Modifier.fillMaxWidth(), background = bento.hot) {
                    val text = when (vm.errorStatus) {
                        400, 401 -> stringResource(R.string.login_error_credentials)
                        0 -> stringResource(R.string.login_error_network, message)
                        else -> message
                    }
                    Text(text, style = BentoType.small, color = bento.hotFg)
                }
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (vm.canSubmit) bento.inv else bento.surf)
                    .clickable(enabled = vm.canSubmit, role = Role.Button) { vm.submit() },
                contentAlignment = Alignment.Center,
            ) {
                if (vm.loading) {
                    CircularProgressIndicator(color = bento.invInk, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                } else {
                    Text(stringResource(R.string.login_submit), style = BentoType.title(), color = if (vm.canSubmit) bento.invInk else bento.mute)
                }
            }
            Text(stringResource(R.string.login_footer), style = BentoType.small, color = bento.mute, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
        }
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String? = null,
    password: Boolean = false,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    actions: KeyboardActions = KeyboardActions.Default,
) {
    val bento = LocalBento.current
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it, color = bento.mute) } },
        singleLine = true,
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = keyboard,
        keyboardActions = actions,
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = bento.ink,
            unfocusedBorderColor = bento.track,
            focusedLabelColor = bento.ink,
            unfocusedLabelColor = bento.mute,
            cursorColor = bento.ink,
            focusedTextColor = bento.ink,
            unfocusedTextColor = bento.ink,
        ),
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
    )
}
