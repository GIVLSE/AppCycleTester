package com.sequmio.givlse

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
private val setupLabels = listOf("Sign in with Google","Enable Accessibility Service",
    "Enable QA Reports","Add your app details","Create your first test case","Publish to App List")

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
            if(selected) "Selected" else null,tint=Color.White)
    }
}
@Composable
private fun IntroStatus(title: String,done: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Icon(if(done) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
            if(done) "Complete" else "Not complete",tint=if(done) IntroGreen else IntroMuted,modifier=Modifier.size(22.dp))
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
                Icon(Icons.Outlined.ArrowBack,"Previous step",tint=Color.White)
            } else Spacer(Modifier.width(48.dp))
            Text(if(step==0) "" else "$step / 6",color=Color.White,fontWeight=FontWeight.Medium,
                modifier=Modifier.weight(1f),textAlign=TextAlign.Center)
            TextButton(onClick=onSkip,enabled=!account.busy) { Text("Skip",color=IntroMuted) }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(vertical=8.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)) {
            when(step) {
                0 -> {
                    IntroHero(Icons.Outlined.FactCheck,logo=true)
                    Text("Sequmio",fontSize=30.sp,fontWeight=FontWeight.Bold,color=Color.White)
                    IntroHeading("Welcome to Sequmio","Automate Android app testing, publish your app, and get real QA results from the community.")
                    IntroRow(Icons.Outlined.PlayArrow,"Run automated tests","Build one test plan for multiple apps.")
                    IntroRow(Icons.Outlined.CheckCircle,"Collect real QA results","Turn repeat testing into useful feedback.",IntroGreen)
                }
                1 -> {
                    IntroHero(Icons.Outlined.Person,google=true)
                    IntroHeading("Step 1 — Sign in with Google","Sign in to publish your app, restore your joined apps, and sync your testing progress across devices.")
                    IntroRow(Icons.Outlined.Cloud,"Restore your account data")
                    IntroRow(Icons.Outlined.Sync,"Sync progress across devices")
                    IntroRow(Icons.Outlined.People,"Join the testing community")
                    if(signedIn) IntroStatus("Signed in with Google",true)
                    else {
                        Text("You can explore and run local tests without signing in. Community features require an account.",
                            color=IntroMuted,fontSize=12.sp,textAlign=TextAlign.Center)
                        account.status?.takeIf { it.isNotBlank() }?.let {
                            Text(it,color=IntroMuted,fontSize=12.sp,textAlign=TextAlign.Center)
                        }
                    }
                }
                2 -> {
                    IntroHero(Icons.Outlined.AccessibilityNew)
                    IntroHeading("Step 2 — Enable Accessibility Service","Sequmio uses Accessibility to execute recorded UI actions, switch between apps, and run user-started test plans.")
                    IntroRow(Icons.Outlined.TouchApp,"Run recorded actions")
                    IntroRow(Icons.Outlined.Layers,"Interact with app UI")
                    IntroStatus("Accessibility disclosure accepted",consent)
                    IntroStatus("Sequmio Runner connected",ready)
                    Text("Review the full disclosure and enable the service in Android settings. You can decline or continue without automation.",
                        color=IntroMuted,fontSize=12.sp,textAlign=TextAlign.Center)
                    if(!notificationsGranted) TextButton(onClick=onNotifications) {
                        Text("Allow notifications (recommended)",color=IntroPurple)
                    } else IntroStatus("Notifications allowed",true)
                }
                3 -> {
                    IntroHero(Icons.Outlined.FactCheck)
                    IntroHeading("Step 3 — Enable QA Reports","Share useful test results with app developers. Required for community testing; local tests remain available without sharing.")
                    IntroRow(Icons.Outlined.CheckCircle,"PASS & FAIL results","Scenario and step outcomes")
                    IntroRow(Icons.Outlined.PhoneAndroid,"Device and app versions","Tester account ID, device model, Android and app build")
                    IntroRow(Icons.Outlined.Schedule,"Test duration","Scenario names, step timings and technical results")
                    IntroStatus("QA Reports enabled",reportsEnabled)
                    IntroRow(Icons.Outlined.Image,"Screenshot Evidence",
                        if (android.os.Build.VERSION.SDK_INT >= 34) "Optional. Automatically share failure screenshots with the app developer."
                        else "Available on Android 14 and later.", IntroGreen)
                    if (android.os.Build.VERSION.SDK_INT >= 34) {
                        IntroStatus("Screenshot Evidence enabled",evidenceEnabled)
                        if (reportsEnabled && !evidenceEnabled && signedIn) {
                            SeqGlassButton("Enable Screenshot Evidence", SeqColors.Primary,
                                onClick = onEnableReports, modifier = Modifier.fillMaxWidth(), enabled = !account.busy)
                        }
                    } else Text("Screenshot Evidence unavailable on this device.", color=IntroMuted,fontSize=12.sp)
                    Text("QA metadata is sent via Firebase. Screenshots are sent automatically only with your separate agreement. You can disable either feature in Settings.",
                        color=IntroMuted,fontSize=12.sp,textAlign=TextAlign.Center)
                }
                4 -> {
                    IntroHeading("How Sequmio works","A simple workflow to automate testing and collect QA results.")
                    IntroRow(Icons.Outlined.PhoneAndroid,"Add your app","Enter your app details and closed testing links.",Color(0xFF367BE4))
                    IntroRow(Icons.Outlined.RadioButtonChecked,"Create test cases","Record actions, add a verification, validate and run your scenario.")
                    IntroRow(Icons.Outlined.PlayArrow,"Run test plans","Join community apps, install them, and run their scenarios automatically.",Color(0xFF26975D))
                    Text("Publish your app to App List so other testers can run your scenarios. Community testing requires QA report sharing; local tests do not.",
                        color=IntroMuted,fontSize=13.sp,textAlign=TextAlign.Center)
                }
                5 -> {
                    IntroHeading("What would you like to do first?","Choose an action to get started.")
                    IntroRow(Icons.Outlined.Add,"Publish My App","Add your application and create a test case.",selected=choice=="publish",onClick={onChoice("publish")})
                    IntroRow(Icons.Outlined.GridView,"Explore App List","Discover community apps and add them to your test plan.",color=Color(0xFF69738D),selected=choice=="explore",onClick={onChoice("explore")})
                    IntroRow(Icons.Outlined.VerifiedUser,"Set Up Permissions","Review and configure permissions.",color=Color(0xFF69738D),selected=choice=="permissions",onClick={onChoice("permissions")})
                    TextButton(onClick={onChoice("runner")}) { Text("Start with Runner",color=if(choice=="runner") Color.White else IntroMuted) }
                }
                6 -> {
                    IntroHero(Icons.Outlined.CheckCircle,IntroGreen)
                    IntroHeading(if(signedIn && ready && reportsEnabled) "You’re all set!" else "You’re ready to explore",
                        "Publish your app, create test cases, and run tests with the Sequmio community.")
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF302450)).padding(15.dp)) {
                        IntroStatus("Signed in with Google",signedIn)
                        IntroStatus("Accessibility enabled",ready)
                        IntroStatus("QA Reports enabled",reportsEnabled)
                        if (android.os.Build.VERSION.SDK_INT >= 34)
                            IntroStatus("Screenshot Evidence (optional)",evidenceEnabled)
                        IntroStatus("Learned how it works",true)
                    }
                    if(!signedIn || !ready || !reportsEnabled) Text("You can complete the remaining setup in Settings at any time.",color=IntroMuted,fontSize=13.sp,textAlign=TextAlign.Center)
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
            0 -> SeqPrimaryButton("Get Started", {onStep(1)},Modifier.fillMaxWidth(),icon=Icons.Outlined.ArrowForward)
            1 -> if(signedIn) SeqPrimaryButton("Continue",{onStep(2)},Modifier.fillMaxWidth())
                else {
                    Button(onClick={
                        val activity=context as? Activity
                        if(activity!=null) { loginRequested=true;scope.launch {account.signIn(activity)} }
                    },enabled=!account.busy && account.configured,modifier=Modifier.fillMaxWidth().heightIn(min=54.dp),
                        colors=ButtonDefaults.buttonColors(containerColor=Color.White,contentColor=Color(0xFF202124)),
                        shape=RoundedCornerShape(14.dp)) {
                        Image(painterResource(R.drawable.google_sign_in_mark),null,Modifier.size(23.dp))
                        Spacer(Modifier.width(12.dp));Text(if(account.busy) "Signing in..." else "Sign in with Google",fontWeight=FontWeight.SemiBold)
                    }
                    if(!account.configured) Text("Google sign-in is unavailable in this build.",color=IntroMuted,fontSize=12.sp)
                    TextButton(onClick={loginRequested=false;onStep(2)},enabled=!account.busy,modifier=Modifier.align(Alignment.CenterHorizontally)) {
                        Text("Continue without signing in",color=IntroMuted)
                    }
                }
            2 -> {
                SeqPrimaryButton(if(ready) "Continue" else "Review & Enable Accessibility",
                    {if(ready) onStep(3) else onPermissions()},Modifier.fillMaxWidth())
                if(!ready) TextButton(onClick={onStep(3)},modifier=Modifier.align(Alignment.CenterHorizontally)) {
                    Text("Set up later",color=IntroMuted)
                }
            }
            3 -> {
                SeqPrimaryButton(if(reportsEnabled) "Continue" else "Review & enable sharing",
                    { if(reportsEnabled) onStep(4) else onEnableReports() },Modifier.fillMaxWidth(),
                    enabled=signedIn && !account.busy)
                if(!reportsEnabled) TextButton(onClick={onStep(4)},modifier=Modifier.align(Alignment.CenterHorizontally)) {
                    Text("Continue with local testing only",color=IntroMuted)
                }
                if(!signedIn) TextButton(onClick={onStep(1)},modifier=Modifier.align(Alignment.CenterHorizontally)) {
                    Text("Sign in to enable reports",color=IntroPurple)
                }
            }
            4 -> SeqPrimaryButton("Continue",{onChoice("publish");onStep(5)},Modifier.fillMaxWidth())
            5 -> SeqPrimaryButton("Continue",{onStep(6)},Modifier.fillMaxWidth())
            6 -> SeqPrimaryButton("Go to Sequmio",onFinish,Modifier.fillMaxWidth(),icon=Icons.Outlined.ArrowForward)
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
                    Text("Getting Started",fontWeight=FontWeight.SemiBold,fontSize=14.sp)
                    Text("$count / ${state.checks.size} completed",fontSize=11.sp,color=SeqColors.Muted)
                }
                IconButton(onClick={expanded=!expanded}) {
                    Icon(if(expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        if(expanded) "Collapse checklist" else "Expand checklist")
                }
                IconButton(onClick=onDismiss) {Icon(Icons.Outlined.Close,"Hide getting started")}
            }
            LinearProgressIndicator(progress={count/state.checks.size.toFloat()},modifier=Modifier.fillMaxWidth(),color=IntroPurple)
            if(expanded) {
                Spacer(Modifier.height(5.dp))
                setupLabels.forEachIndexed { index,label ->
                    Row(Modifier.fillMaxWidth().clickable {onSelect(index)}.heightIn(min=43.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        Icon(if(state.checks[index]) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                            if(state.checks[index]) "Complete" else "Not complete",tint=if(state.checks[index]) IntroGreen else IntroMuted)
                        Text(label,modifier=Modifier.weight(1f),fontSize=12.sp)
                        Icon(Icons.Outlined.ChevronRight,null,tint=IntroMuted)
                    }
                }
            }
        }
    }
}
