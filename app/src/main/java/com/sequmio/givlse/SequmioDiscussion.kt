package com.sequmio.givlse

import androidx.compose.ui.res.stringResource

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import com.sequmio.givlse.account.SequmioAccount
import com.sequmio.givlse.data.PublishedApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

internal fun googleAvatarUrl(raw: String?): String? {
    val value = raw ?: return null
    if (value.length > 2048) return null
    val uri = runCatching { java.net.URI(value) }.getOrNull() ?: return null
    val host = uri.host?.lowercase(java.util.Locale.ROOT) ?: return null
    return value.takeIf { uri.scheme == "https" && (host == "googleusercontent.com" || host.endsWith(".googleusercontent.com")) &&
        uri.userInfo == null && (uri.port == -1 || uri.port == 443) }
}

@Composable
internal fun SequmioUserAvatar(name: String, photo: String?, size: Dp = 40.dp) {
    val url = googleAvatarUrl(photo)
    var loaded by remember(url) { mutableStateOf(false) }
    Box(Modifier.size(size).clip(CircleShape).background(SeqColors.Primary.copy(alpha = .16f)),
        contentAlignment = Alignment.Center) {
        if (!loaded) {
            val initials = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2)
                .joinToString("") { it.take(1).uppercase() }
            if (initials.isBlank()) Icon(Icons.Outlined.Person, null, tint = SeqColors.Primary)
            else Text(initials, color = SeqColors.Primary, fontWeight = FontWeight.SemiBold)
        }
        if (url != null) AsyncImage(model = url, contentDescription = "Profile photo",
            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
            onState = { loaded = it is AsyncImagePainter.State.Success })
    }
}

internal fun openDiscussionPlayStore(context: Context, pkg: String) {
    val details = Uri.Builder().scheme("market").authority("details").appendQueryParameter("id", pkg).build()
    val intent = Intent(Intent.ACTION_VIEW, details).setPackage("com.android.vending")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (runCatching { context.startActivity(intent) }.isFailure) {
        val web = Uri.Builder().scheme("https").authority("play.google.com")
            .appendPath("store").appendPath("apps").appendPath("details").appendQueryParameter("id", pkg).build()
        if (runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, web)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure) {
            android.widget.Toast.makeText(context, "Google Play is unavailable.", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}

internal fun discussionError(error: Throwable, action: String): String {
    val code = (error as? FirebaseFirestoreException)?.code
    return when (code) {
        FirebaseFirestoreException.Code.PERMISSION_DENIED -> "$action: access denied. Check community access and deployed Firestore rules."
        FirebaseFirestoreException.Code.FAILED_PRECONDITION -> "$action: Firestore configuration or index is not ready."
        FirebaseFirestoreException.Code.UNAUTHENTICATED -> "$action: sign in again."
        FirebaseFirestoreException.Code.UNAVAILABLE, FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ->
            "$action: connection unavailable. Please retry."
        else -> "$action: please retry."
    }
}

private data class DiscussionComment(val id: String, val author: String, val name: String,
    val avatar: String?, val body: String, val replyTo: String)

@Composable
internal fun SequmioDiscussion(account: SequmioAccount, app: PublishedApp) {
    val profile = account.profile ?: return
    val db = account.cloudStore() ?: return
    val uid = profile.uid
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember(context, uid) { context.getSharedPreferences("community_terms_v1", Context.MODE_PRIVATE) }
    val comments = remember(db) { db.collection("appComments") }
    val blocks = remember(db, uid) { db.collection("discussionBlocks").document(uid).collection("users") }
    var entries by remember(app.packageName, uid) { mutableStateOf<List<DiscussionComment>>(emptyList()) }
    var blocked by remember(uid) { mutableStateOf<Set<String>>(emptySet()) }
    var error by remember(app.packageName, uid) { mutableStateOf("") }
    var actionError by remember(app.packageName, uid) { mutableStateOf("") }
    var loading by remember(app.packageName, uid) { mutableStateOf(true) }
    var refresh by remember(app.packageName, uid) { mutableIntStateOf(0) }
    var draft by remember(app.packageName, uid) { mutableStateOf("") }
    var reply by remember(app.packageName, uid) { mutableStateOf<DiscussionComment?>(null) }
    var busy by remember(app.packageName, uid) { mutableStateOf(false) }
    var terms by remember(uid) { mutableStateOf(false) }
    var report by remember(app.packageName, uid) { mutableStateOf<Pair<DiscussionComment, String>?>(null) }
    var reason by remember { mutableStateOf("") }
    var remove by remember { mutableStateOf<DiscussionComment?>(null) }
    var manageBlocks by remember { mutableStateOf(false) }

    LaunchedEffect(app.packageName, uid, refresh) {
        loading = true
        error = ""
        try {
            blocked = blocks.get().await().documents.map { it.id }.toSet()
            entries = comments.whereEqualTo("appId", app.packageName)
                .orderBy("createdAt", Query.Direction.DESCENDING).limit(100).get().await()
                .documents.mapNotNull { d ->
                    val author = d.getString("authorUid") ?: return@mapNotNull null
                    DiscussionComment(d.id, author, d.getString("authorName") ?: "Tester",
                        d.getString("photoUrl"), d.getString("body").orEmpty(), d.getString("replyTo").orEmpty())
                }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            android.util.Log.w("SequmioDiscussion", "Discussion read failed", e)
            error = discussionError(e, "Discussion unavailable")
            entries = emptyList()
        }
        finally { loading = false }
    }
    fun perform(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        actionError = ""
        scope.launch {
            try { action(); refresh++ }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                android.util.Log.w("SequmioDiscussion", "Discussion action failed", e)
                actionError = discussionError(e, "Action failed")
            }
            finally { busy = false }
        }
    }
    fun postComment() {
        if (busy || draft.isBlank()) return
        val body = draft.trim()
        val parent = reply?.id.orEmpty()
        val authorName = profile.name.takeIf { it.isNotBlank() && it.length <= 120 } ?: "Tester"
        val photo = googleAvatarUrl(profile.photoUrl).orEmpty()
        perform {
            // Existing sessions may have an absent or stale private profile.
            // Repair only the fields used by the comment identity rules.
            db.collection("users").document(uid).set(
                mapOf("displayName" to profile.name, "photoUrl" to profile.photoUrl.orEmpty()),
                SetOptions.merge()
            ).await()
            comments.add(mapOf("appId" to app.packageName, "authorUid" to uid,
                "authorName" to authorName, "photoUrl" to photo,
                "body" to body, "replyTo" to parent,
                "createdAt" to FieldValue.serverTimestamp(), "termsVersion" to 1)).await()
            draft = ""; reply = null
        }
    }
    SeqCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.loc_community_discussion), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton(onClick = { refresh++ }, enabled = !busy) { Icon(Icons.Outlined.Refresh, stringResource(R.string.loc_refresh_discussion)) }
                IconButton(onClick = { manageBlocks = true }) { Icon(Icons.Outlined.Block, stringResource(R.string.loc_manage_blocks)) }
            }
            Text(stringResource(R.string.loc_discussion_info),
                color = SeqColors.Muted, fontSize = 12.sp)
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error.isNotBlank()) Text(error, color = SeqColors.Error, fontSize = 12.sp)
            if (actionError.isNotBlank()) Text(actionError, color = SeqColors.Error, fontSize = 12.sp)
            val visible = entries.filter { it.author !in blocked }
            if (!loading && visible.isEmpty() && error.isBlank()) Text(stringResource(R.string.loc_no_comments), color = SeqColors.Muted)
            visible.forEach { c ->
                key(c.id) {
                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SequmioUserAvatar(c.name, c.avatar)
                        Spacer(Modifier.width(9.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            if (c.author == app.ownerUid) Text(stringResource(R.string.loc_developer), color = SeqColors.Teal, fontSize = 11.sp)
                        }
                        var menu by remember { mutableStateOf(false) }
                        IconButton(onClick = { menu = true }, enabled = !busy) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.loc_comment_actions)) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            if (c.author == uid || app.ownerUid == uid)
                                DropdownMenuItem(text = { Text(stringResource(R.string.loc_delete_comment)) }, onClick = { menu = false; remove = c })
                            if (c.author != uid) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.loc_report_comment)) }, onClick = { menu = false; reason = ""; report = c to "comment" })
                                DropdownMenuItem(text = { Text(stringResource(R.string.loc_report_user)) }, onClick = { menu = false; reason = ""; report = c to "user" })
                                DropdownMenuItem(text = { Text(stringResource(R.string.loc_block_user)) }, onClick = {
                                    menu = false
                                    perform { blocks.document(c.author).set(mapOf("createdAt" to FieldValue.serverTimestamp())).await(); blocked = blocked + c.author }
                                })
                            }
                        }
                    }
                    if (c.replyTo.isNotBlank()) {
                        val parent = visible.firstOrNull { it.id == c.replyTo }
                        Text(if (parent != null) "Reply to " + parent.name else "Reply",
                            color = SeqColors.Muted, fontSize = 11.sp)
                    }
                    Text(c.body, fontSize = 14.sp)
                    TextButton(onClick = { reply = c }, enabled = !busy) { Text(stringResource(R.string.loc_reply)) }
                }
            }
            reply?.let { r ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Replying to " + r.name, color = SeqColors.Muted, modifier = Modifier.weight(1f))
                    IconButton(onClick = { reply = null }) { Icon(Icons.Outlined.Close, stringResource(R.string.loc_cancel_reply)) }
                }
            }
            OutlinedTextField(value = draft, onValueChange = { if (it.length <= 1000) draft = it },
                label = { Text(stringResource(R.string.loc_write_comment)) }, modifier = Modifier.fillMaxWidth(), maxLines = 4,
                supportingText = { Text(draft.length.toString() + "/1000") }, enabled = !busy)
            SeqPrimaryButton(if (busy) stringResource(R.string.loc_please_wait) else stringResource(R.string.loc_post_comment),
                enabled = !busy && draft.isNotBlank(), modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (!prefs.getBoolean(uid, false)) terms = true
                    else postComment()
                })
        }
    }
    if (terms) AlertDialog(onDismissRequest = { terms = false }, title = { Text(stringResource(R.string.loc_community_rules)) },
        text = { Text(stringResource(R.string.loc_community_rules_text)) },
        confirmButton = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                SeqDialogButton(secondary = true, onClick = { terms = false },
                    modifier = Modifier.weight(1f)) { Text(stringResource(R.string.ui_cancel)) }
                SeqDialogButton(onClick = {
                    prefs.edit().putBoolean(uid, true).apply()
                    terms = false
                    postComment()
                }, modifier = Modifier.weight(1f), enabled = !busy) { Text(stringResource(R.string.loc_agree)) }
            }
        })
    report?.let { (c, kind) ->
        AlertDialog(onDismissRequest = { report = null }, title = { Text("Report " + kind) },
            text = { OutlinedTextField(value = reason, onValueChange = { if (it.length <= 500) reason = it },
                label = { Text(stringResource(R.string.loc_reason)) }) },
            confirmButton = { SeqDialogButton(enabled = reason.isNotBlank() && !busy, onClick = {
                val why = reason.trim()
                report = null
                perform {
                    db.collection("contentReports").add(mapOf("reporterUid" to uid, "appId" to app.packageName,
                        "commentId" to c.id, "reportedUid" to c.author, "kind" to kind,
                        "reason" to why, "createdAt" to FieldValue.serverTimestamp())).await()
                    android.widget.Toast.makeText(context, "Report submitted", android.widget.Toast.LENGTH_SHORT).show()
                }
            }) { Text(stringResource(R.string.loc_submit)) } },
            dismissButton = { SeqDialogButton(secondary = true, onClick = { report = null }) { Text(stringResource(R.string.ui_cancel)) } })
    }
    remove?.let { c ->
        AlertDialog(onDismissRequest = { remove = null }, title = { Text(stringResource(R.string.loc_delete_comment_question)) },
            confirmButton = { SeqDialogButton(destructive = true, onClick = { remove = null; perform { comments.document(c.id).delete().await() } }) { Text(stringResource(R.string.ui_delete)) } },
            dismissButton = { SeqDialogButton(secondary = true, onClick = { remove = null }) { Text(stringResource(R.string.ui_cancel)) } })
    }
    if (manageBlocks) AlertDialog(onDismissRequest = { manageBlocks = false }, title = { Text(stringResource(R.string.loc_blocked_users)) },
        text = { Column(Modifier.heightIn(max = 300.dp)) {
            if (blocked.isEmpty()) Text(stringResource(R.string.loc_no_blocked_users))
            blocked.forEach { id ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(entries.firstOrNull { it.author == id }?.name ?: "Blocked user " + id.take(6), modifier = Modifier.weight(1f))
                    TextButton(onClick = { perform { blocks.document(id).delete().await(); blocked = blocked - id } }, enabled = !busy) { Text(stringResource(R.string.loc_unblock)) }
                }
            }
        } }, confirmButton = { SeqDialogButton(onClick = { manageBlocks = false }) { Text(stringResource(R.string.ui_done)) } })
}
