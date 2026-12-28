package app.matthieu.beszelservermonitor.ui.screens.login

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.matthieu.beszelservermonitor.R
import app.matthieu.beszelservermonitor.data.BeszelRepository
import app.matthieu.beszelservermonitor.data.CredentialChoice
import app.matthieu.beszelservermonitor.data.local.SavedCredential
import app.matthieu.beszelservermonitor.data.local.SessionStore
import app.matthieu.beszelservermonitor.data.remote.HubException
import app.matthieu.beszelservermonitor.ui.BiometricResult
import app.matthieu.beszelservermonitor.ui.BiometricUnlocker
import app.matthieu.beszelservermonitor.ui.PromptText
import app.matthieu.beszelservermonitor.ui.appViewModel
import app.matthieu.beszelservermonitor.ui.rememberBiometricUnlocker
import app.matthieu.beszelservermonitor.ui.components.BentoCard
import app.matthieu.beszelservermonitor.ui.components.MetaText
import app.matthieu.beszelservermonitor.ui.theme.BentoType
import app.matthieu.beszelservermonitor.ui.theme.LocalBento
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.security.GeneralSecurityException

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
    /** A biometric sign-in message (string resource), shown instead of [error]. */
    var notice by mutableStateOf<Int?>(null)
        private set

    /** The password saved for biometric sign-in, if any. */
    var credential by mutableStateOf<SavedCredential?>(null)
        private set
    /** Whether this phone can seal a password (Android 10+, strong biometric enrolled). */
    var biometricAvailable by mutableStateOf(false)
        private set
    /** The "sign in again with biometrics" box; ticked by default once biometric sign-in is on. */
    var rememberBiometric by mutableStateOf(false)

    /** True when the hub ended the session, rather than the user signing out. */
    val expired: StateFlow<Boolean> = repo.expired

    init {
        refreshBiometric()
        viewModelScope.launch {
            val (url, mail) = store.lastLogin.first()
            if (hubUrl.isEmpty()) hubUrl = url
            if (email.isEmpty()) email = mail
        }
        viewModelScope.launch {
            repo.credential.collect {
                if (it != null && credential == null) rememberBiometric = true
                credential = it
            }
        }
    }

    /** Re-reads the biometric state: the user may have enrolled or removed a fingerprint meanwhile. */
    fun refreshBiometric() {
        biometricAvailable = repo.vault.isAvailable()
    }

    val canSubmit get() = hubUrl.isNotBlank() && email.isNotBlank() && password.isNotEmpty() && !loading

    val canUseBiometric get() = credential != null && biometricAvailable && !loading

    /** Signs in with the typed password; with the box ticked, seals it once the hub accepted it. */
    suspend fun submit(unlocker: BiometricUnlocker?, prompt: PromptText) {
        if (!canSubmit) return
        val seal = rememberBiometric && biometricAvailable && unlocker != null
        attempt {
            repo.login(hubUrl, email, password) {
                if (seal) sealPassword(unlocker!!, prompt) else CredentialChoice.Forget
            }
            password = ""
        }
    }

    /** Opens the built-in demo. */
    suspend fun demoSignIn() {
        if (!loading) attempt { repo.loginToDemo() }
    }

    /** Opens the saved password with the biometric prompt and signs in with it. */
    suspend fun biometricSignIn(unlocker: BiometricUnlocker, prompt: PromptText) {
        val saved = credential ?: return
        if (!canUseBiometric) return
        attempt {
            val cipher = repo.vault.openCipher(saved.sealed)
            if (cipher == null) {
                lose(R.string.login_bio_invalidated)
                return@attempt
            }
            when (val result = unlocker.unlock(cipher, prompt.title, prompt.subtitle, prompt.cancel)) {
                BiometricResult.Cancelled -> Unit
                is BiometricResult.Failed -> {
                    errorStatus = null
                    error = result.message
                }
                is BiometricResult.Unlocked -> {
                    val secret = try {
                        repo.vault.open(result.cipher, saved.sealed)
                    } catch (_: GeneralSecurityException) {
                        lose(R.string.login_bio_invalidated)
                        return@attempt
                    }
                    hubUrl = saved.hubUrl
                    email = saved.email
                    try {
                        repo.login(saved.hubUrl, saved.email, secret)
                    } catch (e: HubException) {
                        // 400: the hub no longer accepts this password (changed on the web UI).
                        if (e.status == 400) lose(R.string.login_bio_rejected) else throw e
                    }
                }
            }
        }
    }

    private suspend fun sealPassword(unlocker: BiometricUnlocker, prompt: PromptText): CredentialChoice {
        val cipher = runCatching { repo.vault.sealCipher() }.getOrNull() ?: return CredentialChoice.Forget
        return when (val result = unlocker.unlock(cipher, prompt.title, prompt.subtitle, prompt.cancel)) {
            is BiometricResult.Unlocked -> CredentialChoice.Save(repo.vault.seal(result.cipher, password))
            // Skipped or refused: sign in all the same, without biometric sign-in.
            else -> CredentialChoice.Forget
        }
    }

    /** Forgets a saved password that can no longer be used, and says why. */
    private suspend fun lose(message: Int) {
        repo.forgetCredential()
        notice = message
    }

    private suspend fun attempt(block: suspend () -> Unit) {
        loading = true
        error = null
        notice = null
        try {
            block()
        } catch (e: HubException) {
            errorStatus = e.status
            error = e.message
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorStatus = 0
            error = e.message ?: e.javaClass.simpleName
        } finally {
            loading = false
        }
    }
}

@Composable
fun LoginScreen() {
    val vm = appViewModel { LoginViewModel(it.repository, it.store) }
    val bento = LocalBento.current
    var showPassword by rememberSaveable { mutableStateOf(false) }
    val unlocker = rememberBiometricUnlocker()
    // Prompts are tied to this scope: leaving the screen or recreating the activity closes them.
    val scope = rememberCoroutineScope()
    val savePrompt = PromptText(
        stringResource(R.string.bio_prompt_title),
        stringResource(R.string.bio_prompt_save),
        stringResource(R.string.bio_prompt_skip),
    )
    val openPrompt = PromptText(
        stringResource(R.string.bio_prompt_title),
        stringResource(R.string.bio_prompt_open, vm.credential?.email ?: ""),
        stringResource(R.string.bio_prompt_use_password),
    )
    val expired by vm.expired.collectAsStateWithLifecycle()
    val submit: () -> Unit = { scope.launch { vm.submit(unlocker, savePrompt) } }
    val biometricSignIn: () -> Unit = { if (unlocker != null) scope.launch { vm.biometricSignIn(unlocker, openPrompt) } }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshBiometric() }
    // After the hub ended the session, offer the fingerprint straight away, once per visit.
    var autoPrompted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(vm.canUseBiometric) {
        if (!autoPrompted && expired && vm.canUseBiometric) {
            autoPrompted = true
            biometricSignIn()
        }
    }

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
                Text(stringResource(R.string.login_hero_title), style = BentoType.title(17.sp), color = bento.heroInk)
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
                    actions = KeyboardActions(onGo = { submit() }),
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
                if (vm.biometricAvailable && unlocker != null) {
                    BiometricBox(vm.rememberBiometric) { vm.rememberBiometric = it }
                }
            }

            if (expired && vm.error == null && vm.notice == null) {
                BentoCard(Modifier.fillMaxWidth(), background = bento.warm) {
                    Text(stringResource(R.string.login_session_expired), style = BentoType.small, color = bento.warmFg)
                }
            }
            vm.notice?.let { message ->
                BentoCard(Modifier.fillMaxWidth(), background = bento.warm) {
                    Text(stringResource(message), style = BentoType.small, color = bento.warmFg)
                }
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
                    .clickable(enabled = vm.canSubmit, role = Role.Button) { submit() },
                contentAlignment = Alignment.Center,
            ) {
                if (vm.loading) {
                    CircularProgressIndicator(color = bento.invInk, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                } else {
                    Text(stringResource(R.string.login_submit), style = BentoType.title(), color = if (vm.canSubmit) bento.invInk else bento.mute)
                }
            }
            if (vm.canUseBiometric && unlocker != null) {
                vm.credential?.let { saved ->
                    OutlineButton(
                        stringResource(R.string.login_bio_button),
                        listOf(saved.email, saved.hubUrl.removePrefix("https://").removePrefix("http://").trimEnd('/')),
                    ) { biometricSignIn() }
                }
            }
            OutlineButton(stringResource(R.string.login_demo), listOf(stringResource(R.string.login_demo_desc))) {
                scope.launch { vm.demoSignIn() }
            }
            Text(stringResource(R.string.login_footer), style = BentoType.small, color = bento.mute, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
        }
    }
}

/** Opt-in box under the password: seal it for biometric sign-in once the hub accepts it. */
@Composable
private fun BiometricBox(checked: Boolean, onChange: (Boolean) -> Unit) {
    val bento = LocalBento.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .toggleable(checked, role = Role.Checkbox, onValueChange = onChange)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier.padding(end = 10.dp),
            colors = CheckboxDefaults.colors(checkedColor = bento.accent, checkmarkColor = bento.onAccent, uncheckedColor = bento.mute),
        )
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.login_bio_remember), style = BentoType.label, color = bento.ink)
            Text(stringResource(R.string.login_bio_remember_desc), style = BentoType.small, color = bento.mute)
        }
    }
}

/** Another way in than the form: its [title] and, below, what it opens. */
@Composable
private fun OutlineButton(title: String, detail: List<String>, onClick: () -> Unit) {
    val bento = LocalBento.current
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .border(1.5.dp, bento.mute, RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = BentoType.title(), color = bento.ink)
        MetaText(
            detail,
            style = BentoType.small,
            color = bento.mute,
            maxLines = 1,
        )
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
            focusedBorderColor = bento.focus,
            unfocusedBorderColor = bento.track,
            focusedLabelColor = bento.focus,
            unfocusedLabelColor = bento.mute,
            cursorColor = bento.focus,
            focusedTextColor = bento.ink,
            unfocusedTextColor = bento.ink,
        ),
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
    )
}
