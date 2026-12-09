package com.sequmio.givlse

import androidx.compose.ui.res.stringResource

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sequmio.givlse.data.ResultReturnStatus

private val PermissionGreen = Color(0xFF28CF87)
private val PermissionRed = Color(0xFFFF697F)

@Composable
private fun PermissionSwitch(checked: Boolean, onClick: (() -> Unit)?, label: String) {
    Switch(checked = checked, onCheckedChange = onClick?.let { action -> { _: Boolean -> action() } },
        modifier = Modifier.padding(start = 8.dp).semantics { contentDescription = label },
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White, checkedTrackColor = PermissionGreen,
            uncheckedThumbColor = Color.White, uncheckedTrackColor = SeqColors.CardRaised,
            uncheckedBorderColor = SeqColors.Border,
            disabledCheckedThumbColor = Color.White, disabledCheckedTrackColor = PermissionGreen
        ))
}

@Composable
private fun PermissionAction(title: String, tint: Color, icon: ImageVector,
    onClick: () -> Unit, enabled: Boolean = true) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        onClick = onClick, enabled = enabled,
        modifier = Modifier.fillMaxWidth(), shape = shape,
        color = tint.copy(alpha = if (enabled) .12f else .05f),
        contentColor = if (enabled) tint else SeqColors.Muted,
        border = BorderStroke(1.dp, tint.copy(alpha = if (enabled) .8f else .2f))
    ) {
        Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, null, Modifier.size(22.dp))
            Text(title, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Icon(Icons.Outlined.ChevronRight, null, Modifier.size(22.dp))
        }
    }
}

@Composable
private fun PermissionHeading(title: String, description: String? = null) {
    Text(title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
    if (description != null) Text(description, color = SeqColors.Muted, fontSize = 13.sp)
}

/** Compact status cards. Switches display actual consent or Android/observed state. */
@Composable
internal fun SequmioAccessSetup(
    ready: Boolean,
    systemEnabled: Boolean,
    notificationsGranted: Boolean,
    returnStatus: ResultReturnStatus,
    returnHintDismissed: Boolean,
    onReturnHintDismissed: (Boolean) -> Unit,
    consent: Boolean,
    onConsent: () -> Unit,
    onAppInfo: () -> Unit,
    onAccessibility: () -> Unit,
    onRetryConnection: () -> Unit,
    onNotifications: () -> Unit,
    onDisplaySettings: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }
    var showConsent by remember { mutableStateOf(false) }
    val manufacturer = Build.MANUFACTURER.lowercase(java.util.Locale.ROOT)
    val miui = manufacturer in setOf("xiaomi", "redmi", "poco")
    val manualPath = when (manufacturer) {
        "samsung" -> "Installed apps → Sequmio Runner"
        "xiaomi", "redmi", "poco" -> "Downloaded apps → Sequmio Runner"
        else -> "Downloaded / Installed apps → Sequmio Runner"
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SeqTopBar(stringResource(R.string.loc_permissions), onBack)

        SeqCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        PermissionHeading(stringResource(R.string.loc_consent_heading),
                            stringResource(R.string.loc_consent_required))
                        SeqTextButton(onClick = { showConsent = true }) { Text(stringResource(R.string.loc_full_consent)) }
                    }
                    PermissionSwitch(consent, if (consent) null else ({ showConsent = true }), stringResource(R.string.loc_your_consent))
                }
            }
        }

        SeqCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PermissionHeading(stringResource(R.string.loc_android_access_heading), stringResource(R.string.loc_runner_not_visible))
                Text(manualPath, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                PermissionAction(
                    if (systemEnabled) stringResource(R.string.loc_runner_enabled) else stringResource(R.string.loc_enable_runner),
                    if (systemEnabled) PermissionGreen else PermissionRed,
                    if (systemEnabled) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                    onClick = onAccessibility, enabled = consent
                )
                val active = ready && systemEnabled
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(SeqColors.CardRaised).padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.loc_runner_status_lower), modifier = Modifier.weight(1f),
                        color = SeqColors.Muted, fontSize = 13.sp)
                    Text(if (active) stringResource(R.string.loc_active) else stringResource(R.string.loc_not_active), fontWeight = FontWeight.SemiBold,
                        color = if (active) PermissionGreen else PermissionRed, fontSize = 14.sp)
                }
                if (!consent) Text(stringResource(R.string.loc_consent_first), color = SeqColors.Muted, fontSize = 12.sp)
                if (consent && systemEnabled && !active) {
                    SeqTextButton(onClick = onRetryConnection) { Text(stringResource(R.string.ui_retry_connection)) }
                }
                if (!systemEnabled && consent && Build.VERSION.SDK_INT >= 33) {
                    Text(stringResource(R.string.loc_manual_apk_info),
                        color = SeqColors.Muted, fontSize = 12.sp)
                    SeqTextButton(onClick = onAppInfo) { Text(stringResource(R.string.loc_manual_app_info)) }
                }
            }
        }

        SeqCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    PermissionHeading(stringResource(R.string.loc_notifications_heading), stringResource(R.string.loc_notifications_info))
                }
                PermissionSwitch(notificationsGranted, onNotifications, stringResource(R.string.loc_notifications))
            }
        }

        SeqCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        PermissionHeading(stringResource(R.string.loc_return_heading), stringResource(R.string.loc_return_info))
                    }
                    PermissionSwitch(returnStatus == ResultReturnStatus.CONFIRMED, onAppInfo, stringResource(R.string.loc_automatic_return))
                }
                Text(when (returnStatus) {
                    ResultReturnStatus.CONFIRMED -> stringResource(R.string.loc_return_confirmed)
                    ResultReturnStatus.NOT_OBSERVED -> stringResource(R.string.loc_return_unobserved)
                    ResultReturnStatus.UNKNOWN -> stringResource(R.string.loc_return_unknown)
                }, color = when (returnStatus) {
                    ResultReturnStatus.CONFIRMED -> PermissionGreen
                    ResultReturnStatus.NOT_OBSERVED -> PermissionRed
                    ResultReturnStatus.UNKNOWN -> SeqColors.Muted
                }, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                if (miui) {
                    Text(stringResource(R.string.loc_app_other_permissions), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(stringResource(R.string.loc_background_windows),
                        fontWeight = FontWeight.Bold, fontSize = 13.sp, color = SeqColors.Text)
                }
                Text(stringResource(R.string.loc_switch_app_info),
                    color = SeqColors.Muted, fontSize = 12.sp)
                if (returnStatus != ResultReturnStatus.CONFIRMED) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.loc_show_recommendation), modifier = Modifier.weight(1f),
                            color = SeqColors.Muted, fontSize = 12.sp)
                        Switch(checked = !returnHintDismissed,
                            onCheckedChange = { onReturnHintDismissed(!it) },
                            colors = SwitchDefaults.colors(checkedTrackColor = SeqColors.PrimaryAction))
                    }
                }
            }
        }

        SeqCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PermissionHeading(stringResource(R.string.loc_timeout_heading), stringResource(R.string.loc_timeout_info))
                PermissionAction(stringResource(R.string.loc_open_timeout_settings), SeqColors.Primary,
                    Icons.Outlined.PhoneAndroid, onDisplaySettings)
            }
        }
    }
    if (showConsent) {
        AlertDialog(onDismissRequest = { showConsent = false },
            title = { Text(stringResource(R.string.loc_access_consent)) },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Sequmio uses Accessibility to launch selected apps, detect active " +
                        "windows and perform user-approved automated UI tests. While " +
                        "a scenario runs, Sequmio can inspect visible UI text, view IDs, " +
                        "and accessibility descriptions, and perform taps, swipes, Back " +
                        "and predefined text input. A scripted clipboard step may replace the clipboard with test text configured by the scenario author; Sequmio does not read existing clipboard contents. It never auto-approves permission dialogs. " +
                        "An optional movable indicator shows the test mode and progress over the selected app only during a run.",
                    color = SeqColors.Muted, fontSize = 14.sp
                )
                Text(
                    "You can also explicitly start a local UI recorder for your own " +
                        "app. It captures event selectors and approximate scroll actions " +
                        "as editable scenario steps; text input is saved as a placeholder " +
                        "instead of collecting the characters typed. Password fields are " +
                        "excluded. The recorder stores no raw touches, screenshots or video. " +
                        "Separately, optional Screenshot Evidence can capture a failed test's app window " +
                        "only with additional explicit consent to automatic transfer to the tested app developer. " +
                        "You decide whether to publish the edited scenario to Firebase.",
                    color = SeqColors.Muted, fontSize = 14.sp
                )

                    if (!consent) Text(stringResource(R.string.loc_access_understand),
                        fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            },
            confirmButton = {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!consent) {
                        SeqDialogButton(secondary = true, onClick = { showConsent = false },
                            modifier = Modifier.weight(1f)) { Text(stringResource(R.string.ui_cancel)) }
                        SeqDialogButton(onClick = { onConsent(); showConsent = false },
                            modifier = Modifier.weight(1f)) { Text(stringResource(R.string.loc_agree)) }
                    } else SeqDialogButton(onClick = { showConsent = false },
                        modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ui_close)) }
                }
            })
    }
}
