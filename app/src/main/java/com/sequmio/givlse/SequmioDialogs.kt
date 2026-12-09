package com.sequmio.givlse

import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sequmio.givlse.model.InstalledApp
import com.sequmio.givlse.model.TestTarget
import com.sequmio.givlse.model.ExecutionMode
import com.sequmio.givlse.model.ExecutionPolicy
import com.sequmio.givlse.data.JoinedPlanSync
import com.sequmio.givlse.data.ScenarioCodec
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch

internal fun targetTimeLabel(seconds: Int): String =
    if (seconds >= 60)
        (seconds / 60).toString() + "m " + (seconds % 60).toString() + "s"
    else seconds.toString() + "s"

internal fun executionLabel(target: TestTarget): String = when (target.executionMode) {
    ExecutionMode.FIXED_DURATION -> "Manual Test · " + targetTimeLabel(target.durationSeconds)
    ExecutionMode.RUN_TEST_CASES -> "Test cases · " + targetTimeLabel(
        runCatching { ScenarioCodec.selectCases(target.scenarioJson.orEmpty(), target.packageName, target.selectedCaseKeys)
            .sumOf { it.totalDurationSec } }.getOrDefault(target.durationSeconds)) + " est."
    ExecutionMode.LOOP_TEST_CASES -> targetTimeLabel(target.durationSeconds) + " · Loop"
}

internal fun scenarioTimingLabel(target: TestTarget): String? {
    if (target.executionMode == ExecutionMode.FIXED_DURATION) return null
    JoinedPlanSync.automaticIssue(target)?.let { return it }
    val cases = runCatching {
        ScenarioCodec.selectCases(target.scenarioJson.orEmpty(), target.packageName, target.selectedCaseKeys)
    }.getOrElse { return "Review test case selection" }
    val timeouts = cases.map { ExecutionPolicy.timeout(it.totalDurationSec, target.scenarioTimeoutSeconds) }
    val min = timeouts.minOrNull() ?: return null
    val max = timeouts.maxOrNull() ?: min
    return "Timeout: " + targetTimeLabel(min) +
        (if (max != min) "–" + targetTimeLabel(max) else "") + " / case"
}

@Composable
internal fun SequmioDurationDialog(
    target: TestTarget, onDismiss: () -> Unit, onSave: (TestTarget) -> Unit
) {
    val parsed = remember(target.scenarioJson, target.packageName) {
        runCatching { ScenarioCodec.parseAll(target.scenarioJson.orEmpty(), target.packageName) }
    }
    val cases = parsed.getOrDefault(emptyList())
    val allKeys = cases.mapIndexed { i, spec -> ScenarioCodec.caseKey(i, spec) }
    var selectedKeys by remember(target) { mutableStateOf(
        target.selectedCaseKeys?.toSet()?.intersect(allKeys.toSet()) ?: allKeys.toSet()) }
    var mode by remember(target) { mutableStateOf(target.executionMode) }
    var seconds by remember(target) { mutableStateOf(target.durationSeconds.coerceIn(1, 7200)) }
    var auto by remember(target) { mutableStateOf(target.scenarioTimeoutSeconds == 0) }
    var manual by remember(target) { mutableStateOf(
        if (target.scenarioTimeoutSeconds > 0) target.scenarioTimeoutSeconds.toString() else "300") }
    val timeout = manual.toIntOrNull()
    fun adjust(delta: Int) { seconds = (seconds + delta).coerceIn(1, 7200) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(target.label) },
        containerColor = SeqColors.CardRaised,
        titleContentColor = SeqColors.Text,
        textContentColor = SeqColors.Text,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.ui_execution_mode))
                if (!target.scenarioJson.isNullOrBlank() && parsed.isFailure)
                    Text(stringResource(R.string.audit_invalid_cases, parsed.exceptionOrNull()?.message ?: stringResource(R.string.audit_review_source)),
                        color = SeqColors.Error, fontSize = 12.sp)
                listOf(ExecutionMode.FIXED_DURATION to stringResource(R.string.extra_manual_mode),
                    ExecutionMode.RUN_TEST_CASES to stringResource(R.string.extra_run_cases),
                    ExecutionMode.LOOP_TEST_CASES to stringResource(R.string.extra_loop_cases)).forEach { (option, label) ->
                    val available = option == ExecutionMode.FIXED_DURATION || cases.isNotEmpty()
                    Row(Modifier.fillMaxWidth().clickable(enabled = available) { mode = option },
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = mode == option, onClick = { mode = option }, enabled = available)
                        Text(label, color = if (available) SeqColors.Text else SeqColors.Muted)
                    }
                }
                if (mode != ExecutionMode.FIXED_DURATION) {
                    cases.forEachIndexed { i, spec ->
                        val key = allKeys[i]
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = key in selectedKeys, onCheckedChange = {
                                selectedKeys = if (it) selectedKeys + key else selectedKeys - key
                            })
                            Column {
                                Text(spec.name + " v" + spec.version, fontSize = 13.sp)
                                Text(stringResource(R.string.audit_estimated_value, targetTimeLabel(spec.totalDurationSec)), fontSize = 12.sp)
                                Text(stringResource(R.string.audit_timeout_value, targetTimeLabel(ExecutionPolicy.timeout(spec.totalDurationSec, if (auto) 0 else timeout ?: 300))), fontSize = 12.sp)
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.ui_auto_timeout), Modifier.weight(1f))
                        Switch(checked = auto, onCheckedChange = { auto = it })
                    }
                    if (!auto) OutlinedTextField(value = manual,
                        onValueChange = { manual = it.filter(Char::isDigit).take(5) },
                        label = { Text(stringResource(R.string.extra_timeout_case)) },
                        isError = timeout == null || timeout !in 1..14430, singleLine = true)
                    Text(if (mode == ExecutionMode.RUN_TEST_CASES)
                        stringResource(R.string.extra_immediate_next)
                        else stringResource(R.string.extra_no_new_case),
                        color = SeqColors.Muted, fontSize = 12.sp)
                }
                if (mode == ExecutionMode.FIXED_DURATION) {
                    Text(stringResource(R.string.extra_manual_mode_info), color = SeqColors.Muted, fontSize = 12.sp)
                }
                if (mode != ExecutionMode.RUN_TEST_CASES) {
                Text(if (mode == ExecutionMode.FIXED_DURATION) stringResource(R.string.extra_manual_time) else stringResource(R.string.extra_foreground_time))
                Text(targetTimeLabel(seconds), fontSize = 24.sp, color = SeqColors.Teal)
                Text(stringResource(R.string.ui_minutes), color = SeqColors.Muted)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SeqTextButton(onClick = { adjust(-60) }, enabled = seconds > 60) {
                        Text("− 1m")
                    }
                    Text((seconds / 60).toString(), modifier = Modifier.weight(1f))
                    SeqTextButton(onClick = { adjust(60) }, enabled = seconds <= 7140) {
                        Text("+ 1m")
                    }
                }
                Text(stringResource(R.string.ui_seconds), color = SeqColors.Muted)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SeqTextButton(onClick = { adjust(-1) }, enabled = seconds > 1) {
                        Text("− 1s")
                    }
                    Text((seconds % 60).toString(), modifier = Modifier.weight(1f))
                    SeqTextButton(onClick = { adjust(1) }, enabled = seconds < 7200) {
                        Text("+ 1s")
                    }
                }
                Text(stringResource(R.string.extra_duration_range), color = SeqColors.Muted, fontSize = 12.sp)
                }
            }
        },
        confirmButton = { SeqDialogButton(
            enabled = mode == ExecutionMode.FIXED_DURATION ||
                (selectedKeys.isNotEmpty() && (auto || timeout != null && timeout in 1..14430)),
            onClick = { onSave(target.copy(durationSeconds = seconds, executionMode = mode,
                scenarioTimeoutSeconds = if (auto) 0 else timeout?.coerceIn(1, 14430) ?: 0,
                selectedCaseKeys = if (selectedKeys == allKeys.toSet()) null else allKeys.filter { it in selectedKeys })) }
        ) { Text(stringResource(R.string.ui_save)) } },
        dismissButton = { SeqDialogButton(secondary = true, onClick = onDismiss) { Text(stringResource(R.string.ui_cancel)) } }
    )
}
