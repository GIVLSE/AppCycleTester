package com.sequmio.givlse

import androidx.compose.ui.res.stringResource

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sequmio.givlse.account.SequmioAccount
import kotlinx.coroutines.launch

private val IntroBg = Color(0xFF111321)
private val IntroPanel = Color(0xFF222638)
private val IntroPurple = Color(0xFF9970FF)
private val IntroGreen = Color(0xFF43D38B)
private val IntroMuted = Color(0xFFBAC1D4)

internal data class GettingStartedState(
    val signedIn: Boolean, val accessibility: Boolean, val details: Boolean,
    val testCase: Boolean, val published: Boolean, val reports: Boolean = false
) {
    val checks: List<Boolean> get() = listOf(signedIn,accessibility,reports,details,testCase,published)
    val complete: Boolean get() = checks.all { it }
}
@Composable
private fun setupLabels() = listOf(stringResource(R.string.ui_google_signin),stringResource(R.string.loc_enable_accessibility),
    stringResource(R.string.ui_enable_reports),stringResource(R.string.loc_add_your_details),stringResource(R.string.loc_first_case),stringResource(R.string.ui_publish_to_catalog))

@Composable
private fun IntroHero(icon: ImageVector, color: Color = IntroPurple, google: Boolean = false, logo: Boolean = false) {
    Box(Modifier.fillMaxWidth().height(142.dp),contentAlignment=Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            drawCircle(Brush.radialGradient(listOf(color.copy(alpha=.26f),Color.Transparent),
                center=Offset(size.width/2,size.height/2),radius=size.width*.43f),
                radius=size.width*.43f,center=Offset(size.width/2,size.height/2))
            drawOval(color.copy(alpha=.09f),topLeft=Offset(size.width*.21f,size.height*.57f),
                size=androidx.compose.ui.geometry.Size(size.width*.58f,size.height*.28f))
        }
        Box(Modifier.size(96.dp).clip(RoundedCornerShape(25.dp))
            .background(if(google) Brush.verticalGradient(listOf(Color.White,Color(0xFFE5E7F1)))
                else Brush.verticalGradient(listOf(color, color.copy(alpha=.40f))))
            .border(1.dp,Color.White.copy(alpha=.35f),RoundedCornerShape(25.dp)),
            contentAlignment=Alignment.Center) {
            if(google) Image(painterResource(R.drawable.google_sign_in_mark),null,Modifier.size(54.dp))
            else if(logo) Image(painterResource(R.drawable.ic_launcher),null,Modifier.size(90.dp))
            else Icon(icon,null,tint=Color.White,modifier=Modifier.size(57.dp))
        }
    }
}
@Composable
private fun IntroHeading(title: String, description: String) {
    Text(title,color=Color.White,fontWeight=FontWeight.Bold,fontSize=25.sp,
        lineHeight=31.sp,textAlign=TextAlign.Center,modifier=Modifier.fillMaxWidth())
    Text(description,color=IntroMuted,fontSize=14.sp,lineHeight=20.sp,
        textAlign=TextAlign.Center,modifier=Modifier.fillMaxWidth().padding(horizontal=5.dp))
}
@Composable
private fun IntroRow(icon: ImageVector,title: String,description: String="",
    color: Color=IntroPurple,selected: Boolean=false,onClick: (() -> Unit)?=null) {
    val shape=RoundedCornerShape(15.dp)
    Row(Modifier.fillMaxWidth().clip(shape)
        .background(if(selected) Brush.horizontalGradient(listOf(Color(0xFF56348E),Color(0xFF30314E)))
            else Brush.horizontalGradient(listOf(IntroPanel,IntroPanel)))
        .border(1.dp,if(selected) IntroPurple else Color(0xFF363B50),shape)
        .then(if(onClick!=null) Modifier.clickable(onClick=onClick) else Modifier)
        .padding(13.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(12.dp))
            .background(Brush.verticalGradient(listOf(color,color.copy(alpha=.55f)))),
            contentAlignment=Alignment.Center) {
            Icon(icon,null,tint=Color.White,modifier=Modifier.size(26.dp))
        }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Text(title,color=Color.White,fontWeight=FontWeight.SemiBold,fontSize=15.sp)
            if(description.isNotBlank()) Text(description,color=IntroMuted,fontSize=12.sp,lineHeight=17.sp)
        }
        if(onClick!=null) Icon(if(selected) Icons.Outlined.CheckCircle else Icons.Outlined.ChevronRight,
            if(selected) stringResource(R.string.loc_selected) else null,tint=Color.White)
    }
}
@Composable
private fun IntroStatus(title: String,done: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Icon(if(done) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
            if(done) stringResource(R.string.loc_complete) else stringResource(R.string.loc_not_complete),tint=if(done) IntroGreen else IntroMuted,modifier=Modifier.size(22.dp))
        Text(title,color=Color.White,fontSize=13.sp,modifier=Modifier.weight(1f))
    }
}
@Composable
internal fun SequmioOnboarding(step: Int,choice: String,account: SequmioAccount,
    consent: Boolean,accessibilityReady: Boolean,systemEnabled: Boolean,notificationsGranted: Boolean,
    onStep: (Int)->Unit,onChoice: (String)->Unit,onPermissions: ()->Unit,
    onNotifications: ()->Unit,onSkip: ()->Unit,onFinish: ()->Unit,
    reportsEnabled: Boolean, evidenceEnabled: Boolean, onEnableReports: ()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val signedIn=account.profile!=null
    val ready=consent && accessibilityReady && systemEnabled
    val scroll=rememberScrollState()
    var loginRequested by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(step) { scroll.scrollTo(0) }
    LaunchedEffect(signedIn,step,loginRequested,account.busy) {
        if(step==1 && loginRequested && signedIn && !account.busy) {
            loginRequested=false; onStep(2)
        }
    }
    BackHandler { if(!account.busy) { if(step>0) onStep(step-1) else onSkip() } }
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(IntroBg,Color(0xFF15182B),IntroBg)))
        .padding(horizontal=20.dp,vertical=8.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
            if(step>0) IconButton(onClick={onStep(step-1)},enabled=!account.busy) {
                Icon(Icons.Outlined.ArrowBack,stringResource(R.string.loc_previous_step),tint=Color.White)
            } else Spacer(Modifier.width(48.dp))
            Text(if(step==0) "" else "$step / 6",color=Color.White,fontWeight=FontWeight.Medium,
                modifier=Modifier.weight(1f),textAlign=TextAlign.Center)
            TextButton(onClick=onSkip,enabled=!account.busy) { Text(stringResource(R.string.loc_skip),color=IntroMuted) }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(vertical=8.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)) {
            when(step) {
                0 -> {
                    IntroHero(Icons.Outlined.FactCheck,logo=true)
                    Text("Sequmio",fontSize=30.sp,fontWeight=FontWeight.Bold,color=Color.White)
                    IntroHeading(stringResource(R.string.loc_welcome),stringResource(R.string.loc_welcome_info))
                    IntroRow(Icons.Outlined.PlayArrow,stringResource(R.string.loc_run_auto),stringResource(R.string.loc_build_one_plan))
                    IntroRow(Icons.Outlined.CheckCircle,stringResource(R.string.loc_collect_results),stringResource(R.string.loc_repeat_feedback),IntroGreen)
                }
                1 -> {
                    IntroHero(Icons.Outlined.Person,google=true)
                    IntroHeading(stringResource(R.string.loc_step_signin),stringResource(R.string.loc_signin_intro))
                    IntroRow(Icons.Outlined.Cloud,stringResource(R.string.loc_restore_account))
                    IntroRow(Icons.Outlined.Sync,stringResource(R.string.loc_sync_devices))
                    IntroRow(Icons.Outlined.People,stringResource(R.string.loc_join_testing))
                    if(signedIn) IntroStatus(stringResource(R.string.loc_signed_in_google),true)
                    else {
                        Text(stringResource(R.string.loc_local_no_account),
                            color=IntroMuted,fontSize=12.sp,textAlign=TextAlign.Center)
                        account.status?.takeIf { it.isNotBlank() }?.let {
                            Text(it,color=IntroMuted,fontSize=12.sp,textAlign=TextAlign.Center)
                        }
                    }
                }
                2 -> {
                    IntroHero(Icons.Outlined.AccessibilityNew)
                    IntroHeading(stringResource(R.string.loc_step_access),stringResource(R.string.loc_access_intro))
                    IntroRow(Icons.Outlined.TouchApp,stringResource(R.string.loc_run_recorded))
                    IntroRow(Icons.Outlined.Layers,stringResource(R.string.loc_interact_ui))
                    IntroStatus(stringResource(R.string.loc_access_accepted),consent)
                    IntroStatus(stringResource(R.string.loc_runner_connected),ready)
                    Text(stringResource(R.string.loc_review_disclosure),
                        color=IntroMuted,fontSize=12.sp,textAlign=TextAlign.Center)
                    if(!notificationsGranted) TextButton(onClick=onNotifications) {
                        Text(stringResource(R.string.loc_notifications_recommended),color=IntroPurple)
                    } else IntroStatus(stringResource(R.string.loc_notifications_allowed),true)
                }
                3 -> {
                    IntroHero(Icons.Outlined.FactCheck)
                    IntroHeading(stringResource(R.string.loc_step_reports),stringResource(R.string.loc_reports_intro))
                    IntroRow(Icons.Outlined.CheckCircle,stringResource(R.string.loc_pass_fail_results),stringResource(R.string.loc_scenario_outcomes))
                    IntroRow(Icons.Outlined.PhoneAndroid,stringResource(R.string.loc_device_versions),stringResource(R.string.loc_tester_metadata))
                    IntroRow(Icons.Outlined.Schedule,stringResource(R.string.loc_test_duration),stringResource(R.string.loc_scenario_timings))
                    IntroStatus(stringResource(R.string.loc_reports_enabled),reportsEnabled)
                    IntroRow(Icons.Outlined.Image,stringResource(R.string.ui_screenshot_evidence),
                        if (android.os.Build.VERSION.SDK_INT >= 34) stringResource(R.string.loc_evidence_intro)
                        else stringResource(R.string.loc_android14_available), IntroGreen)
                    if (android.os.Build.VERSION.SDK_INT >= 34) {
                        IntroStatus(stringResource(R.string.loc_evidence_enabled),evidenceEnabled)
                        if (reportsEnabled && !evidenceEnabled && signedIn) {
                            SeqGlassButton(stringResource(R.string.loc_enable_evidence), SeqColors.Primary,
                                onClick = onEnableReports, modifier = Modifier.fillMaxWidth(), enabled = !account.busy)
                        }
                    } else Text(stringResource(R.string.loc_evidence_unavailable_device), color=IntroMuted,fontSize=12.sp)
                    Text(stringResource(R.string.loc_qa_metadata_info),
                        color=IntroMuted,fontSize=12.sp,textAlign=TextAlign.Center)
                }
                4 -> {
                    IntroHeading(stringResource(R.string.loc_how_works),stringResource(R.string.loc_how_info))
                    IntroRow(Icons.Outlined.PhoneAndroid,stringResource(R.string.loc_add_your_app),stringResource(R.string.loc_enter_details),Color(0xFF367BE4))
                    IntroRow(Icons.Outlined.RadioButtonChecked,stringResource(R.string.loc_create_cases),stringResource(R.string.loc_record_validate))
                    IntroRow(Icons.Outlined.PlayArrow,stringResource(R.string.loc_run_plans),stringResource(R.string.loc_join_install_run),Color(0xFF26975D))
                    Text(stringResource(R.string.loc_publish_intro),
                        color=IntroMuted,fontSize=13.sp,textAlign=TextAlign.Center)
                }
                5 -> {
                    IntroHeading(stringResource(R.string.loc_choose_first),stringResource(R.string.loc_choose_action))
                    IntroRow(Icons.Outlined.Add,stringResource(R.string.loc_publish_my_app),stringResource(R.string.loc_add_create),selected=choice=="publish",onClick={onChoice("publish")})
                    IntroRow(Icons.Outlined.GridView,stringResource(R.string.loc_explore_list),stringResource(R.string.loc_explore_info),color=Color(0xFF69738D),selected=choice=="explore",onClick={onChoice("explore")})
                    IntroRow(Icons.Outlined.VerifiedUser,stringResource(R.string.loc_setup_permissions),stringResource(R.string.loc_review_configure),color=Color(0xFF69738D),selected=choice=="permissions",onClick={onChoice("permissions")})
                    TextButton(onClick={onChoice("runner")}) { Text(stringResource(R.string.loc_start_runner),color=if(choice=="runner") Color.White else IntroMuted) }
                }
                6 -> {
                    IntroHero(Icons.Outlined.CheckCircle,IntroGreen)
                    IntroHeading(if(signedIn && ready && reportsEnabled) stringResource(R.string.loc_all_set) else stringResource(R.string.loc_ready_explore),
                        stringResource(R.string.loc_finish_intro))
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF302450)).padding(15.dp)) {
                        IntroStatus(stringResource(R.string.loc_signed_in_google),signedIn)
                        IntroStatus(stringResource(R.string.loc_access_enabled),ready)
                        IntroStatus(stringResource(R.string.loc_reports_enabled),reportsEnabled)
                        if (android.os.Build.VERSION.SDK_INT >= 34)
                            IntroStatus(stringResource(R.string.ui_evidence_optional_title),evidenceEnabled)
                        IntroStatus(stringResource(R.string.loc_learned),true)
                    }
                    if(!signedIn || !ready || !reportsEnabled) Text(stringResource(R.string.loc_finish_later),color=IntroMuted,fontSize=13.sp,textAlign=TextAlign.Center)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical=10.dp),horizontalArrangement=Arrangement.Center) {
            repeat(7) { index ->
                Box(Modifier.padding(horizontal=4.dp).size(8.dp).clip(CircleShape)
                    .background(if(index==step) Color.White else IntroPurple.copy(alpha=.25f)))
            }
        }
        when(step) {
            0 -> SeqPrimaryButton(stringResource(R.string.loc_get_started), {onStep(1)},Modifier.fillMaxWidth(),icon=Icons.Outlined.ArrowForward)
            1 -> if(signedIn) SeqPrimaryButton(stringResource(R.string.ui_continue),{onStep(2)},Modifier.fillMaxWidth())
                else {
                    Button(onClick={
                        val activity=context as? Activity
                        if(activity!=null) { loginRequested=true;scope.launch {account.signIn(activity)} }
                    },enabled=!account.busy && account.configured,modifier=Modifier.fillMaxWidth().heightIn(min=54.dp),
                        colors=ButtonDefaults.buttonColors(containerColor=Color.White,contentColor=Color(0xFF202124)),
                        shape=RoundedCornerShape(14.dp)) {
                        Image(painterResource(R.drawable.google_sign_in_mark),null,Modifier.size(23.dp))
                        Spacer(Modifier.width(12.dp));Text(if(account.busy) stringResource(R.string.ui_signing_in) else stringResource(R.string.ui_google_signin),fontWeight=FontWeight.SemiBold)
                    }
                    if(!account.configured) Text(stringResource(R.string.loc_google_unavailable),color=IntroMuted,fontSize=12.sp)
                    TextButton(onClick={loginRequested=false;onStep(2)},enabled=!account.busy,modifier=Modifier.align(Alignment.CenterHorizontally)) {
                        Text(stringResource(R.string.loc_without_signin),color=IntroMuted)
                    }
                }
            2 -> {
                SeqPrimaryButton(if(ready) stringResource(R.string.ui_continue) else stringResource(R.string.loc_review_enable_access),
                    {if(ready) onStep(3) else onPermissions()},Modifier.fillMaxWidth())
                if(!ready) TextButton(onClick={onStep(3)},modifier=Modifier.align(Alignment.CenterHorizontally)) {
                    Text(stringResource(R.string.loc_setup_later),color=IntroMuted)
                }
            }
            3 -> {
                SeqPrimaryButton(if(reportsEnabled) stringResource(R.string.ui_continue) else stringResource(R.string.loc_review_sharing),
                    { if(reportsEnabled) onStep(4) else onEnableReports() },Modifier.fillMaxWidth(),
                    enabled=signedIn && !account.busy)
                if(!reportsEnabled) TextButton(onClick={onStep(4)},modifier=Modifier.align(Alignment.CenterHorizontally)) {
                    Text(stringResource(R.string.loc_local_only),color=IntroMuted)
                }
                if(!signedIn) TextButton(onClick={onStep(1)},modifier=Modifier.align(Alignment.CenterHorizontally)) {
                    Text(stringResource(R.string.loc_signin_enable_reports),color=IntroPurple)
                }
            }
            4 -> SeqPrimaryButton(stringResource(R.string.ui_continue),{onChoice("publish");onStep(5)},Modifier.fillMaxWidth())
            5 -> SeqPrimaryButton(stringResource(R.string.ui_continue),{onStep(6)},Modifier.fillMaxWidth())
            6 -> SeqPrimaryButton(stringResource(R.string.loc_go_sequmio),onFinish,Modifier.fillMaxWidth(),icon=Icons.Outlined.ArrowForward)
        }
    }
}
@Composable
internal fun SequmioGettingStarted(state: GettingStartedState,onSelect: (Int)->Unit,onDismiss: ()->Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val count=state.checks.count { it }
    SeqCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal=12.dp,vertical=7.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Icon(Icons.Outlined.FactCheck,null,tint=SeqColors.Primary,modifier=Modifier.size(24.dp))
                Column(Modifier.weight(1f).clickable {expanded=!expanded}.padding(horizontal=9.dp)) {
                    Text(stringResource(R.string.ui_getting_started),fontWeight=FontWeight.SemiBold,fontSize=14.sp)
                    Text(stringResource(R.string.audit_completed_count, count, state.checks.size),fontSize=11.sp,color=SeqColors.Muted)
                }
                IconButton(onClick={expanded=!expanded}) {
                    Icon(if(expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        if(expanded) stringResource(R.string.loc_collapse_checklist) else stringResource(R.string.loc_expand_checklist))
                }
                IconButton(onClick=onDismiss) {Icon(Icons.Outlined.Close,stringResource(R.string.loc_hide_getting_started))}
            }
            LinearProgressIndicator(progress={count/state.checks.size.toFloat()},modifier=Modifier.fillMaxWidth(),color=IntroPurple)
            if(expanded) {
                Spacer(Modifier.height(5.dp))
                setupLabels().forEachIndexed { index,label ->
                    Row(Modifier.fillMaxWidth().clickable {onSelect(index)}.heightIn(min=43.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        Icon(if(state.checks[index]) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                            if(state.checks[index]) stringResource(R.string.loc_complete) else stringResource(R.string.loc_not_complete),tint=if(state.checks[index]) IntroGreen else IntroMuted)
                        Text(label,modifier=Modifier.weight(1f),fontSize=12.sp)
                        Icon(Icons.Outlined.ChevronRight,null,tint=IntroMuted)
                    }
                }
            }
        }
    }
}
