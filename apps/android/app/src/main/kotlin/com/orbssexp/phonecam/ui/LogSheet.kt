package com.orbssexp.phonecam.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.orbssexp.phonecam.R
import com.orbssexp.phonecam.protocol.Redact

/** Last log lines, redacted again here so nothing sensitive can be drawn. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogSheet(lines: List<String>, onShare: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.log_title), style = MaterialTheme.typography.titleMedium)
            Column(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                if (lines.isEmpty()) {
                    Text(stringResource(R.string.log_empty), style = MaterialTheme.typography.bodySmall)
                } else {
                    lines.forEach { Text(Redact.line(it), style = MaterialTheme.typography.bodySmall) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onShare) { Text(stringResource(R.string.status_share_log)) }
                OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.log_close)) }
            }
        }
    }
}
