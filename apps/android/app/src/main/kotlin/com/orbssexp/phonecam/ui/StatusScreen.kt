package com.orbssexp.phonecam.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.orbssexp.phonecam.R
import com.orbssexp.phonecam.UiState
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun StatusScreen(
    ui: UiState,
    updateBanner: @Composable () -> Unit,
    onStartStop: () -> Unit,
    onUnpair: () -> Unit,
    onShareLog: () -> Unit,
    onViewLog: () -> Unit,
    onBatterySettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        updateBanner()
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
        Field(
            R.string.status_connection,
            stringResource(
                when {
                    !ui.streaming -> R.string.status_stopped
                    ui.desktopConnected -> R.string.status_connected
                    else -> R.string.status_waiting
                },
            ),
        )
        Field(R.string.status_lens, ui.lens.ifEmpty { stringResource(R.string.status_unknown) })
        Field(
            R.string.status_quality,
            if (ui.width > 0) {
                stringResource(R.string.status_quality_value, ui.width, ui.height, String.format(Locale.US, "%.0f", ui.fps))
            } else {
                stringResource(R.string.status_unknown)
            },
        )
        Field(
            R.string.status_battery,
            ui.battery?.let { stringResource(R.string.status_battery_value, (it * 100).roundToInt()) }
                ?: stringResource(R.string.status_unknown),
        )
        Button(onClick = onStartStop, Modifier.fillMaxWidth()) {
            Text(stringResource(if (ui.streaming) R.string.status_stop else R.string.status_start))
        }
        Text(
            stringResource(R.string.status_battery_tip),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onBatterySettings) { Text(stringResource(R.string.status_battery_tip_action)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onShareLog) { Text(stringResource(R.string.status_share_log)) }
            OutlinedButton(onClick = onViewLog) { Text(stringResource(R.string.status_view_log)) }
        }
        OutlinedButton(onClick = onUnpair, Modifier.fillMaxWidth()) { Text(stringResource(R.string.status_unpair)) }
    }
}

@Composable
private fun Field(label: Int, value: String) {
    Column {
        Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
