package com.sequmio.givlse

import androidx.compose.ui.res.stringResource

import android.os.Build
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sequmio.givlse.account.SequmioAccount
import com.sequmio.givlse.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun EvidenceSettingsDialog(account: SequmioAccount, onDismiss: () -> Unit,
    onConsentChanged: (Boolean) -> Unit) {
    val ctx=LocalContext.current
    val uid=account.profile?.uid
    val store=remember { EvidenceStore(ctx) }
    val metadataEnabled=CloudUploadPrefs(ctx).enabled
    val canEnable = uid != null && account.configured && metadataEnabled && Build.VERSION.SDK_INT >= 34
    var consentError by remember(uid) { mutableStateOf("") }
    AlertDialog(onDismissRequest=onDismiss,title={Text(stringResource(R.string.loc_auto_evidence))},
        text={
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("If enabled, Sequmio automatically captures the tested app's window when a required assertion fails during your test, and sends the image to the app's developer via Firebase. No review or confirmation is requested for individual screenshots. Images may contain personal or confidential information. Use only test accounts and non-sensitive data.")
                Text("Only Android 14+; protected windows and detected editable/password fields are skipped. A private temporary upload queue is cleared after successful delivery or expiry (24 hours). No screenshots in your gallery or History.",fontSize=12.sp,color=SeqColors.Muted)
                Text("Disable this setting or QA Reports to stop future screenshot uploads and clear pending images. Already shared images may remain until removed or administrative cleanup (the planned cloud retention period is 30 days).",fontSize=12.sp,color=SeqColors.Muted)
                if(uid==null) Text(stringResource(R.string.loc_evidence_signin),color=SeqColors.Muted)
                if(!metadataEnabled) Text(stringResource(R.string.loc_reports_first),color=SeqColors.Muted)
                if(Build.VERSION.SDK_INT<34) Text(stringResource(R.string.loc_capture_unavailable),color=SeqColors.Muted)
                if(consentError.isNotBlank()) Text(consentError,color=SeqColors.Error)
            }
        }, confirmButton = {
            if (canEnable && uid != null) SeqDialogButton(onClick = {
                try {
                    store.setEnabled(uid,true)
                    if (store.consent(uid)) {
                        onConsentChanged(true)
                        onDismiss()
                    } else consentError = "Could not save consent. Please retry."
                } catch (_: Exception) { consentError = "Could not enable screenshot sharing. Check account and QA Reports." }
            }) { Text(stringResource(R.string.loc_agree)) }
            else SeqDialogButton(onClick = onDismiss) { Text(stringResource(R.string.ui_close)) }
        }, dismissButton = {
            if (canEnable) SeqDialogButton(secondary = true, onClick = onDismiss) { Text(stringResource(R.string.ui_cancel)) }
        })
}

@Composable
internal fun QaSharedEvidence(account:SequmioAccount,reportId:String) {
    val uid=account.profile?.uid
    val repository=remember(account){EvidenceRepository(account)}
    var open by remember(reportId,uid){mutableStateOf(false)}
    var message by remember(reportId,uid){mutableStateOf("")}
    var bitmap by remember(reportId,uid){mutableStateOf<Bitmap?>(null)}
    var loading by remember(reportId,uid){mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    SeqTextButton(onClick={open=true},enabled=!loading){Text("Screenshot evidence")}
    LaunchedEffect(open,uid,reportId) {
        if(!open || uid==null) return@LaunchedEffect
        loading=true;message="";bitmap=null
        try {
            val bytes=repository.read(reportId)
            bitmap=withContext(Dispatchers.Default){bytes?.let { EvidenceStore.decode(it) }}
            if(bitmap==null) message=if(bytes==null) "No shared screenshot for this case (not captured, removed or expired)." else "Screenshot could not be decoded."
        } catch(cancel:kotlinx.coroutines.CancellationException){throw cancel}
        catch(e:com.google.firebase.firestore.FirebaseFirestoreException){message="Evidence unavailable: "+e.code.name}
        catch(_:Exception){message="Invalid screenshot or network error."}
        finally{loading=false}
    }
    if(open) AlertDialog(onDismissRequest={open=false;bitmap=null},title={Text(stringResource(R.string.ui_screenshot_evidence))},
        text={
            Column {
                if(loading) CircularProgressIndicator()
                bitmap?.let { Image(it.asImageBitmap(),contentDescription="Shared failure evidence",modifier=Modifier.fillMaxWidth().heightIn(max=420.dp)) }
                if(message.isNotBlank()) Text(message,fontSize=12.sp)
            }
        },confirmButton={SeqDialogButton(onClick={open=false;bitmap=null}){Text(stringResource(R.string.ui_close))}},
        dismissButton={if(bitmap!=null) SeqDialogButton(destructive = true, onClick={
            scope.launch {
                try { repository.remove(reportId);bitmap=null;message="Shared image removed." }
                catch(cancel:kotlinx.coroutines.CancellationException){throw cancel}
                catch(_:Exception){message="Removal failed."}
            }
        }){Text(stringResource(R.string.loc_delete_shared_image))}})
}
