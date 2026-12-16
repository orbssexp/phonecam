package com.orbssexp.phonecam.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.orbssexp.phonecam.R

@Composable
fun PairScreen(
    updateBanner: @Composable () -> Unit,
    errorRes: Int?,
    onScan: () -> Unit,
    onLink: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var pasted by rememberSaveable { mutableStateOf("") }
    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        updateBanner()
        Text(stringResource(R.string.pair_title), style = MaterialTheme.typography.headlineMedium)
        Text(
            stringResource(R.string.pair_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = onScan, Modifier.fillMaxWidth()) { Text(stringResource(R.string.pair_scan)) }
        OutlinedTextField(
            value = pasted,
            onValueChange = { pasted = it },
            label = { Text(stringResource(R.string.pair_paste_label)) },
            singleLine = true,
            isError = errorRes != null,
            modifier = Modifier.fillMaxWidth(),
        )
        if (errorRes != null) {
            Text(stringResource(errorRes), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        OutlinedButton(
            onClick = { onLink(pasted); pasted = "" },
            Modifier.fillMaxWidth(),
            enabled = pasted.isNotBlank(),
        ) { Text(stringResource(R.string.pair_paste_button)) }
    }
}
