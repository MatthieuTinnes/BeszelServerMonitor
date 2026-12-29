package app.matthieu.beszelservermonitor.ui.screens.alerts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.matthieu.beszelservermonitor.R
import app.matthieu.beszelservermonitor.data.model.AlertSpec
import app.matthieu.beszelservermonitor.ui.alertChoiceLabel
import app.matthieu.beszelservermonitor.ui.alertDescription
import app.matthieu.beszelservermonitor.ui.alertThreshold
import app.matthieu.beszelservermonitor.ui.alertTitle
import app.matthieu.beszelservermonitor.ui.components.BentoCard
import app.matthieu.beszelservermonitor.ui.components.BentoIcons
import app.matthieu.beszelservermonitor.ui.components.ChipRow
import app.matthieu.beszelservermonitor.ui.components.Loading
import app.matthieu.beszelservermonitor.ui.theme.BentoType
import app.matthieu.beszelservermonitor.ui.theme.LocalBento

/** Pause before a stepper tap is sent, so a burst of taps makes one request (as the web UI). */
private const val STEPPER_DEBOUNCE_MS = 400L

/** Bottom sheet to switch alert kinds on and off and set their threshold and duration. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlertEditorSheet(editor: AlertEditor) {
    val target = editor.target ?: return
    val bento = LocalBento.current
    var confirmDelete by remember { mutableStateOf<AlertSpec?>(null) }
    val home = editor.homeSystem
    val homeName = home?.let { id -> editor.systems.firstOrNull { it.id == id }?.name ?: id }

    ModalBottomSheet(
        onDismissRequest = editor::close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = bento.bg,
    ) {
        LazyColumn(
            Modifier.fillMaxWidth().navigationBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        if (target is EditorScope.One) stringResource(R.string.alert_editor_title_system, homeName.orEmpty())
                        else stringResource(R.string.alert_editor_title_all),
                        style = BentoType.title(19.sp),
                        color = bento.ink,
                    )
                    Text(stringResource(R.string.alert_editor_subtitle), style = BentoType.small, color = bento.mute)
                }
            }
            if (home != null) {
                item {
                    ChipRow(
                        listOf(homeName.orEmpty(), stringResource(R.string.alert_editor_tab_all)),
                        if (target is EditorScope.All) 1 else 0,
                        { editor.showAll(it == 1) },
                    )
                }
            }
            if (target is EditorScope.All && !editor.loading) {
                item { OverwriteRow(editor.overwrite, editor.systems.size) { editor.overwrite = it } }
            }
            editor.error?.let { message ->
                item { MessageCard(stringResource(R.string.alert_editor_error, message), hot = true, onClose = editor::clearError) }
            }
            if (editor.unsupported) {
                item { MessageCard(stringResource(R.string.alert_editor_unsupported), hot = true) }
            }
            if (editor.loading) {
                item { Box(Modifier.fillMaxWidth().height(260.dp)) { Loading() } }
            } else {
                items(editor.specs, key = { it.name }) { spec ->
                    AlertKindCard(
                        spec = spec,
                        editor = editor,
                        all = target is EditorScope.All,
                        onAskDelete = { confirmDelete = spec },
                    )
                }
            }
        }
    }

    confirmDelete?.let { spec ->
        val count = editor.allTargets(spec.name).count { id -> editor.alerts.any { it.system == id && it.name == spec.name } }
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            containerColor = bento.surf,
            title = { Text(stringResource(R.string.alert_editor_delete_title), color = bento.ink) },
            text = {
                Text(
                    stringResource(R.string.alert_editor_delete_text, stringResource(alertTitle(spec.name)), count),
                    color = bento.mute,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    editor.setEnabled(spec, false)
                    confirmDelete = null
                }) { Text(stringResource(R.string.action_delete), color = bento.hotFg) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.action_cancel), color = bento.ink) }
            },
        )
    }
}

@Composable
private fun OverwriteRow(checked: Boolean, systemCount: Int, onChange: (Boolean) -> Unit) {
    val bento = LocalBento.current
    BentoCard(Modifier.fillMaxWidth(), radius = 20.dp, padding = PaddingValues(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 10.dp)) {
        Row(
            Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = onChange),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = null,
                modifier = Modifier.padding(10.dp),
                colors = CheckboxDefaults.colors(checkedColor = bento.accent, checkmarkColor = bento.onAccent, uncheckedColor = bento.mute),
            )
            Text(stringResource(R.string.alert_editor_overwrite), style = BentoType.label, color = bento.ink)
        }
        Text(
            stringResource(if (checked) R.string.alert_editor_overwrite_on else R.string.alert_editor_overwrite_off, systemCount),
            style = BentoType.small,
            color = bento.mute,
            modifier = Modifier.padding(start = 10.dp),
        )
    }
}

@Composable
private fun MessageCard(text: String, hot: Boolean, onClose: (() -> Unit)? = null) {
    val bento = LocalBento.current
    BentoCard(Modifier.fillMaxWidth(), background = if (hot) bento.hot else bento.surf, radius = 20.dp, onClick = onClose, padding = PaddingValues(14.dp)) {
        Text(text, style = BentoType.small, color = if (hot) bento.hotFg else bento.mute)
    }
}

@Composable
private fun AlertKindCard(spec: AlertSpec, editor: AlertEditor, all: Boolean, onAskDelete: () -> Unit) {
    val bento = LocalBento.current
    val draft = editor.draft(spec)
    val saving = (editor.saving[spec.name] ?: 0) > 0
    val targets = if (all) editor.allTargets(spec.name) else emptySet()
    // "All systems" without overwrite can only add the kind where it is missing.
    val canEnable = !all || targets.isNotEmpty()
    val title = stringResource(alertTitle(spec.name))

    BentoCard(
        Modifier.fillMaxWidth(),
        background = if (draft.enabled) bento.surf else bento.surf.copy(alpha = 0.6f),
        radius = 20.dp,
        padding = PaddingValues(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(
                    value = draft.enabled,
                    enabled = canEnable || draft.enabled,
                    role = Role.Switch,
                    onValueChange = { on ->
                        if (!on && all && editor.overwrite && editor.countOf(spec.name) > 0) onAskDelete()
                        else editor.setEnabled(spec, on)
                    },
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(title, style = BentoType.title(15.sp), color = bento.ink)
                alertDescription(spec.name)?.let { Text(stringResource(it), style = BentoType.small, color = bento.mute) }
                if (all) {
                    Text(
                        stringResource(R.string.alert_editor_count, editor.countOf(spec.name), editor.systems.size),
                        style = BentoType.smallStrong,
                        color = bento.mute,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    if (!canEnable && !draft.enabled) {
                        Text(stringResource(R.string.alert_editor_all_have_it), style = BentoType.small, color = bento.mute)
                    }
                }
            }
            if (saving) {
                CircularProgressIndicator(color = bento.mute, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(10.dp))
            }
            Switch(
                checked = draft.enabled,
                onCheckedChange = null,
                enabled = canEnable || draft.enabled,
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
        if (draft.enabled) {
            if (spec.choices.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                ChipRow(
                    spec.choices.map { stringResource(alertChoiceLabel(it)) },
                    // The hub reads any other value as the first choice.
                    spec.choices.indexOf(draft.value).coerceAtLeast(0),
                    { editor.edit(spec, value = spec.choices[it], commit = true) },
                )
            }
            if (spec.hasThreshold) {
                // Past its usual end, the slider covers the whole range and stays so while the sheet is open.
                var wide by remember(editor.target) { mutableStateOf(false) }
                if (draft.value > spec.sliderMax) wide = true
                Spacer(Modifier.height(8.dp))
                ValueControl(
                    label = stringResource(
                        when {
                            spec.name == "NetworkMonitorCert" -> R.string.alert_editor_within
                            spec.below -> R.string.alert_editor_below
                            else -> R.string.alert_editor_above
                        },
                    ),
                    valueText = alertThreshold(spec.name, draft.value),
                    value = draft.value,
                    range = spec.min..(if (wide) spec.max else spec.sliderMax),
                    max = spec.max,
                    step = spec.step,
                    a11yName = title,
                    onChange = { v, delay -> editor.edit(spec, value = v, commit = delay != null, delayMs = delay ?: 0) },
                    onFinish = { editor.commit(spec) },
                )
            }
            if (spec.hasDuration) {
                Spacer(Modifier.height(4.dp))
                ValueControl(
                    label = stringResource(R.string.alert_editor_for),
                    valueText = stringResource(R.string.alert_editor_minutes, draft.minutes),
                    value = draft.minutes.toDouble(),
                    range = AlertSpec.MIN_DURATION.toDouble()..AlertSpec.MAX_DURATION.toDouble(),
                    max = AlertSpec.MAX_DURATION.toDouble(),
                    step = 1.0,
                    a11yName = stringResource(R.string.alert_editor_duration_a11y, title),
                    onChange = { v, delay -> editor.edit(spec, minutes = Math.round(v).toInt(), commit = delay != null, delayMs = delay ?: 0) },
                    onFinish = { editor.commit(spec) },
                )
            }
        }
    }
}

/**
 * A label, a value with − / + steppers and a slider. [onChange] gets the new value and, when it
 * should be sent, the pause before sending (steppers); a slider sends through [onFinish] on release.
 * The steppers go up to [max], which may be past the end of the slider's [range].
 */
@Composable
private fun ValueControl(
    label: String,
    valueText: String,
    value: Double,
    range: ClosedFloatingPointRange<Double>,
    max: Double,
    step: Double,
    a11yName: String,
    onChange: (value: Double, sendAfterMs: Long?) -> Unit,
    onFinish: () -> Unit,
) {
    val bento = LocalBento.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = BentoType.small, color = bento.mute, modifier = Modifier.weight(1f))
        StepButton(BentoIcons.Minus, stringResource(R.string.action_decrease, a11yName), value > range.start) {
            onChange(value - step, STEPPER_DEBOUNCE_MS)
        }
        Text(
            valueText,
            style = BentoType.label,
            color = bento.ink,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 72.dp),
        )
        StepButton(BentoIcons.Plus, stringResource(R.string.action_increase, a11yName), value < max) {
            onChange(value + step, STEPPER_DEBOUNCE_MS)
        }
    }
    Slider(
        value = value.toFloat(),
        onValueChange = { onChange(it.toDouble(), null) },
        onValueChangeFinished = onFinish,
        valueRange = range.start.toFloat()..range.endInclusive.toFloat(),
        colors = SliderDefaults.colors(
            thumbColor = bento.accent,
            activeTrackColor = bento.accent,
            inactiveTrackColor = bento.track,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 4.dp)
            .semantics {
                contentDescription = a11yName
                stateDescription = valueText
            },
    )
}

@Composable
private fun StepButton(icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    val bento = LocalBento.current
    Box(
        Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (enabled) bento.track else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (enabled) bento.ink else bento.mute, modifier = Modifier.size(18.dp))
    }
}
