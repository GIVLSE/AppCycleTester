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
                Text(stringResource(R.string.extra_capture_disclosure))
                Text(stringResource(R.string.extra_capture_limits),fontSize=12.sp,color=SeqColors.Muted)
                Text(stringResource(R.string.extra_capture_disable),fontSize=12.sp,color=SeqColors.Muted)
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
                    } else consentError = ctx.getString(R.string.extra_consent_save_error)
                } catch (_: Exception) { consentError = ctx.getString(R.string.extra_capture_enable_error) }
            }) { Text(stringResource(R.string.loc_agree)) }
            else SeqDialogButton(onClick = onDismiss) { Text(stringResource(R.string.ui_close)) }
        }, dismissButton = {
            if (canEnable) SeqDialogButton(secondary = true, onClick = onDismiss) { Text(stringResource(R.string.ui_cancel)) }
        })
}

@Composable
internal fun QaSharedEvidence(account:SequmioAccount,reportId:String) {
    val ctx = LocalContext.current
    val uid=account.profile?.uid
    val repository=remember(account){EvidenceRepository(account)}
    var open by remember(reportId,uid){mutableStateOf(false)}
    var message by remember(reportId,uid){mutableStateOf("")}
    var bitmap by remember(reportId,uid){mutableStateOf<Bitmap?>(null)}
    var loading by remember(reportId,uid){mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    SeqTextButton(onClick={open=true},enabled=!loading){Text(stringResource(R.string.ui_screenshot_evidence))}
    LaunchedEffect(open,uid,reportId) {
        if(!open || uid==null) return@LaunchedEffect
        loading=true;message="";bitmap=null
        try {
            val bytes=repository.read(reportId)
            bitmap=withContext(Dispatchers.Default){bytes?.let { EvidenceStore.decode(it) }}
            if(bitmap==null) message=if(bytes==null) ctx.getString(R.string.extra_no_shared_capture) else ctx.getString(R.string.extra_decode_capture_error)
        } catch(cancel:kotlinx.coroutines.CancellationException){throw cancel}
        catch(e:com.google.firebase.firestore.FirebaseFirestoreException){message=ctx.getString(R.string.extra_capture_error, e.code.name)}
        catch(_:Exception){message=ctx.getString(R.string.extra_capture_network_error)}
        finally{loading=false}
    }
    if(open) AlertDialog(onDismissRequest={open=false;bitmap=null},title={Text(stringResource(R.string.ui_screenshot_evidence))},
        text={
            Column {
                if(loading) CircularProgressIndicator()
                bitmap?.let { Image(it.asImageBitmap(),contentDescription=stringResource(R.string.loc_shared_evidence),modifier=Modifier.fillMaxWidth().heightIn(max=420.dp)) }
                if(message.isNotBlank()) Text(message,fontSize=12.sp)
            }
        },confirmButton={SeqDialogButton(onClick={open=false;bitmap=null}){Text(stringResource(R.string.ui_close))}},
        dismissButton={if(bitmap!=null) SeqDialogButton(destructive = true, onClick={
            scope.launch {
                try { repository.remove(reportId);bitmap=null;message=ctx.getString(R.string.extra_capture_removed) }
                catch(cancel:kotlinx.coroutines.CancellationException){throw cancel}
                catch(_:Exception){message=ctx.getString(R.string.extra_capture_remove_error)}
            }
        }){Text(stringResource(R.string.loc_delete_shared_image))}})
}
