package dev.ccomet.chanchanhi04.agent

import dev.ccomet.chanchanhi04.platform.FirstGuideTiming

import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** Application-owned tool loop. All entry points are serialized on the UI dispatcher. */
class AgentLoop(private val scope: CoroutineScope, private val model: AgentModel,
                private val device: DevicePort, private val recorder: SessionRecorder,
                private val routes: RouteMemory? = null, private val allowRoutes: () -> Boolean = { true },
                private val sessionRoutes: (() -> RouteMemory?)? = null) {
    private companion object {
        const val StepPraiseMs=850L
        const val WaitingGraceMs=150L
        const val ActionSettleMs = 450L
    }
    private val mutable = MutableStateFlow(AgentState())
    val state = mutable.asStateFlow()
    private var generation = 0L
    private var job: Job? = null
    private val exchanges = mutableListOf<Exchange>()
    private var totalExchanges = 0
    private val userAnswers = mutableListOf<UserAnswer>()
    private data class IntentQuestion(val callId: String, val sessionId: String, val sourcePackage: String,
                                      val epoch: Long, val choice: GoalIntent.Clarify)
    private var resolveFirstGoal = false
    private var intentQuestion: IntentQuestion? = null
    private var knownGoal: GoalIntent.Known? = null
    private var wasLocallyClarified = false
    private var sessionBeganNs = 0L
    private var sessionMemory: RouteMemory? = null
    private var gallery: GalleryRoutineGuide? = null
    private var localOfferWindow: Int? = null
    private var loggedDisabledLookup = false
    private data class FontChange(val direction: Int, val initial: Float?, var finishMisses: Int = 0) {
        val limitMessage: String get() = if (direction > 0) "현재 선택할 수 있는 가장 큰 글자 크기예요."
            else "현재 선택할 수 있는 가장 작은 글자 크기예요."

        fun changed(current: Float?): Boolean? {
            if (initial == null || current == null || !current.isFinite() || current <= 0f) return null
            return if (direction > 0) current > initial else current < initial
        }
    }
    private var fontChange: FontChange? = null
    private var fontPrefixEpoch: Long? = null
    private var adjustedOnPanel = false

    private fun resolveKnown(intent: GoalIntent.Known?) {
        knownGoal = intent
        val direction = GoalIntent.fontDirection(intent)
        fontChange = if (direction == 0) null else
            FontChange(direction, device.systemFontScale()?.takeIf { it.isFinite() && it > 0f })
    }

    private fun prefixPanel(screen: Observation): FontSizePanel? {
        if (fontPrefixEpoch != screen.epoch) return null
        val panel = FontSizePanel.read(screen) ?: return null
        return panel.takeIf { activeRoutes()?.eligibleScreen(screen) == true }
    }
    private val usedCalls = mutableSetOf<String>()
    private var basis: Observation? = null
    private var image: ScreenImage? = null
    private var lastInteraction = 0L
    private var waitingAfterSerial = 0L
    private var targetElement: Element? = null
    private var automaticTools = 0
    private var failures = 0
    private var settling: ToolCall? = null
    private var changedWindow: CompletableDeferred<Observation>? = null
    internal val awaitingChangedWindow: Boolean get() = changedWindow?.isActive == true
    private var modelRejections = 0
    private var lastModelError: String? = null
    private val recentGuides=mutableListOf<Pair<ToolCall,Observation>>()
    private var observedAction:String?=null
    private var editedInput=false
    private var feedbackJob:Job?=null
    private var praiseHold:CompletableDeferred<Unit>?=null
    private var nextPromptReady=false

    // Excluded checkout screens never enter RouteMemory. Only this in-session observation marker
    // carries the verified public prefix across consecutive, actually tapped native screens.
    private data class RouteTail(val window: Int, val epoch: Long, val generation: Long, val snapshot: Long) {
        fun matches(s: Observation) = s.windowId == window && s.epoch == epoch &&
            s.visualGeneration == generation && s.id >= snapshot && s.complete && s.omitted == 0
    }
    private var routeTail: RouteTail? = null
    private val routeSteps = mutableListOf<RouteMemory.Step>()
    private var trackRoute = false
    private var routePackage: String? = null
    private var skipReplayOnce = false
    private var replay: RouteMemory.Hit? = null
    private data class AnonymousTap(val callId: String, val snapshotId: Long, val receivedNs: Long)
    private var anonymousTap: AnonymousTap? = null
    private var clicksInGuide = 0
    private var guideShownNs = 0L
    private var terminalCandidate = false

    private fun clearSegment() {
        routeSteps.clear()
        fontPrefixEpoch = null
        adjustedOnPanel = false
        anonymousTap = null
        terminalCandidate = false
        routeTail = null
        routePackage = null
        replay = null
    }

    private fun discardRoute() {
        trackRoute = false
        sessionMemory = null
        skipReplayOnce = false
        clearSegment()
    }

    private fun activeRoutes(): RouteMemory? {
        if (!trackRoute) return null
        if (!allowRoutes()) {
            discardRoute()
            return null
        }
        return sessionMemory
    }

    private fun RouteMemory.findForGoal(screen: Observation) =
        lookup(state.value.goal, screen, intent = knownGoal, allowLegacy = !wasLocallyClarified)

    private fun RouteMemory.stageForGoal(before: Observation, call: ToolCall, after: Observation) =
        stage(state.value.goal, before, call, after, intent = knownGoal, allowLegacy = !wasLocallyClarified)

    private fun traceGoal(status: String, screen: Observation? = null, began: Long? = null,
                          intent: GoalIntent.Known? = null, choices: List<GoalIntent.Choice>? = null, rule: GoalIntent.Rule? = null) {
        recorder.event("goal_resolution", buildMap<String,Any> {
            put("status",status)
            if (screen != null) put("snapshotId",screen.id)
            if (began != null) put("elapsedMs",(System.nanoTime()-began)/1_000_000)
            if (intent != null) put("intentKey",intent.key)
            if (choices != null) put("choiceKeys",choices.map { it.intent.key })
            if (rule != null) put("rule",rule.name.lowercase())
        })
    }

    /** Emit a search only for an actual decision turn. Highlight refreshes rebind silently. */
    private fun searchForTurn(memory: RouteMemory, screen: Observation): RouteMemory.Hit? {
        val began = System.nanoTime()
        val result = memory.search(state.value.goal, screen, knownGoal, allowLegacy = !wasLocallyClarified)
        recorder.event("route_lookup", buildMap<String,Any> {
            put("status",if (result.hit == null) "miss" else "hit")
            put("reason",result.reason)
            put("snapshotId",screen.id)
            put("elapsedMs",(System.nanoTime()-began)/1_000_000)
            put("modes",result.modes)
            knownGoal?.let { put("inIntentApp",screen.packageName == it.appPackage) }
            result.candidateSteps?.let { put("candidateSteps",it) }
            result.matchMode?.let { put("matchMode",it) }
            result.targetMatches?.let { put("targetMatches",it) }
        })
        return result.hit
    }

    private fun traceSkippedLookup(reason: String, screen: Observation? = null) {
        if (reason == "disabled") {
            if (loggedDisabledLookup) return
            loggedDisabledLookup = true
        }
        recorder.event("route_lookup", buildMap<String,Any> {
            put("status","skipped")
            put("reason",reason)
            if (screen != null) put("snapshotId",screen.id)
        })
    }

    private fun routeEvent(name: String) {
        FirstGuideTiming.route(state.value.sessionId, name)
        recorder.event(name, null)
    }

    private fun invalidateReplay() {
        val hit = replay
        val memory = activeRoutes()
        if (hit != null && memory != null) {
            memory.invalidate(hit)
            routeEvent("route_invalid")
        }
        replay = null
        skipReplayOnce = true
    }

    private fun rememberTap(before: Observation?, after: Observation, call: ToolCall, target: Element?, verified: Boolean) {
        val memory = activeRoutes() ?: return
        val hit = replay
        if (hit != null && !memory.matches(hit, after)) {
            invalidateReplay()
            if (gallery != null) return
        }
        replay = null
        if (!verified || before == null || target == null || before.epoch != after.epoch ||
            before.packageName != after.packageName || after.id <= before.id || routeSteps.size >= 12) {
            FirstGuideTiming.route(state.value.sessionId, "route_incomplete_tap")
            clearSegment()
            return
        }
        gallery?.let { routine ->
            if (call.guideSource == GuideSource.MODEL && before.packageName == GalleryRoutineGuide.PACKAGE &&
                !routine.localOnly(after)) {
                memory.stageForGoal(before, call.copy(snapshotId = before.id, nodeId = target.id), after)
                    ?.let(routine::stage)
            }
            return
        }
        val tail = routeTail
        if (tail == null) {
            val step = memory.stageForGoal(before, call.copy(snapshotId = before.id, nodeId = target.id), after)
            if (step != null) {
                routeSteps.add(step)
                FirstGuideTiming.route(state.value.sessionId, "route_staged")
                return
            }
            if (FirstGuideTiming.isSettingsTrial(state.value.sessionId)) {
                FirstGuideTiming.route(state.value.sessionId, when {
                    !RouteMemoryPolicy.safeTarget(before, target) -> "route_ineligible_target"
                    RouteMemoryPolicy.screenBody(before) == null -> "route_ineligible_source"
                    RouteMemoryPolicy.screenBody(after) == null -> "route_ineligible_arrival"
                    else -> "route_stage_miss"
                })
            }
        }
        val prefix = routeSteps.lastOrNull()
        val contiguous = prefix != null && (tail?.matches(before) ?: memory.matches(prefix, before))
        val nativeTransition = before.windowId != after.windowId || Grounding.resolve(before, after, target.id) == null
        if (contiguous && nativeTransition && before.complete && after.complete && before.omitted == 0 && after.omitted == 0 &&
            call.region == null && call.gesturePath == null && Grounding.resolve(before, before, target.id) != null) {
            routeTail = RouteTail(after.windowId, after.epoch, after.visualGeneration, after.id)
        } else {
            clearSegment()
        }
    }

    /** A source-less Android click can corroborate only this menu opening, never a generic action. */
    private fun stageNamedArrival(before: Observation?, after: Observation, call: ToolCall, target: Element?): Boolean {
        val click = anonymousTap ?: return false
        anonymousTap = null
        val memory = activeRoutes() ?: return false
        if (before == null || target == null || routeTail != null || clicksInGuide != 1 ||
            click.callId != call.callId || click.snapshotId != before.id ||
            (System.nanoTime() - click.receivedNs) !in 0L..1_250_000_000L ||
            !memory.arrivedAtNamedMenu(before, target, after)) return false
        val hit = replay
        if (hit != null && !memory.matches(hit, after)) return false
        val groundedCall = call.copy(snapshotId = before.id, nodeId = target.id)
        val step = memory.stageForGoal(before, groundedCall, after) ?: return false
        replay = null
        routeSteps.add(step)
        terminalCandidate = true
        return true
    }

    fun start(goal: String, waitForUser:String?=null, galleryTask:Boolean=false) {
        require(goal.isNotBlank() && goal.length <= 2000)
        cancelWork()
        interruptPending("superseded", "새 요청을 받아 이전 안내를 중단했습니다.")
        if(state.value.sessionId.isNotEmpty()) recorder.event("session_superseded",null)
        exchanges.clear(); userAnswers.clear(); usedCalls.clear(); recentGuides.clear(); observedAction=null; image = null; basis = null; targetElement = null
        totalExchanges = 0
        automaticTools = 0; failures = 0
        modelRejections = 0; lastModelError = null
        discardRoute()
        // The provider captures this session's authorized run. A later consent/run change disables the same store.
        gallery = if (galleryTask) GalleryRoutineGuide() else null
        localOfferWindow = null
        sessionMemory = when {
            waitForUser != null -> null
            sessionRoutes != null -> sessionRoutes.invoke()
            else -> routes
        }
        trackRoute = sessionMemory != null && allowRoutes()
        if (!trackRoute) sessionMemory = null
        resolveFirstGoal = trackRoute && gallery == null
        resolveKnown(null)
        wasLocallyClarified = false
        loggedDisabledLookup = false
        sessionBeganNs = System.nanoTime()
        val id = UUID.randomUUID().toString()
        FirstGuideTiming.bind(id)
        recorder.begin(id, goal.trim())
        if (!trackRoute) {
            traceGoal("disabled")
            traceSkippedLookup("disabled")
        }
        publish(AgentState(sessionId = id, phase = if(waitForUser==null)Phase.THINKING else Phase.PAUSED, goal = goal.trim(), message = waitForUser?:GuidanceThinking))
        if(waitForUser==null)launchLoop()else recorder.event("waiting_capability_setup",waitForUser)
    }

    fun pause(reason: String = "안내를 잠시 멈췄어요.", readIssue: String? = null) {
        if (state.value.routineReturn || state.value.phase in setOf(Phase.IDLE, Phase.STOPPED, Phase.COMPLETE)) return
        cancelWork()
        interruptPending("interrupted", reason)
        image = null; targetElement = null; device.stopSpeech()
        publish(state.value.copy(phase = Phase.PAUSED, message = reason, pending = null, target = null, readIssue = readIssue))
        recorder.event("paused", reason)
    }
    fun stop() {
        val completed = state.value.phase == Phase.COMPLETE
        cancelWork(); interruptPending("cancelled", "사용자가 안내를 끝냈습니다.")
        device.stopSpeech(); image = null; targetElement = null
        publish(state.value.copy(phase = Phase.STOPPED, message = "안내를 끝냈어요.", pending = null, target = null, routineReturn = false))
        if (!completed) recorder.event("stopped", null)
    }
    internal fun localLayoutChanged() {
        if (state.value.phase != Phase.PAUSED || state.value.target == null) return
        // A scroll or rotation can move a displayed label without changing the window ID.
        localOfferWindow = null
        resume()
    }
    fun resume() {
        if (state.value.routineReturn || state.value.phase !in setOf(Phase.PAUSED, Phase.ERROR)) return
        cancelWork(); automaticTools = 0; failures = 0; image = null
        recentGuides.clear()
        fontChange?.finishMisses = 0
        modelRejections = 0
        recorder.event("resumed", null)
        publish(state.value.copy(phase = Phase.THINKING, message = GuidanceThinking, pending = null, target = null, readIssue = null))
        launchLoop()
    }
    internal fun localReadPlan(assistantLabel: String?): LocalTextPlan? {
        val current = state.value
        if (current.phase != Phase.PAUSED || current.readIssue == null || current.target != null) return null
        if (assistantLabel != null) return LocalTextPlan.assistant(assistantLabel)
        val route = gallery
        return if (route != null) LocalTextPlan.gallery(route.visualTargets()) else LocalTextPlan.general(current.goal)
    }

    /** Remain paused so an OCR result cannot become a tool call, a learned step or an uploaded frame. */
    internal fun localReadResult(request: AgentState, message: String, frame: Observation? = null,
                                 box: com.example.aplassistmvp0.accessibility.NodeBounds? = null) {
        if (state.value !== request || request.phase != Phase.PAUSED) return
        publish(request.copy(message = message, readIssue = null, screen = frame, target = box))
        device.speak(message)
    }
    fun repeat() {
        val current=state.value
        val message=when(current.phase){
            Phase.COMPLETE->if(current.routineReturn)current.message else GuidancePraise
            Phase.THINKING->current.thinkingMessage()
            else->current.message
        }
        device.speak(message)
    }
    /** Only app-owned verified OS capability/assistant callbacks call this, never model JSON. */
    internal fun completeVerified(expectedSessionId:String,message:String):Boolean{
        if(state.value.sessionId!=expectedSessionId||state.value.phase in setOf(Phase.IDLE,Phase.STOPPED,Phase.COMPLETE))return false
        cancelWork();interruptPending("verified_capability","운영체제의 실제 설정과 호출을 확인했습니다.")
        image=null;targetElement=null
        publish(state.value.copy(phase=Phase.COMPLETE,message=message,pending=null,target=null,readIssue=null,plan=state.value.plan.map{it.copy(status="completed")}))
        repeat();recorder.event("capability_completed",message);return true
    }

    /** An actual OS capability transition invalidates pending advice, including an in-flight model.
     * It never resumes a user pause or treats the timer used to poll OS state as evidence. */
    internal fun recheckVerifiedState(expectedSessionId:String):Boolean{
        if(state.value.sessionId!=expectedSessionId||state.value.phase !in setOf(Phase.THINKING,Phase.GUIDING,Phase.QUESTION,Phase.OPEN_APP))return false
        discardRoute()
        cancelWork();interruptPending("os_state_changed","운영체제의 실제 권한 또는 도우미 상태가 바뀌었습니다. 새 관측과 현재 OS 상태로 다시 판단하세요.")
        image=null;targetElement=null;device.stopSpeech();automaticTools=0
        publish(state.value.copy(phase=Phase.THINKING,message=GuidanceThinking,pending=null,target=null,stepFeedback=null))
        launchLoop();return true
    }

    fun answer(value: String) {
        val call = state.value.pending ?: return
        if (state.value.phase != Phase.QUESTION || value.isBlank() || value.length > 2000) return
        settle(call, "user_answer", "사용자가 질문에 답했습니다.", value.trim())
    }
    fun userFinished() {
        val call = state.value.pending ?: return
        if (state.value.phase !in setOf(Phase.GUIDING, Phase.OPEN_APP)) return
        settle(call, "user_confirmed_action", "사용자가 행동 후 확인을 눌렀습니다. 성공 여부는 새 관찰로 판단하세요.")
    }

    /** Input editing never consumes GUIDE. Finishing a sentence is a user decision. */
    fun onInteraction(event: UserInteraction) {
        lastInteraction = maxOf(lastInteraction, event.serial)
        if ((routeTail != null || terminalCandidate || fontPrefixEpoch != null) &&
            state.value.phase == Phase.THINKING && event.kind == "click") clearSegment()
        val call = state.value.pending ?: return
        val target = targetElement ?: return
        val screen = state.value.screen ?: return
        if (state.value.phase != Phase.GUIDING || event.serial <= waitingAfterSerial ||
            event.packageName != screen.packageName || event.windowId != screen.windowId) return
        val matches = if(event.path != null) event.path == target.path || event.path.startsWith(target.path + "/") else
            event.resource != null && event.resource == target.resource && screen.elements.count { it.resource == event.resource } == 1
        if (trackRoute && event.kind == "click") {
            clicksInGuide++
            anonymousTap = null
            val now = System.nanoTime()
            // Relative times avoid mixing the Android event clock with the loop's monotonic clock.
            val sinceShownMs = (now - guideShownNs) / 1_000_000
            if (clicksInGuide == 1 && !matches && event.unidentifiedClick && event.path == null && event.resource == null &&
                event.clickAgeMs in 0L..1_000L && event.clickAgeMs <= sinceShownMs + 2L &&
                routeTail == null && call.tool == Tool.GUIDE && call.action == Action.TAP && call.nodeId != null &&
                call.region == null && call.gesturePath == null && activeRoutes() != null &&
                RouteMemoryPolicy.safeTarget(screen, target)) {
                anonymousTap = AnonymousTap(call.callId, screen.id, now)
                return
            }
        }
        if (trackRoute && !matches && event.kind == "click") {
            val wasReplay = replay != null
            clearSegment()
            if (wasReplay) {
                skipReplayOnce = true
                settle(call, "different_click", "안내한 버튼과 다른 버튼을 눌렀습니다. 현재 화면에서 다시 판단하세요.")
                return
            }
        }
        if(call.action==Action.INPUT){
            if(matches&&event.kind=="text")editedInput=true
            return
        }
        val expectedKind = when (call.action) {
            Action.TAP -> "click"
            Action.LONG_PRESS -> "long_click"
            Action.SWIPE_UP, Action.SWIPE_DOWN, Action.SWIPE_LEFT, Action.SWIPE_RIGHT -> "scroll"
            else -> return
        }
        if (matches && event.kind == expectedKind) {
            observedAction=call.callId
            if (call.action == Action.TAP) gallery?.tapped(call)
            settle(call, "action_observed", "대상에서 ${event.kind} 사건을 관찰했습니다. 성공 여부는 새 관찰로 판단하세요.")
        }
    }

    /** Refresh an existing highlight without replacing speech or completing a pending action. */
    fun onObservation(latest: Observation) {
        val before = state.value.screen
        if (fontPrefixEpoch != null && (activeRoutes() == null || latest.epoch != fontPrefixEpoch ||
                !latest.sameContent(before) && prefixPanel(latest) == null)) clearSegment()
        // A raw click can precede navigation. Wake the wait only for a fresh, fully read new window.
        val completedTransition = before != null && latest.epoch == before.epoch && latest.id > before.id &&
            latest.complete && latest.omitted == 0 && (latest.windowId != before.windowId || latest.packageName != before.packageName)
        changedWindow?.let { wait ->
            if (completedTransition) wait.complete(latest)
            return
        }
        if (state.value.phase != Phase.GUIDING) return
        val call = state.value.pending ?: return
        val original = basis ?: return
        if(latest.packageName!=original.packageName || latest.windowId!=original.windowId || latest.epoch!=original.epoch) {
            settle(call,"screen_changed","대기 중 앱 또는 창이 바뀌었습니다. 이전 행동이 성공했다고 가정하지 말고 현재 화면에서 목표를 이어가세요.",
                freshWindow = latest.takeIf { completedTransition })
            return
        }
        val element = call.nodeId?.let { Grounding.resolve(original, latest, it) }
        anonymousTap?.let { click ->
            // Re-reading the identical source can yield a new snapshot ID before the window changes.
            anonymousTap = if (before != null && click.snapshotId == before.id && latest.id >= before.id &&
                latest.windowId == before.windowId && latest.epoch == before.epoch && latest.sameContent(before) &&
                element != null && element == targetElement) click.copy(snapshotId = latest.id) else null
        }
        if (replay != null && !original.sameContent(latest)) {
            val liveHit = activeRoutes()?.findForGoal(latest)
            if (element == null || liveHit == null || liveHit.call.nodeId != element.id) {
                invalidateReplay()
                clearSegment()
                settle(call, "content_changed", "화면 구성이 달라져 현재 화면에서 다시 판단합니다.",
                    freshWindow = latest.takeIf { it.complete && it.omitted == 0 })
                return
            }
        }
        if(call.needsStablePage(original)&&!original.sameContent(latest)){
            settle(call,"content_changed","화면이 달라져 현재 목록과 확인 창을 다시 확인합니다.")
            return
        }
        if(call.gesturePath!=null&&!original.sameContent(latest)){
            settle(call,"gesture_path_changed","경로 안내 중 화면 배치가 달라졌습니다. 이전 경로를 재사용하지 말고 현재 화면에서 다시 정하세요.");return
        }
        // Replan for a changed target or a real change after its interaction. Unrelated banners
        // and clocks alone must not consume a guide. Input waits for the whole entry.
        if(call.action!=Action.INPUT&&!original.sameContent(latest)&&
            (observedAction==call.callId||call.nodeId!=null&&element==null)){
            settle(call,"content_changed","안내 중 실제 화면 내용이 바뀌었습니다. 이전 행동의 성공을 가정하지 말고 목표에 관련된 변화인지 새 관측으로 확인하세요.");return
        }
        targetElement = element
        val bounds = element?.bounds ?: call.region?.let { Grounding.visualTarget(image, original, latest, it) }
        publish(state.value.copy(screen = latest, target = bounds))
    }

    fun onObservationUnavailable(failure:ObservationUnavailable){
        if(state.value.phase!=Phase.GUIDING)return
        cancelWork();interruptPending("observation_failed","새 창의 정보를 읽지 못해 이전 대상을 지웠습니다.")
        if(!recoverObservation(failure))pause(failure.message.orEmpty())
    }
    // A stable list finishes the guidance session only. The participant still reports
    // the actual result in ExperimentFlow, including when One UI couldn't be read.
    private fun returnFromRoutine(stable: Observation? = null): Boolean {
        val route = gallery?.takeIf { it.savePresented } ?: return false
        val ended = stable != null && route.atRoutineList
        if (ended) activeRoutes()?.let {
            if (route.rememberIfSaved(stable, it)) routeEvent("route_saved")
        }
        val message = if (ended) "루틴 안내가 끝났어요." else route.help()
        image = null
        targetElement = null
        device.stopSpeech()
        publish(state.value.copy(phase = if (ended) Phase.COMPLETE else Phase.PAUSED,
            message = message, pending = null, target = null, readIssue = null,
            screen = stable ?: state.value.screen, routineReturn = true))
        repeat()
        recorder.event(if (ended) "completed" else "paused", message)
        return true
    }

    private fun recoverObservation(failure:Exception):Boolean{
        val unavailable=failure as? ObservationUnavailable?:return false
        if (returnFromRoutine()) return true
        val instruction=device.observationRecovery(unavailable,state.value.screen)?:return false
        image=null;targetElement=null
        publish(state.value.copy(phase=Phase.PAUSED,message=instruction,pending=null,target=null,readIssue=unavailable.reason))
        device.speak(instruction);recorder.event("observation_wait",mapOf("reason" to unavailable.reason,"coordinatesShown" to false))
        return true
    }
    private fun cancelWork() {
        generation++
        job?.cancel()
        job = null
        changedWindow?.cancel()
        changedWindow = null
        clearFeedback()
    }
    private fun publish(value: AgentState) {
        if (trackRoute && value.phase in setOf(Phase.ERROR, Phase.PAUSED, Phase.STOPPED, Phase.COMPLETE)) discardRoute()
        val visible=if(value.phase==Phase.THINKING)value else {
            clearFeedback()
            if(value.stepFeedback!=null)value.copy(stepFeedback=null)else value
        }
        mutable.value=visible
        device.render(visible)
    }
    private fun clearFeedback(){
        feedbackJob?.cancel()
        feedbackJob=null
        praiseHold?.cancel()
        praiseHold=null
        nextPromptReady=false
    }
    private fun praiseStep(){
        val hold=CompletableDeferred<Unit>()
        praiseHold=hold
        publish(state.value.copy(stepFeedback=StepFeedback.PRAISE))
        feedbackJob=scope.launch {
            delay(StepPraiseMs)
            hold.complete(Unit)
            delay(WaitingGraceMs)
            if(!nextPromptReady)showWaitAfterPraise()
        }
    }
    private fun showWaitAfterPraise(){
        if(state.value.phase==Phase.THINKING&&state.value.stepFeedback==StepFeedback.PRAISE)
            publish(state.value.copy(stepFeedback=StepFeedback.WAITING))
    }
    private suspend fun awaitPraise(){
        nextPromptReady=true
        praiseHold?.await()
    }
    private fun interruptPending(status: String, detail: String) {
        intentQuestion = null
        resolveFirstGoal = false
        (state.value.pending ?: settling)?.let { append(it, ToolResult(it.callId, status, detail)) }
        settling = null
    }
    private fun append(call: ToolCall, result: ToolResult) {
        exchanges += Exchange(call, result)
        totalExchanges++
        if(exchanges.size>24)exchanges.removeAt(0)
        recorder.event("tool_result", result)
    }
    /** Only authored outcomes and the foreground package can influence local goal resolution. */
    private fun askAboutFirstGoal(screen: Observation): Boolean {
        if (!resolveFirstGoal) return false
        resolveFirstGoal = false
        if (activeRoutes() == null) {
            traceGoal("disabled",screen)
            return false
        }
        val began = System.nanoTime()
        val match = GoalIntent.match(state.value.goal, screen.packageName, device::defaultCameraPackage)
        when (val result = match.result) {
            GoalIntent.NeedsContext -> {
                traceGoal("needs_context",screen,began,rule = match.rule)
                discardRoute()
            }
            GoalIntent.Unknown -> traceGoal("unknown",screen,began)
            is GoalIntent.Known -> {
                traceGoal("known",screen,began,result,rule = match.rule)
                resolveKnown(result)
            }
            is GoalIntent.Clarify -> {
                traceGoal("clarify",screen,began,choices = result.choices,rule = match.rule)
                val call = ToolCall("intent-" + UUID.randomUUID(), Tool.ASK_USER, "요청한 목표를 확인합니다.",
                    question = result.question, options = result.choices.map { it.label })
                intentQuestion = IntentQuestion(call.callId, state.value.sessionId, screen.packageName, screen.epoch, result)
                usedCalls.add(call.callId)
                recorder.event("tool_call", call)
                waitFor(call, Phase.QUESTION, result.question, null)
                return true
            }
        }
        return false
    }

    private fun launchLoop(firstObservation: Observation? = null) {
        val token = generation
        job = scope.launch {
            // Consume only the fresh result acquired immediately before this loop. Never cache across user waits.
            var collected = firstObservation
            var navigationRejection: String? = null
            try {
                while (token == generation && state.value.phase == Phase.THINKING) {
                    if (++automaticTools > 12) {
                        pause("확인이 반복되고 있어요. 현재 화면에서 이어갈 수 있어요."); return@launch
                    }
                    val began = System.nanoTime()
                    val reused = collected != null
                    FirstGuideTiming.mark(state.value.sessionId, "observe_start")
                    val screen = collected ?: withTimeout(8000) { device.observe() }
                    FirstGuideTiming.mark(state.value.sessionId, "observe_end")
                    collected = null
                    if (token != generation) return@launch
                    recorder.event("observation_timing", mapOf("elapsedMs" to (System.nanoTime()-began)/1_000_000,
                        "reusedFreshResult" to reused, "nodeCount" to screen.elements.size))
                    basis = screen
                    publish(state.value.copy(screen = screen, turns = state.value.turns + 1))
                    recorder.event("observation", screen)
                    if (screen.elements.none { !it.display?.text.isNullOrBlank() || !it.display?.description.isNullOrBlank() } &&
                        offerLocalText(screen)) return@launch
                    val request = AgentRequest(state.value.goal, state.value.plan, screen, exchanges.toList(),
                        totalExchanges-exchanges.size, image?.takeIf { it.observation.id == screen.id ||
                            it.observation.packageName == screen.packageName && it.observation.windowId == screen.windowId && it.observation.epoch == screen.epoch &&
                            it.observation.width == screen.width && it.observation.height == screen.height &&
                            it.observation.visualGeneration == screen.visualGeneration },lastModelError,userAnswers.toList(),
                        sessionId = state.value.sessionId)
                    FirstGuideTiming.checkSettingsFixture(request)
                    if (askAboutFirstGoal(screen)) return@launch
                    if (knownGoal != null && !allowRoutes()) {
                        resolveKnown(null)
                        discardRoute()
                    }
                    val scopedRequest = knownGoal?.let {
                        request.copy(resolvedGoal = it.guideGoal, resolvedGoalPackage = it.appPackage)
                    } ?: request
                    val route = gallery
                    val localOnly = route?.localOnly(screen) == true
                    val memory = activeRoutes()
                    if (localOnly) {
                        replay = null
                        traceSkippedLookup("verification_pending", screen)
                    } else if (memory == null) traceSkippedLookup("disabled",screen)
                    else {
                        val previous = routeSteps.lastOrNull()
                        val tail = routeTail
                        val panel = fontChange?.let { FontSizePanel.read(screen) }
                        if (fontPrefixEpoch != null && prefixPanel(screen) == null) clearSegment()
                        if (fontPrefixEpoch == null && previous != null && tail == null && panel != null &&
                            fontChange?.initial != null && routeSteps.isNotEmpty() && memory.matches(previous, screen)) {
                            // Keep the verified navigation edges while the user operates this panel. Its slider
                            // and +/- actions never become reusable edges.
                            fontPrefixEpoch = screen.epoch
                            terminalCandidate = false
                        }
                        if ((routePackage != null && routePackage != screen.packageName) ||
                            (tail != null && !tail.matches(screen)) ||
                            (fontPrefixEpoch == null && tail == null && previous != null && !memory.matches(previous, screen))) {
                            FirstGuideTiming.route(state.value.sessionId, "route_arrival_changed")
                            clearSegment()
                        }
                        routePackage = screen.packageName
                        replay = if (skipReplayOnce || routeTail != null || terminalCandidate || panel != null) {
                            traceSkippedLookup(if (skipReplayOnce) "refresh_required" else "verification_pending",screen)
                            null
                        } else searchForTurn(memory,screen)
                        skipReplayOnce = false
                    }
                    val call = try {
                        if (route == null) replay?.call ?: withTimeout(45000) { model.next(scopedRequest) }
                        else {
                            fun repeated(step: ToolCall) = step.tool == Tool.GUIDE &&
                                recentGuides.count { (call, before) ->
                                    call.action == step.action && call.nodeId == step.nodeId && before.sameContent(screen)
                                } >= 2
                            val step = if (localOnly) route.guide(screen) else {
                                route.preparingNavigation()
                                replay?.call?.let {
                                    if (repeated(it) || GalleryNavigation.rejection(screen, it) != null) invalidateReplay()
                                }
                                val candidate = replay?.call ?: try {
                                    withTimeoutOrNull(45000) {
                                        model.next(GalleryNavigation.request(request, navigationRejection))
                                            .copy(guideSource = GuideSource.MODEL)
                                    }
                                } catch (_: java.io.IOException) { null }
                                if (token != generation) return@launch
                                // An offline fallback can only propose an independently verified menu.
                                val proposal = candidate ?: route.guide(screen)
                                val reason = proposal?.let {
                                    if (repeated(it)) "같은 화면에서 진행되지 않았습니다. 다른 방법을 찾으세요."
                                    else GalleryNavigation.rejection(screen, it)
                                }
                                if (reason != null && candidate != null && navigationRejection == null) {
                                    navigationRejection = reason
                                    skipReplayOnce = true
                                    continue
                                }
                                navigationRejection = null
                                proposal?.takeIf { reason == null }
                            }
                            if (step == null || repeated(step)) {
                                // A new window can initially expose only the toolbar. Recheck once before
                                // removing the pointer. Never guess a global rotation switch or create twice.
                                delay(ActionSettleMs)
                                val fresh = withTimeout(8000) { device.observe() }
                                if (token != generation) return@launch
                                if (!fresh.sameContent(screen)) { collected = fresh; continue }
                                if (returnFromRoutine(fresh)) return@launch
                                pause(route.help(), if (step == null) "routine_unreadable" else null)
                                repeat()
                                return@launch
                            }
                            step
                        }
                    }
                    catch (rejected: ModelOutputFailure) {
                        if(token != generation) return@launch
                        clearSegment()
                        skipReplayOnce = true
                        lastModelError = rejected.reason
                        recorder.event("model_rejected",mapOf("reason" to rejected.reason,"attempt" to ++modelRejections))
                        if(modelRejections>=3) throw IllegalStateException("AI 답변 형식을 확인하지 못했어요. 현재 화면에서 다시 시도할 수 있어요.")
                        continue
                    }
                    if (token != generation) return@launch
                    modelRejections = 0; lastModelError = null
                    if (fontPrefixEpoch != null) {
                        val keep = when (call.tool) {
                            Tool.OBSERVE, Tool.UPDATE_PLAN, Tool.FINISH -> true
                            Tool.GUIDE -> prefixPanel(screen)?.adjusts(call.action,
                                screen.elements.singleOrNull { it.id == call.nodeId }, fontChange?.direction ?: 0) == true
                            else -> false
                        }
                        if (!keep) clearSegment()
                    }
                    if (terminalCandidate && call.tool != Tool.FINISH) clearSegment()
                    // The model may ask for a different scope after a user choice or a screenshot.
                    if (call.tool == Tool.ASK_USER) resolveKnown(null)
                    if (trackRoute) when (call.tool) {
                        Tool.ASK_USER, Tool.CAPTURE_SCREEN -> discardRoute()
                        Tool.GUIDE -> if (call.action != Action.TAP && fontPrefixEpoch == null) clearSegment()
                        Tool.OPEN_APP, Tool.LIST_APPS -> clearSegment()
                        else -> Unit
                    }
                    recorder.event("tool_call", call)
                    if (!usedCalls.add(call.callId)) {
                        invalidateReplay()
                        clearSegment()
                        append(call, ToolResult(call.callId, "tool_error", "이미 사용한 callId입니다. 새 호출 번호로 현재 결과를 확인하세요."))
                        if (++failures >= 3) throw IllegalStateException("AI의 도구 요청이 반복되어 멈췄어요.")
                        continue
                    }
                    collected = execute(call, screen)
                }
            } catch (_: TimeoutCancellationException) {
                if (token == generation) {
                    if (returnFromRoutine()) return@launch
                    publish(state.value.copy(phase = Phase.ERROR, message = "응답을 기다리는 시간이 길어졌어요. 다시 확인해주세요.", pending = null, target = null))
                    recorder.event("timeout", null)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (token == generation) {
                    if(recoverObservation(failure))return@launch
                    image = null; targetElement = null
                    val message = failure.message?.take(180) ?: "현재 화면을 확인하지 못했어요."
                    recorder.event("error", message)
                    publish(state.value.copy(phase = Phase.ERROR, message = message, pending = null, target = null))
                }
            }
        }
    }

    private fun offerLocalText(screen: Observation): Boolean {
        if (gallery != null || localOfferWindow == screen.windowId || screen.privateRegions.isNotEmpty() ||
            !device.canFindTextLocally(state.value.goal,screen)) return false
        localOfferWindow = screen.windowId
        pause("화면에서 필요한 글자를 확인하기 어려워요.", "unreadable_labels")
        repeat()
        return true
    }

    private fun ToolCall.needsStablePage(screen: Observation) =
        guideSource == GuideSource.ASSISTANT_PICKER ||
            (gallery != null && screen.packageName == GalleryRoutineGuide.PACKAGE)

    private suspend fun execute(call: ToolCall, original: Observation): Observation? {
        fun result(status: String, detail: String, screen: Observation? = null, apps: List<AppEntry> = emptyList()) {
            append(call, ToolResult(call.callId, status, detail, screen, apps))
        }
        suspend fun reject(detail: String) {
            if (trackRoute) {
                invalidateReplay()
                clearSegment()
            }
            nextPromptReady=false
            if(feedbackJob?.isCompleted==true)showWaitAfterPraise()
            result("tool_error", detail)
            if (++failures >= 3) throw IllegalStateException("안내 대상을 확인하지 못했어요. 현재 화면에서 다시 시도해주세요.")
        }
        if (call.plan.isNotEmpty() && (call.plan.size>12 || call.plan.count{it.status=="in_progress"}>1 ||
            call.plan.any{it.step.isBlank() || it.step.length>180 || it.status !in setOf("pending","in_progress","completed")})) {
            reject("계획은 1~12개 단계와 pending/in_progress/completed 상태로 작성하세요."); return null
        }
        fun applyPlan() {
            if(call.plan.isNotEmpty()) {
                publish(state.value.copy(plan=call.plan))
                recorder.event("plan_updated",mapOf("callId" to call.callId,"combinedWith" to call.tool.name.lowercase(),"plan" to call.plan))
            }
        }
        when (call.tool) {
            Tool.OBSERVE -> {
                val observed=device.observe(); applyPlan(); result("observed", "현재 화면을 다시 읽었습니다.", observed)
                return observed
            }
            Tool.CAPTURE_SCREEN -> {
                if (!device.imagesAllowed) {
                    result("unavailable", "사용자가 이미지 전송을 허용하지 않았습니다. 접근성 정보로 판단하거나 필요한 행동을 물어보세요.")
                    offerLocalText(original)
                    return null
                }
                if (dev.ccomet.chanchanhi04.privacy.ScreenPrivacyPolicy.isSensitiveApp(original.packageName)) {
                    result("unavailable", "금융·인증·건강 앱 화면 이미지는 개인정보 보호를 위해 보내지 않습니다. 접근성 정보로 판단하거나 필요한 행동을 물어보세요."); return null
                }
                try {
                    val captured = device.capture()
                    image = captured
                    applyPlan()
                    result("image_captured", "현재 화면 이미지입니다. 좌표는 ${captured.observation.width}×${captured.observation.height} 픽셀입니다.", captured.observation)
                    // Image encoding can suspend while the underlying screen changes; re-observe before model dispatch.
                    return null
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { result("unavailable", "화면 이미지를 읽지 못했습니다. 보호 화면과 잠금을 우회하지 마세요.") }
            }
            Tool.LIST_APPS -> { val apps=device.installedApps(); applyPlan(); result("apps_listed", "설치된 공개 실행 앱입니다.", apps = apps) }
            Tool.UPDATE_PLAN -> {
                if (call.plan.isEmpty() || call.plan.size > 12 || call.plan.count { it.status == "in_progress" } > 1 ||
                    call.plan.any { it.step.isBlank() || it.step.length > 180 || it.status !in setOf("pending", "in_progress", "completed") }) {
                    reject("계획은 1~12개 단계와 pending/in_progress/completed 상태로 작성하세요."); return null
                }
                applyPlan()
                result("plan_updated", "계획을 갱신했습니다. 계획의 completed 표시는 실제 결과 검증을 대신하지 않습니다.")
            }
            Tool.OPEN_APP -> {
                if (device.installedApps().none { it.packageName == call.packageName }) { reject("설치 앱 목록에서 실제 실행 가능한 앱을 선택하세요."); return null }
                applyPlan()
                // Ask the model for grounded HOME/search/icon instructions instead of a launch shortcut.
                result("manual_app_navigation_required", "사용자가 직접 앱을 찾고 열어야 합니다. 현재 화면에서 홈으로 가기, 앱 목록이나 검색, 실제 앱 아이콘을 순서대로 guide로 안내하세요. 앱을 자동 실행하지 마세요.")
            }
            Tool.ASK_USER -> {
                if (call.question.isNullOrBlank()) { reject("질문 내용을 작성하세요."); return null }
                awaitPraise()
                applyPlan()
                waitFor(call, Phase.QUESTION, call.question, null)
            }
            Tool.GUIDE -> {
                if (call.snapshotId != original.id || call.instruction.isNullOrBlank() || call.action == null || call.expectedChange.isNullOrBlank()) {
                    reject("현재 snapshotId, 행동, 안내 문구, 확인할 변화가 필요합니다."); return null
                }
                awaitPraise()
                val latest = device.observe()
                // A dialog or second matching row can appear without changing window IDs.
                if(call.needsStablePage(original) && !original.sameContent(latest)){
                    gallery?.recheckDraft(call, latest)
                    return latest
                }
                val global = call.action in setOf(Action.BACK, Action.HOME, Action.NOTIFICATIONS, Action.QUICK_SETTINGS)
                val target = call.nodeId?.let { Grounding.resolve(original, latest, it) }
                val scaleGoal = fontChange
                if (scaleGoal != null) {
                    val panel = FontSizePanel.read(latest)
                    val adjusts = panel?.adjusts(call.action, target, scaleGoal.direction) == true
                    if (fontPrefixEpoch != null && (!adjusts || prefixPanel(latest) == null)) clearSegment()
                    if (adjusts && panel.atLimit(scaleGoal.direction) && scaleGoal.changed(device.systemFontScale()) == false) {
                        pause(scaleGoal.limitMessage)
                        return null
                    }
                }
                val visual = call.region?.let { Grounding.visualTarget(image, original, latest, it) }
                if (replay != null) {
                    // Layout and displayed labels may have changed since lookup.
                    val currentHit = if (target != null) activeRoutes()?.findForGoal(latest) else null
                    if (target == null || currentHit == null || currentHit.call.nodeId != target.id) {
                        invalidateReplay()
                        clearSegment()
                        return latest
                    }
                }
                if (!global && target == null && visual == null) { reject("대상이 최신 화면에 유일하게 연결되지 않습니다. 다시 관찰하세요."); return null }
                if (global && (latest.packageName != original.packageName || latest.windowId != original.windowId)) { reject("시스템 동작 안내 전에 화면이 바뀌었습니다. 다시 관찰하세요."); return null }
                if(global&&recentGuides.count{(previous,screen)->previous.action==call.action&&screen.sameContent(latest)}>=2){
                    reject("같은 화면에서 같은 시스템 행동 안내가 반복됐습니다. 경로를 재계획하거나 필요한 사실을 질문하세요. 반복 행동을 다시 안내하지 마세요.");return null
                }
                if (call.action == Action.INPUT && target?.editable != true && visual == null) { reject("해당 노드는 입력란이 아닙니다."); return null }
                if(!GestureMapping.pathValid(call.action,call.gesturePath,target?.bounds?:visual,latest.width,latest.height)||
                    call.gesturePath!=null&&!original.sameContent(latest)){
                    reject("옮기기는 최신 화면의 시작·도착 gesturePath가 필요합니다. 시작은 대상 안에, 조절은 양 끝 모두 대상 안에 두세요. 화면 배치가 바뀌면 다시 관찰하세요.");return null
                }
                applyPlan()
                recentGuides+=call to latest
                if(recentGuides.size>12)recentGuides.removeAt(0)
                basis = original; targetElement = target; waitingAfterSerial = lastInteraction
                publish(state.value.copy(screen = latest))
                gallery?.presented(call)
                waitFor(call, Phase.GUIDING, call.instruction, target?.bounds ?: visual)
                recorder.event("guide_presented", buildMap<String,Any> {
                    put("source",if (replay != null) "route_memory" else call.guideSource?.name?.lowercase() ?: "guide_engine")
                    put("action",call.action.name.lowercase())
                    put("snapshotId",latest.id)
                    put("basisSnapshotId",original.id)
                    call.nodeId?.let { put("basisNodeId",it) }
                    target?.let { put("nodeId",it.id) }
                    put("elapsedMs",(guideShownNs-sessionBeganNs)/1_000_000)
                })
                if (replay != null) routeEvent("route_hit")
            }
            Tool.FINISH -> {
                if (call.snapshotId != original.id) {
                    reject("완료는 현재 관찰의 snapshotId가 필요합니다."); return null
                }
                awaitPraise()
                val latest = device.observe()
                val nativeEvidence=Grounding.confirmsResult(original,latest,call.evidenceNodeIds)
                val visualEvidence=call.region?.let{Grounding.visualTarget(image,original,latest,it)}!=null
                if(!nativeEvidence && !visualEvidence) {reject("현재 화면의 결과 노드 또는 유효한 최신 이미지 영역 근거가 필요합니다. 바뀐 화면을 다시 확인하세요.");return null}
                val scale = fontChange
                val changed = scale?.changed(device.systemFontScale())
                if (scale != null && changed == false) {
                    val limit = FontSizePanel.read(latest)?.atLimit(scale.direction) == true
                    result("font_scale_not_changed", "휴대폰 글자 배율이 요청한 방향으로 바뀌지 않았습니다. 글자 크기 조절 화면과 실제 조절 방법을 확인하세요.", latest)
                    if (limit || ++scale.finishMisses >= 2) {
                        pause(if (limit) scale.limitMessage else "글자 크기가 요청한 방향으로 바뀌지 않았어요. 조절한 뒤 다시 확인해 주세요.")
                    }
                    return latest
                }
                applyPlan()
                result("completed_with_evidence", call.summary, latest)
                val lastStep = routeSteps.lastOrNull()
                val memory = activeRoutes()
                if (nativeEvidence && lastStep != null && memory != null) {
                    val tail = routeTail
                    val finalScreenMatches = if (scale != null)
                        changed == true && adjustedOnPanel && prefixPanel(original)?.citedBy(call.evidenceNodeIds) == true && prefixPanel(latest) != null
                    else if (tail == null) memory.matches(lastStep, latest) else
                        latest.packageName == routePackage && tail.matches(original) && tail.matches(latest) && original.sameContent(latest)
                    if (finalScreenMatches) {
                        if (memory.commit(routeSteps.toList())) routeEvent("route_saved")
                        else FirstGuideTiming.route(state.value.sessionId, "route_commit_miss")
                    } else FirstGuideTiming.route(state.value.sessionId, "route_finish_changed")
                }
                image = null; targetElement = null
                publish(state.value.copy(phase = Phase.COMPLETE, message = call.instruction ?: "안내를 마쳤어요.", pending = null, target = null, screen = latest))
                repeat()
                recorder.event("completed", call.summary)
            }
        }
        return null
    }

    private fun waitFor(call: ToolCall, phase: Phase, message: String, target: com.example.aplassistmvp0.accessibility.NodeBounds?) {
        failures = 0; automaticTools = 0
        observedAction=null
        editedInput=false
        clicksInGuide = 0
        anonymousTap = null
        guideShownNs = System.nanoTime()
        publish(state.value.copy(phase = phase, message = message, pending = call, target = target))
        recorder.event("waiting_user", mapOf("callId" to call.callId, "phase" to phase.name))
        device.speak(message)
    }
    private fun settle(call: ToolCall, status: String, detail: String, answer: String? = null,
                       freshWindow: Observation? = null) {
        val localQuestion = intentQuestion?.takeIf { it.callId == call.callId && it.sessionId == state.value.sessionId }
        intentQuestion = null
        if(status=="user_answer" && answer!=null) userAnswers += UserAnswer(call.question.orEmpty(),answer)
        val before=state.value.screen
        val previousTarget=targetElement
        val receivedEdit=editedInput
        val matchedAction=status=="action_observed"||
            (status=="screen_changed"||status=="content_changed")&&observedAction==call.callId
        cancelWork()
        val token = generation
        targetElement = null; device.stopSpeech(); image = null; settling = call
        val transition = if (status == "action_observed") CompletableDeferred<Observation>() else null
        changedWindow = transition
        publish(state.value.copy(phase = Phase.THINKING, message = GuidanceThinking, pending = null, target = null,stepFeedback=null))
        job = scope.launch {
            try {
                val finishedEditing = status == "user_confirmed_action" && call.action == Action.INPUT
                val newWindow = when {
                    freshWindow != null -> freshWindow
                    transition != null -> withTimeoutOrNull(ActionSettleMs) { transition.await() }
                    else -> {
                        if (status != "user_answer" && !finishedEditing) delay(ActionSettleMs)
                        null
                    }
                }
                if (token != generation) return@launch
                changedWindow = null
                val observed = newWindow ?: withTimeout(8000) { device.observe() }
                if (token != generation) return@launch
                if (localQuestion != null && answer != null) {
                    val sameScope = observed.packageName == localQuestion.sourcePackage && observed.epoch == localQuestion.epoch
                    val began = System.nanoTime()
                    val allowed = activeRoutes() != null
                    resolveKnown(if (sameScope && allowed) GoalIntent.answer(localQuestion.choice, answer) else null)
                    wasLocallyClarified = knownGoal != null
                    val outcome = when {
                        !allowed -> "disabled"
                        !sameScope -> "scope_changed"
                        wasLocallyClarified -> "clarified"
                        else -> "answer_unresolved"
                    }
                    traceGoal(outcome,observed,began,knownGoal)
                    if (!wasLocallyClarified) discardRoute()
                }
                if(status=="action_observed"&&basis?.sameContent(observed)==true){
                    // A matching accessibility click can be emitted before a dialog loads or
                    // without any effect at all. The settling delay is never success evidence.
                    settling=null
                    if (replay != null) {
                        invalidateReplay()
                        clearSegment()
                        append(call, ToolResult(call.callId, "action_without_change", "안내한 버튼을 눌렀지만 화면 전환을 확인하지 못했습니다. 현재 화면에서 다시 판단하세요.", observed))
                        launchLoop(observed)
                        return@launch
                    }
                    val original=basis!!
                    targetElement=call.nodeId?.let{Grounding.resolve(original,observed,it)}
                    publish(state.value.copy(phase=Phase.GUIDING,screen=observed,pending=call,
                        message=call.instruction.orEmpty(),target=targetElement?.bounds?:call.region?.let{Grounding.visualTarget(image,original,observed,it)}))
                    recorder.event("action_waiting_for_change",mapOf("callId" to call.callId,"successAssumed" to false))
                    return@launch
                }
                append(call, ToolResult(call.callId, status, detail, observed, answer = answer))
                settling = null
                automaticTools = 0
                val verified = before != null && stepVerified(call, status, before, previousTarget, observed, receivedEdit, matchedAction)
                if (fontPrefixEpoch != null) {
                    val scale = fontChange
                    val from = before?.let(::prefixPanel)
                    val to = prefixPanel(observed)
                    if (scale != null && from != null && to != null && from.adjusts(call.action, previousTarget, scale.direction) &&
                        (matchedAction || status in setOf("user_confirmed_action", "content_changed", "screen_changed"))) {
                        // Settings may publish its new font scale after the changed native tree.
                        // Re-read the device value when FINISH provides its independent result evidence.
                        adjustedOnPanel = true
                    } else clearSegment()
                } else if (trackRoute && localQuestion == null && !(fontChange != null && before != null && FontSizePanel.read(before) != null)) {
                    val namedArrival = gallery == null && status == "screen_changed" && !matchedAction &&
                        stageNamedArrival(before, observed, call, previousTarget)
                    if (!namedArrival) rememberTap(before, observed, call, previousTarget, verified && matchedAction && call.action == Action.TAP)
                }
                if (verified && gallery?.savePresented != true) praiseStep()
                launchLoop(observed)
            } catch (_: TimeoutCancellationException) {
                if (token == generation) {
                    append(call, ToolResult(call.callId,"observation_failed","행동 뒤 화면 읽기 시간이 초과했습니다. 행동을 반복하지 말고 재관찰하세요.", answer = answer))
                    settling = null
                    if (returnFromRoutine()) return@launch
                    publish(state.value.copy(phase = Phase.ERROR,message = "화면을 읽는 시간이 길어졌어요. 다시 확인해주세요."))
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (token == generation) {
                    append(call, ToolResult(call.callId, "observation_failed", "행동 뒤 화면을 읽지 못했습니다. 행동을 성공으로 간주하거나 자동으로 반복하지 마세요.", answer = answer))
                    settling = null
                    if(recoverObservation(failure))return@launch
                    publish(state.value.copy(phase = Phase.ERROR, message = "행동 뒤 화면을 읽지 못했어요. 현재 화면에서 다시 확인해주세요."))
                }
            }
        }
    }

    private fun stepVerified(call:ToolCall,status:String,before:Observation,target:Element?,after:Observation,
        receivedEdit:Boolean,matchedAction:Boolean):Boolean{
        val sameWindow=before.packageName==after.packageName&&before.windowId==after.windowId&&before.epoch==after.epoch
        if(status=="user_confirmed_action"){
            if(!sameWindow)return call.action in setOf(Action.BACK,Action.HOME,Action.NOTIFICATIONS,Action.QUICK_SETTINGS)
            val nodeId=target?.id?:return false
            val actual=Grounding.resolve(before,after,nodeId)?:return false
            if(call.action==Action.INPUT){
                val entered=actual.hasInput?:return false
                val previous=target.hasInput?:return false
                return entered!=previous||(entered&&receivedEdit)
            }
            return call.action in setOf(Action.DRAG,Action.HOLD_DRAG,Action.ADJUST,Action.ZOOM_IN,Action.ZOOM_OUT)&&actual.bounds!=target.bounds
        }
        if(!matchedAction||target==null)return false
        if(!sameWindow)return true
        if(Grounding.resolve(before,after,target.id)==null)return before.complete&&after.complete
        if(!before.complete||!after.complete)return false
        // A bound event and a changed control group indicate progress. Decorative text updates alone don't.
        fun controls(screen:Observation)=screen.elements.filter{it.visible&&(it.clickable||it.editable||it.scrollable)}
            .map{it.copy(id=0,display=null)}
        return controls(before)!=controls(after)
    }
}
