package com.sequmio.givlse

import androidx.compose.ui.res.stringResource

import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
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

/** Primary action confirms metadata sharing; screenshot sharing is a separate opt-in. */
@Composable
internal fun QaReportsConsentDialog(onDismiss: () -> Unit, initialEvidence: Boolean = false, onEnable: (Boolean) -> Boolean) {
    val supportsEvidence = Build.VERSION.SDK_INT >= 34
    var error by remember { mutableStateOf(false) }
    var includeEvidence by remember { mutableStateOf(supportsEvidence && initialEvidence) }
    fun submit(withEvidence: Boolean) {
        if (!onEnable(withEvidence)) error = true
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_enable_reports)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("QA Reports", fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.ui_reports_consent))
                Text(stringResource(R.string.ui_evidence_optional_title), fontWeight = FontWeight.SemiBold)
                if (supportsEvidence) {
                    Text(stringResource(R.string.ui_evidence_consent))
                    Text(stringResource(R.string.ui_evidence_limits),
                        fontSize = 12.sp, color = SeqColors.Muted)
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(checked = includeEvidence, onCheckedChange = { includeEvidence = it })
                        Text(stringResource(R.string.ui_evidence_agree))
                    }
                } else {
                    Text(stringResource(R.string.ui_evidence_unavailable), color = SeqColors.Muted)
                }
                Text(stringResource(R.string.ui_disable_sharing_info), fontSize = 12.sp, color = SeqColors.Muted)
                if (error) Text(stringResource(R.string.ui_sharing_error), color = SeqColors.Error)
            }
        },
        confirmButton = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SeqDialogButton(onClick = { submit(includeEvidence) }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (includeEvidence) stringResource(R.string.ui_agree_both) else stringResource(R.string.ui_agree_reports))
                }
                SeqDialogButton(secondary = true, onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ui_not_now)) }
            }
        }
    )
}
