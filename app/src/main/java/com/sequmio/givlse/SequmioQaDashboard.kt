package com.sequmio.givlse

import androidx.compose.ui.res.stringResource

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sequmio.givlse.account.SequmioAccount
import com.sequmio.givlse.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val QaOther = Color(0xFFFBBF24)
private enum class DashboardTab { Overview, Cases, Reports, Devices, Advanced }

@Composable
internal fun SequmioQaDashboard(appId: String, account: SequmioAccount, onBack: () -> Unit,
    onOpenApp: (PublishedApp) -> Unit = {}) {
    val uid = account.profile?.uid
    val repository = remember(account) { QaDashboardRepository(account) }
    var data by remember(appId, uid) { mutableStateOf<QaDashboardData?>(null) }
    var loading by remember(appId, uid) { mutableStateOf(false) }
    var loadingMore by remember(appId,uid) { mutableStateOf(false) }
    var filtersOpen by remember(appId, uid) { mutableStateOf(false) }
    var exportOpen by remember(appId, uid) { mutableStateOf(false) }
    var caseSearch by remember(appId, uid) { mutableStateOf("") }
    val revisions = remember(appId, uid) { mutableStateMapOf<String, String>() }
    var loadingDigests by remember(appId,uid) { mutableStateOf(false) }
    var error by remember(appId, uid) { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var days by remember(appId, uid) { mutableIntStateOf(7) }
    var tab by remember(appId, uid) { mutableStateOf(DashboardTab.Overview) }
    var build by remember(appId, uid) { mutableStateOf("All builds") }
    var suite by remember(appId, uid) { mutableStateOf("All suites") }
    var caseFilter by remember(appId, uid) { mutableStateOf<QaCaseKey?>(null) }
    var caseIdentityFilter by remember(appId, uid) { mutableStateOf<String?>(null) }
    var deviceFilter by remember(appId, uid) { mutableStateOf<String?>(null) }
    var failureFilter by remember(appId, uid) { mutableStateOf<QaFailureKey?>(null) }
    var statusFilter by remember(appId, uid) { mutableStateOf("All") }
    var search by remember(appId, uid) { mutableStateOf("") }
    var selectedReportId by remember(appId, uid) { mutableStateOf<String?>(null) }
    var selectedCase by remember(appId, uid) { mutableStateOf<QaCaseKey?>(null) }
    var includeOwner by remember(appId, uid) { mutableStateOf(false) }
    var reportLimit by remember(appId, uid) { mutableIntStateOf(20) }
    val ctx = LocalContext.current
    val unnamedCase = stringResource(R.string.ui_unnamed_case)
    val testFailed = stringResource(R.string.ui_test_failed)
    val scope = rememberCoroutineScope()
    var showRoster by remember(appId, uid) { mutableStateOf(false) }
    var pendingExport by remember(appId, uid) { mutableStateOf<List<QaRun>>(emptyList()) }
    var pendingUid by remember(appId, uid) { mutableStateOf<String?>(null) }
    var exporting by remember(appId, uid) { mutableStateOf(false) }
    fun writeExport(uri: android.net.Uri?, csv: Boolean) {
        val records = pendingExport
        pendingExport = emptyList()
        if (uri == null || account.profile?.uid != pendingUid || records.isEmpty()) {
            exporting = false
            return
        }
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    require(account.profile?.uid == pendingUid)
                    ctx.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use {
                        it.write(QaAnalytics.export(records, csv))
                    } ?: error("Could not open file")
                }
                Toast.makeText(ctx, ctx.getString(R.string.ui_report_saved), Toast.LENGTH_SHORT).show()
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (_: Exception) { Toast.makeText(ctx, ctx.getString(R.string.ui_export_failed), Toast.LENGTH_SHORT).show() }
            finally { exporting = false }
        }
    }
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { writeExport(it,true) }
    val jsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { writeExport(it,false) }

    LaunchedEffect(appId, uid, days, refresh) {
        loading = true
        error = ""
        data = null
        try { data = repository.load(appId, days, force = refresh > 0) }
        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (exception: Exception) { error = exception.message?.take(180) ?: exception.javaClass.simpleName }
        finally { loading = false }
    }
    val all = data?.runs.orEmpty()
    val cohort = remember(all, includeOwner, uid) { all.filter { includeOwner || it.testerUid != uid } }
    val builds = remember(cohort) { cohort.map(QaAnalytics::build).distinct() }
    val suites = remember(cohort) { cohort.map { it.suite }.filter { it.isNotBlank() }.distinct().sorted() }
    val rows = remember(cohort, build, suite) {
        cohort.filter { (build == "All builds" || QaAnalytics.build(it) == build) &&
            (suite == "All suites" || it.suite == suite) }
    }
    val reportRows = remember(rows, caseFilter, caseIdentityFilter, deviceFilter, failureFilter, search) {
        rows.filter { r ->
            (caseFilter == null || caseFilter?.let { QaAnalytics.sameRevision(QaAnalytics.caseKey(r), it) } == true) &&
            (caseIdentityFilter == null || QaAnalytics.caseKey(r).identity == caseIdentityFilter) &&
            (deviceFilter == null || QaAnalytics.device(r) == deviceFilter) &&
            (failureFilter == null || failureFilter?.let { QaAnalytics.sameRevision(QaAnalytics.caseKey(r), it.test) } == true &&
                r.steps.any { it.step == failureFilter?.step && it.action == failureFilter?.action && it.status == "FAIL" }) &&
            (search.isBlank() || listOf(r.scenario, r.model, r.build, r.runId, r.suite)
                .any { it.contains(search, ignoreCase = true) })
        }
    }
    // Reports are case executions, not partially filtered sessions.
    val matchingReports = remember(reportRows, statusFilter) {
        reportRows.filter { row -> when (statusFilter) {
            "All" -> true
            "Other" -> row.status !in listOf("PASS", "FAIL")
            else -> row.status == statusFilter
        } }.sortedByDescending { it.endedAt }
    }
    val selected = matchingReports.firstOrNull { it.id == selectedReportId }
    val detail = selectedCase
    fun resetDetails() { selectedReportId = null; selectedCase = null; reportLimit = 20 }
    fun openReports(key: QaCaseKey? = null, device: String? = null, failure: QaFailureKey? = null, status: String = "All", identity: String? = null) {
        caseFilter = key; caseIdentityFilter = identity; deviceFilter = device; failureFilter = failure
        statusFilter = status; search = ""; resetDetails(); tab = DashboardTab.Reports
    }
    fun chooseTab(next: DashboardTab) {
        resetDetails()
        if (next == DashboardTab.Reports) openReports()
        else tab = next
    }
    val secondary = tab == DashboardTab.Devices || tab == DashboardTab.Advanced
    fun back() {
        if (selected != null || detail != null) resetDetails()
        else if (secondary) tab = DashboardTab.Overview
        else onBack()
    }
    fun loadDigests() {
        val snapshot = data ?: return
        if (loadingDigests || loadingMore || (snapshot.digestsAvailable && snapshot.digestCursor == null)) return
        val period = days
        scope.launch {
            loadingDigests = true; error = ""
            try {
                val next = repository.loadMoreDigests(appId, period, snapshot)
                if (data === snapshot && account.profile?.uid == uid) data = next
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (_: Exception) { if (data === snapshot) error = "Could not load daily summaries. Try again." }
            finally { loadingDigests = false }
        }
    }
    LaunchedEffect(tab, data?.windowDay, days, refresh, data == null) {
        if (tab == DashboardTab.Advanced && data?.digestsAvailable == false) loadDigests()
    }
    if (showRoster) {
        QaRosterPage(repository, appId, onBack = { showRoster = false },
            onOpenApp = { showRoster = false; onOpenApp(it) })
        return
    }
    androidx.activity.compose.BackHandler(enabled = selected != null || detail != null || secondary) { back() }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SeqTopBar(when {
            selected != null -> "QA Report"
            detail != null -> stringResource(R.string.ui_case_details)
            tab == DashboardTab.Devices -> stringResource(R.string.ui_tested_devices)
            tab == DashboardTab.Advanced -> stringResource(R.string.ui_advanced_stats)
            else -> "QA Dashboard"
        }, ::back)
        if (selected == null && detail == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SeqAppLetter(appId, data?.appName?.ifBlank { appId } ?: appId)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(data?.appName?.ifBlank { appId } ?: appId, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    if (!data?.appName.isNullOrBlank()) Text(appId, color = SeqColors.Muted, fontSize = 10.sp)
                }
                SeqIconAction(Icons.Outlined.Refresh, stringResource(R.string.ui_refresh), onClick = { refresh++; resetDetails() }, enabled = !loading && !loadingMore && !loadingDigests)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val periods = linkedMapOf(stringResource(R.string.ui_today) to 1, stringResource(R.string.ui_seven_days) to 7, stringResource(R.string.ui_thirty_days) to 30, stringResource(R.string.ui_all_time) to 0)
                QaMenu(periods.entries.first { it.value == days }.key, periods.keys.toList(), Modifier.weight(1f)) { value ->
                    days = periods.getValue(value)
                    resetDetails(); build = "All builds"; suite = "All suites"; caseFilter = null; caseIdentityFilter = null; deviceFilter = null; failureFilter = null
                }
                val filterCount = listOf(build != "All builds", suite != "All suites", includeOwner).count { it }
                SeqGlassButton(stringResource(R.string.ui_filters) + if (filterCount > 0) " ($filterCount)" else "", SeqColors.Primary,
                    onClick = { filtersOpen = true }, modifier = Modifier.weight(1f), icon = Icons.Outlined.FilterList)
            }
            if (!secondary) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(DashboardTab.Overview, DashboardTab.Cases, DashboardTab.Reports).forEach { t ->
                    Text(when(t) { DashboardTab.Overview -> stringResource(R.string.ui_overview); DashboardTab.Cases -> stringResource(R.string.ui_cases); DashboardTab.Reports -> stringResource(R.string.ui_reports); DashboardTab.Devices -> stringResource(R.string.ui_devices); DashboardTab.Advanced -> stringResource(R.string.ui_advanced) }, Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                        .background(if (tab == t) SeqColors.PrimaryDark else SeqColors.Card)
                        .clickable { chooseTab(t) }.padding(vertical = 12.dp),
                        fontSize = 13.sp, color = SeqColors.Text, fontWeight = FontWeight.Medium,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
        if (filtersOpen) AlertDialog(onDismissRequest = { filtersOpen = false }, title = { Text(stringResource(R.string.ui_filters)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.ui_app_version), fontWeight = FontWeight.Medium)
                    QaMenu(build, listOf("All builds") + builds, Modifier.fillMaxWidth(), displayLabels = mapOf("All builds" to stringResource(R.string.ui_all_builds))) { build = it; resetDetails() }
                    Text(stringResource(R.string.ui_test_suite), fontWeight = FontWeight.Medium)
                    QaMenu(suite, listOf("All suites") + suites, Modifier.fillMaxWidth(), displayLabels = mapOf("All suites" to stringResource(R.string.ui_all_suites))) { suite = it; resetDetails() }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = includeOwner, onCheckedChange = {
                            includeOwner = it; build = "All builds"; suite = "All suites"; resetDetails()
                        })
                        Text(stringResource(R.string.ui_include_own), fontSize = 13.sp)
                    }
                    Text(stringResource(R.string.ui_utc_filter_info), color = SeqColors.Muted, fontSize = 11.sp)
                }
            }, confirmButton = { SeqDialogButton(onClick = { filtersOpen = false }) { Text(stringResource(R.string.ui_done)) } },
            dismissButton = { SeqDialogButton(secondary = true, onClick = {
                build = "All builds"; suite = "All suites"; includeOwner = false; resetDetails()
            }) { Text(stringResource(R.string.ui_reset)) } })
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error.isNotBlank()) Text(stringResource(R.string.ui_dashboard_error, localizedNotice(error)), color = SeqColors.Error, fontSize = 12.sp)
        if (data == null) return@Column
        if (data?.limited == true) {
            Text(stringResource(R.string.ui_partial_reports, all.size), color = QaOther, fontSize = 11.sp)
            if (selected == null && detail == null) SeqTextButton(onClick = {
                val snapshot = data ?: return@SeqTextButton
                val period = days
                scope.launch {
                    loadingMore = true
                    error = ""
                    try {
                        val next = repository.load(appId, period, previous = snapshot)
                        if (data === snapshot && account.profile?.uid == uid) data = next
                    } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                    catch (exception: Exception) {
                        if (data === snapshot) error = "Load more failed: " + exception.javaClass.simpleName
                    } finally { loadingMore = false }
                }
            }, enabled = !loading && !loadingMore && !loadingDigests) { Text(if (loadingMore) stringResource(R.string.ui_loading_reports) else stringResource(R.string.ui_load_reports)) }
        }
        if (selected != null) {
            val run = selected
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    QaPanel {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(run.scenario.ifBlank { unnamedCase }, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            SeqChip(qaStatus(run.status), qaColor(run.status))
                        }
                        Text(run.suite + " · v" + run.versions + " · " + qaDuration(run.elapsedSeconds), color = SeqColors.Muted, fontSize = 12.sp)
                        Text(QaAnalytics.device(run) + " · " + QaAnalytics.build(run), fontSize = 12.sp)
                        Text(formatRunDate(run.endedAt), fontSize = 11.sp, color = SeqColors.Muted)
                        if (run.status == "FAIL") {
                            val failed = run.steps.firstOrNull { it.status == "FAIL" }
                            Text(failed?.detail?.ifBlank { testFailed } ?: testFailed, color = SeqColors.Error, fontWeight = FontWeight.Medium)
                            QaSharedEvidence(account, run.id)
                        }
                    }
                }
                item { QaHeading(stringResource(R.string.ui_step_results)) }
                if (run.steps.isEmpty()) item { Text(stringResource(R.string.ui_no_step_details), color = SeqColors.Muted) }
                items(run.steps) { step ->
                    QaPanel {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("#${step.step} " + qaAction(step.action), Modifier.weight(1f), fontWeight = FontWeight.Medium)
                            SeqChip(qaStatus(step.status), qaColor(step.status))
                        }
                        Text(stringResource(R.string.ui_expected_action), color = SeqColors.Muted, fontSize = 11.sp)
                        Text(StepOutcome.expected(step.action), fontSize = 12.sp)
                        Text(stringResource(R.string.ui_actual), color = SeqColors.Muted, fontSize = 11.sp)
                        Text(step.detail.ifBlank { qaStatus(step.status) }, fontSize = 13.sp)
                        Text("${step.ms} ms", color = SeqColors.Muted, fontSize = 11.sp)
                    }
                }
                item { Text("Run ID: " + run.runId, fontSize = 10.sp, color = SeqColors.Muted) }
            }
        } else if (detail != null) {
            val matching = rows.filter { QaAnalytics.sameRevision(QaAnalytics.caseKey(it), detail) }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { QaPanel { Text(detail.name, fontWeight = FontWeight.Bold); Text(detail.suite + " · v" + detail.version); QaCounts(matching); Text(stringResource(R.string.ui_avg_duration, qaAverage(matching)), fontSize = 12.sp); if (QaAnalytics.mixed(matching)) Text(stringResource(R.string.ui_mixed_pass_fail), color = QaOther, fontSize = 12.sp) } }
                item { QaHeading(stringResource(R.string.ui_problem_steps)) }
                items(QaAnalytics.failures(matching)) { (key, values) ->
                    QaPanel { Text("#${key.step} ${key.action} · " + stringResource(R.string.final_qa_failures, values.size), color = SeqColors.Error)
                        values.flatMap { it.steps }.filter { it.step == key.step && it.action == key.action && it.status == "FAIL" }.map { it.detail }.filter { it.isNotBlank() }.distinct().take(3).forEach { Text(it, fontSize = 12.sp, color = SeqColors.Muted) }
                        SeqTextButton(onClick = { openReports(key.test, failure = key) }) { Text(stringResource(R.string.ui_view_reports)) }
                    }
                }
                item { QaHeading(stringResource(R.string.ui_device_configs)) }
                items(matching.groupBy(QaAnalytics::device).entries.toList()) { (name, values) -> QaPanel { Text(name); QaCounts(values) } }
                item { SeqTextButton(onClick = { openReports(detail) }) { Text(stringResource(R.string.ui_all_reports)) } }
            }
        } else when(tab) {
            DashboardTab.Overview -> LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    QaPanel {
                        QaHeading(stringResource(R.string.ui_test_results))
                        QaResultRing(rows)
                        if (QaAnalytics.fail(rows) > 0) SeqGlassButton(stringResource(R.string.ui_view_failed), SeqColors.Error,
                            onClick = { openReports(status = "FAIL") }, modifier = Modifier.fillMaxWidth(), icon = Icons.Outlined.ErrorOutline)
                        else if (rows.isEmpty()) Text(stringResource(R.string.ui_no_period_reports), color = SeqColors.Muted, fontSize = 12.sp)
                    }
                }
                item {
                    val coverage = QaAnalytics.coverage(rows, data?.publishedCases?.filter { suite == "All suites" || it.suite == suite })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        QaMetric(stringResource(R.string.ui_test_sessions), QaAnalytics.sessions(rows).size.toString(), stringResource(R.string.final_qa_case_executions, rows.size), Modifier.weight(1f))
                        QaMetric(stringResource(R.string.ui_case_coverage), coverage?.let { "${it.first} / ${it.second}" } ?: "—", stringResource(R.string.ui_current_revisions), Modifier.weight(1f))
                    }
                }
                item {
                    val active = rows.map { it.testerUid }.filter { it.isNotBlank() && it != uid }.distinct().size
                    QaNavigation("Joined QA", stringResource(R.string.final_qa_joined_count, active, data?.joined?.toString() ?: "—"),
                        Icons.Outlined.Groups) { showRoster = true }
                }
                item {
                    QaNavigation(stringResource(R.string.ui_tested_devices), stringResource(R.string.final_qa_configs_count, rows.map(QaAnalytics::device).distinct().size),
                        Icons.Outlined.PhoneAndroid) { chooseTab(DashboardTab.Devices) }
                }
                item { QaNavigation(stringResource(R.string.ui_advanced_stats), stringResource(R.string.ui_daily_activity_info), Icons.Outlined.Analytics) { chooseTab(DashboardTab.Advanced) } }
            }
            DashboardTab.Cases -> {
                val published = data?.publishedCases.orEmpty().filter { suite == "All suites" || it.suite == suite }
                val groups = QaAnalytics.caseGroups(rows, published).filter { it.title.contains(caseSearch, ignoreCase = true) }
                OutlinedTextField(caseSearch, { caseSearch = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text(stringResource(R.string.ui_search_cases)) }, leadingIcon = { Icon(Icons.Outlined.Search, null) })
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (groups.isEmpty()) item { Text(stringResource(R.string.ui_no_matching_cases), color = SeqColors.Muted) }
                    items(groups, key = { it.identity }) { group ->
                        val choice = revisions[group.identity]
                        val allRevisions = choice == "__all__"
                        val key = group.revisions.firstOrNull { it.version == choice } ?: group.published ?: group.revisions.first()
                        val values = rows.filter {
                            val runKey = QaAnalytics.caseKey(it)
                            if (allRevisions) runKey.identity == group.identity else QaAnalytics.sameRevision(runKey, key)
                        }
                        val failed = if (allRevisions) null else QaAnalytics.failures(values).firstOrNull()
                        val failedStep = failed?.let { (failure, matching) ->
                            matching.flatMap { it.steps }.firstOrNull {
                                it.status == "FAIL" && it.step == failure.step && it.action == failure.action
                            }
                        }
                        QaPanel {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(group.title.ifBlank { unnamedCase }, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                    Text((if (allRevisions) stringResource(R.string.ui_all_revisions) else key.suite) + if (group.published == null) " · History" else "", color = SeqColors.Muted, fontSize = 11.sp)
                                }
                                QaRevisionMenu(group, key, allRevisions) { revisions[group.identity] = it }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                QaSmallMetric(stringResource(R.string.ui_pass_rate), qaRate(values), SeqColors.Teal, Modifier.weight(1f))
                                QaSmallMetric("PASSED", QaAnalytics.pass(values).toString(), SeqColors.Success, Modifier.weight(1f))
                                QaSmallMetric("FAILED", QaAnalytics.fail(values).toString(), SeqColors.Error, Modifier.weight(1f))
                            }
                            if (values.isEmpty()) Text(stringResource(R.string.ui_not_executed_period), color = SeqColors.Muted, fontSize = 12.sp)
                            else Text(stringResource(R.string.final_qa_executions, values.size) + " · " + stringResource(R.string.final_qa_other_count, values.size - QaAnalytics.pass(values) - QaAnalytics.fail(values)),
                                fontSize = 11.sp, color = SeqColors.Muted)
                            if (failed != null) {
                                HorizontalDivider(color = SeqColors.Border)
                                Text(stringResource(R.string.ui_frequent_failed), color = SeqColors.Muted, fontSize = 11.sp)
                                Text("#${failed.first.step} " + (failedStep?.detail?.takeIf { it.isNotBlank() } ?: qaAction(failed.first.action)),
                                    color = SeqColors.Error, fontSize = 13.sp, maxLines = 2)
                            }
                            if (QaAnalytics.mixed(values)) Text(stringResource(R.string.ui_mixed_verdicts), color = QaOther, fontSize = 11.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (!allRevisions) SeqGlassButton(stringResource(R.string.ui_details), SeqColors.Primary, onClick = { selectedCase = key }, modifier = Modifier.weight(1f))
                                SeqGlassButton(stringResource(R.string.ui_view_reports), SeqColors.Teal, onClick = {
                                    if (allRevisions) openReports(identity = group.identity) else openReports(key)
                                },
                                    enabled = values.isNotEmpty(), modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            DashboardTab.Devices -> LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { Text(stringResource(R.string.ui_device_model_info), color = SeqColors.Muted, fontSize = 12.sp) }
                if (rows.isEmpty()) item { Text(stringResource(R.string.ui_no_device_reports), color = SeqColors.Muted) }
                items(rows.groupBy(QaAnalytics::device).entries.sortedByDescending { QaAnalytics.fail(it.value) }) { (name, values) ->
                    QaPanel {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.PhoneAndroid, null, tint = SeqColors.Teal)
                            Spacer(Modifier.width(8.dp))
                            Text(name, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                            Text(qaRate(values), color = SeqColors.Teal, fontWeight = FontWeight.Bold)
                        }
                        QaCounts(values)
                        Text(stringResource(R.string.final_qa_executions, values.size) + " · " + stringResource(R.string.final_qa_session_count, QaAnalytics.sessions(values).size), color = SeqColors.Muted, fontSize = 11.sp)
                        SeqGlassButton(stringResource(R.string.ui_view_reports), SeqColors.Teal, onClick = { openReports(device = name) }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            DashboardTab.Advanced -> LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { QaHeading(stringResource(R.string.ui_daily_activity_utc)) }
                if (rows.isEmpty()) item { Text(stringResource(R.string.ui_no_detailed_reports), color = SeqColors.Muted) }
                items(QaAnalytics.days(rows).entries.toList().takeLast(30).reversed()) { (day, values) ->
                    QaPanel { Row { Text(day, Modifier.weight(1f), fontWeight = FontWeight.Medium); Text(qaRate(values)) }; QaCounts(values) }
                }
                item { QaHeading(stringResource(R.string.ui_build_comparison)); Text(stringResource(R.string.ui_build_period_info), color = SeqColors.Muted, fontSize = 11.sp) }
                items(cohort.filter { suite == "All suites" || it.suite == suite }.groupBy(QaAnalytics::build).entries.sortedByDescending { it.value.maxOf { r -> r.endedAt } }.take(10)) { (name, values) ->
                    QaPanel { Row { Text(name, Modifier.weight(1f)); Text(qaRate(values), color = SeqColors.Teal) }; QaCounts(values) }
                }
                if (loadingDigests) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                if (data?.digests.orEmpty().isNotEmpty()) {
                    item { QaHeading(stringResource(R.string.ui_daily_summaries)); Text(stringResource(R.string.ui_developer_tests_info), color = SeqColors.Muted, fontSize = 11.sp) }
                    items(data?.digests.orEmpty()) { digest ->
                        QaPanel { Text(digest.day, fontWeight = FontWeight.Medium)
                            Text("${digest.pass} PASS · ${digest.fail} FAIL · " + stringResource(R.string.ui_total) + ": " + digest.total, fontSize = 12.sp) }
                    }
                }
                if (data?.digestCursor != null || data?.digestsAvailable == false && !loadingDigests) item {
                    SeqGlassButton(if (data?.digestsAvailable == true) stringResource(R.string.ui_load_older_summaries) else stringResource(R.string.ui_load_daily_summaries),
                        SeqColors.Primary, onClick = { loadDigests() }, enabled = !loadingMore && !loadingDigests, modifier = Modifier.fillMaxWidth())
                }
            }
            DashboardTab.Reports -> {
                if (caseFilter != null || caseIdentityFilter != null || deviceFilter != null || failureFilter != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(listOfNotNull(caseFilter?.let { it.name + " · v" + it.version },
                            caseIdentityFilter?.let { id -> QaAnalytics.caseGroups(rows, data?.publishedCases.orEmpty())
                                .firstOrNull { it.identity == id }?.title?.plus(" · All revisions") ?: "All case revisions" }, deviceFilter,
                            failureFilter?.let { "Step #${it.step}" }).joinToString(" · "),
                            Modifier.weight(1f), fontSize = 12.sp, color = SeqColors.Teal)
                        SeqIconAction(Icons.Outlined.Close, stringResource(R.string.ui_clear_report_filters), onClick = {
                            caseFilter = null; caseIdentityFilter = null; deviceFilter = null; failureFilter = null; resetDetails()
                        })
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("All" to stringResource(R.string.ui_all), "FAIL" to "FAILED", "PASS" to "PASSED", "Other" to stringResource(R.string.ui_other)).forEach { (value, label) ->
                        Text(label, Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                            .background(if (statusFilter == value) qaColor(value).copy(alpha = 0.22f) else SeqColors.Card)
                            .clickable { statusFilter = value; resetDetails() }.padding(vertical = 10.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontSize = 12.sp,
                            color = if (value == "All") SeqColors.Text else qaColor(value))
                    }
                }
                OutlinedTextField(search, { search = it; reportLimit = 20 }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.ui_search_report), fontSize = 12.sp) }, leadingIcon = { Icon(Icons.Outlined.Search, null) })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.final_qa_executions, matchingReports.size), Modifier.weight(1f), color = SeqColors.Muted, fontSize = 12.sp)
                    Box {
                        SeqGlassButton(stringResource(R.string.ui_export), SeqColors.Teal, onClick = { exportOpen = true },
                            enabled = matchingReports.isNotEmpty() && !exporting, compact = true, icon = Icons.Outlined.FileDownload)
                        DropdownMenu(expanded = exportOpen, onDismissRequest = { exportOpen = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.ui_export_csv)) }, onClick = {
                                exportOpen = false; pendingExport = matchingReports; pendingUid = uid; exporting = true; csvLauncher.launch("sequmio-qa.csv")
                            })
                            DropdownMenuItem(text = { Text(stringResource(R.string.ui_export_json)) }, onClick = {
                                exportOpen = false; pendingExport = matchingReports; pendingUid = uid; exporting = true; jsonLauncher.launch("sequmio-qa.json")
                            })
                        }
                    }
                }
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (matchingReports.isEmpty()) item { Text(stringResource(R.string.ui_no_matching_reports), color = SeqColors.Muted) }
                    items(matchingReports.take(reportLimit), key = { it.id }) { run ->
                        QaPanel {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(run.scenario.ifBlank { unnamedCase }, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                                SeqChip(qaStatus(run.status), qaColor(run.status))
                            }
                            Text(QaAnalytics.device(run) + " · v" + run.versions, fontSize = 12.sp, color = SeqColors.Muted)
                            Text("App " + QaAnalytics.build(run) + " · " + qaDuration(run.elapsedSeconds), fontSize = 11.sp, color = SeqColors.Muted)
                            if (run.status == "FAIL") {
                                val step = run.steps.firstOrNull { it.status == "FAIL" }
                                Text(step?.let { "#${it.step} " + it.detail.ifBlank { qaAction(it.action) } } ?: testFailed,
                                    color = SeqColors.Error, fontSize = 13.sp, maxLines = 3)
                            }
                            Text(formatRunDate(run.endedAt), fontSize = 11.sp, color = SeqColors.Muted)
                            SeqGlassButton(stringResource(R.string.ui_open_report), SeqColors.Teal, onClick = { selectedReportId = run.id }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    if (matchingReports.size > reportLimit) item {
                        SeqGlassButton(stringResource(R.string.ui_show_more, matchingReports.size - reportLimit), SeqColors.Primary, onClick = { reportLimit += 20 }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable
private fun QaRosterPage(repository: QaDashboardRepository, appId: String,
    onBack: () -> Unit, onOpenApp: (PublishedApp) -> Unit) {
    var roster by remember(appId) { mutableStateOf<QaRoster?>(null) }
    var error by remember(appId) { mutableStateOf("") }
    var loadingMore by remember(appId) { mutableStateOf(false) }
    var refreshing by remember(appId) { mutableStateOf(true) }
    var refresh by remember(appId) { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    androidx.activity.compose.BackHandler { onBack() }
    LaunchedEffect(repository, appId, refresh) {
        refreshing = true; error = ""
        try { roster = repository.roster(appId) }
        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { error = "Could not load QA. Try again." }
        finally { refreshing = false }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SeqTopBar("Joined QA", onBack)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(appId, Modifier.weight(1f), fontSize = 12.sp, color = SeqColors.Muted)
            SeqGlassButton(stringResource(R.string.ui_refresh), SeqColors.Teal, onClick = { refresh++ },
                compact = true, enabled = !refreshing && !loadingMore)
        }
        if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error.isNotBlank()) Text(localizedNotice(error), color = SeqColors.Error, fontSize = 13.sp)
        val result = roster
        if (result != null) LazyColumn(Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 18.dp)) {
            if (result.entries.isEmpty()) item { Text(stringResource(R.string.ui_no_joined_testers), color = SeqColors.Muted) }
            items(result.entries.size, key = { result.entries[it].testerUid }) { index ->
                val entry = result.entries[index]
                val name = QaRosterPolicy.displayName(entry.displayName, entry.apps.firstOrNull()?.ownerName, index + 1)
                SeqCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(SeqColors.Primary.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center) {
                                Text(name.trim().split(" ").take(2).joinToString("") { it.take(1).uppercase() },
                                    color = SeqColors.Teal, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                Text(stringResource(R.string.ui_joined_date, formatRunDate(entry.joinedAt)), fontSize = 11.sp, color = SeqColors.Muted)
                            }
                            SeqChip("QA", SeqColors.Teal)
                        }
                        if (entry.apps.isEmpty()) Text(stringResource(R.string.ui_no_published_apps), color = SeqColors.Muted, fontSize = 12.sp)
                        else {
                            Text(stringResource(R.string.ui_published_apps), fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = SeqColors.Muted)
                            entry.apps.forEach { app ->
                                Surface(shape = RoundedCornerShape(12.dp), color = SeqColors.Background.copy(alpha = 0.4f),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, SeqColors.Border)) {
                                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            SeqAppLetter(app.packageName, app.name, publishedIcon = app.iconPng)
                                            Spacer(Modifier.width(10.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(app.name, fontWeight = FontWeight.SemiBold)
                                                Text(app.packageName, fontSize = 11.sp, color = SeqColors.Muted)
                                            }
                                        }
                                        val joined = app.packageName in result.memberships.joined
                                        SeqGlassButton(if (joined || !result.memberships.verified) stringResource(R.string.ui_open_test) else stringResource(R.string.ui_join_plus),
                                            SeqColors.Teal, onClick = { onOpenApp(app) }, modifier = Modifier.fillMaxWidth())
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (result.nextCursor != null) item {
                SeqGlassButton(if (loadingMore) stringResource(R.string.ui_loading) else stringResource(R.string.ui_load_more_qa), SeqColors.Primary,
                    onClick = {
                        scope.launch {
                            loadingMore = true; error = ""
                            try { roster = repository.roster(appId, result) }
                            catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                            catch (_: Exception) { error = "Could not load more QA. Try again." }
                            finally { loadingMore = false }
                        }
                    }, enabled = !loadingMore && !refreshing, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable private fun QaPanel(content: @Composable ColumnScope.() -> Unit) {
    SeqCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}
@Composable private fun QaHeading(title: String) = Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
@Composable private fun QaMetric(label: String, value: String, sub: String, modifier: Modifier) {
    SeqCard(modifier) { Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = SeqColors.Muted, fontSize = 11.sp)
        Text(value, fontWeight = FontWeight.Bold, fontSize = 22.sp)
        Text(sub, color = SeqColors.Muted, fontSize = 10.sp)
    } }
}
@Composable private fun QaMenu(label: String, values: List<String>, modifier: Modifier, displayLabels: Map<String, String> = emptyMap(), onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text((displayLabels[label] ?: label) + " ▾", fontSize = 11.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            values.forEach { value -> DropdownMenuItem(text = { Text(displayLabels[value] ?: value) }, onClick = { open = false; onSelect(value) }) }
        }
    }
}
@Composable private fun QaSmallMetric(label: String, value: String, tint: Color, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = SeqColors.Muted, fontSize = 11.sp)
        Text(value, color = tint, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
}
@Composable private fun QaNavigation(title: String, subtitle: String, icon: ImageVector, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        color = SeqColors.Card, border = androidx.compose.foundation.BorderStroke(1.dp, SeqColors.Border)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = SeqColors.Primary, modifier = Modifier.size(25.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(subtitle, color = SeqColors.Muted, fontSize = 12.sp)
            }
            Icon(Icons.Outlined.ChevronRight, null, tint = SeqColors.Muted)
        }
    }
}
@Composable private fun QaRevisionMenu(group: QaCaseGroup, selected: QaCaseKey, allRevisions: Boolean, onSelect: (String) -> Unit) {
    var open by remember(group.identity) { mutableStateOf(false) }
    val latest = stringResource(R.string.ui_latest)
    fun label(key: QaCaseKey) = "v" + key.version.ifBlank { "?" } +
        if (group.published?.version == key.version) " · " + latest else ""
    Box {
        SeqGlassButton((if (allRevisions) stringResource(R.string.ui_all_revisions) else label(selected)) + " ▾", SeqColors.Primary, onClick = { open = true }, compact = true)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            group.revisions.forEach { key ->
                DropdownMenuItem(text = { Text(label(key)) }, onClick = { open = false; onSelect(key.version) })
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.ui_all_revisions)) }, onClick = { open = false; onSelect("__all__") })
        }
    }
}
@Composable private fun QaResultRing(rows: List<QaRun>) {
    val pass = QaAnalytics.pass(rows); val fail = QaAnalytics.fail(rows)
    val total = pass + fail
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(132.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().padding(8.dp)) {
                val stroke = Stroke(width = 11.dp.toPx())
                drawArc(SeqColors.Border, -90f, 360f, false, style = stroke)
                if (total > 0) {
                    val sweep = 360f * pass / total
                    if (pass > 0) drawArc(SeqColors.Success, -90f, sweep, false, style = stroke)
                    if (fail > 0) drawArc(SeqColors.Error, -90f + sweep, 360f - sweep, false, style = stroke)
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(qaRate(rows), fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.ui_pass_rate), color = SeqColors.Muted, fontSize = 11.sp)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf(Triple("PASSED", pass, SeqColors.Success), Triple("FAILED", fail, SeqColors.Error),
                Triple(stringResource(R.string.ui_other), rows.size - total, QaOther)).forEach { (label, value, color) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(color))
                    Spacer(Modifier.width(6.dp))
                    Text(label, Modifier.weight(1f), fontSize = 12.sp, color = SeqColors.Muted)
                    Text(value.toString(), fontWeight = FontWeight.Bold)
                }
            }
            HorizontalDivider(color = SeqColors.Border)
            Row { Text(stringResource(R.string.ui_total), Modifier.weight(1f), fontSize = 12.sp); Text(rows.size.toString(), fontWeight = FontWeight.Bold) }
        }
    }
}
@Composable private fun QaCounts(rows: List<QaRun>) {
    val pass = QaAnalytics.pass(rows); val fail = QaAnalytics.fail(rows)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("$pass PASS", color = SeqColors.Success, fontSize = 12.sp)
        Text("$fail FAIL", color = SeqColors.Error, fontSize = 12.sp)
        Text(stringResource(R.string.final_qa_other_count, rows.size-pass-fail), color = QaOther, fontSize = 12.sp)
    }
}
private fun qaStatus(status: String) = when (status) {
    "PASS" -> "PASS"
    "FAIL" -> "FAIL"
    else -> status.ifBlank { "Unknown" }
}
private fun qaAction(action: String) = runCatching { SmartScenarioSteps.title(action) }.getOrDefault(action.replace('_', ' '))
private fun qaRate(rows: List<QaRun>) = QaAnalytics.rate(rows)?.let { String.format(Locale.ROOT,"%.1f%%",it) } ?: "—"
private fun qaDuration(seconds: Long) = if (seconds < 0) "—" else "${seconds}s"
private fun qaAverage(rows: List<QaRun>) = rows.map { it.elapsedSeconds }.filter { it >= 0 }.takeIf { it.isNotEmpty() }?.average()?.let { String.format(Locale.ROOT,"%.1fs",it) } ?: "—"
private fun qaColor(status: String) = when(status) { "PASS" -> SeqColors.Success; "FAIL" -> SeqColors.Error; else -> QaOther }
private fun formatRunDate(time: Long): String = if (time <= 0) "Unknown date" else SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(Date(time)) + " UTC"
