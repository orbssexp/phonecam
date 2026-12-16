package com.orbssexp.phonecam.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.orbssexp.phonecam.R

/** One plain sentence explaining why, shown before the system permission dialog. */
@Composable
fun RationaleScreen(
    whyRes: Int,
    skippable: Boolean,
    onContinue: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
        Text(stringResource(whyRes), style = MaterialTheme.typography.bodyLarge)
        Button(onClick = onContinue, Modifier.fillMaxWidth()) { Text(stringResource(R.string.perm_continue)) }
        if (skippable) {
            OutlinedButton(onClick = onSkip, Modifier.fillMaxWidth()) { Text(stringResource(R.string.perm_skip)) }
        }
    }
}

@Composable
fun CameraDeniedScreen(onOpenSettings: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
        Text(stringResource(R.string.perm_denied_title), style = MaterialTheme.typography.headlineMedium)
        Text(stringResource(R.string.perm_denied_body), style = MaterialTheme.typography.bodyLarge)
        Button(onClick = onOpenSettings, Modifier.fillMaxWidth()) { Text(stringResource(R.string.perm_open_settings)) }
    }
}
