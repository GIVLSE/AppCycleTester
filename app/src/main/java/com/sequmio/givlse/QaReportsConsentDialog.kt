package com.sequmio.givlse

import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sequmio.givlse.data.CloudUploadPrefs
import com.sequmio.givlse.data.EvidenceStore

/** Called only after an explicit, informed choice in the sharing dialog.
 * Never migrates or grants screenshot consent from an existing QA Reports flag.
 */
internal fun enableQaSharing(context: Context, uid: String, includeEvidence: Boolean): Boolean {
    if (includeEvidence && Build.VERSION.SDK_INT < 34) return false
    return try {
        val reports = CloudUploadPrefs(context)
        if (!reports.setFor(uid, true)) return false
        val evidence = EvidenceStore(context)
        if (includeEvidence || evidence.consent(uid)) evidence.setEnabled(uid, includeEvidence)
        reports.enabledFor(uid) && evidence.consent(uid) == includeEvidence
    } catch (_: Exception) {
        false
    }
}

/** Primary action enables both after disclosure; metadata-only is always available. */
@Composable
internal fun QaReportsConsentDialog(onDismiss: () -> Unit, onEnable: (Boolean) -> Boolean) {
    val supportsEvidence = Build.VERSION.SDK_INT >= 34
    var error by remember { mutableStateOf(false) }
    fun submit(withEvidence: Boolean) {
        if (!onEnable(withEvidence)) error = true
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enable QA Reports") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("QA Reports", fontWeight = FontWeight.SemiBold)
                Text("Community testing requires automatic QA reports. After a test, Sequmio sends the tested app's developer your tester account ID, device model, Android and app version, scenario and step outcomes, and timings via Firebase. Metadata contains no screenshots or typed text.")
                Text("Screenshot Evidence (optional)", fontWeight = FontWeight.SemiBold)
                if (supportsEvidence) {
                    Text("With your agreement, a failed required assertion captures the tested app's window and automatically sends the image to its developer via Firebase, without individual review. Screenshots may contain personal or confidential information. Use only test accounts and non-sensitive data.")
                    Text("Android 14+. Protected windows and detected editable/password fields are skipped. Pending images expire after 24 hours. Disable screenshot sharing separately in Settings at any time.",
                        fontSize = 12.sp, color = SeqColors.Muted)
                } else {
                    Text("Automatic screenshots are unavailable on this Android version. QA Reports can still be enabled.", color = SeqColors.Muted)
                }
                Text("You can disable sharing in Settings and continue local testing.", fontSize = 12.sp, color = SeqColors.Muted)
                if (error) Text("Could not save all selected sharing settings. Check your account and retry.", color = SeqColors.Error)
            }
        },
        confirmButton = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SeqDialogButton(onClick = { submit(supportsEvidence) }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (supportsEvidence) "Agree & enable both" else "Enable QA Reports")
                }
                if (supportsEvidence) SeqDialogButton(secondary = true, onClick = { submit(false) },
                    modifier = Modifier.fillMaxWidth()) { Text("QA Reports only") }
                SeqDialogButton(secondary = true, onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
            }
        }
    )
}
