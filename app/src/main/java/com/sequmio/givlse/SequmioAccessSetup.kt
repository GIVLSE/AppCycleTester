package com.sequmio.givlse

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
        SeqTopBar("Permissions", onBack)

        SeqCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        PermissionHeading("1. Your consent",
                            "Required before using Runner and automation features.")
                        SeqTextButton(onClick = { showConsent = true }) { Text("Full consent text") }
                    }
                    PermissionSwitch(consent, if (consent) null else ({ showConsent = true }), "Your consent")
                }
            }
        }

        SeqCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PermissionHeading("2. Android Accessibility", "If Runner is not visible, open:")
                Text(manualPath, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                PermissionAction(
                    if (systemEnabled) "Sequmio Runner enabled" else "Enable Sequmio Runner",
                    if (systemEnabled) PermissionGreen else PermissionRed,
                    if (systemEnabled) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                    onClick = onAccessibility, enabled = consent
                )
                val active = ready && systemEnabled
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(SeqColors.CardRaised).padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Runner status", modifier = Modifier.weight(1f),
                        color = SeqColors.Muted, fontSize = 13.sp)
                    Text(if (active) "Active" else "Not active", fontWeight = FontWeight.SemiBold,
                        color = if (active) PermissionGreen else PermissionRed, fontSize = 14.sp)
                }
                if (!consent) Text("Provide consent first.", color = SeqColors.Muted, fontSize = 12.sp)
                if (consent && systemEnabled && !active) {
                    SeqTextButton(onClick = onRetryConnection) { Text("Retry connection") }
                }
                if (!systemEnabled && consent && Build.VERSION.SDK_INT >= 33) {
                    Text("Manual APK only: if access is blocked, allow restricted settings in App info.",
                        color = SeqColors.Muted, fontSize = 12.sp)
                    SeqTextButton(onClick = onAppInfo) { Text("App info (manual APK only)") }
                }
            }
        }

        SeqCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    PermissionHeading("3. Notifications", "Show Runner status and quick actions. Tap to manage.")
                }
                PermissionSwitch(notificationsGranted, onNotifications, "Notifications")
            }
        }

        SeqCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        PermissionHeading("4. Automatic return", "Optional. Reopen Sequmio after a run.")
                    }
                    PermissionSwitch(returnStatus == ResultReturnStatus.CONFIRMED, onAppInfo, "Automatic return")
                }
                Text(when (returnStatus) {
                    ResultReturnStatus.CONFIRMED -> "Confirmed by last run"
                    ResultReturnStatus.NOT_OBSERVED -> "Return not observed"
                    ResultReturnStatus.UNKNOWN -> "Not verified yet"
                }, color = when (returnStatus) {
                    ResultReturnStatus.CONFIRMED -> PermissionGreen
                    ResultReturnStatus.NOT_OBSERVED -> PermissionRed
                    ResultReturnStatus.UNKNOWN -> SeqColors.Muted
                }, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                if (miui) {
                    Text("App info → Other permissions", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("Open new windows while running in the background",
                        fontWeight = FontWeight.Bold, fontSize = 13.sp, color = SeqColors.Text)
                }
                Text("Switch opens App info. Status reflects the last test run.",
                    color = SeqColors.Muted, fontSize = 12.sp)
                if (returnStatus != ResultReturnStatus.CONFIRMED) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Show Runner recommendation", modifier = Modifier.weight(1f),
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
                PermissionHeading("5. Screen timeout", "Prevent the screen from turning off during long tests.")
                PermissionAction("Open Android screen timeout settings", SeqColors.Primary,
                    Icons.Outlined.PhoneAndroid, onDisplaySettings)
            }
        }
    }
    if (showConsent) {
        AlertDialog(onDismissRequest = { showConsent = false },
            title = { Text("Accessibility consent") },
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

                    if (!consent) Text("I understand this access and agree to its use for testing.",
                        fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            },
            confirmButton = {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!consent) {
                        SeqDialogButton(secondary = true, onClick = { showConsent = false },
                            modifier = Modifier.weight(1f)) { Text("Cancel") }
                        SeqDialogButton(onClick = { onConsent(); showConsent = false },
                            modifier = Modifier.weight(1f)) { Text("Agree") }
                    } else SeqDialogButton(onClick = { showConsent = false },
                        modifier = Modifier.fillMaxWidth()) { Text("Close") }
                }
            })
    }
}
