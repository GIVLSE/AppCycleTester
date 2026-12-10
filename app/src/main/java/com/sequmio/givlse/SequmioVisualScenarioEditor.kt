package com.sequmio.givlse

import androidx.compose.ui.res.stringResource

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.zIndex
import com.sequmio.givlse.data.StepReorder
import com.sequmio.givlse.data.StepBounds
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sequmio.givlse.data.MyAppDraft
import com.sequmio.givlse.data.ConditionalSteps
import com.sequmio.givlse.data.ScenarioCodec
import com.sequmio.givlse.data.SmartScenarioSteps as StepUi
import com.sequmio.givlse.runner.PickedElement
import org.json.JSONObject

@Composable
private fun SmartField(label: String, value: String, numeric: Boolean = false,
    multiline: Boolean = false, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) },
        modifier = Modifier.fillMaxWidth(), singleLine = !multiline,
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text))
}

private fun msToSeconds(ms: Long): String = if (ms % 1000L == 0L) (ms / 1000L).toString()
    else (ms / 1000.0).toString()
private fun secondsToMs(text: String): Long = text.replace(',', '.').toDoubleOrNull()
    ?.takeIf { it.isFinite() && it in 0.0..30.0 }?.let { (it * 1000).toLong() } ?: -1L

@Composable
internal fun SequmioVisualScenarioEditor(
    initial: MyAppDraft,
    caseIdentity: String = "",
    onSave: (MyAppDraft) -> Unit,
    onBack: () -> Unit,
    onPick: (Boolean, (PickedElement?) -> Unit) -> String?,
    onCancelPick: () -> Unit,
    onRun: (MyAppDraft) -> String?
) {
    if (ScenarioCodec.isManualCase(initial.scenarioJson)) {
        val spec = remember(initial.scenarioJson, initial.packageName) {
            runCatching { ScenarioCodec.parse(initial.scenarioJson, initial.packageName) }.getOrNull()
        }
        if (spec == null) {
            Column(Modifier.padding(20.dp)) {
                SeqTopBar(stringResource(R.string.ui_manual_test), onBack)
                Text(stringResource(R.string.loc_invalid_manual), color = SeqColors.Error)
            }
        } else {
            ManualTestDurationDialog(spec.totalDurationSec / 60, spec.name, onCancel = onBack,
                onConfirm = { minutes ->
                    val revised = JSONObject(ScenarioCodec.changeManualDuration(initial.scenarioJson, initial.packageName, minutes))
                    val meta = revised.optJSONObject("meta") ?: JSONObject()
                    meta.put("case_id", spec.caseId.ifBlank { caseIdentity.ifBlank { ScenarioCodec.newCaseId() } })
                    revised.put("meta", meta)
                    onSave(initial.copy(scenarioJson = revised.toString()))
                })
        }
        return
    }
    val parsed = remember(initial.scenarioJson) {
        runCatching { JSONObject(initial.scenarioJson) }.getOrElse { JSONObject() }
    }
    val originalMeta = parsed.optJSONObject("meta") ?: JSONObject()
    val gameMode = initial.appType == com.sequmio.givlse.data.AppType.GAME
    val startingSuite = if (gameMode && originalMeta.optString("suite") == "REGRESSION") "FEATURE" else originalMeta.optString("suite", "SMOKE")
    var name by rememberSaveable(initial.scenarioJson) { mutableStateOf(originalMeta.optString("name", "UI smoke test")) }
    var suite by rememberSaveable(initial.scenarioJson) { mutableStateOf(startingSuite) }
    var duration by rememberSaveable(initial.scenarioJson) {
        mutableStateOf(parsed.optJSONObject("execution")?.optInt("total_duration_sec", 300)?.toString() ?: "300")
    }
    var steps by rememberSaveable(initial.scenarioJson) {
        mutableStateOf(ArrayList(runCatching { StepUi.rows(parsed) }.getOrDefault(emptyList())))
    }
    var editing by rememberSaveable { mutableIntStateOf(-1) }
    var addKind by remember { mutableStateOf("") }
    var validation by remember { mutableStateOf("") }
    var showAdvanced by remember { mutableStateOf(false) }
    var showJson by rememberSaveable { mutableStateOf(false) }
    var rawJson by rememberSaveable(initial.scenarioJson) { mutableStateOf(initial.scenarioJson) }
    var baseJson by rememberSaveable(initial.scenarioJson) { mutableStateOf(parsed.toString()) }
    var pickPending by remember { mutableStateOf(false) }
    val currentCancelPick by rememberUpdatedState(onCancelPick)
    var leaveConfirm by remember { mutableStateOf(false) }
    var advancedCase by remember { mutableStateOf(false) }
    var loop by rememberSaveable(initial.scenarioJson) {
        mutableStateOf(parsed.optJSONObject("execution")?.optBoolean("loop_steps", false) ?: false)
    }
    DisposableEffect(Unit) { onDispose { currentCancelPick() } }

    fun change(i: Int, block: (JSONObject) -> Unit) {
        if (i !in steps.indices) return
        steps = ArrayList(steps).apply { this[i] = JSONObject(this[i]).apply(block).toString() }
        validation = ""
    }
    fun move(from: Int, to: Int) {
        if (from !in steps.indices || to !in steps.indices || from == to) return
        steps = ArrayList(steps).apply { add(to, removeAt(from)) }
        editing = -1
    }
    fun snapshot(): JSONObject {
        if (showJson) return JSONObject(rawJson).apply {
            val meta = optJSONObject("meta") ?: JSONObject()
            if (gameMode) meta.put("game_playback", true) else meta.remove("game_playback")
            put("meta", meta)
        }
        val root = JSONObject(baseJson)
        root.put("schema_version", 1)
        val meta = root.optJSONObject("meta") ?: JSONObject()
        meta.put("name", name.trim()).put("suite", suite)
        if (gameMode) meta.put("game_playback", true) else meta.remove("game_playback")
        root.put("meta", meta)
        val target = root.optJSONObject("target") ?: JSONObject()
        root.put("target", target.put("package_name", initial.packageName))
        val execution = root.optJSONObject("execution") ?: JSONObject()
        root.put("execution", execution.put("total_duration_sec", duration.toIntOrNull() ?: 0)
            .put("loop_steps", loop))
        StepUi.writeRows(root, steps)
        return root
    }
    fun finalDraft(): MyAppDraft {
        val updated = snapshot()
        val meta = updated.optJSONObject("meta") ?: JSONObject()
        val oldVersion = originalMeta.optInt("version", 1)
        val changed = updated.toString() != parsed.toString()
        val id = originalMeta.optString("case_id").ifBlank { caseIdentity.ifBlank { ScenarioCodec.newCaseId() } }
        meta.put("case_id", id)
        meta.put("version", if (changed) oldVersion + 1 else oldVersion)
        if (gameMode && meta.optString("suite") == "REGRESSION")
            meta.put("suite", "FEATURE").put("regression_approved", false)
        val chosenSuite = meta.optString("suite", "SMOKE")
        if (startingSuite == "REGRESSION" && changed && chosenSuite == "REGRESSION")
            meta.put("suite", "FEATURE").put("regression_approved", false)
        else if (chosenSuite != "REGRESSION") meta.put("regression_approved", false)
        updated.put("meta", meta)
        val raw = updated.toString()
        val spec = ScenarioCodec.parse(raw, initial.packageName)
        require(!gameMode || spec.gamePlayback) { "Game playback requires a tester verdict" }
        return initial.copy(scenarioJson = raw)
    }
    fun requestBack() {
        if (runCatching { snapshot().toString() != parsed.toString() }.getOrDefault(true))
            leaveConfirm = true else onBack()
    }
    BackHandler { if (pickPending) { onCancelPick(); pickPending = false } else requestBack() }
    val rowObjects = steps.map { JSONObject(it) }
    val checks = rowObjects.count { it.optString("action") in StepUi.checks }
    val branchIssues = rowObjects.withIndex().count { (i, row) ->
        row.optString("action") in StepUi.conditions && ConditionalSteps.branchKeys.any { key ->
            ConditionalSteps.label(rowObjects, i, row.optJSONObject("params")?.optString(key).orEmpty()) == "Invalid target"
        }
    }
    val issues = rowObjects.count { StepUi.warning(it) != null } + branchIssues + if (!gameMode && checks == 0) 1 else 0
    val scroll = rememberScrollState()
    val bounds = remember(steps.size, showJson, pickPending) { mutableStateMapOf<Int, StepBounds>() }
    var dragging by remember { mutableIntStateOf(-1) }
    var dragDelta by remember { mutableFloatStateOf(0f) }
    var dragStartScroll by remember { mutableIntStateOf(0) }
    var viewportTop by remember { mutableFloatStateOf(0f) }
    var viewportBottom by remember { mutableFloatStateOf(0f) }
    val edge = with(LocalDensity.current) { 64.dp.toPx() }
    val dragBounds = bounds[dragging]
    val displacement = if (dragging >= 0) dragDelta + scroll.value - dragStartScroll else 0f
    val destination = if (dragBounds != null)
        StepReorder.destination(dragging, dragBounds.center + displacement, bounds)
        else dragging
    val gap = with(LocalDensity.current) { 12.dp.toPx() }
    fun endDrag(commit: Boolean) {
        val from = dragging
        val to = if (from >= 0) bounds[from]?.let {
            StepReorder.destination(from, it.center + dragDelta + scroll.value - dragStartScroll, bounds)
        } ?: from else from
        dragging = -1
        dragDelta = 0f
        if (commit) move(from, to)
    }
    LaunchedEffect(dragging) {
        if (dragging >= 0) {
            while (dragging >= 0) {
                val item = bounds[dragging] ?: break
                val screenY = item.center + dragDelta - dragStartScroll
                val speed = when {
                    screenY < viewportTop + edge && dragging > 0 ->
                        -((viewportTop + edge - screenY) / edge).coerceIn(0f, 1f) * 18f
                    screenY > viewportBottom - edge && dragging < steps.lastIndex ->
                        ((screenY - (viewportBottom - edge)) / edge).coerceIn(0f, 1f) * 18f
                    else -> 0f
                }
                if (speed != 0f) scroll.scrollBy(speed)
                delay(16)
            }
        }
    }

    Box(Modifier.fillMaxSize().onGloballyPositioned {
        viewportTop = it.positionInRoot().y
        viewportBottom = viewportTop + it.size.height
    }) {
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SeqTopBar(stringResource(R.string.loc_scenario_editor), {
            if (pickPending) { onCancelPick(); pickPending = false } else requestBack()
        })
        if (pickPending) {
            Text(stringResource(R.string.loc_select_element_hint), color = SeqColors.Teal)
            TextButton(onClick = { onCancelPick(); pickPending = false }) { Text(stringResource(R.string.loc_cancel_selection)) }
        } else {
        SeqCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(initial.appName.ifBlank { initial.packageName }, fontWeight = FontWeight.Bold)
                SmartField(stringResource(R.string.loc_case_name), name) { name = it }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (listOf("SMOKE", "FEATURE") + if (startingSuite == "REGRESSION") listOf("REGRESSION") else emptyList())
                        .forEach { option ->
                            FilterChip(selected = suite == option, onClick = { suite = option },
                                label = { Text(option, fontSize = 11.sp) })
                        }
                }
                Text(stringResource(R.string.final_editor_counts, steps.size, checks) + " · " + if (issues == 0) stringResource(R.string.final_ready_validate) else stringResource(R.string.final_issues_count, issues),
                    color = if (issues == 0) SeqColors.Teal else SeqColors.Error, fontSize = 12.sp)
                if (startingSuite == "REGRESSION") Text(stringResource(R.string.loc_regression_new_pass),
                    fontSize = 12.sp, color = SeqColors.Muted)
                TextButton(onClick = { advancedCase = !advancedCase }) {
                    Text(if (advancedCase) stringResource(R.string.loc_hide_test_settings) else stringResource(R.string.loc_test_settings))
                }
                if (advancedCase) {
                    SmartField(stringResource(R.string.loc_estimated_seconds), duration, numeric = true) { duration = it }
                    val seconds = duration.toIntOrNull()
                    Text("Automatic timeout: " + if (seconds != null && seconds in 5..7200)
                        targetTimeLabel(com.sequmio.givlse.model.ExecutionPolicy.timeout(seconds, 0)) else "Not set",
                        color = SeqColors.Muted, fontSize = 12.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = loop, onCheckedChange = { loop = it })
                        Text(stringResource(R.string.loc_legacy_loop))
                    }
                    TextButton(onClick = {
                        if (showJson) {
                            runCatching {
                                val root = JSONObject(rawJson)
                                require(root.getJSONObject("target").getString("package_name") == initial.packageName)
                                steps = ArrayList(StepUi.rows(root))
                                baseJson = root.toString()
                                name = root.optJSONObject("meta")?.optString("name", name) ?: name
                                suite = root.optJSONObject("meta")?.optString("suite", suite) ?: suite
                                duration = root.optJSONObject("execution")?.optInt("total_duration_sec", 300)?.toString() ?: "300"
                                loop = root.optJSONObject("execution")?.optBoolean("loop_steps", false) ?: false
                                showJson = false
                            }.onFailure { validation = "Invalid JSON: " + it.message }
                        } else {
                            rawJson = snapshot().toString(2)
                            showJson = true
                        }
                    }) { Text(if (showJson) stringResource(R.string.loc_visual_editor) else stringResource(R.string.loc_advanced_json)) }
                }
            }
        }
        if (showJson) {
            SmartField(stringResource(R.string.loc_scenario_json), rawJson, multiline = true) { rawJson = it }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SeqGlassButton(stringResource(R.string.loc_add_action), SeqColors.Primary, onClick = { addKind = "action" },
                    enabled = steps.size < 50, modifier = Modifier.weight(1f))
                SeqGlassButton(stringResource(R.string.loc_add_verification), SeqColors.Teal, onClick = { addKind = "check" },
                    enabled = !gameMode && steps.size < 50, modifier = Modifier.weight(1f))
            }
            SeqGlassButton(stringResource(R.string.loc_add_condition), SeqColors.Teal, onClick = { addKind = "condition" },
                enabled = !gameMode && steps.size < 50, modifier = Modifier.fillMaxWidth())
            if (gameMode) Text(stringResource(R.string.loc_game_actions_only), color = SeqColors.Muted, fontSize = 13.sp)
            else if (checks == 0) Text(stringResource(R.string.loc_add_check_hint), color = SeqColors.Error, fontSize = 13.sp)
            rowObjects.forEachIndexed { i, step ->
                val action = step.optString("action")
                val isCheck = action in StepUi.checks
                val isCondition = action in StepUi.conditions
                val tint = if (isCheck || isCondition) SeqColors.Teal else SeqColors.Primary
                val params = step.optJSONObject("params") ?: JSONObject()
                val element = StepUi.elementLabel(step)
                val warning = StepUi.warning(step)
                val selected = i == dragging
                val neighborOffset = StepReorder.neighborOffset(i, dragging, destination,
                    (dragBounds?.height ?: 0f) + gap)
                val animatedOffset by animateFloatAsState(neighborOffset, spring(), label = "step shift")
                val displayIndex = StepReorder.displayIndex(i, dragging, destination)
                Box(Modifier.fillMaxWidth().zIndex(if (selected) 2f else 0f)
                    .onGloballyPositioned {
                        val next = StepBounds(it.positionInRoot().y + scroll.value, it.size.height.toFloat())
                        if (bounds[i] != next) bounds[i] = next
                    }) {
                if (selected) {
                    Box(Modifier.matchParentSize().border(1.dp, SeqColors.Border, RoundedCornerShape(16.dp)))
                }
                SeqCard(Modifier.fillMaxWidth().graphicsLayer {
                    translationY = if (selected) displacement else animatedOffset
                    shadowElevation = if (selected) 12.dp.toPx() else 0f
                }.then(if (selected) Modifier.border(2.dp, SeqColors.Teal, RoundedCornerShape(16.dp)) else Modifier)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${displayIndex + 1}", color = if (selected) SeqColors.Teal else SeqColors.Muted, modifier = Modifier.padding(end = 9.dp))
                            Icon(if (isCheck) Icons.Outlined.CheckCircle else Icons.Outlined.PlayArrow,
                                null, tint = tint, modifier = Modifier.size(23.dp))
                            Column(Modifier.weight(1f).padding(horizontal = 9.dp)) {
                                Text(if (isCondition) stringResource(R.string.loc_condition) else if (isCheck) stringResource(R.string.loc_verification) else stringResource(R.string.loc_action), color = tint, fontSize = 10.sp)
                                Text(localizedScenarioText(StepUi.title(StepUi.editorAction(step))), fontWeight = FontWeight.Bold)
                                val detail = when (action) {
                                    "WAIT" -> stringResource(R.string.audit_wait_value, msToSeconds(params.optLong("duration_ms", 1000)))
                                    "SWIPE" -> localizedScenarioText(StepUi.direction(params))
                                    ScenarioCodec.COPY_TO_CLIPBOARD -> stringResource(R.string.audit_clipboard_chars, params.optString("text").length)
                                    "ASSERT_TEXT" -> element + " = " + params.optString("expected")
                                    else -> element.ifBlank {
                                        if (action == "CLICK" && step.optJSONObject("fallback_coords") != null) stringResource(R.string.loc_screen_position) else ""
                                    }
                                }
                                if (detail.isNotBlank()) Text(detail.take(100), color = SeqColors.Muted, fontSize = 12.sp)
                                if (isCondition) Text("TRUE: " + localizedScenarioText(ConditionalSteps.label(rowObjects, i, params.optString("on_true"))) +
                                    " · FALSE: " + localizedScenarioText(ConditionalSteps.label(rowObjects, i, params.optString("on_false"))),
                                    color = SeqColors.Muted, fontSize = 11.sp)
                                if (isCheck || isCondition) Text(stringResource(R.string.final_wait_up, msToSeconds(ScenarioCodec.assertionTimeoutMs(params))),
                                    color = SeqColors.Muted, fontSize = 11.sp)
                                if (warning != null) Text(localizedScenarioText(warning), color = SeqColors.Error, fontSize = 12.sp)
                            }
                            IconButton(onClick = { editing = i; showAdvanced = false }, enabled = dragging < 0) {
                                Icon(Icons.Outlined.Edit, stringResource(R.string.loc_edit_step))
                            }
                            Icon(Icons.Outlined.DragHandle, stringResource(R.string.loc_drag_reorder),
                                tint = if (selected) SeqColors.Teal else SeqColors.Muted,
                                modifier = Modifier.size(36.dp).pointerInput(i, steps.size) {
                                    detectDragGesturesAfterLongPress(onDragStart = {
                                        if (bounds.size == steps.size) {
                                            dragStartScroll = scroll.value
                                            dragDelta = 0f
                                            dragging = i
                                        }
                                    }, onDragEnd = { if (dragging == i) endDrag(true) },
                                        onDragCancel = { if (dragging == i) endDrag(false) }) { change, amount ->
                                        if (dragging == i) { change.consume(); dragDelta += amount.y }
                                    }
                                })
                        }
                     }
                }
                }
            }

        }
        if (validation.isNotBlank()) Text(localizedNotice(localizedScenarioText(validation)),
            color = if (validation == "Valid scenario") SeqColors.Success else SeqColors.Error)
        SeqPrimaryButton(stringResource(R.string.loc_run_case), onClick = {
            validation = runCatching { onRun(finalDraft()).orEmpty() }.getOrElse { it.message ?: "Unable to run" }
        }, modifier = Modifier.fillMaxWidth(), icon = Icons.Outlined.PlayArrow, enabled = !pickPending)
        SeqGlassButton(stringResource(R.string.loc_save_case), SeqColors.Teal, onClick = {
            validation = runCatching { onSave(finalDraft()); "Saved" }.getOrElse { it.message ?: "Fix scenario errors" }
        }, modifier = Modifier.fillMaxWidth(), enabled = !pickPending)
        TextButton(onClick = {
            validation = runCatching { finalDraft(); "Valid scenario" }.getOrElse { it.message ?: "Invalid scenario" }
        }) { Text(stringResource(R.string.loc_validate)) }
        Text(stringResource(R.string.loc_local_changes),
            color = SeqColors.Muted, fontSize = 12.sp)
        }
    }
    }
    if (addKind.isNotBlank() && (!gameMode || addKind == "action")) AlertDialog(onDismissRequest = { addKind = "" },
        title = { Text(when (addKind) { "check" -> stringResource(R.string.loc_add_verification_title); "condition" -> stringResource(R.string.loc_add_condition_title); else -> stringResource(R.string.loc_add_action_title) }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                (when (addKind) { "check" -> StepUi.checks; "condition" -> StepUi.conditions; else -> StepUi.actions }).forEach { action ->
                    TextButton(onClick = {
                        if (steps.size < 50) {
                            val added = steps + StepUi.newStep(action).toString()
                            steps = ArrayList(if (added.any { JSONObject(it).optString("action") in StepUi.conditions })
                                ConditionalSteps.ensureIds(added) else added)
                            editing = steps.lastIndex; showAdvanced = false
                        }
                        addKind = ""
                    }) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(localizedScenarioText(StepUi.title(action)), fontWeight = FontWeight.Bold)
                            Text(localizedScenarioText(StepUi.explanation(action)), color = SeqColors.Muted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }, confirmButton = { SeqDialogButton(secondary = true, onClick = { addKind = "" }) { Text(stringResource(R.string.ui_cancel)) } })
    if (editing in steps.indices && !showJson && !pickPending) {
        val index = editing
        val step = JSONObject(steps[index])
        val action = step.optString("action")
        val positionOnly = StepUi.editorAction(step) == StepUi.TAP_POSITION
        val selector = step.optJSONObject("selector") ?: JSONObject()
        val params = step.optJSONObject("params") ?: JSONObject()
        val isCheck = action in StepUi.checks
        val isCondition = action in StepUi.conditions
        fun updateParam(key: String, value: Any) = change(index) {
            val p = it.optJSONObject("params") ?: JSONObject()
            it.put("params", p.put(key, value))
        }
        fun updateSelector(key: String, value: String) = change(index) {
            val s = it.optJSONObject("selector") ?: JSONObject()
            if (value.isBlank()) s.remove(key) else s.put(key, value)
            it.put("selector", s)
            it.remove("label")
        }
        fun capture() {
            pickPending = true
            val error = onPick(positionOnly) { element ->
                pickPending = false
                if (element != null && index in steps.indices) {
                    if (action != "CLICK" && !element.hasSelector()) validation = "Choose an element with a unique accessible identifier."
                    else if (action == "INPUT_TEXT" && !element.editable) validation = "Choose an editable text field."
                    else change(index) { obj ->
                        val next = if (positionOnly) StepUi.replacePosition(obj, element.x, element.y)
                        else StepUi.replaceElement(obj, element.selector(), element.label,
                            element.x, element.y, element.expectedText)
                        val keys = obj.keys().asSequence().toList()
                        keys.forEach { obj.remove(it) }
                        next.keys().forEach { k -> obj.put(k, next.get(k)) }
                    }
                }
            }
            if (error != null) { pickPending = false; validation = error }
        }
        AlertDialog(onDismissRequest = { if (!pickPending) editing = -1 },
            title = { Text(stringResource(R.string.final_step_number, index + 1) + " · " + localizedScenarioText(StepUi.title(StepUi.editorAction(step)))) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(localizedScenarioText(StepUi.explanation(StepUi.editorAction(step))), color = SeqColors.Muted, fontSize = 13.sp)
                    if (StepUi.requiresElement(action)) {
                        Text(if (positionOnly) stringResource(R.string.loc_selected_position) else stringResource(R.string.loc_selected_element), fontWeight = FontWeight.SemiBold)
                        Text(StepUi.elementLabel(step).ifBlank {
                            if (action == "CLICK" && step.optJSONObject("fallback_coords") != null) stringResource(R.string.loc_screen_position) else stringResource(R.string.loc_not_selected)
                        })
                        if (positionOnly && StepUi.positionCoordinatesValid(step)) {
                            val coords = step.getJSONObject("fallback_coords")
                            Text("X: " + (coords.getDouble("x_percent") * 100).toInt() + "% · Y: " +
                                (coords.getDouble("y_percent") * 100).toInt() + "%", color = SeqColors.Muted)
                        }
                        SeqGlassButton(if (pickPending) stringResource(R.string.loc_selecting) else if (positionOnly) stringResource(R.string.loc_choose_position) else stringResource(R.string.loc_choose_screen), SeqColors.Teal,
                            onClick = { capture() }, enabled = !pickPending, modifier = Modifier.fillMaxWidth())
                        if (action in StepUi.checks || isCondition) {
                            val prior = rowObjects.take(index).filter { StepUi.hasSelector(it) }.distinctBy {
                                it.optJSONObject("selector").toString()
                            }
                            if (prior.isNotEmpty() && !gameMode) {
                                var previousOpen by remember { mutableStateOf(false) }
                                TextButton(onClick = { previousOpen = !previousOpen }) { Text(stringResource(R.string.loc_earlier_element)) }
                                if (previousOpen) prior.forEach { old ->
                                    TextButton(onClick = {
                                        change(index) {
                                            it.put("selector", JSONObject(old.getJSONObject("selector").toString()))
                                            it.put("label", StepUi.elementLabel(old))
                                        }
                                        previousOpen = false
                                    }) { Text(StepUi.elementLabel(old).ifBlank { "Recorded element" }) }
                                }
                            }
                        }
                    }
                    if (isCondition) {
                        SmartField(stringResource(R.string.loc_visible_exact), selector.optString("text")) {
                            updateSelector("text", it)
                        }
                        Text(stringResource(R.string.loc_condition_hint),
                            color = SeqColors.Muted, fontSize = 12.sp)
                        for (key in ConditionalSteps.branchKeys) {
                            var open by remember(index, key) { mutableStateOf(false) }
                            Text(if (key == "on_true") "IF TRUE" else "IF FALSE", fontWeight = FontWeight.SemiBold)
                            TextButton(onClick = { open = !open }) {
                                Text(localizedScenarioText(ConditionalSteps.label(rowObjects, index, params.optString(key))) + "  ▾")
                            }
                            if (open) {
                                TextButton(onClick = { updateParam(key, ConditionalSteps.NEXT); open = false }) { Text(stringResource(R.string.loc_next_step)) }
                                rowObjects.forEachIndexed { i, row ->
                                    if (i > index && row.optString("step_id").isNotBlank()) {
                                        TextButton(onClick = { updateParam(key, row.optString("step_id")); open = false }) {
                                            Text(stringResource(R.string.final_step_number, i + 1) + " · " + localizedScenarioText(StepUi.title(StepUi.editorAction(row))))
                                        }
                                    }
                                }
                                TextButton(onClick = { updateParam(key, ConditionalSteps.FAIL); open = false }) { Text(stringResource(R.string.loc_fail_test)) }
                            }
                        }
                    }
                    if (action == "ASSERT_TEXT") SmartField(stringResource(R.string.loc_expected_text), params.optString("expected")) {
                        updateParam("expected", it)
                    }
                    if (action == "INPUT_TEXT") {
                        Text(stringResource(R.string.loc_safe_test_data), color = SeqColors.Muted, fontSize = 12.sp)
                        SmartField(stringResource(R.string.loc_test_value), params.optString("text").takeUnless { it == "REPLACE_WITH_TEST_TEXT" }.orEmpty()) {
                            updateParam("text", it)
                        }
                    }
                    if (action == ScenarioCodec.COPY_TO_CLIPBOARD) {
                        Text(stringResource(R.string.loc_copy_warning),
                            color = SeqColors.Muted, fontSize = 12.sp)
                        SmartField(stringResource(R.string.loc_text_copy), params.optString("text")) {
                            updateParam("text", it.take(ScenarioCodec.MAX_CLIPBOARD_TEXT))
                        }
                        Text("${params.optString("text").length}/${ScenarioCodec.MAX_CLIPBOARD_TEXT} · Add a Tap step to paste or import the text.",
                            color = SeqColors.Muted, fontSize = 11.sp)
                    }
                    if (isCheck || isCondition || action == "WAIT") {
                        val field = if (isCheck || isCondition) "timeout_ms" else "duration_ms"
                        var seconds by remember(index, action) {
                            mutableStateOf(msToSeconds(params.optLong(field, if (isCondition) 3000 else if (isCheck) 5000 else 1000)))
                        }
                        SmartField(if (isCheck || isCondition) stringResource(R.string.loc_wait_up_seconds) else stringResource(R.string.loc_wait_seconds), seconds, numeric = true) {
                            seconds = it; updateParam(field, secondsToMs(it))
                        }
                    }
                    if (action == "SWIPE") {
                        Text(stringResource(R.string.loc_direction), fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            listOf("Up", "Down", "Left", "Right").forEach { dir ->
                                FilterChip(selected = StepUi.direction(params) == dir, onClick = {
                                    change(index) { obj ->
                                        val p = obj.optJSONObject("params") ?: JSONObject()
                                        val next = StepUi.swipe(dir)
                                        next.keys().forEach { k -> if (k != "duration_ms" || !p.has(k)) p.put(k, next.get(k)) }
                                        obj.put("params", p)
                                    }
                                }, label = { Text(localizedScenarioText(dir), fontSize = 10.sp) })
                            }
                        }
                    }
                    TextButton(onClick = { showAdvanced = !showAdvanced }) {
                        Text(if (showAdvanced) stringResource(R.string.loc_hide_advanced) else stringResource(R.string.loc_advanced_settings))
                    }
                    if (showAdvanced) {
                        if (StepUi.requiresElement(action) && !positionOnly) {
                            SmartField("View ID", selector.optString("view_id")) { updateSelector("view_id", it) }
                            SmartField(stringResource(R.string.loc_visible_text), selector.optString("text")) { updateSelector("text", it) }
                            SmartField(stringResource(R.string.loc_content_description), selector.optString("content_desc")) { updateSelector("content_desc", it) }
                            Text(stringResource(R.string.loc_view_id_hint),
                                fontSize = 11.sp, color = SeqColors.Muted)
                        }
                        if (action == "CLICK") {
                            val f = step.optJSONObject("fallback_coords") ?: JSONObject()
                            listOf("x_percent", "y_percent").forEach { field ->
                                SmartField(if (positionOnly) (if (field == "x_percent") "Position X (0–1)" else "Position Y (0–1)")
                                    else (if (field == "x_percent") "Fallback X (0–1)" else "Fallback Y (0–1)"),
                                    if (f.has(field)) f.optString(field) else "", numeric = true) { raw ->
                                    change(index) {
                                        val coords = it.optJSONObject("fallback_coords") ?: JSONObject()
                                        val value = raw.replace(',', '.').toDoubleOrNull()
                                        if (raw.isBlank()) coords.remove(field)
                                        else coords.put(field, value?.takeIf { n -> n.isFinite() } ?: -1.0)
                                        if (coords.length() == 0) it.remove("fallback_coords") else it.put("fallback_coords", coords)
                                    }
                                }
                            }
                        }
                        if (action == "SWIPE") listOf("start_x_percent", "start_y_percent", "end_x_percent", "end_y_percent", "duration_ms").forEach { field ->
                            SmartField(field, params.optString(field), numeric = true) { raw ->
                                updateParam(field, raw.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() } ?: -1.0)
                            }
                        }
                        var delay by remember(index) { mutableStateOf(msToSeconds(step.optLong("delay_before_ms", 0))) }
                        SmartField(stringResource(R.string.loc_delay_step), delay, numeric = true) { raw ->
                            delay = raw; change(index) { it.put("delay_before_ms", secondsToMs(raw)) }
                        }
                        if (action == "ASSERT_TEXT") Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = params.optBoolean("ignore_case"), onCheckedChange = { updateParam("ignore_case", it) })
                            Text(stringResource(R.string.loc_ignore_case))
                        }
                        if (!isCondition) Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = step.optBoolean("optional"), onCheckedChange = { checked ->
                                change(index) { it.put("optional", checked) }
                            })
                            Text(stringResource(R.string.loc_optional_step))
                        }
                    }
                    StepUi.warning(step)?.let { Text(localizedScenarioText(it), color = SeqColors.Error, fontSize = 12.sp) }
                    if (validation.isNotBlank()) Text(localizedNotice(localizedScenarioText(validation)), color = SeqColors.Error, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { move(index, index - 1) }, enabled = index > 0 && !pickPending) { Text(stringResource(R.string.loc_move_up)) }
                        TextButton(onClick = { move(index, index + 1) }, enabled = index < steps.lastIndex && !pickPending) { Text(stringResource(R.string.loc_move_down)) }
                        TextButton(onClick = {
                            if (ConditionalSteps.referenced(steps, index)) {
                                validation = "This step is a condition target. Change the branch before deleting it."
                            } else {
                                steps = ArrayList(steps).apply { removeAt(index) }
                                editing = -1
                            }
                        }, enabled = !pickPending) { Text(stringResource(R.string.ui_delete), color = SeqColors.Error) }
                    }
                }
            }, confirmButton = { SeqDialogButton(onClick = { editing = -1 }, enabled = !pickPending) { Text(stringResource(R.string.ui_done)) } })
    }
    if (leaveConfirm) AlertDialog(onDismissRequest = { leaveConfirm = false },
        title = { Text(stringResource(R.string.loc_discard_question)) },
        text = { Text(stringResource(R.string.loc_saved_unaffected)) },
        confirmButton = { SeqDialogButton(destructive = true, onClick = onBack) { Text(stringResource(R.string.loc_discard)) } },
        dismissButton = { SeqDialogButton(secondary = true, onClick = { leaveConfirm = false }) { Text(stringResource(R.string.loc_keep_editing)) } })
}
