package app.matthieu.beszelservermonitor.ui.screens.settings

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.matthieu.beszelservermonitor.BuildConfig
import app.matthieu.beszelservermonitor.R
import app.matthieu.beszelservermonitor.data.BeszelRepository
import app.matthieu.beszelservermonitor.data.local.Accent
import app.matthieu.beszelservermonitor.data.local.AppSettings
import app.matthieu.beszelservermonitor.data.local.NotificationSettings
import app.matthieu.beszelservermonitor.data.local.RateUnit
import app.matthieu.beszelservermonitor.data.local.SavedCredential
import app.matthieu.beszelservermonitor.data.local.Session
import app.matthieu.beszelservermonitor.data.local.SessionStore
import app.matthieu.beszelservermonitor.data.local.TempUnit
import app.matthieu.beszelservermonitor.data.local.ThemeMode
import app.matthieu.beszelservermonitor.data.local.UnitPrefs
import app.matthieu.beszelservermonitor.data.remote.HubException
import app.matthieu.beszelservermonitor.notify.MonitorScheduler
import app.matthieu.beszelservermonitor.notify.Notifier
import app.matthieu.beszelservermonitor.ui.BiometricResult
import app.matthieu.beszelservermonitor.ui.BiometricUnlocker
import app.matthieu.beszelservermonitor.ui.FloatingNavClearance
import app.matthieu.beszelservermonitor.ui.PromptText
import app.matthieu.beszelservermonitor.ui.appViewModel
import app.matthieu.beszelservermonitor.ui.components.BentoCard
import app.matthieu.beszelservermonitor.ui.components.BentoIcons
import app.matthieu.beszelservermonitor.ui.components.Chip
import app.matthieu.beszelservermonitor.ui.components.MetaText
import app.matthieu.beszelservermonitor.ui.components.ScreenTitle
import app.matthieu.beszelservermonitor.ui.rememberBiometricUnlocker
import app.matthieu.beszelservermonitor.ui.theme.BentoType
import app.matthieu.beszelservermonitor.ui.theme.LocalBento
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale

class SettingsViewModel(private val repo: BeszelRepository, val store: SessionStore) : ViewModel() {
    var hubVersion by mutableStateOf<String?>(null)
        private set

    init {
        viewModelScope.launch { hubVersion = runCatching { repo.hubInfo().version }.getOrNull() }
    }

    val hubHost get() = repo.hubHost

    fun logout() {
        viewModelScope.launch { repo.logout() }
    }

    /** The password saved for biometric sign-in; signing in without it deletes it, so it is this account's. */
    var credential by mutableStateOf<SavedCredential?>(null)
        private set
    var biometricAvailable by mutableStateOf(false)
        private set
    var biometricBusy by mutableStateOf(false)
        private set
    /** Error of the password dialog: an HTTP status (0 = network) and the hub's or system's message. */
    var biometricError by mutableStateOf<Pair<Int?, String>?>(null)
        private set

    init {
        refreshBiometric()
        viewModelScope.launch { repo.credential.collect { credential = it } }
    }

    fun refreshBiometric() {
        biometricAvailable = repo.vault.isAvailable()
    }

    fun clearBiometricError() {
        biometricError = null
    }

    /**
     * Checks [password] with the hub, then seals it behind the biometric prompt. Returns true
     * once saved; false if the password, the network or the prompt failed (see [biometricError]).
     */
    suspend fun enableBiometric(password: String, unlocker: BiometricUnlocker, prompt: PromptText): Boolean {
        biometricBusy = true
        biometricError = null
        return try {
            repo.rememberPassword(password) {
                val cipher = runCatching { repo.vault.sealCipher() }.getOrNull() ?: return@rememberPassword null
                when (val result = unlocker.unlock(cipher, prompt.title, prompt.subtitle, prompt.cancel)) {
                    is BiometricResult.Unlocked -> repo.vault.seal(result.cipher, password)
                    is BiometricResult.Failed -> {
                        biometricError = null to result.message
                        null
                    }
                    BiometricResult.Cancelled -> null
                }
            }
        } catch (e: HubException) {
            biometricError = e.status to (e.message ?: "")
            false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            biometricError = 0 to (e.message ?: e.javaClass.simpleName)
            false
        } finally {
            biometricBusy = false
        }
    }

    fun disableBiometric() {
        viewModelScope.launch { repo.forgetCredential() }
    }
}

@Composable
fun SettingsScreen(session: Session) {
    val vm = appViewModel { SettingsViewModel(it.repository, it.store) }
    val settings by vm.store.settings.collectAsStateWithLifecycle(AppSettings())
    val bento = LocalBento.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = FloatingNavClearance),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ScreenTitle(stringResource(R.string.settings_title))

        // Hub and account
        BentoCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), background = bento.hero, padding = PaddingValues(18.dp)) {
            Text(if (session.isDemo) stringResource(R.string.demo_hub) else vm.hubHost, style = BentoType.title(17.sp), color = bento.heroInk)
            MetaText(
                listOfNotNull(
                    session.email.ifBlank { null },
                    session.role.ifBlank { null },
                    vm.hubVersion?.let { stringResource(R.string.settings_hub_version, it) },
                ),
                style = BentoType.small,
                color = bento.heroMute,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (session.isDemo) {
                Text(stringResource(R.string.demo_notice), style = BentoType.small, color = bento.heroMute, modifier = Modifier.padding(top = 8.dp))
            }
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(bento.accent)
                    .clickable(role = Role.Button) { vm.logout() }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(BentoIcons.Logout, contentDescription = null, tint = bento.onAccent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.settings_logout), style = BentoType.label, color = bento.onAccent)
            }
        }

        // Appearance
        Section(stringResource(R.string.settings_appearance))
        BentoCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), radius = 22.dp) {
            Text(stringResource(R.string.settings_theme), style = BentoType.smallStrong, color = bento.mute)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    ThemeMode.SYSTEM to R.string.theme_system,
                    ThemeMode.LIGHT to R.string.theme_light,
                    ThemeMode.DARK to R.string.theme_dark,
                ).forEach { (mode, label) ->
                    Chip(stringResource(label), settings.theme == mode, { scope.launch { vm.store.setTheme(mode) } }, Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.settings_accent), style = BentoType.smallStrong, color = bento.mute)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Accent.entries.forEach { accent ->
                    val selected = settings.accent == accent
                    val name = stringResource(
                        when (accent) {
                            Accent.ORANGE -> R.string.accent_orange
                            Accent.SKY -> R.string.accent_sky
                            Accent.LIME -> R.string.accent_lime
                            Accent.PINK -> R.string.accent_pink
                        },
                    )
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .border(3.dp, if (selected) bento.focus else Color.Transparent, CircleShape)
                            .padding(5.dp)
                            .clip(CircleShape)
                            .background(Color(accent.argb))
                            .clickable(role = Role.RadioButton) { scope.launch { vm.store.setAccent(accent) } }
                            .semantics {
                                this.selected = selected
                                contentDescription = name
                            },
                    )
                }
            }
        }

        // Language
        BentoCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), radius = 22.dp, padding = PaddingValues(vertical = 6.dp)) {
            val language = Locale.getDefault().getDisplayLanguage(Locale.getDefault()).replaceFirstChar { it.titlecase() }
            SettingRow(
                stringResource(R.string.settings_language),
                language,
                onClick = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                        )
                    }
                } else {
                    null
                },
            )
        }

        // Units
        Section(stringResource(R.string.settings_units))
        UnitsCard(settings.units) { scope.launch { vm.store.setUnits(it) } }

        // Notifications
        Section(stringResource(R.string.settings_notifications))
        NotificationsCard(settings.notifications) { scope.launch { vm.store.setNotifications(it) } }

        // Security. The demo has no password worth saving, and must not touch the one of a real hub.
        if (!session.isDemo) {
            Section(stringResource(R.string.settings_security))
            BiometricCard(vm, session.email)
        }

        // About
        Section(stringResource(R.string.settings_about))
        BentoCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), radius = 22.dp, padding = PaddingValues(vertical = 6.dp)) {
            SettingRow(stringResource(R.string.settings_app_version), BuildConfig.VERSION_NAME, null)
            HorizontalDivider(color = bento.track, modifier = Modifier.padding(horizontal = 16.dp))
            SettingRow(stringResource(R.string.settings_beszel), "github.com/henrygd/beszel") {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/henrygd/beszel")))
            }
        }
    }
}

@Composable
private fun UnitsCard(units: UnitPrefs, onChange: (UnitPrefs) -> Unit) {
    val rates = listOf(RateUnit.BYTES to R.string.unit_bytes, RateUnit.BITS to R.string.unit_bits)
    BentoCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), radius = 22.dp) {
        UnitChoice(
            stringResource(R.string.settings_unit_temperature),
            listOf(TempUnit.CELSIUS to R.string.unit_celsius, TempUnit.FAHRENHEIT to R.string.unit_fahrenheit),
            units.temperature,
        ) { onChange(units.copy(temperature = it)) }
        Spacer(Modifier.height(16.dp))
        UnitChoice(stringResource(R.string.settings_unit_network), rates, units.network) { onChange(units.copy(network = it)) }
        Spacer(Modifier.height(16.dp))
        UnitChoice(stringResource(R.string.settings_unit_disk), rates, units.disk) { onChange(units.copy(disk = it)) }
    }
}

@Composable
private fun <T> UnitChoice(label: String, options: List<Pair<T, Int>>, selected: T, onSelect: (T) -> Unit) {
    Text(label, style = BentoType.smallStrong, color = LocalBento.current.mute)
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, text) ->
            Chip(stringResource(text), selected == value, { onSelect(value) }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun NotificationsCard(n: NotificationSettings, onChange: (NotificationSettings) -> Unit) {
    val bento = LocalBento.current
    val context = LocalContext.current
    val notifier = remember { Notifier(context.applicationContext) }
    // Re-read on resume: the user may have allowed or blocked notifications in system settings.
    var canPost by remember { mutableStateOf(notifier.canPost()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { canPost = notifier.canPost() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        canPost = notifier.canPost()
        if (granted) onChange(n.copy(enabled = true))
    }
    val intervalLabel: (Int) -> String = { m ->
        if (m == 60) context.getString(R.string.interval_hour) else context.getString(R.string.interval_minutes, m)
    }

    BentoCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), radius = 22.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_notif_title), style = BentoType.title(), color = bento.ink)
                Text(
                    stringResource(R.string.settings_notif_desc, intervalLabel(n.intervalMinutes)),
                    style = BentoType.small,
                    color = bento.mute,
                )
            }
            Spacer(Modifier.width(12.dp))
            BentoSwitch(n.enabled) { on ->
                when {
                    !on -> onChange(n.copy(enabled = false))
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !canPost ->
                        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else -> onChange(n.copy(enabled = true))
                }
            }
        }

        if (n.enabled && !canPost) {
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(bento.warm)
                    .clickable(role = Role.Button) {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                        )
                    }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.settings_notif_blocked), style = BentoType.small, color = bento.warmFg, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.settings_notif_open_system), style = BentoType.smallStrong, color = bento.warmFg)
            }
        }

        if (n.enabled) {
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.settings_notif_interval), style = BentoType.smallStrong, color = bento.mute)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NotificationSettings.INTERVALS.forEach { m ->
                    Chip(intervalLabel(m), n.intervalMinutes == m, { onChange(n.copy(intervalMinutes = m)) }, Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(8.dp))
            ToggleRow(stringResource(R.string.settings_notif_down), n.systemDown) { onChange(n.copy(systemDown = it)) }
            ToggleRow(stringResource(R.string.settings_notif_alerts), n.alerts) { onChange(n.copy(alerts = it)) }
            ToggleRow(stringResource(R.string.settings_notif_resolved), n.resolved) { onChange(n.copy(resolved = it)) }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(stringResource(R.string.settings_notif_test), Modifier.weight(1f)) { notifier.showTest() }
                ActionButton(stringResource(R.string.settings_notif_check), Modifier.weight(1f)) { MonitorScheduler.checkNow(context) }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.settings_notif_hub), style = BentoType.small, color = bento.mute)
    }
}

@Composable
private fun BiometricCard(vm: SettingsViewModel, email: String) {
    val bento = LocalBento.current
    val unlocker = rememberBiometricUnlocker()
    val scope = rememberCoroutineScope()
    var askPassword by rememberSaveable { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshBiometric() }
    val on = vm.credential != null
    // A saved password can always be turned off; turning it on needs a usable biometric.
    val canToggle = on || (vm.biometricAvailable && unlocker != null)

    BentoCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), radius = 22.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_bio_title), style = BentoType.title(), color = bento.ink)
                Text(
                    stringResource(if (canToggle) R.string.settings_bio_desc else R.string.settings_bio_unavailable),
                    style = BentoType.small,
                    color = bento.mute,
                )
            }
            Spacer(Modifier.width(12.dp))
            BentoSwitch(on, enabled = canToggle) { wanted ->
                if (wanted) {
                    vm.clearBiometricError()
                    askPassword = true
                } else {
                    vm.disableBiometric()
                }
            }
        }
    }

    if (askPassword && unlocker != null) {
        val prompt = PromptText(
            stringResource(R.string.settings_bio_title),
            stringResource(R.string.bio_prompt_save),
            stringResource(R.string.action_cancel),
        )
        PasswordDialog(
            email = email,
            busy = vm.biometricBusy,
            error = vm.biometricError?.let { (status, message) ->
                when (status) {
                    400, 401 -> stringResource(R.string.login_error_credentials)
                    0 -> stringResource(R.string.login_error_network, message)
                    else -> message
                }
            },
            onDismiss = { if (!vm.biometricBusy) askPassword = false },
            onConfirm = { password ->
                scope.launch { if (vm.enableBiometric(password, unlocker, prompt)) askPassword = false }
            },
        )
    }
}

/** Asks the account password again before sealing it (kept in memory only, never saved state). */
@Composable
private fun PasswordDialog(email: String, busy: Boolean, error: String?, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    val bento = LocalBento.current
    var password by remember { mutableStateOf("") }
    val canConfirm = password.isNotEmpty() && !busy
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = bento.surf,
        title = { Text(stringResource(R.string.settings_bio_dialog_title), color = bento.ink) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.settings_bio_dialog_body, email), style = BentoType.small, color = bento.mute)
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.login_password)) },
                    singleLine = true,
                    enabled = !busy,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (canConfirm) onConfirm(password) }),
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
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let { Text(it, style = BentoType.small, color = bento.hotFg) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(password) }, enabled = canConfirm) {
                if (busy) {
                    CircularProgressIndicator(color = bento.ink, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                } else {
                    Text(stringResource(R.string.settings_bio_dialog_confirm), color = if (canConfirm) bento.ink else bento.mute)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.action_cancel), color = bento.ink) }
        },
    )
}

/** Secondary button: outlined pill, so it reads as an action next to the selection chips. */
@Composable
private fun ActionButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bento = LocalBento.current
    Box(
        modifier
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .border(1.5.dp, bento.track, RoundedCornerShape(22.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = BentoType.label, color = bento.ink, maxLines = 1)
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val bento = LocalBento.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Switch) { onChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = BentoType.body, color = bento.ink, modifier = Modifier.weight(1f))
        BentoSwitch(checked, onChange = null)
    }
}

@Composable
private fun BentoSwitch(checked: Boolean, enabled: Boolean = true, onChange: ((Boolean) -> Unit)?) {
    val bento = LocalBento.current
    Switch(
        checked = checked,
        onCheckedChange = onChange,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = bento.onAccent,
            checkedTrackColor = bento.accent,
            checkedBorderColor = bento.accent,
            uncheckedThumbColor = bento.mute,
            uncheckedTrackColor = bento.track,
            uncheckedBorderColor = bento.mute,
        ),
    )
}

@Composable
private fun Section(text: String) {
    Text(text, style = BentoType.title(14.sp), color = LocalBento.current.ink, modifier = Modifier.padding(start = 20.dp, top = 8.dp))
}

@Composable
private fun SettingRow(label: String, value: String, onClick: (() -> Unit)?) {
    val bento = LocalBento.current
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = BentoType.body, color = bento.ink, modifier = Modifier.weight(1f))
        Text(value, style = BentoType.small, color = bento.mute)
        if (onClick != null) {
            Spacer(Modifier.width(6.dp))
            Icon(BentoIcons.Chevron, contentDescription = null, tint = bento.mute, modifier = Modifier.size(16.dp))
        }
    }
}
