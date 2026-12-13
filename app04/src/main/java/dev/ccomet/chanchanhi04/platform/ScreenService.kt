package dev.ccomet.chanchanhi04.platform

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Base64
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import androidx.core.content.ContextCompat
import com.example.aplassistmvp0.accessibility.AccessibilityTreeParser
import com.example.aplassistmvp0.accessibility.AccessibilityNodePrivacy
import dev.ccomet.chanchanhi04.agent.*
import dev.ccomet.chanchanhi04.setup.AssistantPicker
import dev.ccomet.chanchanhi04.setup.SetupRequirement
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Device adapter: collect immutable snapshots; never perform node clicks or input. */
class ScreenService : AccessibilityService() {
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val reader = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val mutex = Mutex()
    private val captureMutex = Mutex()
    private var researchCapture: Job? = null
    private var activeRead: AutomaticRead? = null
    internal val hasLocalRead get() = activeRead != null
    internal val readingText get() = activeRead?.let { it.hint == null } == true
    private var imageRequested = false
    private var lastCaptureAt = 0L
    private val parser = AccessibilityTreeParser()
    private lateinit var overlay: GuidanceOverlay
    private val epoch = System.nanoTime()
    private var nextSnapshot = 0L
    @Volatile private var visualGeneration = 0L
    @Volatile private var windowGeneration = 0L
    private var interactionSerial = 0L
    private var refresh: Job? = null
    private var lastObservation: Observation? = null
    private var destroyed = false
    private var lastRecordedFrame: Observation? = null
    private var lastRecordedLayout:Pair<String,Map<String,Any?>>?=null
    @Volatile private var lastReadFailure="unknown"
    @Volatile private var focusedIdentity:Pair<Int,String>?=null
    private val lockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) AppRuntime.loop.pause("화면이 꺼져 안내를 멈췄어요. 잠금을 해제한 뒤 이어가세요.")
        }
    }
    override fun onServiceConnected() {
        super.onServiceConnected()
        AppRuntime.initialize(this); overlay = GuidanceOverlay(this,::recordLayout); AppRuntime.attach(this)
        ContextCompat.registerReceiver(this,lockReceiver,IntentFilter(Intent.ACTION_SCREEN_OFF),ContextCompat.RECEIVER_NOT_EXPORTED)
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        if(destroyed||!::overlay.isInitialized)return
        // Keyboard and window changes affect layout. Text edits and scroll events still
        // refresh the observed target, without remeasuring every overlay window first.
        val windowEvent=event.eventType==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || event.eventType==AccessibilityEvent.TYPE_WINDOWS_CHANGED
        if(windowEvent||event.eventType==AccessibilityEvent.TYPE_VIEW_FOCUSED)overlay.safeInsetsChanged()
        if (windowEvent && AppRuntime.guidingAssistant && event.packageName?.toString() != packageName &&
            assistantDialogHasFocus()) AppRuntime.waitForAssistantChoice(AppRuntime.loop.state.value)
        activeRead?.onEvent(event,windowEvent)
        val pkg = event.packageName?.toString() ?: return
        // Our own panel can emit another state event as it comes on screen. It must never
        // replace the identity of the external window for which permission was offered.
        if (pkg == packageName) return
        // Window focus may be published after its state event. Bind this metadata to the
        // focused window ID when reading it, rather than dropping that transition here.
        if(event.eventType==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED&&event.windowId>=0)focusedIdentity=event.windowId to pkg
        if(!windowEvent && event.windowId>=0 && event.windowId!=lastObservation?.windowId && windows.none{it.id==event.windowId})return
        visualGeneration++
        if(event.eventType==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || event.eventType==AccessibilityEvent.TYPE_WINDOWS_CHANGED) windowGeneration++
        val kind = when(event.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> "click"
            AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> "long_click"
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> "scroll"
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> "text"
            AccessibilityEvent.TYPE_VIEW_FOCUSED -> "focus"
            AccessibilityEvent.TYPE_VIEW_SELECTED -> "selected"
            else -> null
        }
        if (kind != null && recording()) {
            // A closing Settings window may already have detached its nodes. Avoid synchronous
            // descendant prefetch and use the event's own public click label if still available.
            val source = runCatching { if (Build.VERSION.SDK_INT >= 33) event.getSource(0) else event.source }.getOrNull()
            val resource = runCatching { source?.viewIdResourceName }.getOrNull()
            val rect = android.graphics.Rect()
            runCatching { source?.getBoundsInScreen(rect) }
            val role = (source?.className ?: event.className)?.toString()?.substringAfterLast('.')
            val publicSource = !event.isPassword && source?.isPassword != true && source?.isEditable != true &&
                role !in setOf("EditText", "TextField") && !AccessibilityNodePrivacy.isSensitivePreviewResource(resource)
            val eventNames = if (publicSource && kind == "click") event.text.map { it.toString() }
                .plus(event.contentDescription?.toString().orEmpty()).filter(String::isNotBlank).distinct() else emptyList()
            val sourceLabel = if (publicSource) (source?.text?.takeIf { it.isNotBlank() } ?: source?.contentDescription)?.toString() else null
            val label = (sourceLabel?.takeIf(String::isNotBlank) ?: eventNames.singleOrNull())
                ?.let { AccessibilityNodePrivacy.redactIdentifiers(it).take(500) }
            val age = SystemClock.uptimeMillis() - event.eventTime
            val from = AppRuntime.loop.state.value.takeIf { it.phase == Phase.GUIDING }?.screen
                ?.takeIf { it.windowId == event.windowId && it.packageName == pkg } ?: lastObservation
            val matching=InteractionBinding.resolve(from,pkg,event.windowId,resource,role,
                com.example.aplassistmvp0.accessibility.NodeBounds(rect.left,rect.top,rect.right,rect.bottom),label)
            val anonymous = kind == "click" && publicSource && age in 0..1000 && resource == null && rect.isEmpty &&
                sourceLabel.isNullOrBlank() && eventNames.isEmpty() && matching == null
            val interaction = UserInteraction(++interactionSerial,pkg,event.windowId,matching?.path,resource,kind,anonymous,age)
            if (kind == "click" && pkg == "com.android.settings" && AppRuntime.loop.state.value.phase == Phase.GUIDING) {
                FirstGuideTiming.route(AppRuntime.loop.state.value.sessionId, when {
                    matching != null -> "route_click_bound"
                    anonymous -> "route_click_unidentified"
                    else -> "route_click_unmatched"
                })
            }
            overlay.onInteraction(interaction,com.example.aplassistmvp0.accessibility.NodeBounds(rect.left,rect.top,rect.right,rect.bottom))
            AppRuntime.log.passive("interaction",mapOf("serial" to interaction.serial,"packageName" to pkg,"kind" to kind,
                "windowId" to event.windowId,"path" to matching?.path,"resource" to resource,"bounds" to listOf(rect.left,rect.top,rect.right,rect.bottom)))
            AppRuntime.loop.onInteraction(interaction)
        }
        // Coalesce instead of restarting the delay: continuous animation must not starve observations.
        val loop = AppRuntime.loop
        if (refresh?.isActive != true && (loop.state.value.phase == Phase.GUIDING || windowEvent && loop.awaitingChangedWindow)) {
            refresh = main.launch {
                delay(180)
                if (loop.state.value.phase != Phase.GUIDING && !loop.awaitingChangedWindow) return@launch
                try { loop.onObservation(observe()) }
                catch (failure: ObservationUnavailable) { loop.onObservationUnavailable(failure) }
            }
        }
    }
    fun render(state: AgentState) {
        if (!::overlay.isInitialized || destroyed) return
        val read = activeRead
        if (read != null && state.phase == Phase.PAUSED && state.target != null && read.request.sessionId == state.sessionId) {
            read.hint = state
        } else {
            if (read?.request === state) return
            read?.stop()
            activeRead = null
            if (state.phase == Phase.PAUSED && state.readIssue != null && beginLocalRead(state)) return
        }
        overlay.render(state)
    }
    fun showInput() { if (!unlocked()) error("잠금을 해제한 뒤 불러주세요."); overlay.showInput() }
    fun hideForVoice() { if(::overlay.isInitialized) overlay.setVoiceHidden(true) }
    fun restoreAfterVoice() { if(::overlay.isInitialized && !destroyed) overlay.setVoiceHidden(false) }
    fun hostVisible(value:Boolean){if(::overlay.isInitialized)overlay.setHostHidden(value)}
    fun suppressGuidance(value:Boolean){if(::overlay.isInitialized)overlay.setSuppressed(value)}
    /** No UI text is retained: only the current external app identity for setup interruption. */
    internal fun foregroundPackage():String?{
        val external=windows.filter{it.type!=AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY&&it.type!=AccessibilityWindowInfo.TYPE_INPUT_METHOD}
        val window=external.firstOrNull{it.isFocused}?:external.firstOrNull{it.isActive}
        return window?.root?.packageName?.toString()?:focusedIdentity?.takeIf{it.first==window?.id}?.second
    }
    internal fun overlayDiagnostics() = overlay.diagnostics()
    internal fun observationFailureReason()=lastReadFailure
    private fun unlocked(): Boolean = !getSystemService(KeyguardManager::class.java).isKeyguardLocked &&
        getSystemService(PowerManager::class.java).isInteractive
    private fun recording()=AppRuntime.initialized&&AppRuntime.loop.state.value.phase in setOf(Phase.THINKING,Phase.GUIDING,Phase.QUESTION,Phase.OPEN_APP)
    private fun recordLayout(panel:Map<String,Any?>){
        if(destroyed||!recording()||!unlocked())return
        val currentWindows=windows
        val ime=currentWindows.firstOrNull{it.type==AccessibilityWindowInfo.TYPE_INPUT_METHOD}?.let{w->android.graphics.Rect().also{w.getBoundsInScreen(it)}}?.takeIf{!it.isEmpty}
        val focused=currentWindows.asSequence().filter{it.type==AccessibilityWindowInfo.TYPE_APPLICATION}.mapNotNull{it.root}
            .firstOrNull{it.packageName?.toString()!=packageName}?.findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT)
        val input=focused?.takeIf{it.isEditable}?.let{n->android.graphics.Rect().also{n.getBoundsInScreen(it)}}
        val metrics=resources.displayMetrics
        val screen=if(Build.VERSION.SDK_INT>=30)getSystemService(WindowManager::class.java).currentWindowMetrics.bounds else android.graphics.Rect(0,0,metrics.widthPixels,metrics.heightPixels)
        fun rect(r:android.graphics.Rect?)=r?.let{listOf(it.left,it.top,it.right,it.bottom)}
        val data=panel+mapOf("coordinateSpace" to "screen_px","screen" to listOf(screen.width(),screen.height()),
            "density" to metrics.density,"fontScale" to resources.configuration.fontScale,"ime" to rect(ime),"focusedInput" to rect(input),
            "focusedResource" to focused?.viewIdResourceName,"packageName" to lastObservation?.packageName)
        val record=AppRuntime.loop.state.value.sessionId to data
        if(record!=lastRecordedLayout){
            lastRecordedLayout=record
            AppRuntime.log.passive("overlay_layout",data+mapOf("snapshotId" to lastObservation?.id))
            queueResearchImage()
        }
    }

    suspend fun observe(): Observation {
        check(unlocked() && !destroyed) { "잠금을 해제한 뒤 안내를 이어가세요." }
        val pickerRead = AssistantPickerRead()
        repeat(24) { attempt ->
            // Also handle a guide started/retried while the protected sheet is already open.
            if (AppRuntime.guidingAssistant && assistantDialogHasFocus())
                throw ObservationUnavailable(AssistantPicker.CONFIRM)
            val value = mutex.withLock { withContext(reader) { readTree() } }
            val loading = value!=null && attempt<8 && AppRuntime.setupRequirement==SetupRequirement.ASSISTANT &&
                AssistantPicker.waitingForRows(value)
            if (value != null && !loading) {
                lastObservation = value
                if(recording()){
                    if(!value.sameContent(lastRecordedFrame)){lastRecordedFrame=value;AppRuntime.log.passive("screen_frame",value);queueResearchImage()}
                    overlay.reportPosition()
                }
                return value
            }
            // On cold entry the title can be visible while the list is still moving
            // in from the side. Check the actual focused window twice, not just elapsed time.
            val unreadableAssistant = value == null && lastReadFailure == "active_root_unavailable" &&
                AppRuntime.guidingAssistant
            val settled = pickerRead.settled(if (unreadableAssistant && attempt >= 4) assistantPickerOnTop() else null)
            if (settled) throw ObservationUnavailable(lastReadFailure)
            if (attempt >= 5 && unreadableAssistant) {
                val window = focusedApplication()
                val title = window?.title?.toString().orEmpty()
                if (window != null && AssistantPicker.isOverviewTitle(title) &&
                    android.graphics.Rect().also(window::getBoundsInScreen) == displayBounds()) {
                    val owner = windowOwner(window)
                    if (owner.isNullOrBlank() || owner in AssistantPicker.controllers || owner == "com.android.settings")
                        throw ObservationUnavailable(AssistantPicker.OVERVIEW)
                }
            }
            if (attempt < 23) delay(150)
        }
        AppRuntime.log.passive("observation_unavailable",mapOf("reason" to lastReadFailure,"attempts" to 24,"windows" to windows.map{mapOf("id" to it.id,"type" to it.type,"active" to it.isActive,"focused" to it.isFocused)}))
        throw ObservationUnavailable(lastReadFailure)
    }
    private fun readTree(): Observation? {
        if (destroyed || !unlocked()) return null
        val began = windowGeneration
        val candidates = windows.filter { it.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY && it.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        val window = candidates.firstOrNull { it.isFocused } ?: candidates.firstOrNull { it.isActive }
        // A newly attached permission window can expose its active root before getWindows().root.
        // Never fall through to an unrelated background app behind a focused system dialog.
        val primary=window?.root?.takeIf{runCatching{it.refresh()}.getOrDefault(false)}
        val root=primary?:rootInActiveWindow?.takeIf{node->
            val actual=candidates.firstOrNull{it.id==node.windowId}
            node.packageName?.toString()!=packageName&&
                (window==null||window.id==node.windowId||!window.isFocused&&actual?.isActive==true)&&
                runCatching{node.refresh()}.getOrDefault(false)
        }?:run{lastReadFailure=if(window==null)"no_active_window"else"active_root_unavailable";return null}
        val pkg = root.packageName?.toString() ?: run{lastReadFailure="missing_package";return null}
        if (pkg == packageName){lastReadFailure="own_window";return null}
        val readWindowId=root.windowId
        val metrics = if (Build.VERSION.SDK_INT >= 30) getSystemService(WindowManager::class.java).currentWindowMetrics.bounds else {
            val m = android.util.DisplayMetrics(); @Suppress("DEPRECATION")
            getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(m); android.graphics.Rect(0,0,m.widthPixels,m.heightPixels)
        }
        val rootBounds=android.graphics.Rect().also(root::getBoundsInScreen)
        // A display-sized root can be shifted offscreen during an app's opening animation.
        // Let the normal observation retry reacquire it before publishing any target coordinates.
        val shiftingHorizontally=rootBounds.width()==metrics.width()&&rootBounds.left!=metrics.left
        val shiftingVertically=rootBounds.height()==metrics.height()&&rootBounds.top!=metrics.top
        if(shiftingHorizontally||shiftingVertically){
            if(Build.VERSION.SDK_INT>=33)clearCachedSubtree(root)
            lastReadFailure="offscreen_transition"
            return null
        }
        val parsed = parser.parse(root)
        if(began!=windowGeneration){lastReadFailure="window_changed_during_read";return null}
        val inViewport=parsed.allNodes.filter{ node->
            val bounds=node.bounds
            node.visibleToUser&&!node.password&&bounds.right>0&&bounds.bottom>0&&
                bounds.left<metrics.width()&&bounds.top<metrics.height()
        }
        if(inViewport.isEmpty()){lastReadFailure="offscreen_transition";return null}
        val retained = inViewport.take(400).map { node ->
            Element(node.id,node.path,node.viewIdResourceName,node.className?.substringAfterLast('.') ?: "View",
                AccessibilityNodePrivacy.redactIdentifiers(node.displayLabel).take(500),node.bounds,node.enabled,node.visibleToUser,
                node.clickable,node.editable,node.scrollable,node.hasInput,node.checked,node.selected,node.stateDescription?.take(180),
                node.range?.let { "${it.current} (${it.min}..${it.max})" },
                ElementDisplay(
                    node.text?.takeUnless { node.editable || node.sensitiveContent }?.let { AccessibilityNodePrivacy.redactIdentifiers(it).take(500) },
                    node.contentDescription?.takeUnless { node.editable || node.sensitiveContent }?.let { AccessibilityNodePrivacy.redactIdentifiers(it).take(500) },node.parentPath,node.heading,node.localFactoryGlyphSample))
        }
        // 스크린샷을 보낼 때 칠할 영역. 비밀번호 노드는 AI 요청 목록에서 빠지므로 여기서 위치만 따로 남긴다.
        val privateRegions = parsed.allNodes.filter { it.visibleToUser && !it.bounds.isEmpty &&
            (it.password || it.editable || it.sensitiveContent || AccessibilityNodePrivacy.isSensitivePreview(it)) }.map { it.bounds }
        return Observation(++nextSnapshot,pkg,readWindowId,epoch,visualGeneration,metrics.width(),metrics.height(),
            !parsed.truncated && inViewport.size == retained.size,retained,inViewport.size-retained.size,privateRegions)
    }

    suspend fun capture(): ScreenImage = captureMutex.withLock { captureUnlocked() }
    private suspend fun captureUnlocked(): ScreenImage {
        if(Build.VERSION.SDK_INT >= 30) {
            repeat(3) {attempt->
                try{return captureApi30()}catch(_:FrameChanged){if(attempt<2)delay(150)}
            }
            throw IllegalStateException("확인 중 화면이 바뀌었어요. 현재 화면에서 다시 확인해주세요.")
        }
        throw IllegalStateException("이 Android 버전에서는 이미지를 확인할 수 없어요.")
    }
    private class FrameChanged:RuntimeException()
    private class ScreenshotFailure(val code:Int):RuntimeException()
    /** Passive research capture includes the real overlay and IME. It never hides or moves user UI. */
    private fun queueResearchImage(){
        if(Build.VERSION.SDK_INT<30||!recording()||AppRuntime.log.imageSession()==null)return
        imageRequested=true
        if(researchCapture?.isActive==true)return
        researchCapture=main.launch {
            delay(450);imageRequested=false
            val session=AppRuntime.log.imageSession()?:return@launch
            try { captureMutex.withLock {
                if(!recording()||!unlocked()||AppRuntime.log.imageSession()!=session)return@withLock
                val before=mutex.withLock{withContext(reader){readTree()}}?:return@withLock
                val bitmap=screenshotBitmap()
                try{
                    val after=mutex.withLock{withContext(reader){readTree()}}?:throw FrameChanged()
                    if(!unlocked()||!after.sameContent(before)||before.visualGeneration!=after.visualGeneration ||
                        before.width!=bitmap.width||before.height!=bitmap.height)throw FrameChanged()
                    val image=compressImage(bitmap,after)
                    if(!recording()||!unlocked())return@withLock
                    AppRuntime.log.image(session,after,Base64.decode(image.base64,Base64.NO_WRAP),image.imageWidth,image.imageHeight)
                }finally{bitmap.recycle()}
            }} catch(e:TimeoutCancellationException){AppRuntime.log.imageUnavailable(session,"capture_timeout")}
              catch(e:CancellationException){throw e}
              catch(e:FrameChanged){AppRuntime.log.imageUnavailable(session,"screen_changed")}
              catch(e:ScreenshotFailure){AppRuntime.log.imageUnavailable(session,"capture_${e.code}")}
              catch(_:Exception){AppRuntime.log.imageUnavailable(session,"capture_failed")}
            finally {researchCapture=null;if(imageRequested)queueResearchImage()}
        }
    }
    @androidx.annotation.RequiresApi(30)
    private suspend fun screenshotBitmap(windowId: Int? = null, stillCurrent: () -> Boolean = { true }):Bitmap {
        delay((600-(SystemClock.uptimeMillis()-lastCaptureAt)).coerceAtLeast(0))
        check(unlocked()&&!destroyed&&stillCurrent())
        lastCaptureAt=SystemClock.uptimeMillis()
        return withTimeout(4000){suspendCancellableCoroutine { continuation ->
            val callback=object:TakeScreenshotCallback{
                override fun onSuccess(result:ScreenshotResult){
                    val buffer=result.hardwareBuffer
                    val copied=try{
                        if(!continuation.isActive)return
                        val wrapped=Bitmap.wrapHardwareBuffer(buffer,result.colorSpace)
                        try{wrapped?.copy(Bitmap.Config.ARGB_8888,false)}finally{wrapped?.recycle()}
                    }catch(_:RuntimeException){null}
                    finally{buffer.close()}
                    if(copied==null)continuation.resumeWithException(ScreenshotFailure(-1))
                    else continuation.resume(copied){_,abandoned,_->abandoned.recycle()}
                }
                override fun onFailure(errorCode:Int){if(continuation.isActive)continuation.resumeWithException(ScreenshotFailure(errorCode))}
            }
            if(windowId == null) takeScreenshot(Display.DEFAULT_DISPLAY,mainExecutor,callback)
            else if(Build.VERSION.SDK_INT >= 34) takeScreenshotOfWindow(windowId,mainExecutor,callback)
            else error("Window capture unavailable")
        }}
    }
    private data class Frame(val pkg:String,val id:Int,val width:Int,val height:Int,val pickerTitle:String?)

    private fun focusedApplication(): AccessibilityWindowInfo? = windows.singleOrNull {
        it.isFocused && it.isActive && it.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
            (Build.VERSION.SDK_INT < 33 || it.displayId == Display.DEFAULT_DISPLAY)
    }

    private fun displayBounds() = if (Build.VERSION.SDK_INT >= 30)
        getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
    else resources.displayMetrics.let { android.graphics.Rect(0,0,it.widthPixels,it.heightPixels) }

    private fun windowOwner(window: AccessibilityWindowInfo) = window.root?.packageName?.toString()
        ?: focusedIdentity?.takeIf { it.first == window.id }?.second

    // The S23 system choice is a separate, untitled, partial-height window with no
    // accessible root. Geometry can only make us step aside, never authorize a capture.
    private fun assistantDialogHasFocus(): Boolean {
        if (!unlocked() || destroyed) return false
        val window = focusedApplication() ?: return false
        if (AssistantPicker.isTitle(window.title?.toString().orEmpty())) return false
        val bounds = android.graphics.Rect().also(window::getBoundsInScreen)
        val display = displayBounds()
        if (bounds.isEmpty || !display.contains(bounds) ||
            (bounds.height() >= display.height() * .9f && bounds.width() >= display.width() * .9f)) return false
        val owner = windowOwner(window)
        return owner.isNullOrBlank() || owner in AssistantPicker.controllers || owner == "com.android.settings"
    }

    internal fun assistantPickerOnTop(): Int? {
        if (!unlocked() || destroyed) return null
        val window = focusedApplication() ?: return null
        if (!AssistantPicker.isTitle(window.title?.toString().orEmpty())) return null
        val owner = windowOwner(window)
        if (!owner.isNullOrBlank() && owner !in AssistantPicker.controllers && owner != "com.android.settings") return null
        val bounds = android.graphics.Rect().also(window::getBoundsInScreen)
        return window.id.takeIf { bounds.left == 0 && bounds.top == 0 && bounds == displayBounds() }
    }

    /** Only the focused full-screen app, never the display behind it or a previous app's window. */
    private fun foregroundFrame(plan: LocalTextPlan): Frame? {
        if (Build.VERSION.SDK_INT < 34 || destroyed || !unlocked()) return null
        val active = focusedApplication() ?: return null
        val pkg = windowOwner(active)
        val title = active.title?.toString().orEmpty()
        if (pkg == packageName || !plan.permitsWindow(pkg,title)) return null
        // A controller package alone may be a different default-app page or a decision.
        if (plan.picker && !AssistantPicker.isTitle(title)) return null
        val bounds = android.graphics.Rect().also(active::getBoundsInScreen)
        if (bounds.left != 0 || bounds.top != 0 || bounds != displayBounds())
            return null
        return Frame(pkg.orEmpty(),active.id,bounds.width(),bounds.height(),title.takeIf(AssistantPicker::isTitle))
    }

    // Local setup diagnostics only. Never store the bitmap, recognized words or coordinates.
    private fun recordPickerRead(attempt: Int, result: String) {
        AppRuntime.log.event("assistant_local_read",mapOf("attempt" to attempt,"result" to result))
    }

    /** A read belongs to a single, consented foreground window. Only its own layout can
     * invalidate the result. Overlay animation and unrelated window notifications are ignored. */
    private inner class AutomaticRead(val request: AgentState, val plan: LocalTextPlan, val frame: Frame) {
        private val loop = AppRuntime.loop
        var hint: AgentState? = null
        private var revision = 0
        private var task: Job? = null
        private var monitor: Job? = null

        fun stop() {
            task?.cancel()
            monitor?.cancel()
        }

        private fun sameWindow(): Boolean {
            val now = foregroundFrame(plan) ?: return false
            // Android can resolve the owner of a protected picker after the title is already
            // available. Only tolerate missing metadata for that same verified picker.
            if (now == frame) return true
            return plan.picker && frame.pickerTitle != null && now.pickerTitle == frame.pickerTitle &&
                (frame.pkg.isEmpty() || now.pkg.isEmpty()) && now.copy(pkg=frame.pkg) == frame
        }

        private fun current() = activeRead === this && request === loop.state.value &&
            AppRuntime.localReadPlan(request) != null && sameWindow()

        @androidx.annotation.RequiresApi(34)
        fun start() {
            overlay.render(request.copy(message="화면에서 글자를 찾고 있어요.",readIssue="reading_text"))
            task = main.launch {
                var attempt = 0
                try {
                    // Let Settings settle. A cold picker can paint its rows after the toolbar.
                    repeat(AssistantPickerRead.MAX_ATTEMPTS) { index ->
                        attempt = index + 1
                        delay(if (plan.picker && index > 0) 650L else 220L)
                        if (!current()) return@launch leaveWindow()
                        val before = revision
                        val box = try {
                            captureMutex.withLock {
                                val bitmap = screenshotBitmap(frame.id, ::current)
                                try {
                                    if (!current() || bitmap.width != frame.width || bitmap.height != frame.height)
                                        return@launch leaveWindow()
                                    LocalScreenText.find(bitmap,plan,frame.pickerTitle)
                                } finally { bitmap.recycle() }
                            }
                        } catch (failure: ScreenshotFailure) {
                            if (!current()) return@launch leaveWindow()
                            if (plan.picker) {
                                recordPickerRead(attempt,"capture_${failure.code}")
                                if (AssistantPickerRead.retry(attempt,failure.code)) return@repeat
                            }
                            return@launch fallback()
                        }
                        if (!current()) return@launch leaveWindow()
                        if (before != revision) {
                            if (plan.picker) recordPickerRead(attempt,"layout_changed")
                            return@repeat
                        }
                        if (box == null) {
                            if (plan.picker) {
                                recordPickerRead(attempt,"no_match")
                                if (AssistantPickerRead.retry(attempt)) return@repeat
                            }
                            return@launch fallback()
                        }
                        if (plan.picker) recordPickerRead(attempt,"matched")
                        val blank = Observation(++nextSnapshot,frame.pkg,frame.id,epoch,visualGeneration,
                            frame.width,frame.height,false,emptyList())
                        val message = if (plan.picker) {
                            val label = packageManager.getApplicationLabel(applicationInfo)
                            "‘$label’을 선택해 주세요."
                        } else "표시한 글자가 찾던 항목이면 눌러 주세요."
                        loop.localReadResult(request,message,blank,box)
                        return@launch
                    }
                    fallback()
                } catch (_: TimeoutCancellationException) { failedRead(attempt,"timeout") }
                  catch (e: CancellationException) { throw e }
                  catch (_: Exception) { failedRead(attempt,"read_failed") }
            }
        }

        private fun failedRead(attempt: Int, reason: String) {
            if (activeRead !== this || request !== loop.state.value) return
            if (plan.picker) {
                if (!current()) return leaveWindow()
                recordPickerRead(attempt,reason)
            }
            fallback()
        }

        private fun fallback() {
            if (activeRead !== this) return
            loop.localReadResult(request,request.message)
        }

        private fun leaveWindow() {
            if (activeRead !== this) return
            val old = hint ?: request
            if (old !== loop.state.value) return
            if (plan.picker) {
                AppRuntime.waitForAssistantChoice(old)
            } else if (hint == null) return fallback()
            else if (unlocked() && foregroundPackage() == frame.pkg) {
                loop.resume()
            } else {
                // Do not start observing an unrelated app when the user leaves the guide.
                loop.pause("안내하던 화면으로 돌아가면 이어서 볼 수 있어요.")
            }
        }

        fun onEvent(event: AccessibilityEvent, windowEvent: Boolean) {
            if (event.packageName?.toString() == packageName) return
            if (windowEvent) {
                // TYPE_WINDOWS_CHANGED can be emitted without a package for our own controls.
                if (monitor?.isActive != true) monitor = main.launch {
                    delay(130)
                    if (activeRead === this@AutomaticRead && !sameWindow()) leaveWindow()
                }
                return
            }
            if (event.windowId != frame.id) return
            when(event.eventType) {
                AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                    if (hint != null || plan.picker) leaveWindow() else revision++
                    return
                }
                AccessibilityEvent.TYPE_VIEW_SCROLLED, AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> Unit
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                    val relevant = AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE or AccessibilityEvent.CONTENT_CHANGE_TYPE_TEXT
                    if (event.contentChangeTypes and relevant == 0) return
                }
                else -> return
            }
            revision++
            // Drop a stale pointer immediately, then wait for the new layout to settle.
            if (hint != null) {
                if (sameWindow()) loop.localLayoutChanged() else leaveWindow()
            }
        }
    }

    private fun beginLocalRead(state: AgentState): Boolean {
        // This path must capture the foreground window only, never the full display.
        if (Build.VERSION.SDK_INT < 34) return false
        val plan = AppRuntime.localReadPlan(state) ?: return false
        val frame = foregroundFrame(plan) ?: run {
            if (plan.picker) recordPickerRead(0,"window_unavailable")
            return false
        }
        val observed = state.screen
        if (plan.needsObservedWindow && (observed == null || observed.windowId != frame.id ||
                observed.packageName != frame.pkg || observed.epoch != epoch)) return false
        if (observed?.windowId == frame.id && (observed.privateRegions.isNotEmpty() ||
                observed.elements.any { it.editable && it.hasInput == true })) return false
        val read = AutomaticRead(state,plan,frame)
        activeRead = read
        read.start()
        return true
    }
    private suspend fun compressImage(bitmap:Bitmap,observation:Observation):ScreenImage=withContext(Dispatchers.Default){
        var scale=minOf(1f,1280f/maxOf(bitmap.width,bitmap.height))
        repeat(5){
            val image=Bitmap.createScaledBitmap(bitmap,(bitmap.width*scale).toInt().coerceAtLeast(1),(bitmap.height*scale).toInt().coerceAtLeast(1),true)
            try{for(quality in listOf(75,55,35)){
                val bytes=ByteArrayOutputStream().also{image.compress(Bitmap.CompressFormat.JPEG,quality,it)}.toByteArray()
                if(bytes.size<=122880)return@withContext ScreenImage(observation,Base64.encodeToString(bytes,Base64.NO_WRAP),image.width,image.height)
            }}finally{if(image!==bitmap)image.recycle()}
            scale*=.75f
        };error("캡처 크기를 줄이지 못했어요.")
    }
    @androidx.annotation.RequiresApi(30)
    private suspend fun captureApi30(): ScreenImage {
        check(unlocked()) { "이 화면은 이미지를 확인할 수 없어요." }
        overlay.setHidden(true)
        try {
            delay(120)
            val before = observe()
            val bitmap = screenshotBitmap()
            try {
                val after = observe()
                if(before.packageName != after.packageName || before.windowId != after.windowId || before.visualGeneration != after.visualGeneration || !unlocked())throw FrameChanged()
                return compressImage(bitmap,after)

            } finally { bitmap.recycle() }
        } finally { if (!destroyed) overlay.setHidden(false) }
    }
    override fun onInterrupt() { if (AppRuntime.initialized) AppRuntime.loop.pause("화면 안내가 중단됐어요.") }
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig); visualGeneration++
        if (AppRuntime.initialized) {
            val current = AppRuntime.loop.state.value
            if (current.phase == Phase.PAUSED && activeRead != null) {
                if (current.target != null) AppRuntime.loop.localLayoutChanged() else AppRuntime.loop.resume()
            }
        }
        if(::overlay.isInitialized) overlay.configurationChanged()
        if(AppRuntime.initialized && AppRuntime.loop.state.value.phase==Phase.GUIDING) main.launch {
            runCatching {observe()}.getOrNull()?.let(AppRuntime.loop::onObservation)
        }
    }
    override fun onDestroy() {
        destroyed = true
        if (AppRuntime.initialized) AppRuntime.detach(this)
        runCatching { unregisterReceiver(lockReceiver) }
        if (::overlay.isInitialized) overlay.close()
        main.cancel(); reader.close()
        super.onDestroy()
    }
}
