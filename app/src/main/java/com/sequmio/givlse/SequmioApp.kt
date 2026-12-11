package com.sequmio.givlse

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.graphics.vector.ImageVector
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.sequmio.givlse.data.HistoryRunSummary
import com.sequmio.givlse.data.RunReportStore
import com.sequmio.givlse.data.ManualReview
import com.sequmio.givlse.data.ManualReviewRequest
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.sequmio.givlse.runner.RunCompletion
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sequmio.givlse.data.AppCatalog
import com.sequmio.givlse.data.SettingsStore
import com.sequmio.givlse.data.ResultReturnStatus
import com.sequmio.givlse.data.MyAppDraftStore
import com.sequmio.givlse.data.ScenarioCodec
import com.sequmio.givlse.data.PublishedApp
import com.sequmio.givlse.data.toDraft
import com.sequmio.givlse.account.SequmioAccount
import com.sequmio.givlse.model.*
import com.sequmio.givlse.runner.CycleAccessibilityService
import com.sequmio.givlse.runner.RunnerRuntime
import com.sequmio.givlse.runner.RecorderRuntime
import java.text.SimpleDateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.sequmio.givlse.data.PlanCaseUpdates
import com.sequmio.givlse.data.OwnerPlanSync
import com.sequmio.givlse.data.JoinedPlanSync
import com.sequmio.givlse.data.CommunityRepository
import java.util.Locale

private const val RUNNER_DISCONNECTED_MESSAGE =
    "Android access is enabled, but Runner is not connected. Retry connection below."

private enum class Page { RUNNER, APP_LIST, PLAN_APP_LIST, MY_APP, HISTORY, PLAN, SETUP,
    SETTINGS, LANGUAGE, ABOUT, SUPPORT, SUITE_MANAGER, SCENARIO_EDITOR, QA_DASHBOARD, QA_PROGRESS, ONBOARDING }

@Composable
internal fun SequmioApp(
    permissionRefreshToken: Int,
    systemAccessibilityEnabled: Boolean,
    resultOpenVersion: Int,
    supportOpenVersion: Int,
    requestNotificationPermission: () -> Unit,
    refreshRunnerConnection: () -> Unit,
    openAccessibility: () -> Unit,
    openAccessibilityList: () -> Unit,
    openDisplaySettings: () -> Unit,
    openAppDetails: () -> Unit,
    updateCode: Int? = null,
    onUpdateNow: (Int) -> Unit = {},
    onUpdateLater: (Int) -> Unit = {}
) {
    val context = LocalContext.current
    val store = remember { SettingsStore(context) }
    var returnStatus by remember { mutableStateOf(store.resultReturnStatus()) }
    var returnHintDismissed by remember { mutableStateOf(store.resultReturnHintDismissed()) }
    DisposableEffect(store) {
        val unsubscribe = store.observeResultReturnSettings {
            returnStatus = store.resultReturnStatus()
            returnHintDismissed = store.resultReturnHintDismissed()
        }
        onDispose { unsubscribe() }
    }
    val apps = remember(permissionRefreshToken) { AppCatalog.list(context) }
    val runner by RunnerRuntime.state.collectAsState()
    var plan by remember { mutableStateOf(store.loadPlan()) }
    var consent by remember { mutableStateOf(store.accessConsentGiven()) }
    // Retain only the language screen across locale-triggered activity recreation.
    var languageScreenOpen by rememberSaveable { mutableStateOf(false) }
    var page by remember { mutableStateOf(if (languageScreenOpen) Page.LANGUAGE else Page.RUNNER) }
    SideEffect { languageScreenOpen = page == Page.LANGUAGE }
    var settingsReturnPage by rememberSaveable { mutableStateOf(Page.RUNNER) }
    var setupReturnPage by remember { mutableStateOf(Page.RUNNER) }
    val account = remember { SequmioAccount(context) }
    val ownerUid = account.profile?.uid
    var supportMonitor by remember(ownerUid) { mutableStateOf(false) }
    LaunchedEffect(ownerUid, permissionRefreshToken) {
        if (ownerUid != null) {
            SupportPush.registerIfAdmin(context, account)
            supportMonitor = SupportPush.registered(context, ownerUid)
        }
    }
    DisposableEffect(ownerUid, supportMonitor) {
        val listener = if (ownerUid != null && supportMonitor)
            account.cloudStore()?.let { db ->
                SupportPush.query(db).addSnapshotListener(com.google.firebase.firestore.MetadataChanges.INCLUDE) { snapshot, error ->
                    if (error == null && snapshot != null) SupportPush.inspect(context, ownerUid, snapshot)
                }
            } else null
        onDispose { listener?.remove() }
    }
    LaunchedEffect(supportOpenVersion) {
        if (supportOpenVersion > 0) page = Page.SUPPORT
    }
    val uploadPrefs = remember { com.sequmio.givlse.data.CloudUploadPrefs(context) }
    var reportConsentRevision by remember { mutableIntStateOf(0) }
    val reportsEnabled = remember(ownerUid,page,reportConsentRevision,permissionRefreshToken) { uploadPrefs.enabled }
    val evidenceEnabled = remember(ownerUid,page,reportConsentRevision,permissionRefreshToken) {
        Build.VERSION.SDK_INT >= 34 && ownerUid?.let {
            com.sequmio.givlse.data.EvidenceStore(context).enabled(it)
        } == true
    }
    var reportConsentFor by remember(ownerUid) { mutableStateOf<String?>(null) }
    var consentFromOnboarding by remember(ownerUid) { mutableStateOf(false) }
    var initialConsentPresented by remember(ownerUid) { mutableStateOf(false) }
    var onboardingStep by rememberSaveable { mutableIntStateOf(store.onboardingStep()) }
    var onboardingChoice by rememberSaveable { mutableStateOf("runner") }
    var onboardingReturn by rememberSaveable { mutableStateOf(Page.RUNNER) }
    var checklistHidden by remember { mutableStateOf(store.gettingStartedHidden()) }
    LaunchedEffect(Unit) {
        if (!store.onboardingFinished() && page == Page.RUNNER && resultOpenVersion == 0 &&
            runner.phase !in listOf(RunPhase.RUNNING,RunPhase.PAUSED,RunPhase.FINISHED)) {
            if (!store.onboardingStarted() && (consent || plan.targets.isNotEmpty() || ownerUid != null)) store.finishOnboarding()
            else { store.startOnboarding(); page = Page.ONBOARDING }
        }
    }
    var joinedPublished by remember(ownerUid) { mutableStateOf<List<PublishedApp>?>(null) }
    var excludedJoined by remember(ownerUid) {
        mutableStateOf(ownerUid?.let(store::excludedJoinedApps).orEmpty())
    }
    var joinedRefresh by remember(ownerUid) { mutableIntStateOf(0) }
    var startRequested by remember(ownerUid) { mutableStateOf(false) }
    var syncingJoined by remember(ownerUid) { mutableStateOf(false) }
    var joinedSyncMessage by remember(ownerUid) { mutableStateOf("") }
    val onPlanPage = page == Page.PLAN
    var lastJoinedRefresh by remember(ownerUid) { mutableIntStateOf(-1) }
    var lastJoinedVerifiedAt by remember(ownerUid) { mutableLongStateOf(-1L) }
    var queuedJoined by remember(ownerUid) {
        mutableStateOf<List<Pair<PublishedApp, InstalledApp>>>(emptyList())
    }
    LaunchedEffect(ownerUid, permissionRefreshToken, joinedRefresh, onPlanPage, startRequested) {
        val uid = ownerUid ?: return@LaunchedEffect
        if (startRequested) return@LaunchedEffect
        val now = android.os.SystemClock.elapsedRealtime()
        if (!onPlanPage && lastJoinedRefresh == joinedRefresh && lastJoinedVerifiedAt >= 0L &&
            now - lastJoinedVerifiedAt < 120_000L) return@LaunchedEffect
        syncingJoined = true
        joinedSyncMessage = context.getString(R.string.ui_sync_checking)
        try {
            val snapshot = kotlinx.coroutines.withTimeoutOrNull(15_000L) {
                CommunityRepository(account).joinedPublishedApps(uid, force = true)
            } ?: error("Joined apps sync timed out")
            if (account.profile?.uid == uid) {
                joinedPublished = snapshot
                lastJoinedRefresh = joinedRefresh
                lastJoinedVerifiedAt = android.os.SystemClock.elapsedRealtime()
                joinedSyncMessage = context.getString(R.string.ui_sync_updated)
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (error: Exception) {
            // No authoritative response: retain the last verified snapshot and local plan.
            joinedSyncMessage = context.getString(R.string.ui_sync_saved)
            android.util.Log.w("SequmioSync", "Joined apps sync unavailable", error)
        } finally { syncingJoined = false }
    }
    val draftStore = remember(ownerUid) { MyAppDraftStore(context, ownerUid) }
    var ownAppDraft by remember(ownerUid) { mutableStateOf(draftStore.load()) }
    var ownedChoices by remember(ownerUid) { mutableStateOf(draftStore.choices()) }
    var publishedOwned by remember(ownerUid) {
        mutableStateOf(if (ownerUid == null) emptyList() else draftStore.publishedDrafts())
    }
    var excludedOwned by remember(ownerUid) {
        mutableStateOf(ownerUid?.let(store::excludedOwnedApps).orEmpty())
    }
    var initialOwnerSyncDone by remember(ownerUid) { mutableStateOf(false) }
    var draftRevision by remember(ownerUid) { mutableIntStateOf(0) }
    var restoreRevision by remember(ownerUid) { mutableIntStateOf(0) }
    val onMyApp = page == Page.MY_APP
    var restoring by remember(ownerUid, onMyApp, restoreRevision) {
        mutableStateOf(ownerUid != null && onMyApp)
    }
    var restoreError by remember(ownerUid, onMyApp, restoreRevision) { mutableStateOf(false) }
    fun reloadDraft() {
        ownAppDraft = draftStore.load()
        ownedChoices = draftStore.choices()
        draftRevision++
    }
    fun saveDraft(updated: com.sequmio.givlse.data.MyAppDraft) {
        draftStore.save(updated)
        ownAppDraft = updated
        ownedChoices = draftStore.choices()
    }
    LaunchedEffect(ownerUid, onMyApp, restoreRevision) {
        if (ownerUid != null && (onMyApp || !initialOwnerSyncDone)) {
            try {
                val owned = kotlinx.coroutines.withTimeoutOrNull(10_000L) {
                    com.sequmio.givlse.data.CommunityRepository(account).myApps(ownerUid)
                } ?: error("Cloud sync timed out")
                if (account.profile?.uid == ownerUid) {
                    draftStore.restoreOwned(owned)
                    publishedOwned = draftStore.publishedDrafts()
                    initialOwnerSyncDone = true
                    reloadDraft()
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                restoreError = true
            } finally { restoring = false }
        }
    }
    LaunchedEffect(ownerUid) {
        if (page in listOf(Page.SCENARIO_EDITOR, Page.SUITE_MANAGER, Page.QA_DASHBOARD))
            page = Page.MY_APP
    }
    var durationTarget by remember { mutableStateOf<TestTarget?>(null) }
    var message by remember { mutableStateOf("") }
    val completion by RunnerRuntime.completion.collectAsState()
    LaunchedEffect(completion?.id) {
        if (completion != null) {
            page = Page.RUNNER
            message = ""
        }
    }
    // A notification may reopen the Activity, but never resurrect an old popup.
    LaunchedEffect(resultOpenVersion) {
        if (resultOpenVersion > 0) page = Page.RUNNER
    }
    var recorderNotice by remember(ownerUid) { mutableStateOf("") }
    var recordingFinishedGuide by remember(ownerUid) { mutableStateOf(false) }
    val qaNamePrefs = remember { com.sequmio.givlse.data.QaNameSharing(context) }
    var qaNameDecision by remember(ownerUid) { mutableStateOf(ownerUid?.let(qaNamePrefs::decision)) }
    val nameScope = rememberCoroutineScope()
    fun saveNameDecision(share: Boolean) {
        val uid = ownerUid ?: return
        qaNamePrefs.set(uid, share)
        qaNameDecision = share
        nameScope.launch {
            try { CommunityRepository(account).setRosterNameSharing(uid, share) }
            catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (_: Exception) { android.util.Log.w("SequmioSync", "QA name sync will retry on next membership refresh") }
        }
    }
    var selectedScenarioIndex by remember(ownerUid) { mutableIntStateOf(0) }
    val recorder by RecorderRuntime.state.collectAsState()
    LaunchedEffect(recorder) {
        if (!recorder.recording && recorder.message.isNotBlank()) {
            if (recorder.message.startsWith("Test case created")) {
                reloadDraft()
                selectedScenarioIndex = (runCatching { ScenarioCodec.split(ownAppDraft.scenarioJson).lastIndex }.getOrDefault(-1))
                if (selectedScenarioIndex >= 0) {
                    page = Page.SCENARIO_EDITOR
                    recordingFinishedGuide = true
                }
            }
            recorderNotice = recorder.message
            RecorderRuntime.set(com.sequmio.givlse.runner.RecorderState())
        }
    }
    // Bind status is independent of a test session's snapshot and survives
    // Activity recreation while Android keeps the actual service connected.
    val liveService by CycleAccessibilityService.connection.collectAsState()
    val connected = systemAccessibilityEnabled && liveService != null
    LaunchedEffect(connected) {
        if (connected && message == RUNNER_DISCONNECTED_MESSAGE) message = ""
    }
    val notificationsGranted = remember(permissionRefreshToken) {
        androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED)
    }
    val openPrivacy = {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://givlse.github.io/AppCycleTester/privacy.html"))
        )
    }
    val active = runner.phase == RunPhase.RUNNING || runner.phase == RunPhase.PAUSED
    // First signed-in session: offer metadata sharing, never silently grant it.
    LaunchedEffect(ownerUid, account.busy, active, recorder.recording, completion?.id, page, reportConsentRevision) {
        val uid = ownerUid ?: return@LaunchedEffect
        if (QaReportConsentPolicy.shouldPrompt(
                signedIn = true,
                hasDecision = uploadPrefs.hasDecisionFor(uid),
                alreadyPresented = initialConsentPresented,
                canPresent = !account.busy && !active && !recorder.recording && completion == null &&
                    reportConsentFor == null && page in listOf(Page.RUNNER, Page.SETTINGS, Page.ONBOARDING, Page.APP_LIST)
            )) {
            initialConsentPresented = true
            consentFromOnboarding = false
            reportConsentFor = uid
        }
    }
    val reportRevision by RunReportStore.revision.collectAsState()
    var reciprocalApp by remember(ownerUid) { mutableStateOf<PublishedApp?>(null) }
    val pendingReviews by produceState<Pair<String?, List<ManualReviewRequest>>>(
        null to emptyList(), ownerUid, reportRevision, active) {
        value = ownerUid to if (active) emptyList() else withContext(Dispatchers.IO) {
            RunReportStore(context.applicationContext).pendingManualReviews(ownerUid)
        }
    }
    val pendingReview = pendingReviews.second.firstOrNull()?.takeIf { pendingReviews.first == ownerUid }
    LaunchedEffect(pendingReview, completion?.id) {
        if (pendingReview != null && completion != null) {
            completion?.let { result ->
                if (RunnerRuntime.dismissCompletion(result.id)) runCatching {
                    context.getSystemService(android.app.NotificationManager::class.java).cancel(411)
                }
            }
        }
    }
    val progressRevision by com.sequmio.givlse.data.QaProgressStore.revision.collectAsState()
    LaunchedEffect(ownerUid, permissionRefreshToken) {
        ownerUid?.let { com.sequmio.givlse.data.QaProgressSync.enqueue(context,it) }
    }
    LaunchedEffect(ownerUid, page) {
        if (page == Page.QA_PROGRESS) ownerUid?.let { com.sequmio.givlse.data.QaProgressSync.enqueue(context,it) }
    }
    LaunchedEffect(ownerUid, joinedPublished, apps) {
        val uid = ownerUid
        if (uid != null && account.profile?.uid == uid && joinedPublished != null) {
            com.sequmio.givlse.data.QaProgressStore(context).setJoined(uid,
                joinedPublished.orEmpty().map { it.packageName }, apps.map { it.packageName }.toSet())
        }
        com.sequmio.givlse.data.QaReminderScheduler.reconcile(context)
    }
    val runReports by produceState(emptyList<HistoryRunSummary>(), page, reportRevision) {
        if (page == Page.HISTORY) value = withContext(Dispatchers.IO) {
            RunReportStore(context.applicationContext).recent().map(HistoryRunSummary::fromReport)
        }
    }
    fun setPlan(p: TestPlan) { plan = p; store.savePlan(p) }
    // Auto-import after sign-in even if My App or Community has never been opened.
    // Wait until the current run/duration dialog ends before modifying its plan.
    LaunchedEffect(ownerUid, publishedOwned, excludedOwned, apps, active, durationTarget) {
        if (!active && durationTarget == null) {
            val next = OwnerPlanSync.merge(plan, ownerUid, publishedOwned, apps, excludedOwned)
            if (next != plan) setPlan(next)
        }
    }
    // A null snapshot means offline / not yet verified, never "no memberships".
    LaunchedEffect(ownerUid, joinedPublished, excludedJoined, apps, active, durationTarget, queuedJoined, startRequested) {
        if (!active && !startRequested && durationTarget == null) {
            val uid = ownerUid
            if (account.profile?.uid == uid) {
                var next = JoinedPlanSync.merge(plan, uid, joinedPublished, apps, excludedJoined)
                if (uid != null && queuedJoined.isNotEmpty()) {
                    queuedJoined.forEach { (remote, installed) ->
                        if (installed.packageName !in excludedJoined &&
                            apps.any { it.packageName == installed.packageName }) {
                            // Do not overwrite a newer verified publication with a queued join.
                            val latest = joinedPublished?.firstOrNull { it.packageName == remote.packageName }
                            if (latest != null || joinedPublished == null)
                                next = JoinedPlanSync.addExplicit(next, uid, latest ?: remote, installed)
                        }
                    }
                    queuedJoined = emptyList()
                }
                if (next != plan) setPlan(next)
            }
        }
    }
    fun setJoinedExcluded(pkg: String, excluded: Boolean) {
        val uid = ownerUid ?: return
        store.setJoinedExcluded(uid, pkg, excluded)
        excludedJoined = store.excludedJoinedApps(uid)
    }
    fun setOwnedExcluded(pkg: String, excluded: Boolean) {
        val uid = ownerUid ?: return
        store.setOwnedExcluded(uid, pkg, excluded)
        excludedOwned = store.excludedOwnedApps(uid)
    }
    fun addInstalledToPlan(installed: InstalledApp) {
        if (active) return
        val uid = ownerUid
        val draft = publishedOwned.firstOrNull { it.packageName == installed.packageName }
        if (uid != null && draft != null) {
            setOwnedExcluded(installed.packageName, false)
            val next = OwnerPlanSync.addExplicit(plan, uid, draft, installed)
            if (next != plan) setPlan(next)
        } else if (uid != null && joinedPublished?.any { it.packageName == installed.packageName } == true) {
            val remote = joinedPublished!!.first { it.packageName == installed.packageName }
            setJoinedExcluded(installed.packageName, false)
            val next = JoinedPlanSync.addExplicit(plan, uid, remote, installed)
            if (next != plan) setPlan(next)
        } else if (plan.targets.none { it.packageName == installed.packageName }) {
            setPlan(plan.copy(targets = plan.targets + TestTarget(
                installed.packageName, installed.activityClass, installed.label)))
        }
    }
    fun syncEditedCase(oldRaw: String, newRaw: String, packageName: String) {
        if (active || oldRaw.isBlank()) return
        val next = plan.targets.map { PlanCaseUpdates.replaceLocal(it, packageName, oldRaw, newRaw) }
        if (next != plan.targets) setPlan(plan.copy(targets = next))
    }
    fun saveEditedCase(updated: com.sequmio.givlse.data.MyAppDraft) {
        val cases = ScenarioCodec.split(ownAppDraft.scenarioJson).toMutableList()
        val previous = cases.getOrNull(selectedScenarioIndex)
        if (previous != null) cases[selectedScenarioIndex] = updated.scenarioJson
        else cases.add(updated.scenarioJson)
        val combined = ScenarioCodec.compose(cases)
        require(combined.length <= 48000) { "Test cases exceed the 48 KB limit" }
        val count = cases.sumOf { org.json.JSONObject(it).optJSONArray("steps")?.length() ?: 0 }
        require(count <= 150) { "Too many combined test steps" }
        if (previous != null) syncEditedCase(previous, updated.scenarioJson, ownAppDraft.packageName)
        saveDraft(ownAppDraft.copy(scenarioJson = combined))
    }
    fun joinCommunity(published: PublishedApp, installed: InstalledApp) {
        val uid = ownerUid ?: return
        if (account.profile?.uid != uid || published.ownerUid == uid) return
        setJoinedExcluded(installed.packageName, false)
        // A just-confirmed join may not be in the previous server snapshot.
        joinedPublished = joinedPublished?.filterNot { it.packageName == published.packageName }?.plus(published)
        if (active || durationTarget != null) {
            queuedJoined = queuedJoined.filterNot { it.first.packageName == published.packageName } +
                (published to installed)
        } else {
            val next = JoinedPlanSync.addExplicit(plan, uid, published, installed)
            if (next != plan) setPlan(next)
        }
        joinedRefresh++
    }
    fun openSettings() {
        settingsReturnPage = when (page) {
            Page.SETUP, Page.PLAN, Page.SETTINGS, Page.LANGUAGE -> Page.RUNNER
            else -> page
        }
        page = Page.SETTINGS
    }
    fun openPermissions(returnTo: Page) {
        setupReturnPage = returnTo
        page = Page.SETUP
    }
    fun start() {
        if (startRequested) return
        if (pendingReview != null) { page = Page.RUNNER; return }
        if (plan.targets.isEmpty()) { page = Page.PLAN; return }
        if (plan.targets.any { it.origin == "community" } && !uploadPrefs.enabled) {
            if (ownerUid == null) { message = context.getString(R.string.ui_signin_community); openSettings() }
            else { consentFromOnboarding = false; reportConsentFor = ownerUid }
            return
        }
        if (!consent || !isSequmioAccessibilityEnabled(context)) {
            openPermissions(Page.RUNNER)
            return
        }
        // Recheck the live service at the moment of Start, not a cached UI flag.
        refreshRunnerConnection()
        if (!CycleAccessibilityService.refreshConnection()) {
            message = RUNNER_DISCONNECTED_MESSAGE
            return
        }
        if (plan.targets.any { it.origin == "community" }) {
            startRequested = true
            message = context.getString(R.string.ui_check_latest)
            return
        }
        message = CycleAccessibilityService.instance?.let { it.start(plan).orEmpty() }
            ?: RUNNER_DISCONNECTED_MESSAGE
        if (message.isEmpty()) page = Page.RUNNER
    }
    // User-started preflight: never launch a saved community suite until its
    // current publication and membership have been checked on the server.
    LaunchedEffect(ownerUid, page, startRequested) {
        if (!startRequested) return@LaunchedEffect
        val uid = ownerUid
        try {
            if (uid == null || page != Page.RUNNER) return@LaunchedEffect
            val snapshot = kotlinx.coroutines.withTimeoutOrNull(15_000L) {
                CommunityRepository(account).joinedPublishedApps(uid, force = true)
            } ?: error("Sync timed out")
            if (account.profile?.uid != uid || page != Page.RUNNER || active) return@LaunchedEffect
            val before = plan
            val next = JoinedPlanSync.merge(before, uid, snapshot, AppCatalog.list(context), excludedJoined)
            joinedPublished = snapshot
            queuedJoined = emptyList()
            lastJoinedRefresh = joinedRefresh
            lastJoinedVerifiedAt = android.os.SystemClock.elapsedRealtime()
            joinedSyncMessage = context.getString(R.string.ui_sync_updated)
            if (next != before) setPlan(next)
            if (before.targets.map { it.packageName } != next.targets.map { it.packageName }) {
                message = context.getString(R.string.ui_community_changed)
                return@LaunchedEffect
            }
            val invalid = next.targets.firstNotNullOfOrNull { target ->
                JoinedPlanSync.automaticIssue(target)?.let { target.label + ": " + it }
            }
            if (invalid != null) { message = invalid; return@LaunchedEffect }
            if (!uploadPrefs.enabledFor(uid) || !consent || !isSequmioAccessibilityEnabled(context)) {
                message = context.getString(R.string.ui_review_permissions)
                return@LaunchedEffect
            }
            message = CycleAccessibilityService.instance?.let { it.start(next).orEmpty() }
                ?: RUNNER_DISCONNECTED_MESSAGE
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) {
            message = context.getString(R.string.ui_check_latest_error)
            joinedSyncMessage = context.getString(R.string.ui_sync_saved)
        } finally { startRequested = false }
    }
    fun requestStart() = start()
    fun finishOnboarding(destination: Page) {
        store.finishOnboarding()
        page = destination
    }
    val gettingStarted = GettingStartedState(
        signedIn = ownerUid != null,
        accessibility = consent && connected,
        details = publishedOwned.isNotEmpty() || ownAppDraft.validateDetails().isEmpty(),
        testCase = publishedOwned.isNotEmpty() || (ownAppDraft.scenarioJson.isNotBlank() && runCatching {
            ScenarioCodec.parseAll(ownAppDraft.scenarioJson,ownAppDraft.packageName)
        }.isSuccess),
        published = publishedOwned.isNotEmpty(),
        reports = reportsEnabled
    )
    val mainTabs = listOf(Page.RUNNER, Page.APP_LIST, Page.MY_APP, Page.HISTORY)
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        if (page in mainTabs) {
            Row(
                Modifier.fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("SEQUMIO", color = SeqColors.Muted, fontSize = 11.sp,
                    letterSpacing = 2.4.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.weight(1f))
                SeqIconAction(
                    Icons.Outlined.Settings, stringResource(R.string.ui_settings), onClick = { openSettings() },
                    tint = SeqColors.Primary
                )
            }
        }
        if (page == Page.RUNNER && returnStatus == ResultReturnStatus.NOT_OBSERVED &&
            !returnHintDismissed && !active) {
            SeqCard(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(R.string.ui_return_not_observed), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text(stringResource(R.string.ui_return_still_runs), color = SeqColors.Muted, fontSize = 12.sp)
                        SeqTextButton(onClick = { openPermissions(Page.RUNNER) }) {
                            Text(stringResource(R.string.ui_review_launch))
                        }
                    }
                    IconButton(onClick = { store.setResultReturnHintDismissed(true) }) {
                        Icon(Icons.Outlined.Close, stringResource(R.string.ui_hide_return_hint), tint = SeqColors.Muted)
                    }
                }
            }
        }
        Box(Modifier.weight(1f)) {
            when (page) {
                Page.ONBOARDING -> SequmioOnboarding(
                    step = onboardingStep, choice = onboardingChoice,
                    account = account, consent = consent, accessibilityReady = connected,
                    systemEnabled = systemAccessibilityEnabled, notificationsGranted = notificationsGranted,
                    onStep = { onboardingStep = it; if(!store.onboardingFinished()) store.saveOnboardingStep(it) },
                    onChoice = { onboardingChoice = it },
                    onPermissions = { openPermissions(Page.ONBOARDING) },
                    onNotifications = requestNotificationPermission,
                    onSkip = { finishOnboarding(onboardingReturn) },
                    reportsEnabled = reportsEnabled,
                    evidenceEnabled = evidenceEnabled,
                    onEnableReports = { consentFromOnboarding = true; reportConsentFor = ownerUid },
                    onFinish = {
                        val destination = when(onboardingChoice) {
                            "publish" -> Page.MY_APP
                            "explore" -> Page.APP_LIST
                            "permissions" -> Page.SETUP
                            else -> onboardingReturn
                        }
                        if(destination == Page.SETUP) setupReturnPage = Page.RUNNER
                        finishOnboarding(destination)
                    }
                )
                Page.RUNNER -> Box(Modifier.fillMaxSize()) {
                    SeqRunnerAtmosphere(Modifier.matchParentSize())
                    SequmioHome(
                    plan, runner, connected, systemAccessibilityEnabled, message,
                    onStart = { requestStart() },
                    starting = startRequested,
                    updateCode = updateCode.takeIf { !active && !startRequested && !recorder.recording &&
                        completion == null && pendingReview == null && reportConsentFor == null && durationTarget == null },
                    onUpdateNow = { code ->
                        if (RunnerRuntime.state.value.phase !in listOf(RunPhase.RUNNING, RunPhase.PAUSED) && !startRequested)
                            onUpdateNow(code)
                    },
                    onUpdateLater = onUpdateLater,
                    onEdit = { page = Page.PLAN },
                    onSetup = { openPermissions(Page.RUNNER) },
                    onRetryConnection = refreshRunnerConnection,
                    onPause = { CycleAccessibilityService.instance?.pause() },
                    onResume = { CycleAccessibilityService.instance?.resume() },
                    onStop = { CycleAccessibilityService.instance?.stop() },
                    gettingStarted = if (!active && !recorder.recording && !checklistHidden && !gettingStarted.complete && completion == null) gettingStarted else null,
                    onGettingStartedSelect = { index ->
                        when(index) {
                            0 -> openSettings()
                            1 -> openPermissions(Page.RUNNER)
                            2 -> if(ownerUid == null) openSettings() else {
                                consentFromOnboarding = false; reportConsentFor = ownerUid
                            }
                            else -> page = Page.MY_APP
                        }
                    },
                    onGettingStartedDismiss = { store.hideGettingStarted(true); checklistHidden = true }
                    )
                }
                Page.PLAN -> SequmioPlan(
                    plan = plan, enabled = !active && !startRequested && !syncingJoined,
                    syncMessage = if (ownerUid != null) joinedSyncMessage else "",
                    syncing = syncingJoined,
                    onRefreshCases = if (ownerUid != null) ({ joinedRefresh++ }) else null,
                    onBack = { page = Page.RUNNER },
                    onAdd = { page = Page.PLAN_APP_LIST },
                    onDuration = { durationTarget = it },
                    onUp = { index, delta ->
                        val destination = index + delta
                        if (destination in plan.targets.indices) {
                            val changed = plan.targets.toMutableList()
                            changed.add(destination, changed.removeAt(index))
                            setPlan(plan.copy(targets = changed))
                        }
                    },
                    onRemove = { pkg ->
                        if (publishedOwned.any { it.packageName == pkg } ||
                            plan.targets.any { it.packageName == pkg && it.origin == "owner" })
                            setOwnedExcluded(pkg, true)
                        if (joinedPublished?.any { it.packageName == pkg } == true ||
                            plan.targets.any { it.packageName == pkg && it.origin == "community" })
                            setJoinedExcluded(pkg, true)
                        setPlan(plan.copy(targets = plan.targets.filterNot { it.packageName == pkg }))
                    },
                    onRepeat = { setPlan(plan.copy(repeatMode = it)) },
                    onCount = { setPlan(plan.copy(repeatCount = it)) },
                    onLimit = { setPlan(plan.copy(maxDurationMinutes = it)) },
                    onSave = { page = Page.RUNNER }
                )
                Page.APP_LIST, Page.PLAN_APP_LIST -> SequmioCommunityCatalog(
                    account = account,
                    installed = apps,
                    refreshToken = permissionRefreshToken,
                    fromTestPlan = page == Page.PLAN_APP_LIST,
                    plannedPackages = plan.targets.map { it.packageName }.toSet(),
                    canAddToPlan = !active,
                    onBackToPlan = { page = Page.PLAN },
                    onOpenSettings = { openSettings() },
                    onProgress = { page = Page.QA_PROGRESS },
                    initialApp = reciprocalApp,
                    onInitialAppConsumed = { reciprocalApp = null },
                    onJoined = { published, installed ->
                        joinCommunity(published, installed)
                    },
                    onSync = { joinedRefresh++ },
                    onOwnedTest = { published, installed ->
                        if (!active && ownerUid != null && published.ownerUid == ownerUid) {
                            val draft = published.toDraft()
                            publishedOwned = publishedOwned.filterNot { it.packageName == draft.packageName } + draft
                            setOwnedExcluded(installed.packageName, false)
                            setPlan(OwnerPlanSync.addExplicit(plan, ownerUid, draft, installed))
                            page = if (page == Page.PLAN_APP_LIST) Page.PLAN else Page.RUNNER
                        }
                    },
                    onLocalTest = { installed ->
                        if (!active) {
                            addInstalledToPlan(installed)
                            page = if (page == Page.PLAN_APP_LIST) Page.PLAN else Page.RUNNER
                        }
                    }
                )
                Page.MY_APP -> if (restoring) {
                    Column(Modifier.fillMaxSize().padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SeqNeonHeader(SeqHeroKind.DEVELOPER, stringResource(R.string.ui_my_app), stringResource(R.string.ui_developer_listing))
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(stringResource(R.string.final_restoring_apps), color = SeqColors.Muted)
                    }
                } else key(ownerUid, ownAppDraft.packageName, draftRevision) {
                    SequmioDeveloperApp(
                    initial = ownAppDraft,
                    account = account,
                    ownedChoices = ownedChoices,
                    publicationStatus = draftStore.publicationStatus(ownAppDraft.packageName),
                    syncConflict = draftStore.hasSyncConflict(ownAppDraft.packageName),
                    restoreError = restoreError,
                    onRetryRestore = { restoreRevision++ },
                    onSelectApp = { pkg -> draftStore.select(pkg); reloadDraft() },
                    hasDeviceDraft = draftStore.hasDeviceDraft(),
                    onImportDeviceDraft = {
                        val imported = draftStore.importDeviceDraft()
                        if (imported != null) reloadDraft()
                        imported != null
                    },
                    onPublished = { draft ->
                        draftStore.markPublished(draft)
                        publishedOwned = draftStore.publishedDrafts()
                    },
                    onUnpublished = { pkg ->
                        draftStore.markUnpublished(pkg)
                        publishedOwned = draftStore.publishedDrafts()
                    },
                    canDeleteTemplate = !active && !restoring && (ownerUid == null || !restoreError),
                    canAddCases = !active,
                    onDeleteTemplate = { pkg ->
                        require(!active && !recorder.recording) { "Stop the current test or recording first." }
                        require(account.profile?.uid == ownerUid && ownAppDraft.packageName == pkg) { "Template selection changed." }
                        draftStore.deleteTemplate(pkg)
                        publishedOwned = draftStore.publishedDrafts()
                        recorderNotice = ""
                        reloadDraft()
                    },
                    onSave = { updated -> saveDraft(updated) },
                    onOpenSettings = { openSettings() },
                    onEditCase = { draft, index ->
                        saveDraft(draft)
                        selectedScenarioIndex = index
                        page = Page.SCENARIO_EDITOR

                    },
                    onDashboard = { draft ->
                        saveDraft(draft)
                        page = Page.QA_DASHBOARD
                    },
                    recorderState = recorder,
                    recorderNotice = recorderNotice,
                    onDismissRecorderNotice = { recorderNotice = "" },
                    onTest = { draft ->
                        recorderNotice = ""
                        val installed = apps.firstOrNull {
                            it.packageName == draft.packageName
                        }
                        val parsed = runCatching {
                            ScenarioCodec.parseAll(draft.scenarioJson, draft.packageName)
                        }
                        when {
                            active -> recorderNotice = "Stop the current run before editing."
                            parsed.isFailure -> recorderNotice =
                                "Scenario invalid: " + (parsed.exceptionOrNull()?.message ?: "")
                            installed == null -> recorderNotice =
                                "Your application is not installed on this device."
                            else -> {
                                val specs = parsed.getOrThrow()
                                val target = TestTarget(
                                    installed.packageName, installed.activityClass, draft.appName,
                                    specs.sumOf { it.totalDurationSec }.coerceAtMost(7200),
                                    draft.scenarioJson, "local"
                                )
                                val next = plan.targets.filterNot {
                                    it.packageName == installed.packageName
                                } + target
                                setPlan(plan.copy(targets = next))
                                page = Page.RUNNER
                                message = context.getString(R.string.ui_scenario_in_runner)
                            }
                        }
                    },
                    onRecord = { draft ->
                        recorderNotice = ""
                        saveDraft(draft)
                        val selected = apps.firstOrNull { it.packageName == draft.packageName }
                        when {
                            !consent -> {
                                recorderNotice = "Review the updated recording disclosure first."
                                openPermissions(Page.MY_APP)
                            }
                            !isSequmioAccessibilityEnabled(context) -> {
                                recorderNotice = "Enable Sequmio Accessibility first."
                                openPermissions(Page.MY_APP)
                            }
                            !CycleAccessibilityService.refreshConnection() -> {
                                recorderNotice = RUNNER_DISCONNECTED_MESSAGE
                            }
                            selected == null -> recorderNotice =
                                "Install your app on this device before recording."
                            else -> {
                                recorderNotice = CycleAccessibilityService.instance
                                    ?.startRecording(selected, ownerUid).orEmpty()
                                if (CycleAccessibilityService.instance == null)
                                    recorderNotice = "Enable Sequmio Accessibility first."
                            }
                        }
                    }
                )
                }
                Page.SUITE_MANAGER -> SequmioSuiteManager(
                    initial = ownAppDraft,
                    onSave = { updated ->
                        saveDraft(updated)
                    },
                    onEdit = { chosen ->
                        selectedScenarioIndex = chosen
                        page = Page.SCENARIO_EDITOR
                    },
                    onBack = { page = Page.MY_APP }
                )
                Page.SCENARIO_EDITOR -> SequmioVisualScenarioEditor(
                    initial = ownAppDraft.copy(
                        scenarioJson = runCatching {
                            ScenarioCodec.split(ownAppDraft.scenarioJson)
                                .getOrNull(selectedScenarioIndex)
                        }.getOrNull().orEmpty()
                    ),
                    caseIdentity = remember(ownAppDraft.scenarioJson, selectedScenarioIndex) {
                        runCatching {
                            val all = ScenarioCodec.split(ScenarioCodec.assignCaseIds(ownAppDraft.scenarioJson))
                            org.json.JSONObject(all[selectedScenarioIndex]).optJSONObject("meta")?.optString("case_id").orEmpty()
                        }.getOrDefault("")
                    },
                    onSave = { updated ->
                        saveEditedCase(updated)
                        page = Page.MY_APP
                    },
                    onBack = { page = Page.MY_APP },
                    onPick = { positionOnly, callback ->
                        val target = apps.firstOrNull { it.packageName == ownAppDraft.packageName }
                        when {
                            active -> "Stop the current run first."
                            !consent -> "Enable Accessibility and accept the recording disclosure in Settings."
                            target == null -> "Install your app on this device first."
                            !CycleAccessibilityService.refreshConnection() -> RUNNER_DISCONNECTED_MESSAGE
                            else -> {
                                val service = CycleAccessibilityService.instance
                                if (service == null) RUNNER_DISCONNECTED_MESSAGE
                                else service.startElementPicker(target, positionOnly, callback)
                            }
                        }
                    },
                    onCancelPick = { CycleAccessibilityService.instance?.cancelElementPicker() },
                    onRun = { draft ->
                        val installed = apps.firstOrNull { it.packageName == draft.packageName }
                        when {
                            active -> "Stop the current run first."
                            !consent -> "Enable Accessibility and accept the recording disclosure in Settings."
                            installed == null -> "Install your app on this device first."
                            !CycleAccessibilityService.refreshConnection() -> RUNNER_DISCONNECTED_MESSAGE
                            else -> {
                                val specs = ScenarioCodec.parseAll(draft.scenarioJson, draft.packageName)
                                val target = TestTarget(installed.packageName, installed.activityClass,
                                    draft.appName, specs.sumOf { it.totalDurationSec }.coerceIn(1, 7200),
                                    draft.scenarioJson, "local")
                                saveEditedCase(draft)
                                val service = CycleAccessibilityService.instance
                                val error = if (service != null) service.start(TestPlan(targets = listOf(target)))
                                    else RUNNER_DISCONNECTED_MESSAGE
                                page = Page.RUNNER
                                message = error.orEmpty()
                                error
                            }
                        }
                    }
                )
                Page.QA_DASHBOARD -> SequmioQaDashboard(
                    appId = ownAppDraft.packageName,
                    account = account,
                    onBack = { page = Page.MY_APP },
                    onOpenApp = { reciprocalApp = it; page = Page.APP_LIST }
                )
                Page.QA_PROGRESS -> SequmioQaProgress(account, joinedPublished, apps,
                    progressRevision, notificationsGranted, requestNotificationPermission,
                    onBack = { page = Page.APP_LIST })
                Page.HISTORY -> SequmioHistory(runReports)
                Page.SETTINGS -> SequmioSettings(
                    account = account,
                    canChangeLanguage = !active && !startRequested && !recorder.recording && completion == null && pendingReview == null && reportConsentFor == null && durationTarget == null,
                    onLanguage = { page = Page.LANGUAGE },
                    reportConsentRevision = reportConsentRevision,
                    qaNameSharing = qaNameDecision == true,
                    onQaNameSharing = { saveNameDecision(it) },
                    onBack = { page = settingsReturnPage },
                    onPermissions = { openPermissions(Page.SETTINGS) },
                    onSupport = { page = Page.SUPPORT },
                    onAbout = { page = Page.ABOUT },
                    onGettingStarted = {
                        store.hideGettingStarted(false); checklistHidden = false
                        onboardingStep = 0; onboardingChoice = "runner"
                        onboardingReturn = Page.SETTINGS; page = Page.ONBOARDING
                    }
                )
                Page.LANGUAGE -> SequmioLanguageSettings(
                    canChangeLanguage = !active && !startRequested && !recorder.recording && completion == null && pendingReview == null && reportConsentFor == null && durationTarget == null && !account.busy,
                    onBack = { page = Page.SETTINGS }
                )
                Page.SUPPORT -> SequmioSupport(account,
                    onBack = { page = Page.SETTINGS },
                    onSignIn = { openSettings() },
                    onNotificationSettings = {
                        val intent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                        if (runCatching { context.startActivity(intent) }.isFailure) openAppDetails()
                    })
                Page.ABOUT -> {
                    androidx.activity.compose.BackHandler { page = Page.SETTINGS }
                    SequmioAbout(onBack = { page = Page.SETTINGS })
                }
                Page.SETUP -> SequmioAccessSetup(
                    ready = connected,
                    systemEnabled = systemAccessibilityEnabled,
                    notificationsGranted = notificationsGranted,
                    returnStatus = returnStatus,
                    returnHintDismissed = returnHintDismissed,
                    onReturnHintDismissed = { store.setResultReturnHintDismissed(it) },
                    consent = consent,
                    onConsent = { store.saveAccessConsent(); consent = true },
                    onBack = { page = setupReturnPage },
                    onAppInfo = openAppDetails,
                    onAccessibility = openAccessibilityList,
                    onRetryConnection = refreshRunnerConnection,
                    onNotifications = {
                        // System settings work for both first-time grant and permanently denied permissions.
                        val intent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                        if (runCatching { context.startActivity(intent) }.isFailure) openAppDetails()
                    },
                    onDisplaySettings = openDisplaySettings
                )
            }
        }
        if (page in mainTabs) {
            SeqNeonNavigation(
                selected = mainTabs.indexOf(page),
                onSelect = { index -> page = mainTabs[index] }
            )
        }
    }
    if (ownerUid != null && joinedPublished.orEmpty().isNotEmpty() && qaNameDecision == null &&
        page == Page.RUNNER && !active && !startRequested && !recorder.recording &&
        reportConsentFor == null && completion == null && pendingReview == null && store.onboardingFinished()) {
        AlertDialog(onDismissRequest = { saveNameDecision(false) },
            title = { Text(stringResource(R.string.final_share_qa_name_title)) },
            text = { Text(stringResource(R.string.final_share_qa_name_disclosure)) },
            confirmButton = { SeqDialogButton(onClick = { saveNameDecision(true) }) { Text(stringResource(R.string.final_share_name)) } },
            dismissButton = { SeqDialogButton(secondary = true, onClick = { saveNameDecision(false) }) { Text(stringResource(R.string.final_anonymous)) } })
    }
    if (recordingFinishedGuide && page == Page.SCENARIO_EDITOR) AlertDialog(
        onDismissRequest = { recordingFinishedGuide = false },
        title = { Text(stringResource(R.string.ui_recording_complete)) },
        text = { Text(if (ownAppDraft.appType == com.sequmio.givlse.data.AppType.GAME)
            "Your recorded positions are ready. Use + Action to add more steps or edit existing ones. QA will confirm the game result manually."
            else "Your recorded steps are ready. Use + Action, + Verification or + Condition to add steps. Review your test, then save it.") },
        confirmButton = { SeqDialogButton(onClick = { recordingFinishedGuide = false }) { Text(stringResource(R.string.ui_edit_case)) } })
    reportConsentFor?.let { uid ->
        QaReportsConsentDialog(
            initialEvidence = evidenceEnabled,
            onDismiss = {
                uploadPrefs.declineIfUndecided(uid)
                reportConsentRevision++
                reportConsentFor = null
                consentFromOnboarding = false
            }, onEnable = { includeEvidence ->
            val saved = enableQaSharing(context, uid, includeEvidence)
            reportConsentRevision++
            if (saved) {
                reportConsentFor = null
                if (consentFromOnboarding && page == Page.ONBOARDING) {
                    onboardingStep = 4
                    if (!store.onboardingFinished()) store.saveOnboardingStep(4)
                }
                consentFromOnboarding = false
            }
            saved
        })
    }
    completion?.let { result ->
        if (page == Page.RUNNER && pendingReview == null) RunCompletionDialog(result) {
            if (RunnerRuntime.dismissCompletion(result.id)) {
                runCatching {
                    context.getSystemService(android.app.NotificationManager::class.java).cancel(411)
                }
            }
        }
    }
    if (!active && !recorder.recording && reportConsentFor == null &&
        (page == Page.RUNNER || page == Page.HISTORY)) {
        pendingReview?.let { request ->
            ManualVerdictDialog(request, RunReportStore(context.applicationContext))
        }
    }
    durationTarget?.let { target ->
        SequmioDurationDialog(target, onDismiss = { durationTarget = null }) { updated ->
            setPlan(plan.copy(targets = plan.targets.map {
                if (it.packageName == target.packageName)
                    updated else it
            }))
            durationTarget = null
        }
    }
}

@Composable
private fun SequmioHome(
    plan: TestPlan, runner: RunSnapshot, connected: Boolean, systemEnabled: Boolean, message: String,
    onStart: () -> Unit, onEdit: () -> Unit, onSetup: () -> Unit,
    onRetryConnection: () -> Unit,
    onPause: () -> Unit, onResume: () -> Unit, onStop: () -> Unit,
    gettingStarted: GettingStartedState? = null,
    onGettingStartedSelect: (Int) -> Unit = {},
    onGettingStartedDismiss: () -> Unit = {},
    starting: Boolean = false,
    updateCode: Int? = null,
    onUpdateNow: (Int) -> Unit = {},
    onUpdateLater: (Int) -> Unit = {}
) {
    val active = runner.phase == RunPhase.RUNNING || runner.phase == RunPhase.PAUSED
    var appsCollapsed by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val cycleSeconds = plan.targets.sumOf { target ->
        if (target.executionMode == ExecutionMode.RUN_TEST_CASES)
            runCatching { ScenarioCodec.selectCases(target.scenarioJson.orEmpty(), target.packageName, target.selectedCaseKeys)
                .sumOf { it.totalDurationSec } }.getOrDefault(target.durationSeconds)
        else target.durationSeconds
    }.toLong()
    val planned = when (plan.repeatMode) {
        RepeatMode.ONCE -> cycleSeconds
        RepeatMode.COUNT -> cycleSeconds * plan.repeatCount
        RepeatMode.ENDLESS -> null
    }
    val seconds = if (plan.maxDurationMinutes > 0) {
        planned?.coerceAtMost(plan.maxDurationMinutes * 60L) ?: plan.maxDurationMinutes * 60L
    } else planned
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 26.dp, top = 3.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            SeqRunnerHero()
        }
        if (!active && !starting && updateCode != null) item {
            SeqCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.SystemUpdate, null, tint = SeqColors.Teal, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.ui_update_available), fontWeight = FontWeight.Bold)
                    }
                    Text(stringResource(R.string.ui_installed_build, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                        color = SeqColors.Muted, fontSize = 12.sp)
                    Text(stringResource(R.string.ui_new_play_build, updateCode), fontSize = 12.sp)
                    Text(stringResource(R.string.ui_update_hint), color = SeqColors.Muted, fontSize = 12.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { onUpdateLater(updateCode) }) { Text(stringResource(R.string.ui_later)) }
                        SeqTextButton(onClick = { onUpdateNow(updateCode) }) { Text(stringResource(R.string.ui_update_now)) }
                    }
                }
            }
        }
        if (gettingStarted != null) item {
            SequmioGettingStarted(gettingStarted,onGettingStartedSelect,onGettingStartedDismiss)
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                SeqMetric(Icons.Outlined.Layers, plan.targets.size.toString(),
                    stringResource(R.string.ui_runner_apps), Modifier.weight(1f))
                SeqMetric(Icons.Outlined.Schedule,
                    seconds?.let { targetTimeLabel(it.coerceAtMost(720000L).toInt()) }
                        ?: "∞",
                    if (plan.targets.any { it.executionMode != ExecutionMode.FIXED_DURATION })
                        stringResource(R.string.ui_estimated_duration) else stringResource(R.string.ui_duration), Modifier.weight(1f))
                SeqMetric(Icons.Outlined.Repeat,
                    when (plan.repeatMode) {
                        RepeatMode.ONCE -> "1×"
                        RepeatMode.COUNT -> plan.repeatCount.toString() + "×"
                        RepeatMode.ENDLESS -> "∞"
                    }, stringResource(R.string.ui_cycles), Modifier.weight(1f))
            }
        }
        item {
            SeqCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SeqSectionTitle(
                        title = stringResource(R.string.ui_test_plan), icon = Icons.Outlined.Assignment,
                        trailing = {
                            SeqTextButton(onClick = onEdit, enabled = !active) {
                                Icon(Icons.Outlined.Edit, contentDescription = null,
                                    modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(3.dp))
                                Text(stringResource(R.string.ui_edit), fontSize = 13.sp)
                            }
                        }
                    )
                    if (active) {
                        Text((runner.activeApp ?: stringResource(R.string.ui_current_app)) + "  •  " +
                            stringResource(R.string.ui_remaining_time, duration(runner.remainingSeconds)),
                            color = SeqColors.Teal, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            SeqPrimaryButton(
                                title = if (runner.phase == RunPhase.RUNNING) stringResource(R.string.ui_pause) else stringResource(R.string.ui_resume),
                                onClick = if (runner.phase == RunPhase.RUNNING) onPause else onResume,
                                modifier = Modifier.weight(1f),
                                enabled = plan.targets.getOrNull(runner.currentIndex)?.executionMode ==
                                    ExecutionMode.FIXED_DURATION,
                                icon = if (runner.phase == RunPhase.RUNNING)
                                    Icons.Outlined.Pause else Icons.Outlined.PlayArrow
                            )
                            OutlinedButton(
                                onClick = onStop, modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(15.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = SeqColors.Error
                                )
                            ) {
                                Icon(Icons.Outlined.Stop, contentDescription = null,
                                    modifier = Modifier.size(19.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(stringResource(R.string.ui_stop))
                            }
                        }
                    } else {
                        SeqPrimaryButton(
                            title = if (starting) stringResource(R.string.ui_checking_cases) else if (plan.targets.isEmpty()) stringResource(R.string.ui_create_plan) else stringResource(R.string.ui_start_plan),
                            onClick = onStart, enabled = !starting,
                            modifier = Modifier.fillMaxWidth(),
                            icon = if (plan.targets.isEmpty())
                                Icons.Outlined.Add else Icons.Outlined.PlayArrow
                        )
                    }
                    if (plan.targets.isEmpty()) {
                        Text(stringResource(R.string.ui_add_apps_hint),
                            color = SeqColors.Muted, fontSize = 12.sp)
                    } else {
                        if (!appsCollapsed) {
                            Column(
                                Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(0.dp)
                            ) {
                                plan.targets.forEachIndexed { index, target ->
                                    Row(
                                        Modifier.fillMaxWidth()
                                            .clickable(enabled = !active) { onEdit() }
                                            .padding(vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        SeqAppLetter(target.packageName, target.label)
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(target.label,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                executionLabel(target) +
                                                    when (target.origin) {
                                                        "community" -> " · " + stringResource(R.string.ui_community)
                                                        "owner" -> " · " + stringResource(R.string.ui_my_app)
                                                        else -> " · " + stringResource(R.string.ui_local_plan)
                                                    },
                                                fontSize = 11.sp, color = SeqColors.Muted
                                            )
                                            val timing = remember(target) { scenarioTimingLabel(target) }
                                            if (timing != null) Text(timing, fontSize = 11.sp, color = SeqColors.Muted)
                                        }
                                        if (active && runner.currentIndex == index) {
                                            SeqChip("Running", SeqColors.Teal)
                                        } else {
                                            SeqChip(stringResource(R.string.final_included), SeqColors.Success,
                                                icon = Icons.Outlined.Check)
                                        }
                                        if (!active) {
                                            Icon(
                                                Icons.Outlined.ChevronRight,
                                                contentDescription = stringResource(R.string.ui_edit_target, target.label),
                                                tint = SeqColors.Muted,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    if (index != plan.targets.lastIndex) {
                                        HorizontalDivider(
                                            color = SeqColors.Border.copy(alpha = 0.45f),
                                            thickness = 0.6.dp
                                        )
                                    }
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center) {
                            SeqTextButton(onClick = { appsCollapsed = !appsCollapsed }) {
                                Text(if (appsCollapsed) stringResource(R.string.ui_show_apps, plan.targets.size)
                                    else stringResource(R.string.ui_hide_apps), fontSize = 12.sp, color = SeqColors.Muted)
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    if (appsCollapsed) Icons.Outlined.KeyboardArrowDown
                                        else Icons.Outlined.KeyboardArrowUp,
                                    contentDescription = null,
                                    tint = SeqColors.Muted, modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            SeqCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SeqSectionTitle(
                        stringResource(R.string.ui_runner_status), Icons.Outlined.Timeline,
                        trailing = {
                            SeqChip(
                                if (connected) stringResource(R.string.ui_connected) else if (systemEnabled) stringResource(R.string.ui_disconnected) else stringResource(R.string.ui_setup_required),
                                if (connected) SeqColors.Success else if (systemEnabled) SeqColors.Primary else SeqColors.Error
                            )
                        }
                    )
                    if (!connected) {
                        Text(if (systemEnabled)
                            stringResource(R.string.ui_waiting_runner)
                            else stringResource(R.string.ui_access_needed),
                            color = SeqColors.Muted, fontSize = 12.sp)
                        if (systemEnabled)
                            SeqTextButton(onClick = onRetryConnection) { Text(stringResource(R.string.ui_retry_connection)) }
                        SeqTextButton(onClick = onSetup) { Text(stringResource(R.string.ui_manage_permissions)) }
                    } else {
                        Text(
                            if (active) stringResource(R.string.ui_running_time, duration(runner.elapsedSeconds))
                            else stringResource(R.string.ui_ready_testing),
                            color = SeqColors.Muted, fontSize = 14.sp
                        )
                    }
                    if (message.isNotEmpty()) {
                        Text(localizedNotice(message), color = SeqColors.Error, fontSize = 12.sp)
                    }
                    if (connected) {
                        SeqTextButton(onClick = onSetup) {
                            Icon(Icons.Outlined.Tune, contentDescription = null,
                                modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.ui_permissions_access), fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ManualVerdictDialog(request: ManualReviewRequest, store: RunReportStore) {
    var comment by rememberSaveable(request.reportId, request.targetIndex) { mutableStateOf("") }
    var failed by rememberSaveable(request.reportId, request.targetIndex) { mutableStateOf(false) }
    var saving by remember(request) { mutableStateOf(false) }
    var error by remember(request) { mutableStateOf("") }
    fun submit(passed: Boolean) {
        saving = true
        store.reviewManual(request, passed, if (passed) "" else comment) { problem ->
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                error = problem.orEmpty()
                if (problem != null) saving = false
            }
        }
    }
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.ui_manual_result)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(request.label, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.ui_manual_verdict))
                Text(stringResource(R.string.ui_manual_feedback),
                    color = SeqColors.Muted, fontSize = 12.sp)
                if (failed) {
                    OutlinedTextField(value = comment, onValueChange = { comment = it.take(ManualReview.MAX_COMMENT) },
                        label = { Text(stringResource(R.string.ui_what_wrong)) }, modifier = Modifier.fillMaxWidth(), enabled = !saving,
                        supportingText = { Text("${comment.length}/${ManualReview.MAX_COMMENT}") })
                }
                if (error.isNotBlank()) Text(error, color = SeqColors.Error)
                if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(enabled = !saving && (!failed || comment.isNotBlank()),
                onClick = { submit(!failed) }) { Text(if (failed) stringResource(R.string.ui_submit_failed) else "PASSED") }
        },
        dismissButton = {
            TextButton(enabled = !saving, onClick = { failed = !failed }) {
                Text(if (failed) stringResource(R.string.ui_back) else "FAILED", color = SeqColors.Error)
            }
        }
    )
}

@Composable
private fun RunCompletionDialog(result: RunCompletion, onDismiss: () -> Unit) {
    fun tint(status: String): Color = when (status) {
        "FINISHED", "PASSED" -> SeqColors.Success
        "FAILED", "BLOCKED", "ERROR" -> SeqColors.Error
        "NOT_EXECUTED" -> SeqColors.Muted
        else -> SeqColors.Primary
    }
    Dialog(onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = true)) {
        Surface(
            modifier = Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.ui_dismiss_result),
                onClick = onDismiss),
            shape = RoundedCornerShape(22.dp),
            color = SeqColors.CardRaised,
            border = BorderStroke(1.dp, SeqColors.Border)
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (result.status == "FINISHED") Icons.Outlined.CheckCircle
                        else Icons.Outlined.ErrorOutline, null,
                        tint = tint(result.status), modifier = Modifier.size(28.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.ui_run_status, result.status), Modifier.weight(1f), fontSize = 20.sp,
                        fontWeight = FontWeight.Bold)
                    SeqChip(result.status, tint(result.status))
                }
                Text(duration(result.elapsedSeconds) + " · " + pluralStringResource(R.plurals.ui_completed_cycles, result.completedCycles, result.completedCycles),
                    color = SeqColors.Muted, fontSize = 12.sp)
                Text(result.reason, color = SeqColors.Text, fontSize = 13.sp)
                HorizontalDivider(color = SeqColors.Border)
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    result.apps.forEach { app ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            SeqAppLetter(app.packageName, app.label)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(app.label, fontWeight = FontWeight.Medium,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (app.reason.isNotBlank())
                                    Text(app.reason, color = SeqColors.Muted, fontSize = 11.sp)
                            }
                            SeqChip(app.status, tint(app.status))
                        }
                    }
                }
                HorizontalDivider(color = SeqColors.Border)
                Text(stringResource(R.string.ui_history_details), color = SeqColors.Muted,
                    fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

@Composable
private fun SeqMetric(
    icon: ImageVector, amount: String, label: String, modifier: Modifier
) {
    SeqCard(modifier, neon = true) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 14.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(icon, contentDescription = null, tint = SeqColors.Teal,
                modifier = Modifier.size(23.dp))
            Text(amount, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1)
            Text(label, color = SeqColors.Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun SequmioPlan(
    plan: TestPlan, enabled: Boolean,
    onBack: () -> Unit, onAdd: () -> Unit, onDuration: (TestTarget) -> Unit,
    onUp: (Int, Int) -> Unit, onRemove: (String) -> Unit,
    onRepeat: (RepeatMode) -> Unit, onCount: (Int) -> Unit,
    onLimit: (Int) -> Unit, onSave: () -> Unit,
    syncMessage: String = "", syncing: Boolean = false, onRefreshCases: (() -> Unit)? = null
) {
    val publishedCasesLabel = stringResource(R.string.ui_published_cases)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { SeqTopBar(stringResource(R.string.ui_test_plan), onBack) }
        if (onRefreshCases != null) item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(syncMessage.ifBlank { publishedCasesLabel }, Modifier.weight(1f), fontSize = 12.sp, color = SeqColors.Muted)
                SeqTextButton(onClick = onRefreshCases, enabled = enabled && !syncing) { Text(stringResource(R.string.ui_refresh_cases)) }
            }
            if (syncing) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.ui_selected_apps, plan.targets.size),
                    fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                SeqTextButton(onClick = onAdd, enabled = enabled) {
                    Icon(Icons.Outlined.AddCircleOutline, contentDescription = null,
                        modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(stringResource(R.string.ui_add_app))
                }
            }
        }
        if (plan.targets.isEmpty()) item {
            SeqCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ui_no_selected_apps),
                    Modifier.padding(18.dp), color = SeqColors.Muted)
            }
        }
        items(plan.targets.size) { index ->
            val target = plan.targets[index]
            SeqCard(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    SeqAppLetter(target.packageName, target.label)
                    Spacer(Modifier.width(9.dp))
                    Column(Modifier.weight(1f).clickable(enabled = enabled) {
                        onDuration(target)
                    }) {
                        Text(target.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold)
                        Text(executionLabel(target) +
                            (when (target.origin) {
                                "community" -> " • " + stringResource(R.string.ui_community)
                                "owner" -> " • " + stringResource(R.string.ui_my_app)
                                else -> " • " + stringResource(R.string.ui_edit)
                            }),
                            color = SeqColors.Muted, fontSize = 12.sp)
                        if (target.origin == "community" && target.publishedScenarioVersion > 0)
                            Text(stringResource(R.string.ui_published_suite, target.publishedScenarioVersion), color = SeqColors.Muted, fontSize = 11.sp)
                        val timing = remember(target) { scenarioTimingLabel(target) }
                        if (timing != null) Text(timing, color = SeqColors.Muted, fontSize = 11.sp)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                            SeqIconAction(Icons.Outlined.KeyboardArrowUp, stringResource(R.string.ui_move_up),
                                onClick = { onUp(index, -1) },
                                enabled = enabled && index > 0)
                            SeqIconAction(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.ui_move_down),
                                onClick = { onUp(index, 1) },
                                enabled = enabled && index < plan.targets.lastIndex)
                        }
                        SeqTextButton(onClick = { onRemove(target.packageName) },
                            enabled = enabled) {
                            Icon(Icons.Outlined.DeleteOutline,
                                contentDescription = null, modifier = Modifier.size(17.dp))
                            Text(stringResource(R.string.ui_remove), fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        item {
            Text(stringResource(R.string.ui_repeat_mode), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(RepeatMode.ONCE to stringResource(R.string.ui_once), RepeatMode.COUNT to stringResource(R.string.ui_n_cycles),
                    RepeatMode.ENDLESS to stringResource(R.string.ui_endless)).forEach { (mode, label) ->
                    FilterChip(
                        selected = plan.repeatMode == mode,
                        onClick = { onRepeat(mode) }, enabled = enabled,
                        modifier = Modifier.weight(1f),
                        label = { Text(label, fontSize = 12.sp, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SeqColors.PrimaryDark,
                            selectedLabelColor = Color.White,
                            labelColor = SeqColors.Text,
                            disabledLabelColor = SeqColors.Muted
                        )
                    )
                }
            }
            if (plan.repeatMode == RepeatMode.COUNT) {
                SeqCounter(stringResource(R.string.ui_cycles), plan.repeatCount, 1, 999, 1, enabled, onCount)
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Schedule, contentDescription = null,
                    tint = SeqColors.Teal, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.ui_overall_time_limit), fontSize = 17.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Switch(checked = plan.maxDurationMinutes > 0,
                    onCheckedChange = { onLimit(if (it) 15 else 0) },
                    enabled = enabled,
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = SeqColors.Teal,
                        checkedThumbColor = SeqColors.Background,
                        uncheckedTrackColor = SeqColors.CardRaised,
                        uncheckedThumbColor = SeqColors.Muted,
                        uncheckedBorderColor = SeqColors.Border,
                        checkedBorderColor = SeqColors.Teal
                    ))
            }
            if (plan.maxDurationMinutes > 0)
                SeqCounter(stringResource(R.string.ui_minutes), plan.maxDurationMinutes, 5, 10080, 5, enabled, onLimit)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Info, contentDescription = null,
                    tint = SeqColors.Muted, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(if (plan.maxDurationMinutes == 0) stringResource(R.string.ui_no_limit)
                    else stringResource(R.string.ui_time_limit_hint),
                    color = SeqColors.Muted, fontSize = 12.sp)
            }
        }
        item { SeqPrimaryButton(stringResource(R.string.ui_save_plan), onSave, Modifier.fillMaxWidth(), enabled) }
        item { Spacer(Modifier.height(14.dp)) }
    }
}

@Composable
private fun SeqCounter(label: String, value: Int, low: Int, high: Int,
    step: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    SeqCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), color = SeqColors.Muted)
            SeqIconAction(Icons.Outlined.Remove, stringResource(R.string.ui_decrease, label),
                onClick = { onChange((value - step).coerceAtLeast(low)) },
                enabled = enabled && value > low)
            Text(value.toString(), fontWeight = FontWeight.Bold)
            SeqIconAction(Icons.Outlined.Add, stringResource(R.string.ui_increase, label),
                onClick = { onChange((value + step).coerceAtMost(high)) },
                enabled = enabled && value < high)
        }
    }
}

@Composable
internal fun SeqAppLetter(packageName: String, label: String,
    refreshToken: Int = 0, publishedIcon: String = "") {
    val context = LocalContext.current
    val icon = remember(packageName, refreshToken, publishedIcon) {
        runCatching {
            context.packageManager.getApplicationIcon(packageName)
                .toBitmap(width = 96, height = 96).asImageBitmap()
        }.getOrNull() ?: com.sequmio.givlse.data.AppIconCodec.decode(publishedIcon)?.asImageBitmap()
    }
    Box(Modifier.size(43.dp).background(SeqColors.CardRaised,
        RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
        if (icon != null) {
            Image(bitmap = icon, contentDescription = label,
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)))
        } else {
            Text(label.take(1).uppercase(), color = SeqColors.Teal, fontSize = 18.sp,
                fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
internal fun SeqTopBar(title: String, onBack: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            SeqIconAction(Icons.Outlined.ArrowBack, stringResource(R.string.ui_back), onClick = onBack,
                tint = SeqColors.Text)
        }
        Text(title, fontWeight = FontWeight.Bold, fontSize = 23.sp)
    }
}

/** QA-facing run summaries. Full report data stays in the existing archive/uploader. */
@Composable
private fun SequmioHistory(reports: List<HistoryRunSummary>) {
    val listState = rememberLazyListState()
    var expandedReportId by rememberSaveable { mutableStateOf<String?>(null) }
    var eventReportId by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedLog = reports.firstOrNull { it.id == eventReportId }
    if (selectedLog != null) {
        androidx.activity.compose.BackHandler { eventReportId = null }
        HistoryEventLog(selectedLog, onBack = { eventReportId = null })
        return
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SeqNeonHeader(SeqHeroKind.HISTORY, stringResource(R.string.ui_test_history),
                stringResource(R.string.ui_recent_runs, reports.size))
        }
        if (reports.isEmpty()) {
            item {
                SeqCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Icon(Icons.Outlined.AssignmentTurnedIn, null,
                            tint = SeqColors.Teal, modifier = Modifier.size(29.dp))
                        Text(stringResource(R.string.ui_no_runs), fontWeight = FontWeight.SemiBold)
                        Text(stringResource(R.string.ui_first_run_hint),
                            color = SeqColors.Muted, fontSize = 12.sp)
                    }
                }
            }
        }
        items(reports, key = { it.id }) { report ->
            val tint = when (report.status) {
                "FINISHED" -> SeqColors.Success
                "CANCELLED" -> SeqColors.Primary
                "BLOCKED" -> Color(0xFFFBBF24)
                else -> SeqColors.Muted
            }
            val statusIcon = when (report.status) {
                "FINISHED" -> Icons.Outlined.CheckCircle
                "CANCELLED" -> Icons.Outlined.StopCircle
                else -> Icons.Outlined.ErrorOutline
            }
            val expanded = expandedReportId == report.id
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = SeqColors.Card,
                border = BorderStroke(1.dp, tint.copy(alpha = 0.45f))
            ) {
                Column(
                    Modifier.background(Brush.horizontalGradient(listOf(
                        tint.copy(alpha = 0.10f), Color.Transparent)))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(statusIcon, contentDescription = report.status,
                            tint = tint, modifier = Modifier.size(23.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(report.status, color = tint,
                            fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Spacer(Modifier.weight(1f))
                        Text(historyDate(report.startedAt), color = SeqColors.Muted,
                            fontSize = 11.sp)
                    }
                    Text(stringResource(R.string.ui_history_duration, duration(report.durationSeconds)) + " · " + pluralStringResource(R.plurals.ui_cycles_count, report.completedCycles, report.completedCycles),
                        color = SeqColors.Text, fontSize = 13.sp)
                    if (report.status != "FINISHED" && report.reason.isNotBlank()) {
                        Text(report.reason, color = SeqColors.Muted, fontSize = 12.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    HorizontalDivider(color = SeqColors.Border.copy(alpha = 0.55f))
                    if (report.apps.isEmpty()) {
                        Text(stringResource(R.string.ui_no_app_results), color = SeqColors.Muted, fontSize = 12.sp)
                    } else {
                        Text(report.summaryLabel, fontSize = 12.sp, color = SeqColors.Muted,
                            fontWeight = FontWeight.Medium)
                        val visibleApps = if (expanded) report.apps else report.apps.take(3)
                        visibleApps.forEach { app ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                Icon(Icons.Outlined.Smartphone, null, Modifier.size(17.dp),
                                    tint = SeqColors.Muted)
                                Text(app.label, Modifier.weight(1f), fontSize = 13.sp,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                SeqChip(if (app.pendingReview) "REVIEW REQUIRED" else when (app.outcome) {
                                    AppPoolOutcome.NOT_EXECUTED -> "NOT RUN"
                                    else -> app.outcome.name
                                }, if (app.pendingReview) SeqColors.Primary else when (app.outcome) {
                                    AppPoolOutcome.PASSED -> SeqColors.Success
                                    AppPoolOutcome.FAILED -> SeqColors.Error
                                    AppPoolOutcome.ERROR -> Color(0xFFFBBF24)
                                    AppPoolOutcome.NOT_EXECUTED -> SeqColors.Muted
                                })
                            }
                        }
                        if (report.apps.size > 3) {
                            SeqTextButton(onClick = {
                                expandedReportId = if (expanded) null else report.id
                            }, modifier = Modifier.fillMaxWidth()) {
                                Text(if (expanded) stringResource(R.string.ui_show_fewer)
                                    else stringResource(R.string.ui_show_all_apps, report.apps.size), fontSize = 12.sp)
                                Spacer(Modifier.width(4.dp))
                                Icon(if (expanded) Icons.Outlined.KeyboardArrowUp
                                    else Icons.Outlined.KeyboardArrowDown, null, Modifier.size(18.dp))
                            }
                        }
                    }
                    HorizontalDivider(color = SeqColors.Border.copy(alpha = 0.55f))
                    SeqTextButton(onClick = { eventReportId = report.id },
                        modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.Timeline, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.ui_event_log), fontSize = 12.sp)
                        Spacer(Modifier.width(5.dp))
                        Text("(" + report.events.size + ")", fontSize = 11.sp,
                            color = SeqColors.Muted)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun HistoryEventLog(report: HistoryRunSummary, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SeqTopBar(stringResource(R.string.ui_event_log), onBack)
        Text(historyDate(report.startedAt) + " · " + report.status + " · " +
            pluralStringResource(R.plurals.ui_events_count, report.events.size, report.events.size), fontSize = 12.sp, color = SeqColors.Muted)
        if (report.events.isEmpty()) {
            SeqCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ui_no_events), modifier = Modifier.padding(16.dp),
                    color = SeqColors.Muted, fontSize = 13.sp)
            }
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 12.dp)) {
                items(report.events) { event ->
                    SeqCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(11.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            val problem = event.message.contains("fail", ignoreCase = true) ||
                                event.message.contains("error", ignoreCase = true)
                            Icon(if (problem) Icons.Outlined.ErrorOutline else Icons.Outlined.Timeline,
                                null, Modifier.size(17.dp),
                                tint = if (problem) SeqColors.Error else SeqColors.Teal)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(historyDate(event.timestampMillis, includeSeconds = true),
                                    color = SeqColors.Muted, fontSize = 11.sp)
                                Text(event.message, fontSize = 13.sp, color = SeqColors.Text)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun historyDate(time: Long, includeSeconds: Boolean = false): String =
    if (time <= 0) "Unknown date" else SimpleDateFormat(
        if (includeSeconds) "dd MMM yyyy HH:mm:ss" else "dd MMM yyyy · HH:mm",
        Locale.getDefault()).format(Date(time))

private fun duration(seconds: Long): String =
    "%02d:%02d:%02d".format(seconds / 3600, (seconds % 3600) / 60, seconds % 60)
