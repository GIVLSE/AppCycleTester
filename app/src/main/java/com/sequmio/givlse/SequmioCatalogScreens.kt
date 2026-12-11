package com.sequmio.givlse

import androidx.compose.ui.res.stringResource

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sequmio.givlse.account.SequmioAccount
import com.sequmio.givlse.data.*
import com.sequmio.givlse.model.InstalledApp
import com.sequmio.givlse.runner.RecorderState
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.async

private fun openSafeLink(context: Context, url: String) {
    if (url.startsWith("https://")) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}

@Composable
internal fun SequmioCommunityCatalog(
    account: SequmioAccount,
    installed: List<InstalledApp>,
    refreshToken: Int,
    fromTestPlan: Boolean = false,
    plannedPackages: Set<String> = emptySet(),
    canAddToPlan: Boolean = true,
    onBackToPlan: () -> Unit = {},
    onOpenSettings: () -> Unit,
    onProgress: () -> Unit,
    onJoined: (PublishedApp, InstalledApp) -> Unit,
    onSync: () -> Unit,
    onOwnedTest: (PublishedApp, InstalledApp) -> Unit,
    onLocalTest: (InstalledApp) -> Unit,
    initialApp: PublishedApp? = null,
    onInitialAppConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember(account) { CommunityRepository(account) }
    val uid = account.profile?.uid
    var published by remember(uid) { mutableStateOf<List<PublishedApp>>(emptyList()) }
    var nextCursor by remember(uid) { mutableStateOf<String?>(null) }
    var handledRefresh by remember(uid) { mutableIntStateOf(0) }
    val reports = remember { com.sequmio.givlse.data.CloudUploadPrefs(context) }
    var askReports by remember(uid) { mutableStateOf(false) }
    val joinStore = remember(context, uid) { uid?.let { PendingJoinStore(context, it) } }
    var pending by remember(uid) { mutableStateOf(joinStore?.load().orEmpty()) }
    var joined by remember(uid) { mutableStateOf<Set<String>>(emptySet()) }
    var selected by remember(uid) { mutableStateOf<PublishedApp?>(null) }
    var cancelJoin by remember(uid) { mutableStateOf(false) }
    fun savePending(packageName: String, steps: JoinSteps?) {
        joinStore?.save(packageName, steps)
        pending = if (steps == null) pending - packageName else pending + (packageName to steps)
    }
    fun openJoin(app: PublishedApp) {
        if (uid == null) { onOpenSettings(); return }
        if (app.packageName !in joined && app.packageName !in pending)
            savePending(app.packageName, JoinSteps())
        selected = app
    }
    LaunchedEffect(uid, initialApp) {
        initialApp?.let { app ->
            if (uid != null && app.ownerUid != uid) openJoin(app)
            onInitialAppConsumed()
        }
    }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf("") }
    var showInstalled by remember(fromTestPlan) { mutableStateOf(fromTestPlan) }
    val scroll = rememberScrollState()
    val selection = selected?.packageName
    LaunchedEffect(selection) { scroll.scrollTo(0) }
    BackHandler(enabled = fromTestPlan && selected == null) { onBackToPlan() }
    BackHandler(enabled = selected != null && !cancelJoin) {
        if (!busy) { selected = null; notice = "" }
    }

    LaunchedEffect(uid, refresh) {
        if (!account.configured) {
            notice = "Community catalog is unavailable until Firebase is configured."
            published = emptyList()
        } else {
            busy = true
            try {
                val force = handledRefresh != refresh
                if (force) com.sequmio.givlse.data.CloudReadCache.invalidate(uid.orEmpty())
                val page = repo.publishedPage(force = force)
                val catalog = page.apps
                val memberList = if (uid != null)
                    repo.joined(force).filter { it.selfConfirmed } else emptyList()
                require(account.profile?.uid == uid) { "Account changed" }
                joined = memberList.map { it.packageName }.toSet()
                // Reconcile successful joins, including a previously interrupted response.
                joined.forEach { if (it in pending) savePending(it, null) }
                val known = catalog.associateBy { it.packageName }
                val extra = repo.publishedByIds((pending.keys + joined) - known.keys, force)
                require(account.profile?.uid == uid) { "Account changed" }
                published = (catalog + extra).distinctBy { it.packageName }
                nextCursor = page.nextCursor
                handledRefresh = refresh
                selected?.let { old ->
                    published.firstOrNull { it.packageName == old.packageName }?.let { selected = it }
                }
                // Root owns authoritative plan synchronization, including empty snapshots.
                if (force) onSync()
                notice = ""
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (error: Exception) {
                notice = "Catalog unavailable: " + error.javaClass.simpleName
            } finally {
                busy = false
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(scroll)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (selected == null) {
            if (fromTestPlan) SeqTextButton(onClick = onBackToPlan) {
                Icon(Icons.Outlined.ArrowBack, null, Modifier.size(20.dp))
                Text(stringResource(R.string.ui_test_plan))
            }
            SeqNeonHeader(SeqHeroKind.CATALOG, stringResource(R.string.ui_app_list), stringResource(R.string.ui_catalog_subtitle),
                trailing = {
                    SeqIconAction(Icons.Outlined.Refresh, stringResource(R.string.ui_refresh_catalog),
                        onClick = { refresh++ }, enabled = !busy)
                })
            if (uid != null && !fromTestPlan) {
                SeqCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.ui_my_qa_progress), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(stringResource(R.string.ui_daily_testing_reminders), color = SeqColors.Muted, fontSize = 11.sp)
                        }
                        SeqTextButton(onClick = onProgress) { Text(stringResource(R.string.ui_open)) }
                    }
                }
            }
            Text(if (fromTestPlan) stringResource(R.string.ui_choose_installed) else stringResource(R.string.ui_discover_tests),
                color = SeqColors.Muted, fontSize = 12.sp)
            OutlinedTextField(
                value = search, onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.ui_search_apps), fontSize = 14.sp) },
                leadingIcon = {
                    Icon(Icons.Outlined.Search, contentDescription = null,
                        tint = SeqColors.Primary)
                },
                singleLine = true,
                shape = RoundedCornerShape(17.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = SeqColors.Text,
                    unfocusedTextColor = SeqColors.Text,
                    focusedBorderColor = SeqColors.Primary,
                    unfocusedBorderColor = SeqColors.Border
                )
            )
            Row(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                FilterChip(
                    selected = !showInstalled, onClick = { showInstalled = false },
                    label = { Text(stringResource(R.string.ui_community)) },
                    leadingIcon = {
                        Icon(Icons.Outlined.Public, null, Modifier.size(17.dp))
                    }
                )
                FilterChip(
                    selected = showInstalled, onClick = { showInstalled = true },
                    label = { Text(stringResource(R.string.ui_on_device)) },
                    leadingIcon = {
                        Icon(Icons.Outlined.PhoneAndroid, null, Modifier.size(17.dp))
                    }
                )
            }
            if (showInstalled) {
                val localMatches = installed.filter {
                    search.isBlank() ||
                        it.label.contains(search, ignoreCase = true) ||
                        it.packageName.contains(search, ignoreCase = true)
                }
                Text(stringResource(R.string.ui_installed_apps_count, localMatches.size),
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                if (localMatches.isEmpty()) {
                    SeqCard(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.ui_no_matching_apps),
                            Modifier.padding(18.dp), color = SeqColors.Muted)
                    }
                }
                localMatches.take(60).forEach { app ->
                    SeqCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(13.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            SeqAppLetter(app.packageName, app.label)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(app.label, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(app.packageName, color = SeqColors.Muted,
                                    fontSize = 11.sp, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                            }
                            if (fromTestPlan && app.packageName in plannedPackages) {
                                SeqChip(stringResource(R.string.ui_added), SeqColors.Success)
                            } else {
                                SeqIconAction(
                                    if (fromTestPlan) Icons.Outlined.AddCircleOutline else Icons.Outlined.PlayArrow,
                                    "Add " + app.label + if (fromTestPlan) " to Test Plan" else " to Runner",
                                    onClick = { onLocalTest(app) }, enabled = canAddToPlan, tint = SeqColors.Primary
                                )
                            }
                        }
                    }
                }
                if (localMatches.size > 60) {
                    Text(stringResource(R.string.ui_first_60),
                        fontSize = 12.sp, color = SeqColors.Muted)
                }
            } else {
                if (busy) CircularProgressIndicator(color = SeqColors.Teal)
                if (notice.isNotBlank()) {
                    SeqCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(15.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.CloudOff, contentDescription = null,
                                tint = SeqColors.Primary, modifier = Modifier.size(24.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(localizedNotice(notice), color = SeqColors.Muted, fontSize = 12.sp)
                        }
                    }
                }
                if (account.profile == null) {
                    SeqCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(15.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(R.string.ui_join_community),
                                fontWeight = FontWeight.SemiBold)
                            Text(stringResource(R.string.final_join_signin),
                                color = SeqColors.Muted, fontSize = 12.sp)
                            SeqTextButton(onClick = onOpenSettings) {
                                Icon(Icons.Outlined.PersonOutline, null,
                                    Modifier.size(17.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(stringResource(R.string.ui_open_profile))
                            }
                        }
                    }
                }
                val matches = published.filter {
                    search.isBlank() ||
                        it.name.contains(search, ignoreCase = true) ||
                        it.packageName.contains(search, ignoreCase = true) ||
                        it.description.contains(search, ignoreCase = true)
                }.sortedWith(compareBy<PublishedApp> {
                    JoinSteps.priority(it.packageName in pending && it.packageName !in joined &&
                        it.ownerUid != uid)
                }.thenBy { it.name.lowercase() })
                if (!busy && matches.isEmpty() && notice.isBlank()) {
                    SeqCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.Inventory2, null,
                                tint = SeqColors.Teal, modifier = Modifier.size(30.dp))
                            Text(if (search.isBlank()) stringResource(R.string.ui_no_published_yet) else stringResource(R.string.ui_no_loaded_matches),
                                fontWeight = FontWeight.SemiBold)
                            Text(if (nextCursor != null) stringResource(R.string.audit_load_search)
                                else stringResource(R.string.audit_refresh_search), color = SeqColors.Muted, fontSize = 12.sp)
                        }
                    }
                }
                matches.forEach { app ->
                    val member = app.packageName in joined
                    val openDetails: () -> Unit = {
                        notice = ""
                        if (member || uid == app.ownerUid) selected = app else openJoin(app)
                    }
                    SeqCard(Modifier.fillMaxWidth().clickable(enabled = !busy,
                        onClickLabel = "Open " + app.name, onClick = openDetails)) {
                        Column(Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                SeqAppLetter(app.packageName, app.name,
                                    refreshToken = refreshToken, publishedIcon = app.iconPng)
                                Spacer(Modifier.width(11.dp))
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(app.name, fontSize = 16.sp,
                                            fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false),
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        SeqIconAction(Icons.Outlined.OpenInNew, "Open on Google Play",
                                            onClick = { openSafeLink(context, app.playStoreUrl) },
                                            modifier = Modifier.size(34.dp))
                                    }
                                }
                                if (uid == app.ownerUid) {
                                    SeqChip(stringResource(R.string.ui_my_app), SeqColors.Teal)
                                } else if (member) {
                                    Surface(onClick = openDetails, enabled = !busy,
                                        shape = RoundedCornerShape(50),
                                        color = SeqColors.Success.copy(alpha = 0.15f),
                                        contentColor = SeqColors.Success) {
                                        Row(Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Outlined.Check, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(stringResource(R.string.ui_joined), fontSize = 12.sp, maxLines = 1, softWrap = false)
                                        }
                                    }
                                } else {
                                    val continuing = app.packageName in pending
                                    Surface(onClick = openDetails,
                                        enabled = !busy,
                                        shape = RoundedCornerShape(50),
                                        color = if (continuing) Color(0xFF72521C) else SeqColors.PrimaryDark,
                                        contentColor = Color.White) {
                                        Row(Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            Icon(if (continuing) Icons.Outlined.ArrowForward else Icons.Outlined.Add,
                                                null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(if (continuing) stringResource(R.string.ui_continue) else stringResource(R.string.ui_join),
                                                fontSize = 12.sp, maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                            }
                            if (app.description.isNotBlank())
                                Text(app.description, color = SeqColors.Muted,
                                    fontSize = 12.sp, maxLines = 3,
                                    overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (nextCursor != null) {
                    SeqTextButton(onClick = {
                        val cursor = nextCursor ?: return@SeqTextButton
                        scope.launch {
                            busy = true
                            try {
                                val page = repo.publishedPage(cursor)
                                require(account.profile?.uid == uid) { "Account changed" }
                                published = (published + page.apps).distinctBy { it.packageName }
                                nextCursor = page.nextCursor
                                notice = ""
                            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                            catch (error: Exception) { notice = "Could not load more: " + error.javaClass.simpleName }
                            finally { busy = false }
                        }
                    }, enabled = !busy) { Text(stringResource(R.string.ui_load_apps)) }
                    Text(stringResource(R.string.ui_loaded_search_only), color = SeqColors.Muted, fontSize = 11.sp)
                }
            }
        } else {
            val app = requireNotNull(selected)
            val local = installed.firstOrNull { it.packageName == app.packageName }
            val member = app.packageName in joined
            val owned = uid != null && uid == app.ownerUid
            var showJoinSteps by remember(app.packageName) { mutableStateOf(false) }
            val steps = pending[app.packageName] ?: JoinSteps()
            SeqTextButton(onClick = { selected = null; notice = "" }, enabled = !busy) {
                Icon(Icons.Outlined.ArrowBack, null, Modifier.size(20.dp))
                Text(stringResource(R.string.ui_app_list))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                SeqAppLetter(app.packageName, app.name,
                    refreshToken = refreshToken, publishedIcon = app.iconPng)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(app.name, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(app.packageName, color = SeqColors.Muted, fontSize = 12.sp)
                }
            }
            if (app.description.isNotBlank()) Text(app.description, color = SeqColors.Muted, fontSize = 13.sp)
            if (member || owned) {
                SeqCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth().clickable(enabled = !owned) { showJoinSteps = !showJoinSteps },
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (local != null) Icons.Outlined.CheckCircle else Icons.Outlined.Info,
                                null, tint = if (local != null) SeqColors.Success else SeqColors.Muted)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(if (local != null) stringResource(R.string.final_ready_to_test) else stringResource(R.string.final_installation_required),
                                    fontWeight = FontWeight.SemiBold)
                                Text(if (owned) stringResource(R.string.final_own_published) else stringResource(R.string.final_joined_self),
                                    color = SeqColors.Muted, fontSize = 12.sp)
                            }
                            if (!owned) Icon(if (showJoinSteps) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, stringResource(R.string.final_show_details))
                        }
                        if (local != null) {
                            SeqPrimaryButton(stringResource(R.string.final_add_update_runner), onClick = {
                                if (owned) onOwnedTest(app, local) else onJoined(app, local)
                                notice = "Added to Runner."
                            }, modifier = Modifier.fillMaxWidth(), icon = Icons.Outlined.PlayArrow)
                        } else {
                            SeqPrimaryButton(stringResource(R.string.ui_open_play), onClick = { openSafeLink(context, app.playStoreUrl) },
                                modifier = Modifier.fillMaxWidth(), icon = Icons.Outlined.OpenInNew)
                        }
                    }
                }
            }
            if (!owned && (!member || showJoinSteps)) {
            Text(stringResource(R.string.final_joined_steps_info),
                color = SeqColors.Muted, fontSize = 12.sp)
            SeqCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(15.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SeqSectionTitle(stringResource(R.string.final_join_group_step), Icons.Outlined.Groups)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val confirmed = steps.groupConfirmed || member
                        Row(Modifier.weight(1f)
                            .heightIn(min = 48.dp)
                            .clickable { openSafeLink(context, app.googleGroupUrl) }
                            .padding(end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.ui_open_google_group), fontSize = 12.sp, color = SeqColors.Primary,
                                modifier = Modifier.weight(1f, fill = false))
                            Spacer(Modifier.width(5.dp))
                            Icon(Icons.Outlined.OpenInNew, stringResource(R.string.final_open_link), Modifier.size(16.dp),
                                tint = SeqColors.Primary)
                        }
                        Spacer(Modifier.width(6.dp))
                        SeqGlassButton(
                            title = if (confirmed) stringResource(R.string.ui_confirmed) else stringResource(R.string.ui_confirm),
                            tint = if (confirmed) SeqColors.Success else SeqColors.Muted,
                            onClick = { savePending(app.packageName, steps.copy(groupConfirmed = !confirmed)) },
                            modifier = Modifier.widthIn(min = 88.dp),
                            enabled = !member && !busy, compact = true,
                            inactiveTint = if (confirmed) SeqColors.Success else SeqColors.Muted)
                    }
                    Text(stringResource(R.string.final_confirm_group),
                        color = SeqColors.Muted, fontSize = 12.sp)
                }
            }
            SeqCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(15.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SeqSectionTitle(stringResource(R.string.final_become_tester_step), Icons.Outlined.VerifiedUser)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val confirmed = steps.optInConfirmed || member
                        Row(Modifier.weight(1f)
                            .heightIn(min = 48.dp)
                            .clickable { openSafeLink(context, app.optInUrl) }
                            .padding(end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.final_open_optin), fontSize = 12.sp, color = SeqColors.Primary,
                                modifier = Modifier.weight(1f, fill = false))
                            Spacer(Modifier.width(5.dp))
                            Icon(Icons.Outlined.OpenInNew, stringResource(R.string.final_open_link), Modifier.size(16.dp),
                                tint = SeqColors.Primary)
                        }
                        Spacer(Modifier.width(6.dp))
                        SeqGlassButton(
                            title = if (confirmed) stringResource(R.string.ui_confirmed) else stringResource(R.string.ui_confirm),
                            tint = if (confirmed) SeqColors.Success else SeqColors.Muted,
                            onClick = { savePending(app.packageName, steps.copy(optInConfirmed = !confirmed)) },
                            modifier = Modifier.widthIn(min = 88.dp),
                            enabled = !member && !busy, compact = true,
                            inactiveTint = if (confirmed) SeqColors.Success else SeqColors.Muted)
                    }
                    Text(stringResource(R.string.final_confirm_invite),
                        color = SeqColors.Muted, fontSize = 12.sp)
                }
            }
            SeqCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(15.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    SeqSectionTitle(stringResource(R.string.final_install_test_step), Icons.Outlined.PhoneAndroid)
                    SeqTextButton(onClick = { openSafeLink(context, app.playStoreUrl) }) {
                        Icon(Icons.Outlined.OpenInNew, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(stringResource(R.string.ui_open_play))
                    }
                    SeqChip(if (local == null) stringResource(R.string.ui_not_installed) else stringResource(R.string.ui_installed),
                        if (local == null) SeqColors.Muted else SeqColors.Success)
                    if (local == null && !member) {
                        Text(stringResource(R.string.final_play_delay),
                            color = SeqColors.Muted, fontSize = 12.sp)
                    }
                }
            }
            }
            if (notice.isNotBlank()) Text(localizedNotice(notice), color = SeqColors.Muted)
            if (askReports && uid != null) QaReportsConsentDialog(onDismiss = { askReports = false }, onEnable = { includeEvidence ->
                val saved = enableQaSharing(context, uid, includeEvidence)
                if (saved) {
                    notice = if (includeEvidence) "QA Reports and Screenshot Evidence enabled. Confirm to finish joining."
                        else "QA Reports enabled. Confirm to finish joining."
                    askReports = false
                }
                saved
            })
            if (member || owned) {
                if (!owned) {
                    SeqCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SeqSectionTitle(stringResource(R.string.final_feedback_play), Icons.Outlined.StarOutline)
                            Text(stringResource(R.string.final_feedback_optional),
                                color = SeqColors.Muted, fontSize = 12.sp)
                            SeqPrimaryButton(stringResource(R.string.final_leave_feedback),
                                onClick = { openDiscussionPlayStore(context, app.packageName) },
                                modifier = Modifier.fillMaxWidth(), icon = Icons.Outlined.OpenInNew)
                        }
                    }
                }
                SequmioDiscussion(account, app)
            } else {
                val ready = !busy && uid != null && steps.ready(local != null)
                SeqGlassButton(
                    title = stringResource(R.string.ui_confirm), tint = SeqColors.Success,
                    onClick = {
                        if (!reports.enabled) { askReports = true }
                        else scope.launch {
                            busy = true
                            try {
                                repo.confirmJoin(app, steps.groupConfirmed, steps.optInConfirmed, local != null)
                                joined = joined + app.packageName
                                savePending(app.packageName, null)
                                if (local != null) onJoined(app, local)
                                notice = "Joined (self-confirmed). Added to Runner."
                            } catch (error: Exception) {
                                notice = "Join failed: " + (error.message ?: error.javaClass.simpleName)
                            } finally { busy = false }
                        }
                    },
                    enabled = ready, modifier = Modifier.fillMaxWidth()
                )
                SeqGlassButton(stringResource(R.string.ui_cancel), SeqColors.Error,
                    onClick = { cancelJoin = true }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth())
                if (cancelJoin) {
                    AlertDialog(
                        onDismissRequest = { cancelJoin = false },
                        title = { Text(stringResource(R.string.ui_cancel_joining)) },
                        text = { Text(stringResource(R.string.final_cancel_join_info)) },
                        confirmButton = {
                            SeqDialogButton(destructive = true, onClick = {
                                savePending(app.packageName, null)
                                cancelJoin = false
                                selected = null
                                notice = ""
                            }) { Text(stringResource(R.string.ui_cancel_join), color = SeqColors.Error) }
                        },
                        dismissButton = {
                            SeqDialogButton(secondary = true, onClick = { cancelJoin = false }) { Text(stringResource(R.string.ui_keep_joining)) }
                        }
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun CatalogTextField(
    title: String, value: String, lines: Int = 1, onChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(title) },
        modifier = Modifier.fillMaxWidth(),
        maxLines = lines, singleLine = lines == 1,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = SeqColors.Text,
            unfocusedTextColor = SeqColors.Text,
            focusedLabelColor = SeqColors.Primary,
            unfocusedLabelColor = SeqColors.Muted,
            focusedBorderColor = SeqColors.Primary,
            unfocusedBorderColor = SeqColors.Border,
            cursorColor = SeqColors.Teal
        )
    )
}

@Composable
internal fun SequmioDeveloperApp(
    initial: MyAppDraft,
    account: SequmioAccount,
    ownedChoices: List<MyAppDraft>,
    publicationStatus: String?,
    syncConflict: Boolean,
    restoreError: Boolean,
    onRetryRestore: () -> Unit,
    onSelectApp: (String) -> Unit,
    hasDeviceDraft: Boolean,
    onImportDeviceDraft: () -> Boolean,
    onPublished: (MyAppDraft) -> Unit,
    onUnpublished: (String) -> Unit,
    canDeleteTemplate: Boolean,
    canAddCases: Boolean,
    onDeleteTemplate: (String) -> Unit,
    onSave: (MyAppDraft) -> Unit,
    onOpenSettings: () -> Unit,
    onEditCase: (MyAppDraft, Int) -> Unit,
    onDashboard: (MyAppDraft) -> Unit,
    recorderState: RecorderState,
    recorderNotice: String,
    onDismissRecorderNotice: () -> Unit,
    onTest: (MyAppDraft) -> Unit,
    onRecord: (MyAppDraft) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember(account) { CommunityRepository(account) }
    var form by remember(initial) { mutableStateOf(initial) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var published by remember(account.profile?.uid, form.packageName, publicationStatus) {
        mutableStateOf(publicationStatus == "published")
    }
    var editDetails by remember(initial) { mutableStateOf(initial.validateDetails().isNotEmpty()) }
    var edited by remember(initial) { mutableStateOf(initial) }
    var selectedType by remember(initial) { mutableStateOf(initial.initialTypeSelection()) }
    var requirementsOpen by remember { mutableStateOf(false) }
    var detailErrors by remember { mutableStateOf(emptyList<String>()) }
    var unpublishConfirm by remember { mutableStateOf(false) }
    var deleteTemplateConfirm by remember { mutableStateOf(false) }
    var caseTypeDialog by remember { mutableStateOf(false) }
    var recordingGuide by remember { mutableStateOf(false) }
    var typeMenu by remember { mutableStateOf(false) }
    var manualDurationDialog by remember { mutableStateOf(false) }
    var previewRefresh by remember { mutableIntStateOf(0) }
    var deleteCase by remember { mutableIntStateOf(-1) }
    val profile = account.profile
    var appPicker by remember { mutableStateOf(false) }
    var importConfirm by remember { mutableStateOf(false) }
    val dashboardRepo = remember(account) { QaDashboardRepository(account) }
    var preview by remember(profile?.uid, form.packageName) { mutableStateOf<QaTodaySummary?>(null) }
    var joinedCount by remember(profile?.uid, form.packageName) { mutableStateOf<Long?>(null) }
    var previewLoading by remember { mutableStateOf(false) }
    var previewError by remember { mutableStateOf(false) }
    LaunchedEffect(profile?.uid, form.packageName, published, previewRefresh) {
        preview = null
        joinedCount = null
        previewError = false
        previewLoading = profile != null && published
        if (previewLoading) {
            suspend fun <T> fetchMetric(fetch: suspend () -> T): T? =
                try { fetch() } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { null }
            supervisorScope {
                val count = async { fetchMetric { dashboardRepo.joinedCount(form.packageName, force = previewRefresh > 0) } }
                val today = async { fetchMetric { dashboardRepo.today(form.packageName, force = previewRefresh > 0) } }
                joinedCount = count.await()
                preview = today.await()
                previewError = joinedCount == null || preview == null
            }
            previewLoading = false
        }
    }
    val splitResult = runCatching { ScenarioCodec.split(form.scenarioJson) }
    val cases = splitResult.getOrDefault(emptyList())
    val errors = form.validateForPublish()
    val detailsReady = form.validateDetails().isEmpty()
    val readyToPublish = errors.isEmpty() && profile != null && !editDetails
    val editable = !busy && !recorderState.recording

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        SeqNeonHeader(SeqHeroKind.DEVELOPER, stringResource(R.string.ui_my_app), stringResource(R.string.ui_developer_listing))
        val canSwitch = editable && (!editDetails ||
            (edited == form && selectedType == form.initialTypeSelection()))
        if (syncConflict)
            Text(stringResource(R.string.ui_template_sync_conflict), color = SeqColors.Muted, fontSize = 12.sp)
        if (restoreError) {
            Text(stringResource(R.string.final_sync_apps_error),
                color = SeqColors.Muted, fontSize = 12.sp)
            SeqGlassButton(stringResource(R.string.ui_retry_sync), SeqColors.Sky, onClick = onRetryRestore,
                enabled = canSwitch, modifier = Modifier.fillMaxWidth())
        }
        if (profile != null && ownedChoices.isNotEmpty()) {
            SeqGlassButton(stringResource(R.string.audit_select_app, form.appName.ifBlank { stringResource(R.string.ui_new_app) }),
                SeqColors.Teal, onClick = { appPicker = true },
                enabled = canSwitch, modifier = Modifier.fillMaxWidth())
            if (appPicker) AlertDialog(onDismissRequest = { appPicker = false },
                title = { Text(stringResource(R.string.ui_your_apps)) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ownedChoices.forEach { app ->
                            TextButton(onClick = { appPicker = false; onSelectApp(app.packageName) }) {
                                Text(app.appName + "\n" + app.packageName)
                            }
                        }
                        TextButton(onClick = { appPicker = false; onSelectApp("") }) {
                            Text(stringResource(R.string.ui_new_app))
                        }
                    }
                }, confirmButton = { SeqDialogButton(onClick = { appPicker = false }) { Text(stringResource(R.string.ui_close)) } })
        }
        if (profile != null && hasDeviceDraft) {
            SeqGlassButton(stringResource(R.string.ui_import_device_draft), SeqColors.Sky,
                onClick = { importConfirm = true }, enabled = canSwitch,
                modifier = Modifier.fillMaxWidth())
        }
        if (importConfirm) AlertDialog(onDismissRequest = { importConfirm = false },
            title = { Text(stringResource(R.string.ui_import_draft_question)) },
            text = { Text(stringResource(R.string.final_import_draft_info)) },
            confirmButton = { SeqDialogButton(onClick = {
                importConfirm = false
                if (!onImportDeviceDraft()) notice = "Import failed: an account draft already exists or no device draft is available."
            }) { Text(stringResource(R.string.ui_import)) } },
            dismissButton = { SeqDialogButton(secondary = true, onClick = { importConfirm = false }) { Text(stringResource(R.string.ui_cancel)) } })
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (readyToPublish) stringResource(R.string.ui_ready_publish) else stringResource(R.string.ui_not_ready_publish),
                color = if (readyToPublish) SeqColors.Success else SeqColors.Error,
                fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Surface(onClick = { requirementsOpen = true }, shape = RoundedCornerShape(50),
                color = SeqColors.Sky.copy(alpha = 0.15f), contentColor = SeqColors.Sky) {
                Icon(Icons.Outlined.Info, "Publishing requirements",
                    Modifier.padding(8.dp).size(20.dp))
            }
        }
        if (profile == null) {
            SeqPrimaryButton(stringResource(R.string.ui_sign_in_publish), onClick = onOpenSettings,
                modifier = Modifier.fillMaxWidth(), icon = Icons.Outlined.PersonOutline)
        } else {
            SeqPrimaryButton(if (published) stringResource(R.string.ui_update_published_app) else stringResource(R.string.ui_publish_to_catalog),
                onClick = {
                    scope.launch {
                        busy = true
                        notice = ""
                        try {
                            val normalized = form.copy(scenarioJson = ScenarioCodec.assignCaseIds(form.scenarioJson))
                            require(normalized.scenarioJson.length <= 48000) { "Test cases exceed the 48 KB limit" }
                            onSave(normalized)
                            repo.savePublished(normalized, normalized.scenarioJson,
                                AppIconCodec.capture(context, normalized.packageName))
                            onPublished(normalized)
                            form = normalized
                            published = true
                            previewRefresh++
                            notice = "Published successfully. Your app is now in App List."
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (error: Exception) {
                            notice = "Publish failed: " + (error.message ?: error.javaClass.simpleName)
                        } finally { busy = false }
                    }
                }, modifier = Modifier.fillMaxWidth(), icon = Icons.Outlined.CloudUpload,
                enabled = editable && readyToPublish)
        }
        if (notice.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(localizedNotice(notice), Modifier.weight(1f),
                    color = if (notice.contains("failed", true)) SeqColors.Error else SeqColors.Success,
                    fontSize = 12.sp)
                SeqIconAction(Icons.Outlined.Close, stringResource(R.string.ui_dismiss_message), onClick = { notice = "" })
            }
        }
        if (profile != null && published) {
            SeqCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    SeqSectionTitle("QA Dashboard", Icons.Outlined.BarChart, trailing = {
                        SeqIconAction(Icons.Outlined.Refresh, stringResource(R.string.ui_refresh_qa_metrics),
                            onClick = { previewRefresh++ }, enabled = editable && !previewLoading)
                    })
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(joinedCount?.toString() ?: "—", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                            Text("Joined QA", color = SeqColors.Muted, fontSize = 12.sp)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(preview?.total?.toString() ?: "—", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                            Text(stringResource(R.string.ui_runs_today), color = SeqColors.Muted, fontSize = 12.sp)
                        }
                    }
                    preview?.let { summary ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(summary.passed.toString() + " PASSED", color = SeqColors.Success, fontSize = 12.sp)
                            Text(summary.failed.toString() + " FAILED", color = SeqColors.Error, fontSize = 12.sp)
                            Text(summary.errors.toString() + " Errors", color = SeqColors.Sky, fontSize = 12.sp)
                        }
                    }
                    if (previewLoading) Text(stringResource(R.string.ui_loading_metrics), color = SeqColors.Muted, fontSize = 12.sp)
                    else if (previewError) Text(stringResource(R.string.final_metrics_unavailable),
                        color = SeqColors.Muted, fontSize = 12.sp)
                    else Text(stringResource(R.string.ui_shared_results), color = SeqColors.Muted, fontSize = 11.sp)
                    SeqPrimaryButton(stringResource(R.string.ui_open_qa_dashboard), onClick = { onDashboard(form) },
                        modifier = Modifier.fillMaxWidth(), icon = Icons.Outlined.BarChart,
                        enabled = editable && !editDetails)
                }
            }
        }
        SeqCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                SeqSectionTitle(stringResource(R.string.ui_app_details), Icons.Outlined.Widgets, trailing = {
                    if (!editDetails) {
                        if (detailsReady) Icon(Icons.Outlined.CheckCircle, stringResource(R.string.final_details_accepted),
                            tint = SeqColors.Success, modifier = Modifier.size(23.dp))
                        SeqIconAction(Icons.Outlined.Edit, stringResource(R.string.ui_edit_app_details),
                            onClick = { edited = form; selectedType = form.initialTypeSelection(); editDetails = true }, enabled = editable)
                    }
                })
                if (!editDetails) Text(stringResource(R.string.ui_type) + ": " + form.appType.label, color = SeqColors.Muted, fontSize = 13.sp)
                if (editDetails) {
                    CatalogTextField(stringResource(R.string.ui_app_name), edited.appName) { edited = edited.copy(appName = it) }
                    Text(stringResource(R.string.ui_type) + " *", fontWeight = FontWeight.SemiBold)
                    Box(Modifier.fillMaxWidth()) {
                        SeqGlassButton((selectedType?.label ?: "-") + "  ▾", SeqColors.Primary,
                            onClick = { typeMenu = true }, enabled = editable, modifier = Modifier.fillMaxWidth())
                        DropdownMenu(expanded = typeMenu, onDismissRequest = { typeMenu = false }) {
                            AppType.entries.forEach { type ->
                                DropdownMenuItem(text = { Text(type.label) }, onClick = {
                                    selectedType = type
                                    edited = edited.copy(appType = type); typeMenu = false
                                })
                            }
                        }
                    }
                    if (selectedType == null)
                        Text(stringResource(R.string.ui_select_app_type_required), color = SeqColors.Error, fontSize = 12.sp)
                    if (edited.appType != form.appType && cases.isNotEmpty())
                        Text(stringResource(R.string.ui_type_change_info), color = SeqColors.Muted, fontSize = 12.sp)
                    CatalogTextField("Package name", edited.packageName) { edited = edited.copy(packageName = it) }
                    CatalogTextField(stringResource(R.string.ui_description), edited.description, 3) { edited = edited.copy(description = it) }
                    HorizontalDivider(color = SeqColors.Border)
                    Text(stringResource(R.string.ui_closed_test_links), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    CatalogTextField("Google Group", edited.googleGroupUrl) { edited = edited.copy(googleGroupUrl = it) }
                    CatalogTextField(stringResource(R.string.ui_become_tester), edited.optInUrl) { edited = edited.copy(optInUrl = it) }
                    CatalogTextField("Google Play", edited.playStoreUrl) { edited = edited.copy(playStoreUrl = it) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SeqGlassButton(stringResource(R.string.ui_cancel), SeqColors.Error, onClick = {
                            edited = form
                            selectedType = form.initialTypeSelection()
                            editDetails = !detailsReady
                        }, modifier = Modifier.weight(1f), enabled = editable)
                        SeqGlassButton(stringResource(R.string.ui_save), SeqColors.Success, onClick = {
                            val candidate = edited.copy(appName = edited.appName.trim(),
                                packageName = edited.packageName.trim(), description = edited.description.trim(),
                                googleGroupUrl = edited.googleGroupUrl.trim(), optInUrl = edited.optInUrl.trim(),
                                playStoreUrl = edited.playStoreUrl.trim(), scenarioJson = form.scenarioJson)
                            val invalid = candidate.validateDetails(selectedType)
                            if (invalid.isNotEmpty()) detailErrors = invalid
                            else {
                                form = candidate
                                edited = candidate
                                editDetails = false
                                onSave(candidate)
                            }
                        }, modifier = Modifier.weight(1f), enabled = editable && selectedType != null)
                    }
                }
            }
        }
        SeqCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                SeqSectionTitle(stringResource(R.string.ui_test_cases), Icons.Outlined.Layers, trailing = {
                    SeqChip(stringResource(R.string.ui_test_cases_count, cases.size), SeqColors.Primary)
                })
                SeqPrimaryButton(stringResource(R.string.ui_add_case), onClick = {
                    onDismissRecorderNotice()
                    when {
                        !detailsReady || editDetails -> notice = "Save valid app details before recording."
                        splitResult.isFailure -> notice = "Existing test cases could not be read."
                        cases.size >= 12 -> notice = "Maximum 12 test cases reached."
                        else -> caseTypeDialog = true
                    }
                }, modifier = Modifier.fillMaxWidth(), icon = Icons.Outlined.Add,
                    enabled = editable && canAddCases && !editDetails)
                if (splitResult.isFailure) Text(stringResource(R.string.ui_cannot_read_cases),
                    color = SeqColors.Error, fontSize = 12.sp)
                else if (cases.isEmpty()) Text(stringResource(R.string.ui_no_cases), color = SeqColors.Muted, fontSize = 12.sp)
                cases.forEachIndexed { index, raw ->
                    val root = remember(raw) { runCatching { org.json.JSONObject(raw) }.getOrNull() }
                    val name = root?.optJSONObject("meta")?.optString("name").orEmpty()
                        .ifBlank { "Test Case " + (index + 1) }
                    val seconds = root?.optJSONObject("execution")?.optInt("total_duration_sec", -1) ?: -1
                    val duration = if (seconds in 5..7200) targetTimeLabel(seconds) else "Not set"
                    val manual = ScenarioCodec.isManualCase(raw)
                    val timeout = if (seconds in 5..7200)
                        targetTimeLabel(com.sequmio.givlse.model.ExecutionPolicy.timeout(seconds, 0)) else "Not set"
                    val caseValid = remember(raw, form.packageName, form.appType) {
                        runCatching { ScenarioCodec.parse(raw, form.packageName) }.getOrNull()?.let {
                            it.isManual || it.gamePlayback == (form.appType == AppType.GAME)
                        } == true
                    }
                    Surface(shape = RoundedCornerShape(12.dp), color = SeqColors.Background.copy(alpha = 0.35f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, SeqColors.Border)) {
                        Row(Modifier.fillMaxWidth().padding(start = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            SeqIconAction(Icons.Outlined.PlayArrow, "Test " + name,
                                onClick = { onTest(form.copy(scenarioJson = raw)) },
                                enabled = editable && !editDetails && caseValid, tint = SeqColors.Teal)
                            Column(Modifier.weight(1f).padding(vertical = 9.dp)) {
                                Text(name, fontWeight = FontWeight.SemiBold, maxLines = 2,
                                    overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                                Text((if (manual) stringResource(R.string.ui_manual_test) else stringResource(R.string.ui_auto_test)) + " · " + duration, color = SeqColors.Muted, fontSize = 12.sp)
                                if (!manual) Text(stringResource(R.string.ui_auto_timeout_value, timeout), color = SeqColors.Muted, fontSize = 12.sp)
                                if (!caseValid) Text(stringResource(R.string.ui_needs_qa), color = SeqColors.Error, fontSize = 11.sp)
                            }
                            SeqIconAction(Icons.Outlined.Edit, "Edit " + name,
                                onClick = { onEditCase(form, index) }, enabled = editable && !editDetails)
                            SeqIconAction(Icons.Outlined.DeleteOutline, "Delete " + name,
                                onClick = { deleteCase = index }, enabled = editable && !editDetails, tint = SeqColors.Error)
                        }
                    }
                }
                if (recorderNotice.isNotBlank()) {
                    val success = recorderNotice.startsWith("Test case created")
                    Surface(shape = RoundedCornerShape(12.dp),
                        color = (if (success) SeqColors.Success else SeqColors.Error).copy(alpha = 0.12f)) {
                        Row(Modifier.fillMaxWidth().padding(start = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (success) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline, null,
                                tint = if (success) SeqColors.Success else SeqColors.Error)
                            Spacer(Modifier.width(8.dp))
                            Text(recorderNotice, Modifier.weight(1f), fontSize = 12.sp)
                            SeqIconAction(Icons.Outlined.Close, "Dismiss recording result",
                                onClick = onDismissRecorderNotice)
                        }
                    }
                }
            }
        }
        if (published) {
            SeqGlassButton(stringResource(R.string.ui_unpublish), SeqColors.Error, onClick = { unpublishConfirm = true },
                modifier = Modifier.fillMaxWidth(), enabled = editable && !editDetails,
                icon = Icons.Outlined.VisibilityOff)
        } else if (form.packageName.isNotBlank() && initial.packageName == form.packageName) {
            SeqGlassButton(stringResource(R.string.ui_delete_template), SeqColors.Error, onClick = { deleteTemplateConfirm = true },
                modifier = Modifier.fillMaxWidth(),
                enabled = editable && canDeleteTemplate && TemplateDeletionPolicy.canDelete(publicationStatus) &&
                    (!editDetails || edited == form),
                icon = Icons.Outlined.DeleteOutline)
        }
        Spacer(Modifier.height(12.dp))
    }
    if (caseTypeDialog) AlertDialog(onDismissRequest = { caseTypeDialog = false },
        title = { Text(stringResource(R.string.ui_add_case)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (form.appType == AppType.GAME) Text(stringResource(R.string.final_game_recommendation), color = SeqColors.Muted, fontSize = 13.sp)
                SeqGlassButton(stringResource(R.string.ui_auto_test), SeqColors.Primary, onClick = {
                    caseTypeDialog = false
                    recordingGuide = true
                }, enabled = editable && canAddCases, modifier = Modifier.fillMaxWidth(), icon = Icons.Outlined.PlayArrow)
                Text(if (form.appType == AppType.GAME) stringResource(R.string.ui_record_positions_info) else stringResource(R.string.ui_record_actions_info), color = SeqColors.Muted, fontSize = 12.sp)
                SeqGlassButton(stringResource(R.string.ui_manual_test), SeqColors.Teal, onClick = {
                    caseTypeDialog = false
                    manualDurationDialog = true
                }, enabled = editable && canAddCases, modifier = Modifier.fillMaxWidth(), icon = Icons.Outlined.Timer)
                Text(stringResource(R.string.ui_manual_duration_info), color = SeqColors.Muted, fontSize = 12.sp)
            }
        }, confirmButton = { SeqDialogButton(secondary = true, onClick = { caseTypeDialog = false }) { Text(stringResource(R.string.ui_cancel)) } })
    if (recordingGuide) AlertDialog(onDismissRequest = { recordingGuide = false },
        title = { Text(if (form.appType == AppType.GAME) stringResource(R.string.ui_record_game_test) else stringResource(R.string.ui_record_app_test)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                if (form.appType == AppType.GAME) {
                    Text(stringResource(R.string.final_game_record_hint))
                    Text(stringResource(R.string.final_game_record_steps))
                    Text(stringResource(R.string.final_game_manual_hint), color = SeqColors.Muted, fontSize = 13.sp)
                } else {
                    Text(stringResource(R.string.final_app_record_hint))
                    Text(stringResource(R.string.final_pick_check_hint))
                    Text(stringResource(R.string.final_record_stop_hint), color = SeqColors.Muted, fontSize = 13.sp)
                }
            }
        }, confirmButton = { SeqDialogButton(onClick = { recordingGuide = false; onRecord(form) }) { Text(stringResource(R.string.ui_start_recording)) } },
        dismissButton = { SeqDialogButton(secondary = true, onClick = { recordingGuide = false }) { Text(stringResource(R.string.ui_cancel)) } })
    if (manualDurationDialog) ManualTestDurationDialog(1, "Manual test", onCancel = { manualDurationDialog = false },
        onConfirm = { minutes ->
            require(editable && canAddCases && !editDetails && detailsReady && cases.size < 12) { "Cannot add test case now." }
            val names = cases.mapNotNull { raw -> runCatching { org.json.JSONObject(raw).optJSONObject("meta")?.optString("name") }.getOrNull() }.toSet()
            val number = (1..100).first { "Manual Test " + it !in names }
            val raw = ScenarioCodec.manualCase(form.packageName, "Manual Test " + number, minutes)
            val rows = cases + raw
            require(rows.sumOf { org.json.JSONObject(it).optJSONArray("steps")?.length() ?: 0 } <= 150) { "Too many combined test steps" }
            val combined = ScenarioCodec.compose(rows)
            require(combined.length <= 48000) { "Test cases exceed the 48 KB limit" }
            val updated = form.copy(scenarioJson = combined)
            onSave(updated)
            form = updated
            manualDurationDialog = false
            notice = "Manual test case added."
        })
    if (requirementsOpen) {
        AlertDialog(onDismissRequest = { requirementsOpen = false },
            title = { Text(stringResource(R.string.ui_publish_requirements)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val checks = listOf(
                        "Sign in with Google" to (profile != null),
                        "Save valid App Details and closed-test links" to (detailsReady && !editDetails),
                        "Add valid test cases" to (errors.none { it.startsWith("Test case") || it.startsWith("Scenario:") })
                    )
                    checks.forEach { (label, ready) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (ready) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                                null, tint = if (ready) SeqColors.Success else SeqColors.Error,
                                modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(label, Modifier.weight(1f), fontSize = 13.sp)
                        }
                    }
                    errors.forEach { Text("• " + it, color = SeqColors.Muted, fontSize = 12.sp) }
                }
            }, confirmButton = { SeqDialogButton(onClick = { requirementsOpen = false }) { Text(stringResource(R.string.ui_close)) } })
    }
    if (detailErrors.isNotEmpty()) {
        AlertDialog(onDismissRequest = { detailErrors = emptyList() },
            title = { Text(stringResource(R.string.ui_app_details_incomplete)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                detailErrors.forEach { Text("• " + it, color = SeqColors.Error, fontSize = 13.sp) }
            } }, confirmButton = {
                SeqDialogButton(onClick = { detailErrors = emptyList() }) { Text("OK") }
            })
    }
    if (unpublishConfirm) {
        AlertDialog(onDismissRequest = { unpublishConfirm = false },
            title = { Text(stringResource(R.string.ui_unpublish_question)) },
            text = { Text(stringResource(R.string.ui_unpublish_info)) },
            confirmButton = { SeqDialogButton(destructive = true, onClick = {
                unpublishConfirm = false
                scope.launch {
                    busy = true
                    try {
                        repo.unpublish(form.packageName)
                        onUnpublished(form.packageName)
                        published = false
                        notice = "Listing unpublished."
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (error: Exception) {
                        notice = "Unpublish failed: " + (error.message ?: "unknown")
                    } finally { busy = false }
                }
            }) { Text(stringResource(R.string.ui_unpublish), color = SeqColors.Error) } },
            dismissButton = { SeqDialogButton(secondary = true, onClick = { unpublishConfirm = false }) { Text(stringResource(R.string.ui_cancel)) } })
    }
    if (deleteTemplateConfirm) {
        val cloudBacked = publicationStatus == "draft"
        AlertDialog(onDismissRequest = { deleteTemplateConfirm = false },
            title = { Text(stringResource(R.string.ui_delete_template_question)) },
            text = { Text("Delete " + form.appName + " (" + form.packageName +
                ") and its local test cases? This cannot be undone. " +
                (if (cloudBacked) "The unpublished listing will be archived in your account. Existing QA reports and published version history are retained."
                else "Other templates, QA reports and the installed app will not be affected.")) },
            confirmButton = { SeqDialogButton(destructive = true, onClick = {
                deleteTemplateConfirm = false
                val pkg = form.packageName
                val uid = profile?.uid
                scope.launch {
                    busy = true
                    try {
                        require(canDeleteTemplate && !published && TemplateDeletionPolicy.canDelete(publicationStatus)) {
                            "Unpublish and stop active tests before deleting."
                        }
                        if (cloudBacked) repo.archiveTemplate(pkg)
                        require(account.profile?.uid == uid) { "Account changed." }
                        onDeleteTemplate(pkg)
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (error: Exception) {
                        notice = "Delete failed: " + (error.message ?: error.javaClass.simpleName)
                    } finally { busy = false }
                }
            }) { Text(stringResource(R.string.ui_delete), color = SeqColors.Error) } },
            dismissButton = { SeqDialogButton(secondary = true, onClick = { deleteTemplateConfirm = false }) { Text(stringResource(R.string.ui_cancel)) } })
    }
    if (deleteCase in cases.indices) {
        val index = deleteCase
        AlertDialog(onDismissRequest = { deleteCase = -1 },
            title = { Text(stringResource(R.string.ui_delete_case_question)) },
            text = { Text(stringResource(R.string.ui_delete_case_info)) },
            confirmButton = { SeqDialogButton(destructive = true, onClick = {
                val remaining = cases.filterIndexed { i, _ -> i != index }
                form = form.copy(scenarioJson = if (remaining.isEmpty()) "" else ScenarioCodec.compose(remaining))
                onSave(form)
                deleteCase = -1
                notice = "Test case deleted."
            }) { Text(stringResource(R.string.ui_delete), color = SeqColors.Error) } },
            dismissButton = { SeqDialogButton(secondary = true, onClick = { deleteCase = -1 }) { Text(stringResource(R.string.ui_cancel)) } })
    }
}

@Composable
internal fun ManualTestDurationDialog(initialMinutes: Int, title: String, onCancel: () -> Unit,
    onConfirm: (Int) -> Unit) {
    var minutes by remember(initialMinutes) { mutableIntStateOf(initialMinutes.coerceIn(1, 5)) }
    var error by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onCancel, title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.ui_manual_daily_duration))
                for (value in 1..5) {
                    Row(Modifier.fillMaxWidth().clickable { minutes = value }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = minutes == value, onClick = { minutes = value })
                        Text(if (value == 1) "1 minute" else "$value minutes")
                    }
                }
                Text(stringResource(R.string.ui_manual_foreground_info), color = SeqColors.Muted, fontSize = 12.sp)
                if (error.isNotBlank()) Text(localizedNotice(error), color = SeqColors.Error, fontSize = 12.sp)
            }
        }, confirmButton = { SeqDialogButton(onClick = {
            runCatching { onConfirm(minutes) }.onFailure { error = it.message ?: "Unable to save manual test" }
        }) { Text(stringResource(R.string.ui_save)) } },
        dismissButton = { SeqDialogButton(secondary = true, onClick = onCancel) { Text(stringResource(R.string.ui_cancel)) } })
}

@Composable
internal fun SequmioScenarioEditor(
    initial: MyAppDraft,
    onSave: (MyAppDraft) -> Unit,
    onBack: () -> Unit
) {
    var json by remember(initial.packageName) { mutableStateOf(initial.scenarioJson) }
    var result by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SeqTopBar("Test Scenario", onBack)
        Text("Create a deterministic JSON UI test for " +
            initial.packageName, color = SeqColors.Muted, fontSize = 13.sp)
        SeqTextButton(onClick = {
            json = ScenarioCodec.starter(initial.packageName)
        }, enabled = initial.packageName.isNotBlank()) {
            Text("Insert starter template")
        }
        Text("Replace the example selector with a real element in your app. " +
            "A WAIT-only script is not valid for publishing.",
            color = SeqColors.Muted, fontSize = 13.sp)
        CatalogTextField("Scenario JSON", json, 15) { json = it }
        SeqTextButton(onClick = {
            result = runCatching {
                ScenarioCodec.parse(json, initial.packageName)
                "Valid scenario"
            }.getOrElse { it.message ?: "Invalid scenario" }
        }) { Text("Validate scenario") }
        if (result.isNotBlank()) Text(result,
            color = if (result == "Valid scenario") SeqColors.Success else SeqColors.Error)
        SeqPrimaryButton(
            "Save scenario",
            onClick = {
                val parsed = runCatching { ScenarioCodec.parse(json, initial.packageName) }
                if (parsed.isSuccess) {
                    onSave(initial.copy(scenarioJson = json))
                    onBack()
                } else {
                    result = parsed.exceptionOrNull()?.message ?: "Invalid scenario"
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}
