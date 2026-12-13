package dev.ccomet.chanchanhi04.platform

import android.os.SystemClock
import android.content.Context
import android.content.Intent
import android.app.Application
import android.app.Activity
import java.lang.ref.WeakReference
import android.speech.tts.TextToSpeech
import com.example.aplassistmvp0.guide.V04Model
import dev.ccomet.chanchanhi04.agent.*
import dev.ccomet.chanchanhi04.voice.VoiceTarget
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import dev.ccomet.chanchanhi04.setup.SetupRequirement
import dev.ccomet.chanchanhi04.setup.AssistantPicker
import dev.ccomet.chanchanhi04.setup.waitingForAssistantChoice
import dev.ccomet.chanchanhi04.setup.ScreenSetupNotification
import dev.ccomet.chanchanhi04.setup.SetupPermissions
import dev.ccomet.chanchanhi04.setup.SettingsDestination
import dev.ccomet.chanchanhi04.setup.AppEntryPolicy
import dev.ccomet.chanchanhi04.setup.CapabilityGuideContext
import dev.ccomet.chanchanhi04.setup.CapabilityTaskContext
import dev.ccomet.chanchanhi04.setup.SetupCoordinator
import dev.ccomet.chanchanhi04.setup.SetupPort
import dev.ccomet.chanchanhi04.setup.SetupPhase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import dev.ccomet.chanchanhi04.BuildConfig
import dev.ccomet.chanchanhi04.research.NamedParticipant
import dev.ccomet.chanchanhi04.research.TaskExperiment
import dev.ccomet.chanchanhi04.research.ResearchConnection

object AppRuntime {
    private lateinit var context: Application
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var loop: AgentLoop; private set
    lateinit var log: SessionLog; private set
    lateinit var study: dev.ccomet.chanchanhi04.study.StudyRepository; private set
    internal lateinit var model: V04Model; private set
    @Volatile var service: ScreenService? = null
        private set
    private val mutableScreenConnected=MutableStateFlow(false)
    val screenConnected=mutableScreenConnected.asStateFlow()
    // Changes on each real binding, even if enabled and revoked while the UI is stopped.
    private val mutableScreenConnectionCycle=MutableStateFlow(java.util.UUID.randomUUID().toString())
    val screenConnectionCycle=mutableScreenConnectionCycle.asStateFlow()
    private var tts: TextToSpeech? = null
    private var voiceReady = false
    private var queuedSpeech: String? = null
    private var lastSpeech: String? = null
    private lateinit var device: DevicePort
    private var hostVisible=false
    private var visibleHost:WeakReference<Activity>?=null
    private var guidanceSuppressed=false
    private val voiceOwners=mutableSetOf<Any>()
    var setupRequirement:SetupRequirement?=null;private set
    lateinit var setup:SetupCoordinator;private set
    private var capabilityContext:CapabilityGuideContext?=null
    private var capabilityProtectedWait=false
    private var capabilityMonitor:kotlinx.coroutines.Job?=null
    private var galleryHomeJob:kotlinx.coroutines.Job?=null
    val initialized get() = ::context.isInitialized
    val preferences get() = context.getSharedPreferences("v04",Context.MODE_PRIVATE)
    private val mutableParticipant=MutableStateFlow<NamedParticipant?>(null)
    val participant=mutableParticipant.asStateFlow()
    internal lateinit var experiment:TaskExperiment
        private set
    suspend fun joinParticipant(name:String,compact:Boolean){
        val result=kotlinx.coroutines.withContext(Dispatchers.IO){ResearchConnection(context).joinParticipant(name)}
        check(experiment.enroll(result.id,compact))
        acceptLocalReading(result.id)
        preferences.edit().remove("last_goal").apply()
        mutableParticipant.value=result
    }
    fun leaveParticipant(){
        preferences.edit().remove(LOCAL_READING).apply()
        experiment.withdraw()
        ResearchConnection(context).leaveParticipant()
        experiment.bind(null)
        loop.stop()
        preferences.edit().remove("last_goal").apply()
        mutableParticipant.value=null
    }
    val researchMode get()=AppEntryPolicy.researchMode(dev.ccomet.chanchanhi04.research.ResearchConnection(context).enrolled,study.state.value)
    val showStudy get()=AppEntryPolicy.showStudy(dev.ccomet.chanchanhi04.research.ResearchConnection(context).enrolled,study.state.value)
    val screenConsentAccepted get()=preferences.getBoolean("screen-disclosure-accepted",false)
    private const val LOCAL_READING = "local-screen-reading-v1"
    // Earlier versions disclosed only a manually requested screenshot.
    internal fun acceptLocalReading(participantId:String? = null) {
        preferences.edit().putString(LOCAL_READING, participantId ?: "personal").apply()
    }
    private val localReadingAccepted: Boolean get() {
        val owner = if(BuildConfig.NAMED_PARTICIPANTS) participant.value?.id ?: return false else "personal"
        return screenConsentAccepted && preferences.getString(LOCAL_READING,null) == owner
    }
    private val mutableConnectionError = MutableStateFlow<String?>(null)
    val connectionError = mutableConnectionError.asStateFlow()
    private const val CONNECTION_FRESH_MS = 60_000L
    private var lastHealthyAt: Long? = null
    private var connectionJob:kotlinx.coroutines.Job?=null
    fun acceptScreenConsent(){preferences.edit().putBoolean("screen-disclosure-accepted",true).apply();connectAutomatically()}
    private var studyConnectionJob:kotlinx.coroutines.Job?=null
    fun prepareStudyConnection(){
        if (BuildConfig.NAMED_PARTICIPANTS || !BuildConfig.RESEARCH_BUILD || studyConnectionJob?.isActive == true) return
        studyConnectionJob=scope.launch{dev.ccomet.chanchanhi04.research.AutomaticStudyConnection.ensure(context)}
    }
    fun connectionSettingsChanged() {
        connectionJob?.cancel()
        lastHealthyAt = null
        mutableConnectionError.value = null
    }

    fun connectAutomatically(force: Boolean = false) {
        if (connectionJob?.isActive == true) return
        if (!force && lastHealthyAt?.let { SystemClock.elapsedRealtime() - it < CONNECTION_FRESH_MS } == true) return
        connectionJob = scope.launch {
            try {
                model.check()
                lastHealthyAt = SystemClock.elapsedRealtime()
                mutableConnectionError.value = null
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                lastHealthyAt = null
                mutableConnectionError.value = "지금은 AI 안내에 연결할 수 없어요."
            }
        }
    }
    internal fun canGuide(goal:String)=when{
        BuildConfig.NAMED_PARTICIPANTS -> participant.value!=null&&screenConsentAccepted&&service!=null
        researchMode -> study.rules.canGuide(study.state.value,goal)
        else -> screenConsentAccepted&&SetupPermissions.read(context).screen
    }
    val imagesAllowed get():Boolean {
        if(BuildConfig.NAMED_PARTICIPANTS)return false
        val participant=study.state.value
        val consent=participant.recordsConsent&&participant.captureConsent
        return setupRequirement==null&&preferences.getBoolean("images",false)&&consent
    }
    fun initialize(value: Context) {
        if (initialized) return
        context = value.applicationContext as Application
        study=dev.ccomet.chanchanhi04.study.StudyRepository(context)
        study.ensureDefaultMission()
        if(BuildConfig.NAMED_PARTICIPANTS)mutableParticipant.value=ResearchConnection(context).namedParticipant()
        experiment=TaskExperiment(context)
        experiment.bind(mutableParticipant.value?.id)
        log = SessionLog(context,study.takeUnless{BuildConfig.NAMED_PARTICIPANTS},participant={participant.value?.id}){goal->capabilityContext?.goal==goal}
        model = V04Model(context,traceFactory=log::boundEvent)
        model.preparePrivacy()
        dev.ccomet.chanchanhi04.research.ResearchConnection(context).retry()
        device = object : DevicePort {
            override suspend fun observe() = requireService().observe()
            override suspend fun capture() = requireService().capture()
            override fun systemFontScale(): Float? = runCatching {
                android.provider.Settings.System.getFloat(context.contentResolver,
                    android.provider.Settings.System.FONT_SCALE, context.resources.configuration.fontScale)
                    .takeIf { it.isFinite() && it > 0f }
            }.getOrNull()
            override fun defaultCameraPackage(): String? = context.packageManager.resolveActivity(
                Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
                android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            override fun observationRecovery(failure:ObservationUnavailable,lastScreen:Observation?):String?{
                val active=capabilityContext ?: return "현재 화면의 버튼을 확인할 수 없어요. 휴대폰에 열린 안내나 권한 창을 확인한 뒤 ‘화면 다시 확인’을 눌러주세요."
                capabilityProtectedWait=true
                log.event("protected_capability_wait",mapOf("coordinatesShown" to false,"reason" to failure.reason))
                return CapabilityTaskContext.unavailableMessage(active,SetupPermissions.read(context),failure.reason)
            }
            override fun installedApps(): List<AppEntry> {
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                return context.packageManager.queryIntentActivities(intent,0).filter { it.activityInfo.packageName != context.packageName }
                    .map { AppEntry(it.activityInfo.packageName,it.loadLabel(context.packageManager).toString()) }
                    .distinctBy { it.packageName }.sortedBy { it.label }.take(180)
            }
            override fun render(state: AgentState) { service?.render(state) }
            override fun speak(message: String) { if(service?.readingText != true) say(message) }
            override fun stopSpeech() { queuedSpeech = null; tts?.stop() }
            override val imagesAllowed get()=AppRuntime.imagesAllowed
            override fun canFindTextLocally(goal:String, screen:Observation) =
                android.os.Build.VERSION.SDK_INT >= 34 && localReadingAccepted && capabilityContext == null &&
                    !imagesAllowed && LocalTextPlan.general(goal)?.permits(screen.packageName) == true
        }
        val guidance = dev.ccomet.chanchanhi04.setup.CapabilityGuideModel(model, { capabilityContext }, { SetupPermissions.read(context) }) { source ->
            log.event("setup_decision_source", mapOf("source" to source))
        }
        fun routeScope(): String? {
            if (!screenConsentAccepted || service == null || capabilityContext != null || setupRequirement != null) return null
            if (BuildConfig.NAMED_PARTICIPANTS) return participant.value?.id
            if (!researchMode) return "personal"
            val participant = study.state.value
            return participant.runId?.takeIf { participant.phase == dev.ccomet.chanchanhi04.study.StudyPhase.COMPLETE }
        }
        var sessionScope: String? = null
        var participantScope: String? = null
        var participantRoutes: RouteMemory? = null
        loop = AgentLoop(scope, guidance, device, log, allowRoutes = {
            sessionScope != null && sessionScope == routeScope()
        }, sessionRoutes = {
            val selected = routeScope()
            sessionScope = selected
            if (participantScope != selected) {
                participantRoutes = null
                participantScope = selected
            }
            when (selected) {
                null -> null
                "personal" -> RouteMemory.inApp(context)
                else -> participantRoutes ?: RouteMemory.inMemory(samsungSettings = android.os.Build.MANUFACTURER.equals("samsung", true))
                    .also { participantRoutes = it }
            }
        })
        val settingsPackages=SetupPermissions.settingsPackages(context)
        setup=SetupCoordinator(scope,object:SetupPort{
            override fun snapshot()=SetupPermissions.read(context)
            override fun interactive()=!context.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked&&context.getSystemService(android.os.PowerManager::class.java).isInteractive
            // Before accessibility is granted we cannot inspect another app. Returning to Main is
            // cancelled by its onResume instead of inferring visibility from an onStop callback.
            override fun inSettings()=service?.foregroundPackage()?.let{it in settingsPackages}?:true
            override fun serviceReady()=service!=null
            override fun open(requirement:SetupRequirement):Boolean{
                if(requirement!=SetupRequirement.SCREEN)return false
                setupRequirement=requirement
                return SetupPermissions.open(context,requirement)
            }
            override fun guide(requirement:SetupRequirement)=startSetup(requirement)
            override fun needsGuidance(requirement:SetupRequirement)=requirement==SetupRequirement.ASSISTANT
            override fun guidancePaused()=loop.state.value.let {
                !it.waitingForAssistantChoice && service?.hasLocalRead != true &&
                    it.phase in setOf(Phase.PAUSED,Phase.ERROR,Phase.STOPPED)
            }
            override fun pauseGuidance(message:String){loop.pause(message)}
            override fun stopGuidance(){setupRequirement=null;capabilityContext=null;capabilityMonitor?.cancel()
                if(isStudySetupTask()&&loop.state.value.sessionId in study.state.value.sessions)loop.pause("설정 상태를 확인하고 있어요.")else loop.stop()
            }
            override fun completed(){setupRequirement=null
                if(isStudySetupTask()){
                    val actual=SetupPermissions.read(context)
                    log.event("setup_capabilities_verified",mapOf("screen" to actual.screen,"microphone" to actual.microphone,"assistant" to actual.assistant))
                    visibleHost?.get()?.let(::backgroundHost)
                    startStudyMission()
                }else{
                    if(setup.state.value.requirements!=setOf(SetupRequirement.SCREEN))say("사용 준비를 마쳤어요.")
                    openStudy()
                }
            }
            override fun rememberPending(pending:Boolean){preferences.edit().putBoolean("setup-pending",pending).apply()}
        },preferences.getBoolean("setup-pending",false))
        tts = TextToSpeech(context) { result ->
            voiceReady = result == TextToSpeech.SUCCESS
            if (voiceReady) {
                tts?.language = Locale.KOREAN
                tts?.setSpeechRate(0.9f)
                queuedSpeech?.let { message -> queuedSpeech = null; say(message) }
            }
        }
    }
    private fun requireService() = service ?: error("설정에서 ${context.getString(dev.ccomet.chanchanhi04.R.string.accessibility_name)}를 켜주세요.")
    fun attach(value: ScreenService) {
        if(service!==value)mutableScreenConnectionCycle.value=java.util.UUID.randomUUID().toString()
        service = value;mutableScreenConnected.value=true;value.hostVisible(hostVisible);value.suppressGuidance(guidanceSuppressed);if(voiceOwners.isNotEmpty())value.hideForVoice()
        verifyExperimentSetup()
        if (dev.ccomet.chanchanhi04.BuildConfig.BUILD_TYPE == "practice") ScreenSetupNotification.cancel(context)
    }
    fun detach(value: ScreenService) {
        if (service === value) { loop.pause("화면 안내 권한이 꺼져 멈췄어요."); service = null;mutableScreenConnected.value=false }
    }
    fun verifyExperimentSetup(){
        val run=experiment.state.value ?: return
        if(run.phase!="active" || run.currentTask==3)return
        val actual=SetupPermissions.read(context)
        if(if(run.currentTask==1)actual.screen && service!=null else actual.assistant)
            experiment.finish("completed")
    }
    fun stopExperimentGuide(){
        galleryHomeJob?.cancel()
        galleryHomeJob=null
        capabilityMonitor?.cancel()
        capabilityContext=null
        setupRequirement=null
        if(loop.state.value.phase !in setOf(Phase.IDLE,Phase.STOPPED))loop.stop()
    }
    private fun isStudySetupTask()=study.state.value.phase==dev.ccomet.chanchanhi04.study.StudyPhase.TASK&&study.rules.presetFor(study.state.value)?.optString("scene")=="assistant-setup"
    /** A fresh mission starts at Settings home; the AI chooses the route from there. */
    fun startStudyMission(){
        val goal=study.rules.missionFor(study.state.value).getString("goal")
        if(!isStudySetupTask()){start(goal);return}
        if(!canGuide(goal))return
        if(!SetupPermissions.openHome(context)){say("설정 앱을 열지 못했어요. 설정 앱을 열고 다시 시작해주세요.");openStudy();return}
        guidanceSuppressed=false;service?.suppressGuidance(false)
        val assistantGoal=SetupRequirement.ASSISTANT.goal(context.packageManager.getApplicationLabel(context.applicationInfo).toString())+" 설정 후 실제 우리 앱의 도우미 호출까지 확인해주세요."
        startCapabilityGuide(null,assistantGoal,verifyInvocation=true)
    }
    fun startCapabilityGuide(requirement:SetupRequirement?,goal:String?=null,verifyInvocation:Boolean=false){
        if(requirement==SetupRequirement.MICROPHONE){
            if(setup.state.value.phase in setOf(SetupPhase.RUNNING,SetupPhase.PAUSED))setup.cancel()
            capabilityContext=null;capabilityMonitor?.cancel();setupRequirement=null;loop.stop()
            say("앱에서 마이크 사용 요청을 확인해주세요.");openStudy(prepareMicrophone=true);return
        }
        if(requirement==SetupRequirement.SCREEN){beginSetup(screenOnly=true);return}
        if(service==null){say("앱 설정 안내에서 화면 안내를 켜주세요.");openStudy();return}
        if(setup.state.value.phase in setOf(SetupPhase.RUNNING,SetupPhase.PAUSED))setup.cancel()
        val actualGoal=goal?:SetupRequirement.ASSISTANT.goal(context.packageManager.getApplicationLabel(context.applicationInfo).toString())
        runCapabilityGuide(requirement,actualGoal,verifyInvocation)
    }
    private fun runCapabilityGuide(requirement:SetupRequirement?,actualGoal:String,verifyInvocation:Boolean){
        val pm=context.packageManager
        val active=CapabilityGuideContext(actualGoal,pm.getApplicationLabel(context.applicationInfo).toString(),context.packageName,
            verifyInvocation,SetupPermissions.settingsPackages(context))
        capabilityContext=active
        capabilityProtectedWait=false
        setupRequirement=if(verifyInvocation)null else requirement
        guidanceSuppressed=false;service?.suppressGuidance(false)
        loop.start(actualGoal)
        val session=loop.state.value.sessionId
        experiment.bindGuidance(session,2,actualGoal)
        capabilityMonitor?.cancel();capabilityMonitor=scope.launch{
            var previous=SetupPermissions.read(context)
            var returnedPicker:Int?=null
            while(capabilityContext===active&&loop.state.value.sessionId==session){
                val state=loop.state.value
                if(state.phase in setOf(Phase.STOPPED,Phase.COMPLETE)){capabilityContext=null;return@launch}
                val actual=SetupPermissions.read(context)
                if(actual.assistant && experiment.state.value?.currentTask==2)verifyExperimentSetup()
                if(!verifyInvocation&&(state.phase!=Phase.PAUSED||capabilityProtectedWait)&&actual.screen&&actual.assistant){
                    loop.completeVerified(session,"설정을 마쳤어요.");capabilityContext=null;return@launch
                }
                if(verifyInvocation&&capabilityProtectedWait&&state.phase==Phase.PAUSED&&actual.assistant!=previous.assistant){
                    loop.pause(CapabilityTaskContext.unavailableMessage(active,actual))
                    loop.repeat()
                }else if(actual!=previous)loop.recheckVerifiedState(session)
                if(state.phase==Phase.THINKING)capabilityProtectedWait=false
                // Window notifications can arrive before the dialog opens or while it is
                // closing. Only re-read a stable, positively identified picker, never the
                // confirmation or another app. OS verification above takes precedence.
                if((state.waitingForAssistantChoice || state.phase==Phase.PAUSED && state.readIssue==AssistantPicker.OVERVIEW) &&
                    state === loop.state.value && !actual.assistant &&
                    actual.screen && !hostVisible && !guidanceSuppressed && voiceOwners.isEmpty()) {
                    val id = service?.assistantPickerOnTop()
                    if (id != null && id == returnedPicker) {
                        returnedPicker = null
                        loop.resume()
                    } else returnedPicker = id
                } else returnedPicker = null
                previous=actual
                delay(300)
            }
        }
    }
    internal val guidingAssistant get() = capabilityContext != null && !hostVisible &&
        !guidanceSuppressed && voiceOwners.isEmpty()

    internal fun waitForAssistantChoice(state:AgentState) {
        if (!guidingAssistant || state !== loop.state.value || state.waitingForAssistantChoice ||
            state.goal != capabilityContext?.goal) return
        if (state.phase == Phase.PAUSED && state.target == null && state.readIssue == null) return
        if (state.phase !in setOf(Phase.GUIDING,Phase.PAUSED,Phase.THINKING)) return
        capabilityProtectedWait = true
        loop.pause(CapabilityTaskContext.CONFIRMATION,AssistantPicker.CONFIRM)
    }
    internal fun canOpenAssistantRecoverySettings(state:AgentState):Boolean=
        state.phase==Phase.PAUSED&&capabilityProtectedWait&&capabilityContext?.goal==state.goal&&!SetupPermissions.read(context).assistant

    internal fun localReadPlan(state: AgentState): LocalTextPlan? {
        if (state !== loop.state.value || state.phase != Phase.PAUSED || !localReadingAccepted ||
            hostVisible || guidanceSuppressed || voiceOwners.isNotEmpty() ||
            android.os.Build.VERSION.SDK_INT < 34 || service == null || state.readIssue !in setOf(
                "active_root_unavailable", "offscreen_transition", "routine_unreadable", "missing_package", "unreadable_labels",
                AssistantPicker.UNAVAILABLE, AssistantPicker.MISSING)) return null
        val active = capabilityContext
        if (active != null && !canOpenAssistantRecoverySettings(state)) return null
        return loop.localReadPlan(active?.appLabel)
    }

    internal fun openAssistantRecoverySettings(){
        val active=capabilityContext ?: return
        if(!canOpenAssistantRecoverySettings(loop.state.value))return
        val message=when(SetupPermissions.openDefaultApps(context)){
            SettingsDestination.REQUESTED->CapabilityTaskContext.findAssistant(active.appLabel)
            SettingsDestination.SETTINGS_HOME->"설정에서 ‘기본 앱’을 찾으세요. ${CapabilityTaskContext.findAssistant(active.appLabel)}"
            SettingsDestination.UNAVAILABLE->"설정을 직접 열고 ‘기본 앱’을 찾아 주세요."
        }
        loop.pause(message)
        loop.repeat()
    }
    internal fun startGalleryFromHome(activity: Activity): Boolean {
        val run = experiment.state.value?.takeIf { it.currentTask == 3 && it.phase == "active" } ?: return false
        val screen = service ?: return false
        if (galleryHomeJob?.isActive == true) return true
        stopExperimentGuide()
        val launchers = GalleryHome.open(activity) ?: return false
        experiment.guidanceStarted()
        val previousSession = loop.state.value.sessionId
        galleryHomeJob = scope.launch {
            val visible = GalleryHome.awaitVisible(launchers) {
                if (hostVisible || service !== screen) null else screen.foregroundPackage()
            }
            galleryHomeJob = null
            val current = experiment.state.value ?: return@launch
            if (hostVisible || current.runId != run.runId || current.currentTask != 3 || current.phase != "active" ||
                loop.state.value.sessionId != previousSession) return@launch
            if (visible && service === screen) start(dev.ccomet.chanchanhi04.ui.GALLERY_GOAL)
            else openStudy()
        }
        return true
    }

    fun start(goal: String) {
        if(!canGuide(goal)){openStudy();return}
        if(setup.state.value.phase in setOf(SetupPhase.RUNNING,SetupPhase.PAUSED))setup.cancel()
        setupRequirement=null
        capabilityContext=null;capabilityMonitor?.cancel()
        guidanceSuppressed=false;service?.suppressGuidance(false)
        preferences.edit().putString("last_goal",goal).apply()
        val galleryTask = experiment.state.value?.let { it.currentTask == 3 && it.phase == "active" } == true &&
            goal == dev.ccomet.chanchanhi04.ui.GALLERY_GOAL && android.os.Build.MANUFACTURER.equals("samsung", true)
        loop.start(goal, galleryTask = galleryTask)
        experiment.bindGuidance(loop.state.value.sessionId,3,goal)
    }
    /** Internal capability setup only: no user-provided goal and no survey bypass into general guidance. */
    fun startSetup(requirement:SetupRequirement):Boolean{
        if(BuildConfig.NAMED_PARTICIPANTS)return false
        if(!researchMode&&!screenConsentAccepted)return false
        if(service==null||!requirement.canUseAi(SetupPermissions.read(context)))return false
        runCapabilityGuide(requirement,requirement.goal(context.packageManager.getApplicationLabel(context.applicationInfo).toString()),false);return true
    }
    fun beginSetup(screenOnly:Boolean=false){
        if(!screenConsentAccepted)return
        val actual=SetupPermissions.read(context)
        if(screenOnly||!actual.screen)setup.start(setOf(SetupRequirement.SCREEN))
        else if(!actual.microphone)startCapabilityGuide(SetupRequirement.MICROPHONE)
        else if(isStudySetupTask())startStudyMission()
        else if(!actual.assistant)startCapabilityGuide(SetupRequirement.ASSISTANT)
    }
    fun verifySetupOnReturn(){
        val actual=SetupPermissions.read(context)
        if(setup.state.value.requirements==setOf(SetupRequirement.SCREEN)&&actual.screen&&service==null&&setup.state.value.phase==SetupPhase.RUNNING)return
        if(setup.state.value.requirements.all{actual.granted(it)&&(it!=SetupRequirement.SCREEN||service!=null)}&&setup.state.value.phase in setOf(SetupPhase.RUNNING,SetupPhase.PAUSED))setup.cancel()
        else setup.pause(if(setup.state.value.requirements==setOf(SetupRequirement.SCREEN))"화면 안내가 아직 꺼져 있어요."else"설정을 이어서 확인해주세요.")
    }
    fun verifySetupStep(){
        val requirement=setupRequirement?:setup.state.value.requirement?:return
        if(!SetupPermissions.read(context).granted(requirement))startCapabilityGuide(requirement)
        else{setupRequirement=null;loop.stop();openStudy()}
    }
    fun enterApp(activity:Activity) {
        galleryHomeJob?.cancel()
        galleryHomeJob=null
        visibleHost=WeakReference(activity)
        hostVisible=true;guidanceSuppressed=true
        service?.hostVisible(true);service?.suppressGuidance(true)
        if(service?.hasLocalRead == true || loop.state.value.phase in setOf(Phase.THINKING,Phase.GUIDING,Phase.QUESTION,Phase.OPEN_APP))
            loop.pause("앱에서 안내를 멈췄어요.")
    }
    fun leaveApp(activity:Activity){
        if(visibleHost?.get()!==activity)return
        visibleHost=null;hostVisible=false;service?.hostVisible(false)
    }
    fun backgroundHostForVoice(voiceTaskId:Int){
        visibleHost?.get()?.takeIf{!it.isFinishing && !it.isDestroyed && it.taskId!=voiceTaskId}?.let(::backgroundHost)
    }
    /** onStop may trail a fast guide response. Release only the host actually moved to the back. */
    fun backgroundHost(activity:Activity):Boolean=activity.moveTaskToBack(true).also{moved->if(moved)leaveApp(activity)}
    fun openStudy(prepareMicrophone:Boolean=false){context.startActivity(Intent(context,dev.ccomet.chanchanhi04.MainActivity::class.java)
        .putExtra(dev.ccomet.chanchanhi04.setup.MicrophonePermission.EXTRA_PREPARE,prepareMicrophone)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))}
    private var studyInvocation:Pair<String,String>?=null
    /** Only an actual VoiceInteractionSession callback can enter this task verification sheet. */
    fun recordStudyInvocation(showFlags:Int):Boolean{
        if(BuildConfig.NAMED_PARTICIPANTS){
            experiment.invoked()
            return false
        }
        val current=study.state.value
        val permissions=SetupPermissions.read(context)
        if(current.phase!=dev.ccomet.chanchanhi04.study.StudyPhase.TASK||
            study.rules.presetFor(current)?.optString("scene")!="assistant-setup"||
            loop.state.value.sessionId !in current.sessions||!permissions.assistant)return false
        studyInvocation=current.runId!! to loop.state.value.sessionId
        log.passive("study_assistant_invoked",mapOf("showFlags" to showFlags,"microphoneGranted" to permissions.microphone,"defaultAssistant" to permissions.assistant,"source" to "VoiceInteractionSession.onShow"))
        if(capabilityContext?.verifyInvocation==true){loop.completeVerified(loop.state.value.sessionId,"기본 도우미 설정과 실제 호출을 확인했어요.");capabilityContext=null}
        else loop.pause("버튼 호출을 확인했어요.")
        return true
    }
    fun takeStudyInvocation():Boolean{
        val binding=studyInvocation?:return false;studyInvocation=null
        return study.state.value.runId==binding.first&&loop.state.value.sessionId==binding.second&&study.state.value.phase==dev.ccomet.chanchanhi04.study.StudyPhase.TASK
    }
    fun voiceAllowed():Boolean=if(BuildConfig.NAMED_PARTICIPANTS)canGuide("") else (!researchMode&&screenConsentAccepted&&SetupPermissions.read(context).screen)||setupRequirement!=null&&loop.state.value.phase==Phase.QUESTION||study.state.value.phase==dev.ccomet.chanchanhi04.study.StudyPhase.COMPLETE ||
        study.state.value.phase==dev.ccomet.chanchanhi04.study.StudyPhase.TASK&&loop.state.value.sessionId in study.state.value.sessions&&loop.state.value.phase==Phase.QUESTION
    fun finishGuide(){
        if(BuildConfig.NAMED_PARTICIPANTS){
            verifyExperimentSetup()
            stopExperimentGuide()
            if(experiment.state.value?.phase in setOf("active","rating"))openStudy()
        }else if(isStudySetupTask()){
            if(setup.state.value.phase in setOf(SetupPhase.RUNNING,SetupPhase.PAUSED))setup.cancel()
            study.requestResult();loop.stop();openStudy()
        }else if(setup.state.value.phase in setOf(SetupPhase.RUNNING,SetupPhase.PAUSED)){
            setup.cancel();openStudy()
        }else if(study.state.value.phase==dev.ccomet.chanchanhi04.study.StudyPhase.TASK){
            study.requestResult();loop.stop();openStudy()
        }else loop.stop()
    }
    fun resumeGuidance(){
        if(BuildConfig.NAMED_PARTICIPANTS&&!canGuide("")){openStudy();return}
        if(setup.state.value.phase==SetupPhase.PAUSED){beginSetup();return}
        if(!BuildConfig.NAMED_PARTICIPANTS&&researchMode&&setupRequirement==null&&study.state.value.phase!=dev.ccomet.chanchanhi04.study.StudyPhase.COMPLETE &&
            !(study.state.value.phase==dev.ccomet.chanchanhi04.study.StudyPhase.TASK&&loop.state.value.sessionId in study.state.value.sessions)){openStudy();return}
        guidanceSuppressed=false;service?.suppressGuidance(false);loop.resume()
    }
    fun showInput() {if(!voiceAllowed()){openStudy();return};guidanceSuppressed=false;service?.suppressGuidance(false);requireService().showInput() }
    fun say(message: String) {
        lastSpeech = message
        if (voiceReady) tts?.speak(message,TextToSpeech.QUEUE_FLUSH,null,"v04-${System.nanoTime()}") else queuedSpeech = message
    }
    fun prepareVoice(owner:Any):VoiceTarget {
        if(service?.hasLocalRead == true || loop.state.value.phase in setOf(Phase.THINKING,Phase.GUIDING,Phase.OPEN_APP))loop.pause()
        queuedSpeech=null;tts?.stop();voiceOwners.add(owner);service?.hideForVoice()
        return VoiceTarget.from(loop.state.value)
    }
    fun finishVoice(owner:Any){voiceOwners.remove(owner);if(voiceOwners.isEmpty())service?.restoreAfterVoice()}
    fun voiceResult(target:VoiceTarget,value:String):Boolean {
        if(!target.accepts(loop.state.value) || value.isBlank())return false
        if(target.answering)loop.answer(value)else start(value)
        return true
    }
    /** Instrumentation-only injection; no Intent, UI or network route can select a fake model. */
    internal fun installTestModel(value: AgentModel) {
        check(dev.ccomet.chanchanhi04.BuildConfig.DEBUG)
        loop.stop(); loop = AgentLoop(scope,value,device,log)
    }
}
