package com.sequmio.givlse

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

/** Explicit metadata consent; never grants Screenshot Evidence. */
@Composable
internal fun QaReportsConsentDialog(onDismiss: () -> Unit, onEnable: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enable QA Reports") },
        text = { Text("Community testing requires automatic QA reports. After a test, Sequmio sends the tested app's developer your tester account ID, device model, Android and app version, scenario and step outcomes, and timings via Firebase. Reports do not include screenshots, screen contents or typed text. Screenshot sharing requires separate consent. You can disable reports in Settings and continue local testing.") },
        confirmButton = { SeqTextButton(onClick = onEnable) { Text("Enable QA Reports") } },
        dismissButton = { SeqTextButton(onClick = onDismiss) { Text("Not now") } }
    )
}
