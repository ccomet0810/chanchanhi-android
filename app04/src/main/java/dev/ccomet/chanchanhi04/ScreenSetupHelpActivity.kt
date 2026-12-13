package dev.ccomet.chanchanhi04

import android.app.Activity
import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.util.Rational
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import dev.ccomet.chanchanhi04.platform.AppRuntime
import dev.ccomet.chanchanhi04.setup.*
import dev.ccomet.chanchanhi04.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import java.util.UUID

object ScreenSetupHelp {
    private const val PermissionSettings="android.settings.PICTURE_IN_PICTURE_SETTINGS"
    private val mutableActive=MutableStateFlow(false)
    private val movingLesson=MutableStateFlow(false)
    internal val positioningLesson=movingLesson.asStateFlow()
    private val mutablePractice=MutableStateFlow(PipPracticeProgress.UNAVAILABLE)
    private var activeOwner:Any?=null
    private var helper=WeakReference<ScreenSetupHelpActivity>(null)
    private var previewGeneration=0
    val active=mutableActive.asStateFlow()
    internal val practice=mutablePractice.asStateFlow()
    internal fun activityActive(owner:Any,activity:ScreenSetupHelpActivity){activeOwner=owner;helper=WeakReference(activity);mutableActive.value=true;movingLesson.value=false}
    internal fun activityDestroyed(owner:Any){if(activeOwner===owner){activeOwner=null;helper.clear();mutableActive.value=false;movingLesson.value=false;mutablePractice.value=PipPracticeProgress.UNAVAILABLE}}
    internal fun positioning(owner:Any,waiting:Boolean){
        if(activeOwner===owner)movingLesson.value=waiting
    }
    internal fun continueLesson(host:Activity,withoutWindow:Boolean=false){
        if(movingLesson.value && host.hasWindowFocus())helper.get()?.continueLesson(host,withoutWindow)
    }
    internal fun updatePractice(owner:Any,progress:PipPracticeProgress){
        if(activeOwner===owner)mutablePractice.value=progress
    }
    fun dismissPreview(){previewGeneration++;helper.get()?.dismissPreview()}
    /** Explicit in-app navigation leaves the lesson, including a guide already used in Settings. */
    fun close(){previewGeneration++;helper.get()?.finish()}
    internal fun previewIsCurrent(generation:Int)=generation==previewGeneration
    fun supported(context:Context)=context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    fun allowed(context:Context):Boolean {
        if(!supported(context))return false
        return runCatching {
            val ops=context.getSystemService(AppOpsManager::class.java)
            @Suppress("DEPRECATION") val mode=if(Build.VERSION.SDK_INT>=29)
                ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_PICTURE_IN_PICTURE,context.applicationInfo.uid,context.packageName)
            else ops.checkOpNoThrow(AppOpsManager.OPSTR_PICTURE_IN_PICTURE,context.applicationInfo.uid,context.packageName)
            mode==AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)
    }
    /** Explicit main-page action: permission first, then PiP and the real Settings page. */
    fun open(context:Context)=launch(context,startSettings=true)
    /** Experiment help is optional. Never insert a PiP permission request or practice task. */
    fun openExperimentSettings(context:Context,elapsedMs:Long=0L):Boolean {
        close()
        if(allowed(context)){
            val intent=Intent(context,ScreenSetupHelpActivity::class.java)
                .putExtra(ScreenSetupHelpActivity.StartSettings,true)
                .putExtra(ScreenSetupHelpActivity.ExperimentOffset,elapsedMs)
                .putExtra(ScreenSetupHelpActivity.PreviewGeneration,previewGeneration)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try{
                context.startActivity(intent)
                return true
            }catch(_:android.content.ActivityNotFoundException){
                // Fall through to the system page without a small window.
            }catch(_:SecurityException){
                // Some work profiles disallow the helper.
            }
        }
        return openSilentSettings(context)
    }
    internal fun openSilentSettings(context:Context):Boolean {
        return when(SetupPermissions.openDestination(context,SetupRequirement.SCREEN)){
            SettingsDestination.REQUESTED->true
            SettingsDestination.SETTINGS_HOME->{
                Toast.makeText(context,"설정에서 ‘접근성’을 찾아주세요.",Toast.LENGTH_LONG).show()
                true
            }
            SettingsDestination.UNAVAILABLE->false
        }
    }
    /** The small window opens over the in-app exercise before Settings. */
    fun openFirstUsePractice(context:Context):Boolean {
        if(!allowed(context))return false
        previewGeneration++
        val intent=Intent(context,ScreenSetupHelpActivity::class.java)
            .putExtra(ScreenSetupHelpActivity.FirstUse,true)
            .putExtra(ScreenSetupHelpActivity.PreviewGeneration,previewGeneration)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            mutablePractice.value=PipPracticeProgress.PREPARING
            true
        } catch(_:android.content.ActivityNotFoundException){false}
        catch(_:SecurityException){false}
    }
    fun continueFirstUsePractice(context:Context):Boolean {
        val guide=helper.get()
        val cue=guide?.firstUseSettingsCue()
        if(cue==null)close()
        val opened=openFirstUseSettings(context,cue)
        if(opened)guide?.prepareGuideForSettings()
        return opened
    }
    internal fun openFirstUseSettings(context:Context, pinnedCue:String?=null):Boolean {
        val destination=SetupPermissions.openDestination(context,SetupRequirement.SCREEN)
        val cue=when(destination){
            SettingsDestination.REQUESTED->pinnedCue ?: FirstUsePipStep.initial.speech(context)
            SettingsDestination.SETTINGS_HOME->"설정의 검색창에서 접근성을 찾아주세요."
            SettingsDestination.UNAVAILABLE->return false
        }
        if(!context.getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled)AppRuntime.say(cue)
        return true
    }
    fun dismissFirstUseOnReturn(host:Activity?=null){helper.get()?.dismissFirstUseOnReturn(host)}
    /** The second page can show the checklist before the user starts Settings. */
    fun showChecklist(context:Context){previewGeneration++;launch(context,startSettings=false)}
    private fun launch(context:Context,startSettings:Boolean){
        if(supported(context)&&!allowed(context)){
            val intent=permissionIntent(context)
            if(intent==null){Toast.makeText(context,"작은 창 설정을 열지 못했어요. 다시 시도해주세요.",Toast.LENGTH_LONG).show();return}
            if(context !is Activity)intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try{context.startActivity(intent)}catch(_:android.content.ActivityNotFoundException){Toast.makeText(context,"작은 창 설정을 열지 못했어요.",Toast.LENGTH_LONG).show()}
            catch(_:SecurityException){Toast.makeText(context,"작은 창 설정을 열지 못했어요.",Toast.LENGTH_LONG).show()}
            return
        }
        helper.get()?.let{current->
            if(if(startSettings)current.startSettingsFromUser()else current.requestAttention())return
        }
        // Keep the helper out of Main's task. A failed launch-into-PiP can otherwise
        // leave it above onboarding, with a sticky launch flag that defeats recovery.
        val intent=Intent(context,ScreenSetupHelpActivity::class.java)
            .putExtra(ScreenSetupHelpActivity.StartSettings,startSettings)
            .putExtra(ScreenSetupHelpActivity.PreviewGeneration,previewGeneration)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
    internal fun params(aspect:Rational=Rational(SetupCueStyle.PipAspectWidth,SetupCueStyle.PipAspectHeight),
        actions:List<RemoteAction> = emptyList()
    )=PictureInPictureParams.Builder().setAspectRatio(aspect).setActions(actions).apply{
        if(Build.VERSION.SDK_INT>=31){setAutoEnterEnabled(false);setSeamlessResizeEnabled(false)}
        if(Build.VERSION.SDK_INT>=33)setTitle("찬찬히 설정 순서")
    }.build()
    fun permissionIntent(context:Context):Intent? {
        val flags=PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY
        for(intent in listOf(Intent(PermissionSettings,Uri.parse("package:${context.packageName}")),Intent(PermissionSettings))) {
            val info=context.packageManager.resolveActivity(intent,flags)?.activityInfo?:continue
            if(!info.exported)continue
            if(info.permission!=null&&ContextCompat.checkSelfPermission(context,info.permission)!=PackageManager.PERMISSION_GRANTED)continue
            return intent.setComponent(ComponentName(info.packageName,info.name))
        }
        return null
    }
}

/** The guide observes its own connection and advances intermediate steps on user confirmation. */
class ScreenSetupHelpActivity:ComponentActivity() {
    internal companion object {
        const val StartSettings="start-screen-settings"
        const val PreviewGeneration="screen-preview-generation"
        const val FirstUse="first-use-cue"
        const val ExperimentOffset="experiment-lesson-ms"
        private val FirstUseAspect=Rational(7, 3)
        // Portrait phone, including the simulated side key. No separate controls in PiP.
        private val LessonAspect=Rational(10, 19)
    }
    private lateinit var session:VisualSetupSession
    private lateinit var permissionGate:PipSetupGate
    private val owner=Any()
    private var firstUse by mutableStateOf(false)
    private var lessonStart by mutableStateOf<Long?>(null)
    private var lessonPosition=0L
    private var movingLesson by mutableStateOf(false)
    private val experiment get()=lessonStart!=null
    private var firstUseStep by mutableStateOf(FirstUsePipStep.initial)
    private var practiceProgress by mutableStateOf(PipPracticeProgress.PREPARING)
    private var practiceTracker:PipPracticeTracker?=null
    private var guidanceStarted by mutableStateOf(false)
    private val pipAction: String by lazy { "${packageName}.pip-setup.${UUID.randomUUID()}" }
    private var actionGeneration = 0
    private var pipActionsRegistered = false
    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!firstUse || !pip || !alive || !session.settingsOpened || !interactive()) return
            if (intent.action != pipAction || intent.getIntExtra("generation", -1) != actionGeneration) return
            val change = intent.getIntExtra("change", 0)
            if (change != 1 && change != -1) return
            firstUseStep = firstUseStep.move(change) ?: return
            actionGeneration++
            setPictureInPictureParams(firstUseParams())
            if (!getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled) {
                AppRuntime.say(firstUseStep.speech(this@ScreenSetupHelpActivity))
            }
        }
    }
    private var pip by mutableStateOf(false)
    private var notice by mutableStateOf("")
    private var startRequested=false
    private var opening=false
    private var enterAnimationComplete=false
    private var needsPermission=false
    private var permissionEpoch:Int?=null
    private var entryTicket:Int?=null
    private val alive get()=!isFinishing&&!isDestroyed
    private val permissionResult=registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val ticket=permissionEpoch;permissionEpoch=null
        if(!alive||ticket!=session.generation){if(alive&&entryTicket==null)opening=false;return@registerForActivityResult}
        opening=false;refreshPermission()
        // Return to Main's follow-along page, never jump from permission into Settings.
        finish()
    }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState);enableEdgeToEdge();AppRuntime.initialize(this)
        session=VisualSetupSession(1,0,savedInstanceState?.getBoolean("settings-opened")?:false,savedInstanceState?.getInt("generation")?:0)
        guidanceStarted=session.settingsOpened
        permissionGate=PipSetupGate(savedInstanceState?.getBoolean("pip-requested")?:false)
        firstUse=intent.getBooleanExtra(FirstUse,false)
        if(intent.hasExtra(ExperimentOffset)){
            lessonPosition=savedInstanceState?.getLong(ExperimentOffset)?:intent.getLongExtra(ExperimentOffset,0L)
            lessonStart=lessonPosition
        }
        firstUseStep=FirstUsePipStep.entries.firstOrNull{it.name==savedInstanceState?.getString("first-use-step")}
            ?:FirstUsePipStep.initial
        permissionEpoch=if(savedInstanceState?.containsKey("permission-epoch")==true)savedInstanceState.getInt("permission-epoch")else null
        startRequested=savedInstanceState?.getBoolean("start-requested")?:intent.getBooleanExtra(StartSettings,false)
        opening=permissionEpoch!=null;pip=isInPictureInPictureMode;refreshPermission()
        // The lesson may have been left while Android was still creating this activity.
        if(savedInstanceState==null&&(!startRequested||experiment)&&!ScreenSetupHelp.previewIsCurrent(intent.getIntExtra(PreviewGeneration,-1))){finish();return}
        ScreenSetupHelp.activityActive(owner,this)
        if(firstUse)registerPipActions()
        setContent {ChanchanhiTheme {Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){Content()}}}
        lifecycleScope.launch {
            while(isActive&&alive){
                if(!interactive()){finish();return@launch}
                if(completeIfReady())return@launch
                if(firstUse&&pip&&!session.settingsOpened)observePractice()
                delay(350)
            }
        }
        lifecycleScope.launch {AppRuntime.screenConnected.collect{if(alive)completeIfReady()}}
    }
    private fun completeIfReady():Boolean {
        val granted=SetupPermissions.read(this).screen
        val connected=AppRuntime.screenConnected.value&&AppRuntime.service!=null
        if(session.observe(granted,connected)||granted&&connected){finish();return true}
        return false
    }
    override fun onStart(){
        super.onStart()
        // While a request is pending, only the mode-change callback confirms entry.
        if(entryTicket==null)pip=isInPictureInPictureMode
        if(pip&&firstUse)setPictureInPictureParams(firstUseParams())
        if(pip&&startRequested)beginSettings()
    }
    override fun onResume(){
        super.onResume();refreshPermission();queueEntry()
        if((firstUse||experiment)&&!session.settingsOpened)lifecycleScope.launch {
            // Some window managers never finish the enter animation or pin the helper.
            delay(3000)
            if(alive&&(firstUse||experiment)&&!session.settingsOpened&&!pip&&lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))finishWithDirectSettings()
        }
    }
    override fun onEnterAnimationComplete(){
        super.onEnterAnimationComplete();enterAnimationComplete=true;queueEntry()
    }
    override fun onNewIntent(intent:Intent){
        super.onNewIntent(intent);setIntent(intent)
        firstUse=intent.getBooleanExtra(FirstUse,false)
        lessonPosition=intent.getLongExtra(ExperimentOffset,0L)
        lessonStart=lessonPosition.takeIf{intent.hasExtra(ExperimentOffset)}
        if(firstUse){
            registerPipActions()
            firstUseStep=FirstUsePipStep.initial
            actionGeneration++
            if(pip)setPictureInPictureParams(firstUseParams())
        }
        if(intent.getBooleanExtra(StartSettings,false))startSettingsFromUser()else requestAttention()
    }
    private fun queueEntry(){
        if(!alive||opening||pip||!enterAnimationComplete)return
        if(session.completed){finish();return}
        val generation=session.generation
        window.decorView.doOnPreDraw {
            // Draw content before PiP snapshots this task, with no lifecycle or late-frame race.
            window.decorView.postOnAnimation {
                if(alive&&session.generation==generation&&!opening&&!pip&&
                    lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))continueSetup()
            }
        }
        window.decorView.postInvalidateOnAnimation()
    }
    private fun refreshPermission(){needsPermission=ScreenSetupHelp.supported(this)&&!ScreenSetupHelp.allowed(this)}
    private fun windowBounds()=if(Build.VERSION.SDK_INT>=30) windowManager.currentWindowMetrics.bounds else {
        val view=window.decorView
        val position=IntArray(2).also(view::getLocationOnScreen)
        Rect(position[0],position[1],position[0]+view.width,position[1]+view.height)
    }
    private fun observePractice(){
        val bounds=windowBounds()
        if(bounds.height()<=0||bounds.width()<bounds.height()*1.7f)return
        val tracker=practiceTracker?:PipPracticeTracker(resources.displayMetrics.density).also{practiceTracker=it}
        val progress=tracker.observe(bounds,Build.VERSION.SDK_INT>=31)
        if(practiceProgress==progress)return
        practiceProgress=progress
        ScreenSetupHelp.updatePractice(owner,progress)
        if(!getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled){
            val speech=when(progress){
                PipPracticeProgress.MOVE->"버튼이 가려지면 작은 창을 끌어 옮기세요. 지금 한번 옮겨보세요."
                PipPracticeProgress.RESIZE->"이제 작은 창을 빠르게 두 번 눌러서 크기를 바꿔보세요."
                PipPracticeProgress.COMPLETE->"연습을 마쳤어요. 접근성 설정 열기 버튼을 누르세요."
                else->return
            }
            AppRuntime.say(speech)
        }
    }
    private fun interactive()=!getSystemService(KeyguardManager::class.java).isKeyguardLocked&&getSystemService(PowerManager::class.java).isInteractive
    private fun continueSetup(){
        if(!alive||opening||pip||!enterAnimationComplete||!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))return
        refreshPermission();notice="";permissionGate.retry()
        if(firstUse||experiment){
            if(!ScreenSetupHelp.allowed(this)){finishWithDirectSettings();return}
        }else when(permissionGate.next(ScreenSetupHelp.supported(this),!needsPermission)){
            PipSetupAction.REQUEST_PERMISSION->{requestPermission();return}
            PipSetupAction.WAIT_PERMISSION->return
            PipSetupAction.UNSUPPORTED->{notice="이 기기는 작은 안내창을 지원하지 않아요.";return}
            PipSetupAction.ENTER_PIP->Unit
        }
        val ticket=session.requestEntry()?:return
        opening=true;entryTicket=ticket
        val params = when{
            experiment->ScreenSetupHelp.params(LessonAspect)
            firstUse->ScreenSetupHelp.params(FirstUseAspect)
            else->ScreenSetupHelp.params()
        }
        if(!runCatching{enterPictureInPictureMode(params)}.getOrDefault(false)){
            session.cancelEntry();entryTicket=null;opening=false
            if(firstUse||experiment)finishWithDirectSettings()else notice="작은 창을 열지 못했어요. 작은 창 허용 상태를 확인해주세요."
        }else{
            // Acceptance is asynchronous and does not prove that Android pinned the window.
            lifecycleScope.launch {
                delay(3000)
                if(alive&&entryTicket==ticket&&!pip){
                    session.cancelEntry();entryTicket=null;opening=false
                    if(firstUse||experiment)finishWithDirectSettings()else notice="작은 창을 열지 못했어요. 다시 시도해주세요."
                }
            }
        }
    }
    private fun requestPermission(){
        if(permissionEpoch!=null)return
        val intent=ScreenSetupHelp.permissionIntent(this)
        if(intent==null){notice="작은 창 설정을 열지 못했어요. 다시 시도해주세요.";return}
        permissionEpoch=session.generation;opening=true
        runCatching{permissionResult.launch(intent)}.onFailure{permissionEpoch=null;opening=false;notice="작은 창 설정을 열지 못했어요."}
    }
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode:Boolean,newConfig:Configuration){
        super.onPictureInPictureModeChanged(isInPictureInPictureMode,newConfig);pip=isInPictureInPictureMode
        if(!alive||!::session.isInitialized)return
        if(pip){
            entryTicket?.let{if(session.consumeEntry(it)){entryTicket=null;opening=false}}
            if(firstUse) lifecycleScope.launch {
                // Publish the controls to the pinned task once the system has attached its menu.
                delay(350)
                if(alive&&pip&&firstUse)setPictureInPictureParams(firstUseParams())
            }
            if(startRequested&&lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))beginSettings()
        }else{
            session.cancelEntry();entryTicket=null;opening=false
            if(firstUse||experiment){
                if(startRequested&&!session.settingsOpened&&interactive()&&lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))finishWithDirectSettings()
                else finish()
                return
            }
            if(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))queueEntry()
        }
    }
    internal fun startSettingsFromUser():Boolean {
        if(!alive)return false
        if(session.completed){finish();return false}
        startRequested=true
        if(pip)beginSettings()else queueEntry()
        return true
    }
    private fun beginSettings(){
        if(!alive||!interactive())return
        startRequested=false
        if(experiment){
            // Android owns PiP placement. Before accessibility is granted the app cannot
            // observe the permission dialog. Keep its lower action row clear from the outset.
            if(!session.settingsOpened){
                movingLesson=true
                ScreenSetupHelp.positioning(owner,true)
            }
            return
        }
        if(firstUse){
            if(ScreenSetupHelp.openFirstUseSettings(this,firstUseSettingsCue()))prepareGuideForSettings()
            else notice="설정 앱을 열고 검색창에서 접근성을 찾아주세요."
            return
        }
        val wasOpened=session.settingsOpened
        val reconnect=SetupPermissions.read(this).screen&&AppRuntime.service==null
        session.beginSettings();AppRuntime.acceptScreenConsent()
        if(wasOpened&&AppRuntime.setup.state.value.phase==SetupPhase.RUNNING){
            if(!SetupPermissions.open(this,SetupRequirement.SCREEN))notice="설정을 열지 못했어요. 다시 시도해주세요."
        }else{
            AppRuntime.beginSetup(screenOnly=true)
            // Only this explicit user retry may reopen Settings after a binding timeout.
            if(reconnect&&!SetupPermissions.open(this,SetupRequirement.SCREEN))notice="설정을 열지 못했어요. 다시 시도해주세요."
        }
    }
    internal fun settingsStarted()=session.settingsOpened
    internal fun continueLesson(host:Activity,withoutWindow:Boolean){
        if(!movingLesson||!alive||!pip||!experiment||!interactive()||session.settingsOpened)return
        val bounds=windowBounds()
        val displayHeight=if(Build.VERSION.SDK_INT>=30)windowManager.maximumWindowMetrics.bounds.height()
            else host.window.decorView.height
        if(!withoutWindow && !LessonWindow.clearOfActions(bounds.top,bounds.bottom,displayHeight))return
        movingLesson=false
        ScreenSetupHelp.positioning(owner,false)
        session.beginSettings()
        if(withoutWindow)finish()
        if(!ScreenSetupHelp.openSilentSettings(host)){
            Toast.makeText(host,"설정에서 ‘접근성’을 찾아 주세요.",Toast.LENGTH_LONG).show()
            finish()
        }
    }
    private fun finishWithDirectSettings(){
        if(!alive||!interactive()||!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))return
        if(startRequested){
            startRequested=false
            session.beginSettings()
            val opened=if(experiment)ScreenSetupHelp.openSilentSettings(this)else ScreenSetupHelp.openFirstUseSettings(this)
            if(!opened)Toast.makeText(this,"설정 앱을 열고 검색창에서 접근성을 찾아주세요.",Toast.LENGTH_LONG).show()
        }
        finish()
    }
    internal fun dismissFirstUseOnReturn(host:Activity?){
        if(!session.settingsOpened)return
        if(firstUse){finish();return}
        if(experiment)lifecycleScope.launch {
            // Main can briefly regain focus between PiP pinning and Settings taking focus.
            delay(500)
            if(alive&&experiment&&(host==null||host.hasWindowFocus()))finish()
        }
    }
    internal fun firstUseSettingsCue():String? = if(firstUse&&pip&&alive)
        firstUseStep.speech(this)+" 다 했으면 작은 창을 누르고, 오른쪽 화살표를 눌러주세요." else null
    internal fun prepareGuideForSettings(){
        if(firstUse&&pip&&alive){
            session.beginSettings()
            guidanceStarted=true
            setPictureInPictureParams(firstUseParams())
        }
    }
    internal fun requestAttention():Boolean {
        if(!alive)return false
        if(session.completed){finish();return false}
        if(!pip&&!opening&&ScreenSetupHelp.allowed(this))queueEntry()
        return true
    }
    internal fun dismissPreview(){if(alive&&!session.settingsOpened&&!startRequested)finish()}
    private fun registerPipActions() {
        if (pipActionsRegistered) return
        ContextCompat.registerReceiver(this, pipActionReceiver, IntentFilter(pipAction), ContextCompat.RECEIVER_NOT_EXPORTED)
        pipActionsRegistered = true
    }

    private fun firstUseParams(): PictureInPictureParams {
        val actions = buildList {
            if(session.settingsOpened){
                if (firstUseStep.move(-1) != null) add(pipControl(-1, R.drawable.ms_arrow_back, "이전 안내"))
                if (firstUseStep.move(1) != null) add(pipControl(1, R.drawable.ms_arrow_forward, "다음 안내"))
            }
        }
        return ScreenSetupHelp.params(FirstUseAspect, actions)
    }

    private fun pipControl(change: Int, icon: Int, label: String): RemoteAction {
        val intent = Intent(pipAction).setPackage(packageName)
            .putExtra("generation", actionGeneration).putExtra("change", change)
        val pending = PendingIntent.getBroadcast(this, (actionGeneration * 2) + if (change == 1) 1 else 0,
            intent, PendingIntent.FLAG_IMMUTABLE)
        return RemoteAction(Icon.createWithResource(this, icon), label, label, pending)
    }

    override fun onSaveInstanceState(outState:Bundle){
        outState.putBoolean("settings-opened",session.settingsOpened);outState.putInt("generation",session.generation)
        outState.putBoolean("pip-requested",permissionGate.requested);outState.putBoolean("start-requested",startRequested||movingLesson)
        outState.putString("first-use-step",firstUseStep.name)
        if(experiment)outState.putLong(ExperimentOffset,lessonPosition)
        permissionEpoch?.let{outState.putInt("permission-epoch",it)}
        super.onSaveInstanceState(outState)
    }
    override fun onDestroy(){
        session.cancelEntry();entryTicket=null;super.onDestroy()
        if(pipActionsRegistered)unregisterReceiver(pipActionReceiver)
        if(!isChangingConfigurations)ScreenSetupHelp.activityDestroyed(owner)
    }
    @Composable private fun Content(){
        BackHandler{finish()}
        LaunchedEffect(notice){if(notice.isNotBlank()){Toast.makeText(this@ScreenSetupHelpActivity,notice,Toast.LENGTH_LONG).show();finish()}}
        if(experiment&&movingLesson)MoveLessonCue()
        else if(experiment)ExperimentPipLesson(pip&&session.settingsOpened,checkNotNull(lessonStart)){lessonPosition=it}
        else if(firstUse)FirstUsePipCue(firstUseStep,pip,practiceProgress.takeUnless{guidanceStarted})
        else PipChecklistFrame(Modifier.fillMaxSize()){
            PipSetupChecklist(SetupPermissions.opensServiceDetails(this@ScreenSetupHelpActivity),Modifier.fillMaxSize())
        }
    }
}
