package app.matthieu.beszelservermonitor.ui.screens.disks

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.matthieu.beszelservermonitor.R
import app.matthieu.beszelservermonitor.data.model.SmartAttribute
import app.matthieu.beszelservermonitor.data.model.SmartDeviceRecord
import app.matthieu.beszelservermonitor.ui.Format
import app.matthieu.beszelservermonitor.ui.components.BentoCard
import app.matthieu.beszelservermonitor.ui.components.EmptyCard
import app.matthieu.beszelservermonitor.ui.components.ErrorCard
import app.matthieu.beszelservermonitor.ui.components.Loading
import app.matthieu.beszelservermonitor.ui.components.MetaText
import app.matthieu.beszelservermonitor.ui.theme.BentoType
import app.matthieu.beszelservermonitor.ui.theme.LocalBento

data class SmartSheetState(
    val device: SmartDeviceRecord,
    val loading: Boolean = true,
    val attributes: List<SmartAttribute> = emptyList(),
    val error: String? = null,
)

/** The web UI's S.M.A.R.T. dialog: the disk's identity, then every attribute the agent sent. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartSheet(state: SmartSheetState, onRetry: () -> Unit, onDismiss: () -> Unit) {
    val bento = LocalBento.current
    val d = state.device
    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
                    Text(d.name.removePrefix("/dev/"), style = BentoType.title(19.sp), color = bento.ink)
                    if (d.model.isNotBlank()) Text(d.model, style = BentoType.small, color = bento.mute)
                }
            }
            item {
                KeyValueCard(
                    listOfNotNull(
                        stringResource(R.string.smart_status) to
                            (if (d.healthy) stringResource(R.string.smart_healthy) else d.state.ifBlank { stringResource(R.string.smart_unknown) }),
                        d.serial.ifBlank { null }?.let { stringResource(R.string.smart_serial) to it },
                        d.firmware.ifBlank { null }?.let { stringResource(R.string.smart_firmware) to it },
                        d.type.ifBlank { null }?.let { stringResource(R.string.smart_type) to it.uppercase() },
                        d.capacity.takeIf { it > 0 }?.let { stringResource(R.string.smart_capacity) to Format.bytes(it) },
                        d.temp.takeIf { it > 0 }?.let { stringResource(R.string.metric_temperature) to Format.temp(it) },
                        d.hours.takeIf { it > 0 }?.let { stringResource(R.string.smart_power_on) to stringResource(R.string.smart_hours_value, it) },
                        d.cycles.takeIf { it > 0 }?.let { stringResource(R.string.smart_power_cycles) to it.toString() },
                    ),
                )
            }
            item { SectionTitle(stringResource(R.string.smart_attributes)) }
            when {
                state.loading -> item { Box(Modifier.fillMaxWidth().height(160.dp)) { Loading() } }
                state.error != null -> item { ErrorCard(state.error, onRetry) }
                state.attributes.isEmpty() -> item { EmptyCard(stringResource(R.string.smart_attributes_empty)) }
                else -> item { AttributeTable(state.attributes) }
            }
        }
    }
}

@Composable
private fun AttributeTable(attributes: List<SmartAttribute>) {
    val bento = LocalBento.current
    // NVMe counters have no ID: the column is dropped rather than filled with zeros.
    val ids = attributes.any { it.id > 0 }
    BentoCard(Modifier.fillMaxWidth(), radius = 22.dp, padding = PaddingValues(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            if (ids) Text(stringResource(R.string.smart_col_id), style = BentoType.smallStrong, color = bento.mute, modifier = Modifier.width(34.dp))
            Text(stringResource(R.string.smart_col_attribute), style = BentoType.smallStrong, color = bento.mute, modifier = Modifier.weight(1f))
            Text(stringResource(R.string.smart_col_raw), style = BentoType.smallStrong, color = bento.mute)
        }
        attributes.forEach { a ->
            HorizontalDivider(color = bento.track, modifier = Modifier.padding(horizontal = 16.dp))
            AttributeRow(a, ids)
        }
    }
}

@Composable
private fun AttributeRow(a: SmartAttribute, ids: Boolean) {
    val bento = LocalBento.current
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (a.failing) Modifier.background(bento.hot) else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (ids) {
            Text(
                if (a.id > 0) a.id.toString() else "",
                style = BentoType.mono,
                color = bento.mute,
                modifier = Modifier.width(34.dp),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(a.name.replace('_', ' '), style = BentoType.smallStrong, color = bento.ink)
            if (a.hasNormalised) {
                MetaText(
                    listOf(
                        stringResource(R.string.smart_attr_value, a.value),
                        stringResource(R.string.smart_attr_worst, a.worst),
                        stringResource(R.string.smart_attr_threshold, a.threshold),
                    ),
                    style = BentoType.small,
                    color = bento.mute,
                )
            }
            if (a.failing) {
                Text(
                    if (a.whenFailed.isNotBlank()) stringResource(R.string.smart_attr_failed, a.whenFailed) else stringResource(R.string.smart_attr_below),
                    style = BentoType.smallStrong,
                    color = bento.hotFg,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        // Raw strings such as "37 (Min/Max 20/45)" wrap instead of squeezing the name.
        Text(a.rawText, style = BentoType.mono, color = bento.ink, textAlign = TextAlign.End, modifier = Modifier.widthIn(max = 140.dp))
    }
}
