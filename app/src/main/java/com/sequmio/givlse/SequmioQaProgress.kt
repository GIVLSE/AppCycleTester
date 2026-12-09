package com.sequmio.givlse

import androidx.compose.ui.res.stringResource

import android.app.TimePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import com.sequmio.givlse.model.InstalledApp
import java.time.LocalDate
import java.util.Locale

@Composable
internal fun SequmioQaProgress(account: SequmioAccount, joined: List<PublishedApp>?,
    installed: List<InstalledApp>, revision: Long, notificationsGranted: Boolean,
    requestNotifications: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val uid = account.profile?.uid
    val store = remember { QaProgressStore(context) }
    var reminder by remember(uid) { mutableStateOf(uid?.let(store::enabled) == true) }
    var minute by remember(uid) { mutableIntStateOf(uid?.let(store::minute) ?: 1080) }
    val today = LocalDate.now()
    val dates = QaProgressPolicy.dates(today)
    BackHandler { onBack() }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal=18.dp,vertical=12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            SeqTopBar(stringResource(R.string.ui_my_qa_progress),onBack)
            Text(stringResource(R.string.loc_progress_info), color=SeqColors.Muted,fontSize=12.sp)
        }
        if (uid == null) item { Text(stringResource(R.string.loc_signin_progress),color=SeqColors.Muted) }
        else {
            item {
                val status = remember(uid,revision) { store.syncStatus(uid) }
                Text(status,color=SeqColors.Muted,fontSize=12.sp)
                val lastSync = remember(uid,revision) { store.lastSync(uid) }
                if(lastSync > 0) Text(stringResource(R.string.audit_last_sync, java.text.DateFormat.getDateTimeInstance().format(java.util.Date(lastSync))),color=SeqColors.Muted,fontSize=11.sp)
                SeqTextButton(onClick={ QaProgressSync.enqueue(context,uid,forceRecovery=true) }) { Text(stringResource(R.string.loc_sync_progress)) }
                Text(stringResource(R.string.loc_progress_privacy),color=SeqColors.Muted,fontSize=11.sp)
            }
            item {
                SeqCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(stringResource(R.string.loc_daily_reminder),Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
                            Switch(checked=reminder,onCheckedChange={ value ->
                                reminder=value; store.setEnabled(uid,value); QaReminderScheduler.reconcile(context)
                                if (value && !notificationsGranted) requestNotifications()
                            })
                        }
                        SeqTextButton(onClick={
                            TimePickerDialog(context,{ _,h,m ->
                                minute=h*60+m;store.setMinute(uid,minute);QaReminderScheduler.reconcile(context)
                            },minute/60,minute%60,true).show()
                        },enabled=reminder) { Text(stringResource(R.string.audit_reminder_time, String.format(Locale.ROOT,"%02d:%02d",minute/60,minute%60))) }
                        Text(stringResource(R.string.loc_reminder_info),color=SeqColors.Muted,fontSize=11.sp)
                        if (reminder && !notificationsGranted) SeqTextButton(onClick=requestNotifications) { Text(stringResource(R.string.loc_allow_notifications)) }
                    }
                }
            }
            if (joined == null) item { Text(stringResource(R.string.loc_waiting_joined),color=SeqColors.Muted,fontSize=12.sp) }
            else if (joined.isEmpty()) item { Text(stringResource(R.string.loc_no_joined_apps),color=SeqColors.Muted) }
            else items(joined,key={it.packageName}) { app ->
                val days = remember(uid,app.packageName,revision,today) { store.days(uid,app.packageName) }
                val count = dates.count { it in days }
                SeqCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(13.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(app.name,Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
                            Text(stringResource(R.string.audit_progress_days, count),color=SeqColors.Teal,fontSize=12.sp)
                        }
                        LinearProgressIndicator(progress={count/14f},modifier=Modifier.fillMaxWidth(),color=SeqColors.Teal)
                        dates.chunked(7).forEach { week ->
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                                week.forEach { day ->
                                    Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(6.dp))
                                        .background(if(day in days) SeqColors.Success.copy(alpha=.22f) else SeqColors.CardRaised),
                                        contentAlignment=Alignment.Center) {
                                        Text(day.takeLast(2),color=if(day in days) SeqColors.Success else SeqColors.Muted,fontSize=12.sp)
                                    }
                                }
                            }
                        }
                        Text(if(today.toString() in days) stringResource(R.string.loc_tested_today) else if(installed.none { it.packageName == app.packageName }) stringResource(R.string.ui_not_installed) else stringResource(R.string.loc_not_tested_today),fontSize=12.sp,color=if(today.toString() in days) SeqColors.Success else SeqColors.Muted)
                    }
                }
            }
        }
    }
}
