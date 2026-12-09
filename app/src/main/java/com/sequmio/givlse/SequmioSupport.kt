package com.sequmio.givlse

import androidx.compose.ui.res.stringResource

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.sequmio.givlse.account.SequmioAccount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

private data class SupportThread(val uid: String, val name: String, val fromSupport: Boolean)
private data class SupportMessage(val id: String, val body: String, val fromSupport: Boolean, val time: String)

@Composable
internal fun SequmioSupport(account: SequmioAccount, onBack: () -> Unit, onSignIn: () -> Unit,
    onNotificationSettings: () -> Unit) {
    val profile = account.profile
    val uid = profile?.uid
    val db = account.cloudStore()
    val context = androidx.compose.ui.platform.LocalContext.current
    var pushReady by remember(uid) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var admin by remember(uid) { mutableStateOf<Boolean?>(null) }
    var selected by remember(uid) { mutableStateOf<SupportThread?>(null) }
    var threads by remember(uid) { mutableStateOf<List<SupportThread>>(emptyList()) }
    var listError by remember(uid) { mutableStateOf("") }
    var retry by remember(uid) { mutableIntStateOf(0) }
    LaunchedEffect(uid, retry) {
        admin = if (uid != null && db != null) SupportPush.isAdmin(account) else false
        if (admin == true && uid != null) {
            SupportPush.registerIfAdmin(context, account)
            pushReady = SupportPush.registered(context, uid)
        }
    }
    val threadUid = if (admin == true) selected?.uid else uid
    BackHandler {
        if (admin == true && selected != null) selected = null else onBack()
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SeqTopBar(if (admin == true && selected != null) selected?.name.orEmpty() else stringResource(R.string.ui_support)) {
            if (admin == true && selected != null) selected = null else onBack()
        }
        if (profile == null || db == null) {
            Text(stringResource(R.string.extra_support_signin), color = SeqColors.Muted)
            SeqPrimaryButton(stringResource(R.string.ui_sign_in), onSignIn, Modifier.fillMaxWidth())
            return@Column
        }
        if (admin == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            return@Column
        }
        if (admin == true && selected == null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.ui_support_inbox), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(stringResource(R.string.extra_private_latest), color = SeqColors.Muted, fontSize = 12.sp)
                }
                IconButton(onClick = { retry++ }) { Icon(Icons.Outlined.Refresh, stringResource(R.string.ui_refresh)) }
                IconButton(onClick = onNotificationSettings) { Icon(Icons.Outlined.Notifications, stringResource(R.string.extra_notification_settings)) }
            }
            Text(if (!pushReady) stringResource(R.string.extra_push_retry)
                else if (!androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) stringResource(R.string.extra_allow_android_notifications)
                else stringResource(R.string.extra_push_enabled), color = SeqColors.Muted, fontSize = 12.sp)
            DisposableEffect(uid, retry) {
                val registration = db.collection("supportThreads").orderBy("updatedAt", Query.Direction.DESCENDING)
                    .limit(100).addSnapshotListener { snap, err ->
                        if (err != null) listError = context.getString(R.string.extra_inbox_error)
                        else {
                            listError = ""
                            threads = snap?.documents.orEmpty().map { d ->
                                SupportThread(d.id, d.getString("ownerName") ?: "Tester", d.getBoolean("lastFromSupport") == true)
                            }
                        }
                    }
                onDispose { registration.remove() }
            }
            if (listError.isNotBlank()) Text(listError, color = SeqColors.Error)
            if (threads.isEmpty() && listError.isBlank()) Text(stringResource(R.string.ui_no_conversations), color = SeqColors.Muted)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(threads, key = { it.uid }) { thread ->
                    SeqCard(Modifier.fillMaxWidth().clickable { selected = thread }) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            SequmioUserAvatar(thread.name, null)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(thread.name, fontWeight = FontWeight.SemiBold)
                                Text(if (thread.fromSupport) stringResource(R.string.extra_support_replied) else stringResource(R.string.extra_user_message),
                                    fontSize = 12.sp, color = if (thread.fromSupport) SeqColors.Muted else SeqColors.Teal)
                                Text(thread.uid.take(12), fontSize = 11.sp, color = SeqColors.Muted)
                            }
                            Icon(Icons.Outlined.ChevronRight, null)
                        }
                    }
                }
            }
        } else if (threadUid != null) {
            key(threadUid, admin) {
                SupportConversation(account, threadUid, admin == true)
            }
        }
    }
}

@Composable
private fun ColumnScope.SupportConversation(account: SequmioAccount, threadUid: String, admin: Boolean) {
    val localeContext = androidx.compose.ui.platform.LocalContext.current
    val profile = account.profile ?: return
    val db = account.cloudStore() ?: return
    val thread = remember(db, threadUid) { db.collection("supportThreads").document(threadUid) }
    val scope = rememberCoroutineScope()
    var messages by remember { mutableStateOf<List<SupportMessage>>(emptyList()) }
    var draft by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }
    val scroll = rememberLazyListState()
    DisposableEffect(thread, reload) {
        val listener = thread.collection("messages").orderBy("createdAt").limitToLast(100)
            .addSnapshotListener { snap, err ->
                loading = false
                if (err != null) error = localeContext.getString(R.string.extra_messages_error)
                else {
                    messages = snap?.documents.orEmpty().map { d ->
                        SupportMessage(d.id, d.getString("body").orEmpty(), d.getBoolean("fromSupport") == true,
                            d.getTimestamp("createdAt")?.toDate()?.let {
                                java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(it)
                            }.orEmpty())
                    }
                }
            }
        onDispose { listener.remove() }
    }
    LaunchedEffect(messages.lastOrNull()?.id) {
        if (messages.isNotEmpty()) scroll.scrollToItem(messages.lastIndex)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (admin) stringResource(R.string.extra_private_conversation) else stringResource(R.string.extra_private_chat),
            color = SeqColors.Teal, fontSize = 13.sp, modifier = Modifier.weight(1f))
        IconButton(onClick = { error = ""; loading = true; reload++ }) { Icon(Icons.Outlined.Refresh, stringResource(R.string.extra_refresh_messages)) }
    }
    Text(stringResource(R.string.extra_support_privacy),
        color = SeqColors.Muted, fontSize = 12.sp)
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (error.isNotBlank()) Text(error, color = SeqColors.Error, fontSize = 12.sp)
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = scroll, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!loading && messages.isEmpty() && error.isBlank()) item { Text(stringResource(R.string.ui_no_messages), color = SeqColors.Muted) }
        items(messages, key = { it.id }) { message ->
            val mine = message.fromSupport == admin
            Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                Surface(shape = RoundedCornerShape(16.dp),
                    color = if (mine) SeqColors.PrimaryDark else SeqColors.Card,
                    contentColor = SeqColors.Text, modifier = Modifier.fillMaxWidth(.86f)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(if (message.fromSupport) stringResource(R.string.extra_support_name) else if (mine) stringResource(R.string.extra_you) else stringResource(R.string.extra_user),
                            fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                            color = if (message.fromSupport) SeqColors.Teal else SeqColors.Primary)
                        Text(message.body, fontSize = 14.sp)
                        Text(message.time, color = SeqColors.Muted, fontSize = 10.sp)
                    }
                }
            }
        }
    }
    OutlinedTextField(value = draft, onValueChange = { if (it.length <= 2000) draft = it },
        modifier = Modifier.fillMaxWidth(), label = { Text(if (admin) stringResource(R.string.extra_write_reply) else stringResource(R.string.extra_write_message)) },
        maxLines = 4, enabled = !sending, supportingText = { Text(draft.length.toString() + "/2000") })
    SeqPrimaryButton(if (sending) stringResource(R.string.extra_sending) else stringResource(R.string.extra_send), onClick = {
        if (!sending && draft.isNotBlank()) {
            sending = true
            val body = draft.trim()
            scope.launch {
                try {
                    val message = thread.collection("messages").document()
                    db.runBatch { batch ->
                        val summary = mutableMapOf<String, Any>("ownerUid" to threadUid,
                            "updatedAt" to FieldValue.serverTimestamp(), "lastFromSupport" to admin,
                            "lastMessageId" to message.id)
                        if (!admin) summary["ownerName"] = profile.name.ifBlank { "Tester" }.take(120)
                        batch.set(thread, summary, com.google.firebase.firestore.SetOptions.merge())
                        batch.set(message, mapOf("authorUid" to profile.uid, "fromSupport" to admin,
                            "body" to body, "createdAt" to FieldValue.serverTimestamp()))
                    }.await()
                    draft = ""; error = ""
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = localeContext.getString(R.string.extra_send_error) }
                finally { sending = false }
            }
        }
    }, modifier = Modifier.fillMaxWidth(), enabled = !sending && draft.isNotBlank(), icon = Icons.Outlined.Send)
}
