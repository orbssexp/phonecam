package com.orbssexp.phonecam.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.orbssexp.phonecam.R
import com.orbssexp.phonecam.UpdateStage

/** Shown only while AppState.updateBanner holds a version. */
@Composable
fun UpdateBanner(version: String?, stage: UpdateStage, onUpdate: () -> Unit, modifier: Modifier = Modifier) {
    if (version == null) return
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.update_available), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.update_version, version),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(onClick = onUpdate, enabled = stage != UpdateStage.DOWNLOADING) {
                Text(stringResource(R.string.update_button))
            }
        }
        when (stage) {
            UpdateStage.NEEDS_PERMISSION -> Text(stringResource(R.string.update_needs_permission), style = MaterialTheme.typography.bodySmall)
            UpdateStage.DOWNLOADING -> Text(stringResource(R.string.update_downloading), style = MaterialTheme.typography.bodySmall)
            UpdateStage.IDLE -> {}
        }
    }
}
