package dev.ccomet.chanchanhi04.agent

import com.example.aplassistmvp0.accessibility.NodeBounds
import dev.ccomet.chanchanhi04.setup.AssistantPicker
import dev.ccomet.chanchanhi04.setup.waitingForAssistantChoice
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AgentLoopTest {
    private fun node(id: Int=1,label: String="검색",editable: Boolean=false) = Element(id,"0/$id","sample:id/control","Button",label,
        NodeBounds(10,100,200,180),true,true,!editable,editable,false,if(editable) false else null,null,null,null)
    private fun screen(id: Long=1,pkg: String="sample.app",nodes: List<Element> = listOf(node())) = Observation(id,pkg,4,1,1,1080,1920,true,nodes)
    private open class Device(var current: Observation) : DevicePort {
        var spoken = mutableListOf<String>(); var opened = 0; var rendered = AgentState(); var observeError = false; var reads=0
        override suspend fun observe(): Observation {reads++; if(observeError) error("read failure"); return current }
        override suspend fun capture() = ScreenImage(current,"AA==",540,960)
        override fun installedApps() = listOf(AppEntry("sample.clock","시계"))
        override fun render(state: AgentState) { rendered=state }
        override fun speak(message: String) { spoken += message }
        override fun stopSpeech() = Unit
        override val imagesAllowed = true
    }
    private class Recorder : SessionRecorder {
        val events=mutableListOf<Pair<String,Any?>>()
        override fun begin(sessionId: String,goal:String) {events.clear()}
        override fun event(kind: String,value:Any?) {events += kind to value}
        fun results()=events.filter{it.first=="tool_result"}.map{it.second as ToolResult}
        fun trace(kind: String)=events.filter { it.first == kind }.map { it.second as Map<*,*> }
    }
    private class Model(val respond: suspend (AgentRequest,Int)->ToolCall) : AgentModel {
        val requests=mutableListOf<AgentRequest>()
        override suspend fun next(request: AgentRequest):ToolCall {requests+=request;return respond(request,requests.size)}
    }
    private fun guide(request: AgentRequest,index:Int,action:Action=Action.TAP) = ToolCall("c$index",Tool.GUIDE,"현재 요소 안내",request.screen.id,1,
        action=action,instruction="검색을 눌러주세요.",expectedChange="검색 입력란 표시")
    private fun question(index:Int) = ToolCall("c$index",Tool.ASK_USER,"선택이 필요함",question="몇 시로 할까요?")

    @Test fun emptyScreenOffersLocalTextOnceAndNeverSendsImageOrHint() = runTest {
        val device = object : Device(screen(pkg="com.android.settings",nodes=emptyList())) {
            override val imagesAllowed = false
            override fun canFindTextLocally(goal:String,screen:Observation) = true
            override suspend fun capture():ScreenImage = error("must not request an upload")
        }
        val log = Recorder()
        val model = Model { _,i -> question(i) }
        val loop = AgentLoop(backgroundScope,model,device,log)
        loop.start("디스플레이")
        runCurrent()
        val pause = loop.state.value
        assertEquals(Phase.PAUSED,pause.phase)
        assertNotNull(loop.localReadPlan(null))
        assertTrue(model.requests.isEmpty())
        val box = NodeBounds(100,220,500,340)
        loop.localReadResult(pause,"local-only",device.current,box)
        assertNull(loop.localReadPlan(null))
        assertEquals(box,loop.state.value.target)
        assertFalse(log.events.any { "local-only" in it.toString() })
        loop.resume();runCurrent()
        assertEquals(Phase.QUESTION,loop.state.value.phase)
        assertNull(model.requests.single().image)
        assertTrue(model.requests.single().history.isEmpty())
        loop.localReadResult(pause,"stale",device.current,box)
        assertNull(loop.state.value.target)
    }

    @Test fun aMovedLocalTargetIsReacquiredWithoutReusingOldCoordinates() = runTest {
        val device = object : Device(screen(pkg="com.android.settings",nodes=emptyList())) {
            override fun canFindTextLocally(goal:String,screen:Observation) = true
        }
        val model = Model { _,i -> question(i) }
        val loop = AgentLoop(backgroundScope,model,device,Recorder())
        loop.start("디스플레이")
        runCurrent()
        val original = loop.state.value
        val old = NodeBounds(100,220,500,340)
        loop.localReadResult(original,"표시",device.current,old)
        device.current = device.current.copy(id=2,visualGeneration=2)
        loop.localLayoutChanged()
        runCurrent()
        val moved = loop.state.value
        assertNull(moved.target)
        assertNotNull(loop.localReadPlan(null))
        loop.localReadResult(original,"늦은 결과",device.current,old)
        assertSame(moved,loop.state.value)
        val newBox = NodeBounds(100,80,500,200)
        loop.localReadResult(moved,"표시",device.current,newBox)
        assertEquals(newBox,loop.state.value.target)
        assertTrue(model.requests.isEmpty())
    }

    private fun modelTap(request: AgentRequest, index: Int, target: Element) = guide(request,index).copy(
        nodeId=target.id,instruction="‘${target.label}’을 눌러 주세요.",
        expectedChange="선택한 화면이 열려요.",guideSource=GuideSource.MODEL)

    @Test fun galleryNavigationUsesModelAcrossHomeSettingsAndVariantMenusWithoutLeakingTaskScope() = runTest {
        val device = Device(screen(pkg="com.sec.android.app.launcher",nodes=listOf(node(label="설정"))))
        val log = Recorder()
        var lookups = 0
        val model = Model { request, i -> modelTap(request,i,request.screen.elements.last()) }
        val loop = AgentLoop(backgroundScope,model,device,log,sessionRoutes={ lookups++; null })
        loop.start("갤러리 앱 자동 회전", galleryTask=true)
        runCurrent()
        assertEquals(1,lookups)
        assertEquals(GuideSource.MODEL,loop.state.value.pending?.guideSource)
        device.current = screen(2,"com.android.settings",listOf(
            node(label="모드 및 루틴").copy(resource="android:id/title")))
        loop.onObservation(device.current)
        advanceTimeBy(2000); runCurrent()
        assertEquals(GuideSource.MODEL,loop.state.value.pending?.guideSource)
        val appCondition = routineNode(4,"앱 열기","condition_label")
        device.current = screen(3,GalleryRoutineGuide.PACKAGE,listOf(
            routineNode(1,"언제 작동하나요?"),
            routineNode(2,"검색","search_src_text").copy(role="AutoCompleteTextView",editable=true,hasInput=false),
            routineNode(3,"음성 검색","search_voice_btn"),appCondition))
        loop.onObservation(device.current)
        advanceTimeBy(2000); runCurrent()
        assertEquals(listOf(1L,2L,3L),model.requests.map { it.screen.id })
        assertTrue(model.requests.all { it.galleryTask })
        assertEquals(appCondition.bounds,loop.state.value.target)
        assertEquals(appCondition.id,loop.state.value.pending?.nodeId)
        assertEquals(listOf("model","model","model"),log.trace("guide_presented").map { it["source"] })
        loop.start("다른 요청")
        runCurrent()
        assertEquals(2,lookups)
        assertEquals(4,model.requests.size)
        assertFalse(model.requests.last().galleryTask)
    }

    @Test fun galleryRejectsGlobalRotationTilesAndAsksTheModelForASafeTarget() = runTest {
        for (label in listOf("세로","자동 회전")) {
            val tile = node(label=label)
            val gear = node(2,"설정").copy(resource="com.android.systemui:id/settings_button",
                bounds=NodeBounds(810,90,950,210))
            val device = Device(screen(pkg="com.android.systemui",nodes=listOf(tile,gear)))
            val model = Model { request,i -> modelTap(request,i,if (i==1) tile else gear) }
            val log = Recorder()
            val loop = AgentLoop(backgroundScope,model,device,log)
            loop.start("갤러리 앱 자동 회전",galleryTask=true)
            advanceTimeBy(2000); runCurrent()
            assertEquals(2,model.requests.size)
            assertTrue(model.requests.all { it.galleryTask })
            assertEquals(gear.id,log.trace("guide_presented").single()["nodeId"])
            assertEquals(gear.bounds,loop.state.value.target)
            assertFalse(device.spoken.any { "‘$label’을 눌러" in it })
        }
    }

    @Test fun galleryPrematureFinishPausesAfterTwoRejectionsAndCanResume() = runTest {
        val device = Device(screen(pkg="com.android.settings",nodes=listOf(
            node(label="모드 및 루틴").copy(resource="android:id/title"))))
        val model = Model { request,i ->
            if (i<=2) finishAt(request,i) else modelTap(request,i,request.screen.elements.single())
        }
        val log = Recorder()
        val loop = AgentLoop(backgroundScope,model,device,log)
        loop.start("갤러리 앱 자동 회전",galleryTask=true)
        advanceTimeBy(2000); runCurrent()
        assertEquals(2,model.requests.size)
        assertEquals(Phase.PAUSED,loop.state.value.phase)
        assertFalse(loop.state.value.routineReturn)
        assertNull(loop.state.value.target)
        assertFalse(log.events.any { it.first=="completed" })
        loop.resume()
        advanceTimeBy(2000); runCurrent()
        assertEquals(3,model.requests.size)
        assertTrue(model.requests.last().galleryTask)
        assertEquals(GuideSource.MODEL,loop.state.value.pending?.guideSource)
    }

    @Test fun galleryPickerAndOrientationDialogStillUseLocalStateChecks() = runTest {
        val gallery = routineNode(3,"갤러리","app_name")
        val radio = routineNode(2,"자동 회전","rotation_radio_auto_rotate").copy(role="RadioButton",checked=0)
        val picker = screen(pkg=GalleryRoutineGuide.PACKAGE,nodes=listOf(
            routineNode(1,"0개 선택됨","selected_count"),routineNode(2,"완료","done_button").copy(enabled=false),gallery))
        val dialog = screen(pkg=GalleryRoutineGuide.PACKAGE,nodes=listOf(
            routineNode(1,"화면 방향","alertTitle"),radio,routineNode(3,"완료","button1")))
        for ((current,target) in listOf(picker to gallery,dialog to radio)) {
            val model = Model { _,_ -> error("Local verification required") }
            val loop = AgentLoop(backgroundScope,model,Device(current),Recorder())
            loop.start("갤러리 앱 자동 회전",galleryTask=true)
            runCurrent()
            assertEquals(GuideSource.GALLERY_ROUTINE,loop.state.value.pending?.guideSource)
            assertEquals(target.id,loop.state.value.pending?.nodeId)
            assertTrue(model.requests.isEmpty())
        }
    }

    private fun routineNode(id:Int, label:String, key:String="textview") = node(id,label).copy(
        resource="${GalleryRoutineGuide.PACKAGE}:id/$key",role="TextView",bounds=NodeBounds(20,id*100,850,id*100+85))

    private fun galleryDraft(): Observation {
        val labels = listOf("루틴 만들기","취소","앱 실행","갤러리","앱 실행 조건 삭제","화면 방향",
            "자동 회전","화면 방향 동작 삭제","루틴이 종료될 때","동작 1개")
        return screen(pkg=GalleryRoutineGuide.PACKAGE,nodes=labels.mapIndexed { i,text -> routineNode(i+1,text) } +
            routineNode(15,"저장"))
    }

    private fun galleryList() = screen(3,GalleryRoutineGuide.PACKAGE,listOf(
        routineNode(1,"모드","title").copy(selected=false),routineNode(2,"루틴","title").copy(selected=true),
        routineNode(3,"루틴 만들기","menu_add_routine"),routineNode(4,"갤러리","routine_main_item_title")
    )).copy(windowId=6)

    @Test fun galleryRemembersVerifiedMenuAcrossAnOptionalScrollOnlyAfterSave() = runTest {
        checkGalleryReplay(scroll=false,save=true)
        checkGalleryReplay(scroll=true,save=true)
    }

    @Test fun galleryCancelOrMissingSavedGalleryNeverCommitsTheMenu() = runTest {
        checkGalleryReplay(scroll=true,save=false)
        checkGalleryReplay(scroll=false,save=true,listed=false)
    }

    private fun TestScope.checkGalleryReplay(scroll:Boolean,save:Boolean,listed:Boolean=true) {
        val goal = "갤러리에서 사진을 볼 때만 화면이 자동 회전하도록 설정하고 싶어요."
        val category = routineNode(2,"디스플레이","category_title")
        val source = screen(pkg=GalleryRoutineGuide.PACKAGE,nodes=listOf(routineNode(1,"무엇을 할까요?"),category))
        val list = routineNode(3,"목록","actions_list").copy(role="RecyclerView",scrollable=true,
            clickable=false,bounds=NodeBounds(0,280,1080,1790))
        val direction = routineNode(4,"화면 방향","action_title")
        val heading = routineNode(1,"디스플레이","toolbar_title").copy(clickable=false)
        val menu = source.copy(id=2,windowId=5,elements=listOf(heading,list,direction))
        val dialog = source.copy(id=4,windowId=6,elements=listOf(routineNode(1,"화면 방향","alertTitle"),
            routineNode(2,"자동 회전","rotation_radio_auto_rotate").copy(role="RadioButton",checked=1),
            routineNode(3,"완료","button1")))
        val device = Device(source)
        val memory = RouteMemory.inMemory()
        val log = Recorder()
        val model = Model { request,i ->
            val target = request.screen.elements.last()
            if (target.scrollable) guide(request,i,Action.SWIPE_UP).copy(nodeId=target.id,instruction="목록을 위로 밀어 주세요.")
            else modelTap(request,i,target)
        }
        val loop = AgentLoop(backgroundScope,model,device,log,sessionRoutes={memory})
        var serial = 0L
        fun interact(id:Int,after:Observation,kind:String="click") {
            val before = device.current
            val target = before.elements.single { it.id == id }
            loop.onInteraction(UserInteraction(++serial,before.packageName,before.windowId,target.path,target.resource,kind))
            device.current = after
            loop.onObservation(after)
            advanceTimeBy(2000); runCurrent()
        }
        loop.start(goal,galleryTask=true)
        runCurrent()
        assertEquals(category.id,loop.state.value.pending?.nodeId)
        interact(category.id,if (scroll) menu.copy(elements=listOf(heading,list)) else menu)
        if (scroll) {
            assertEquals(Action.SWIPE_UP,loop.state.value.pending?.action)
            interact(list.id,menu.copy(id=3),"scroll")
        }
        assertEquals(direction.id,loop.state.value.pending?.nodeId)
        interact(direction.id,dialog)
        assertEquals(3,loop.state.value.pending?.nodeId)
        interact(3,galleryDraft().copy(id=5,windowId=7))
        assertEquals(15,loop.state.value.pending?.nodeId)
        assertNull(memory.lookup(goal,source))
        val result = galleryList()
        interact(if (save) 15 else 2,result.copy(id=6,elements=result.elements.filter { listed || it.id != 4 }))
        assertTrue(loop.state.value.routineReturn)
        val learned = save && listed
        assertEquals(learned,log.events.any { it.first=="route_saved" })
        assertEquals(learned,memory.lookup(goal,source)!=null)
        val calls = model.requests.size
        val moved = category.copy(bounds=NodeBounds(50,580,900,680))
        device.current = source.copy(id=7,elements=listOf(source.elements.first(),moved))
        loop.start(goal,galleryTask=true)
        runCurrent()
        assertEquals(if (learned) "route_memory" else "model",log.trace("guide_presented").single()["source"])
        assertEquals(if (learned) calls else calls+1,model.requests.size)
        assertEquals(moved.bounds,loop.state.value.target)
        if (learned) {
            device.current = device.current.copy(id=8,elements=listOf(source.elements.first().copy(label="추천 동작"),moved))
            loop.start(goal,galleryTask=true)
            runCurrent()
            assertEquals("model",log.trace("guide_presented").single()["source"])
            assertEquals(calls+1,model.requests.size)
        }
    }

    @Test fun gallerySaveThenNameAndListEndsGuidanceWithoutStartingAnotherRoutine() = runTest {
        val device = Device(galleryDraft())
        val model = Model { _,_ -> error("Unexpected model call") }
        val log = Recorder()
        val loop = AgentLoop(backgroundScope,model,device,log)
        loop.start("갤러리 앱 자동 회전",galleryTask=true)
        runCurrent()
        assertEquals(Phase.GUIDING,loop.state.value.phase)
        assertEquals(15,loop.state.value.pending?.nodeId)

        val done = routineNode(4,"","done_button").copy(role="LinearLayout")
        device.current = screen(2,GalleryRoutineGuide.PACKAGE,listOf(
            routineNode(1,"루틴 이름","edit_routine_name_category"),
            routineNode(2,"","edit_routine_name").copy(role="EditText",editable=true,hasInput=true),
            routineNode(3,"취소"),done,
            routineNode(5,"완료").copy(path=done.path+"/0",bounds=done.bounds,clickable=false)
        )).copy(windowId=5)
        loop.onObservation(device.current)
        advanceTimeBy(2000); runCurrent()
        assertEquals(Phase.GUIDING,loop.state.value.phase)
        assertEquals(done.id,loop.state.value.pending?.nodeId)
        assertEquals(done.bounds,loop.state.value.target)
        assertTrue("완료" in loop.state.value.message)

        device.current = galleryList()
        loop.onObservation(device.current)
        advanceTimeBy(2000); runCurrent()
        val end = loop.state.value
        assertEquals(Phase.COMPLETE,end.phase)
        assertTrue(end.routineReturn)
        assertEquals("루틴 안내가 끝났어요.",end.message)
        assertNull(end.pending)
        assertNull(end.target)
        device.spoken.clear()
        loop.repeat()
        assertEquals(listOf(end.message),device.spoken)
        assertEquals(2,log.trace("guide_presented").size)
        assertTrue(model.requests.isEmpty())
    }

    @Test fun unknownPanelAfterGallerySaveOffersReturnWithoutClaimingCompletion() = runTest {
        val device = Device(galleryDraft())
        val model = Model { _,_ -> error("Unexpected model call") }
        val loop = AgentLoop(backgroundScope,model,device,Recorder())
        loop.start("갤러리 앱 자동 회전",galleryTask=true)
        runCurrent()
        assertEquals(15,loop.state.value.pending?.nodeId)
        device.current = screen(2,GalleryRoutineGuide.PACKAGE,listOf(routineNode(1,"다른 화면"))).copy(windowId=5)
        loop.onObservation(device.current)
        advanceTimeBy(2000); runCurrent()
        val paused = loop.state.value
        assertEquals(Phase.PAUSED,paused.phase)
        assertTrue(paused.routineReturn)
        assertNotEquals("루틴 안내가 끝났어요.",paused.message)
        assertNull(paused.target)
        assertTrue(model.requests.isEmpty())
    }

    @Test fun movingSaveButtonGetsRecheckedAndUnreadableWindowOffersOnlyAnExit() = runTest {
        val moved = NodeBounds(400,1600,800,1700)
        val device = object : Device(galleryDraft()) {
            override suspend fun observe(): Observation {
                if (reads == 1) current = current.copy(id=2,elements=current.elements.map {
                    if (it.id == 15) it.copy(bounds=moved) else it
                })
                return super.observe()
            }
        }
        val log = Recorder()
        val loop = AgentLoop(backgroundScope,Model { _,_ -> error("Unexpected model call") },device,log)
        loop.start("갤러리 앱 자동 회전",galleryTask=true)
        advanceTimeBy(2000); runCurrent()
        assertEquals(moved,loop.state.value.target)
        assertEquals(1,log.trace("guide_presented").size)
        loop.onObservationUnavailable(ObservationUnavailable("active_root_unavailable"))
        val paused = loop.state.value
        assertTrue(paused.routineReturn)
        assertNull(paused.target)
        assertNull(paused.readIssue)
        loop.resume()
        runCurrent()
        assertSame(paused,loop.state.value)
    }

    @Test fun galleryListDuringSaveRevalidationCannotFinishAnUnshownGuide() = runTest {
        val device = object : Device(galleryDraft()) {
            override suspend fun observe(): Observation {
                if (reads == 1) current = galleryList()
                return super.observe()
            }
        }
        val log = Recorder()
        val loop = AgentLoop(backgroundScope,Model { _,_ -> error("Unexpected model call") },device,log)
        loop.start("갤러리 앱 자동 회전",galleryTask=true)
        advanceTimeBy(2000); runCurrent()
        assertTrue(device.reads >= 2)
        assertFalse(log.trace("guide_presented").any { it["nodeId"] == 15 })
        assertNotEquals(Phase.COMPLETE,loop.state.value.phase)
        assertFalse(loop.state.value.routineReturn)
    }

    @Test fun decisionTraceRecordsLookupAndPresentedTargetWithoutCopyingScreenText() = runTest {
        val app = "com.android.settings"
        val original = "휴대폰 글자 크기 설정을 열어 줘"
        val known = GoalIntent.resolve(original, app) as GoalIntent.Known
        val before = screen(pkg=app,nodes=listOf(node(label="글자 크기와 스타일")))
        val after = screen(id=2,pkg=app,nodes=listOf(node(label="글꼴 조절")))
        val memory = RouteMemory.inMemory()
        val call = ToolCall("first",Tool.GUIDE,"설정",snapshotId=before.id,nodeId=1,action=Action.TAP,
            instruction="항목을 눌러주세요.",expectedChange="글꼴 조절 화면")
        assertTrue(memory.commit(listOf(checkNotNull(memory.stage(original,before,call,after,known,allowLegacy=true)))))
        val log = Recorder()
        val model = Model { r,i -> guide(r,i) }
        var captured = 0
        var sessionStore: RouteMemory? = memory
        val loop = AgentLoop(backgroundScope,model,Device(before),log,routes=memory,
            sessionRoutes={ captured++; sessionStore })
        loop.start("휴대폰 글자 크기 화면에 들어가고 싶어요")
        runCurrent()
        assertEquals(1,captured)
        assertEquals(0,model.requests.size)
        assertEquals("known",log.trace("goal_resolution").single()["status"])
        assertEquals("font_menu",log.trace("goal_resolution").single()["rule"])
        val lookup = log.trace("route_lookup").single()
        assertEquals("matched",lookup["reason"])
        assertEquals("intent",lookup["matchMode"])
        assertEquals(1,lookup["candidateSteps"])
        assertEquals(1,lookup["targetMatches"])
        assertEquals("route_memory",log.trace("guide_presented").single()["source"])
        assertEquals(1,log.trace("guide_presented").single()["nodeId"])
        assertFalse(lookup.toString().contains("글자 크기와 스타일"))
        sessionStore = null
        loop.start(original)
        runCurrent()
        assertEquals(2,captured)
        assertEquals(1,model.requests.size)
        assertEquals("disabled",log.trace("route_lookup").single()["reason"])
        assertEquals("guide_engine",log.trace("guide_presented").single()["source"])
    }

    @Test fun decisionTraceRecordsOfferedAndChosenIntentOnlyAfterAnswer() = runTest {
        val log = Recorder()
        val model = Model { r,i -> guide(r,i) }
        val loop = AgentLoop(backgroundScope,model,Device(screen(pkg="com.android.settings")),log,RouteMemory.inMemory())
        loop.start("글자가 안 보이는데 어떻게 해?")
        runCurrent()
        assertEquals(0,model.requests.size)
        assertEquals("clarify",log.trace("goal_resolution").single()["status"])
        assertEquals("readability",log.trace("goal_resolution").single()["rule"])
        assertTrue(log.trace("route_lookup").isEmpty())
        loop.answer("화면 밝게 하기")
        runCurrent()
        assertEquals(listOf("clarify","clarified"),log.trace("goal_resolution").map { it["status"] })
        assertEquals("settings.brightness.increase",log.trace("goal_resolution").last()["intentKey"])
        assertFalse(log.trace("goal_resolution").last().containsKey("rule"))
        assertEquals("empty",log.trace("route_lookup").single()["reason"])
        assertEquals(1,model.requests.size)
    }

    @Test fun traceRecordsTheRecognizedKoreanRuleWithoutCopyingUserWords() = runTest {
        val log = Recorder()
        val loop = AgentLoop(backgroundScope,Model { _,i -> question(i) },Device(screen(pkg="com.android.settings")),log,RouteMemory.inMemory())
        loop.start("글씨 어떻게 키우더라? 아들이 알려줬었는데…")
        runCurrent()
        val hit = log.trace("goal_resolution").single()
        assertEquals("font_how",hit["rule"])
        assertEquals(setOf("status","snapshotId","elapsedMs","intentKey","rule"),hit.keys)
        assertFalse(hit.toString().contains("아들이"))
        loop.start("글씨는 키우지 말아 줘")
        runCurrent()
        val miss = log.trace("goal_resolution").single()
        assertEquals("unknown",miss["status"])
        assertEquals(setOf("status","snapshotId","elapsedMs"),miss.keys)
    }

    @Test fun assistantChooserRechecksAConfirmationAppearingBeforeTheFirstHint()=runTest{
        val before=screen()
        val after=screen(id=2,nodes=before.elements+node(2,"확인"))
        val device=object:Device(before){
            override fun observationRecovery(failure:ObservationUnavailable,lastScreen:Observation?)="직접 결정해 주세요."
        }
        val model=Model{request,index->
            if(index>1)throw ObservationUnavailable(AssistantPicker.CONFIRM)
            device.current=after
            guide(request,index).copy(guideSource=GuideSource.ASSISTANT_PICKER)
        }
        val recorder=Recorder()
        val loop=AgentLoop(backgroundScope,model,device,recorder)
        loop.start("도우미 설정");runCurrent()
        assertEquals(Phase.PAUSED,loop.state.value.phase)
        assertNull(loop.state.value.target)
        assertTrue(recorder.trace("guide_presented").isEmpty())
        assertTrue(loop.state.value.waitingForAssistantChoice)
        advanceTimeBy(15_500)
        runCurrent()
        assertTrue(loop.state.value.waitingForAssistantChoice)
        assertFalse(loop.completeVerified("previous-session","설정 완료"))
        assertTrue(loop.completeVerified(loop.state.value.sessionId,"설정 완료"))
        assertEquals(Phase.COMPLETE,loop.state.value.phase)
        assertFalse(loop.state.value.waitingForAssistantChoice)
        assertNull(loop.state.value.readIssue)
    }
    @Test fun assistantChoiceRemovesLocalPointerAndRejectsDelayedRecognition()=runTest {
        val device = Device(screen(pkg="com.android.permissioncontroller",nodes=emptyList()))
        val loop=AgentLoop(backgroundScope,Model{_,_->error("must not call AI")},device,Recorder())
        loop.start("도우미 설정",waitForUser="도우미 선택")
        loop.pause("글자 확인",AssistantPicker.UNAVAILABLE)
        val request=loop.state.value
        val target=NodeBounds(40,330,230,460)
        loop.localReadResult(request,"선택",device.current,target)
        assertEquals(target,loop.state.value.target)
        loop.pause("선택 대기",AssistantPicker.CONFIRM)
        loop.localReadResult(request,"늦은 응답",device.current,target)
        assertTrue(loop.state.value.waitingForAssistantChoice)
        assertNull(loop.state.value.target)
        loop.stop()
        assertFalse(loop.state.value.waitingForAssistantChoice)
        assertFalse(loop.completeVerified(request.sessionId,"설정 완료"))
    }
    @Test fun protectedFailureAfterAUserActionPreservesRecoveryInsteadOfGenericError()=runTest{
        val device=object:Device(screen()){
            override suspend fun observe():Observation {if(observeError)throw ObservationUnavailable("active_root_unavailable");return super.observe()}
            override fun observationRecovery(failure:ObservationUnavailable,lastScreen:Observation?)="이 화면은 읽을 수 없어요. 설정 후 뒤로가기로 돌아와주세요."
        }
        val model=Model{r,i->guide(r,i)};val recorder=Recorder();val loop=AgentLoop(backgroundScope,model,device,recorder)
        loop.start("설정");runCurrent();device.observeError=true;loop.userFinished();advanceTimeBy(600);runCurrent()
        assertEquals(Phase.PAUSED,loop.state.value.phase);assertTrue(loop.state.value.message.contains("읽을 수 없어요"));assertNull(loop.state.value.target);assertNull(loop.state.value.pending)
        assertEquals(1,model.requests.size);assertTrue(recorder.events.any{it.first=="observation_wait"})
        loop.resume();runCurrent();assertEquals(Phase.PAUSED,loop.state.value.phase);assertEquals(1,model.requests.size)
        device.observeError=false;loop.resume();runCurrent();assertEquals(Phase.GUIDING,loop.state.value.phase)
    }
    @Test fun verifiedCapabilityCompletionRejectsOldSessionsAndCancelsLateResponses()=runTest{
        val model=Model{_,i->delay(3000);question(i)};val device=Device(screen());val loop=AgentLoop(backgroundScope,model,device,Recorder())
        loop.start("첫 작업");runCurrent();val old=loop.state.value.sessionId
        loop.start("현재 작업");runCurrent();val current=loop.state.value.sessionId
        assertFalse(loop.completeVerified(old,"과거 결과"));assertEquals(Phase.THINKING,loop.state.value.phase)
        assertTrue(loop.completeVerified(current,"운영체제 확인 완료"));advanceTimeBy(4000);runCurrent()
        assertEquals(Phase.COMPLETE,loop.state.value.phase);assertEquals("운영체제 확인 완료",loop.state.value.message)
        assertFalse(loop.completeVerified(current,"중복 완료"))
        loop.stop();assertFalse(loop.completeVerified(current,"중단 후 결과"))
    }

    @Test fun `capability setup waits without model IO and resumes the same goal`() = runTest{
        val device=Device(screen());val model=Model{r,i->guide(r,i)};val log=Recorder();val loop=AgentLoop(backgroundScope,model,device,log)
        loop.start("마이크와 도우미 준비","권한 설정을 기다려요.");runCurrent()
        assertEquals(Phase.PAUSED,loop.state.value.phase);assertEquals(0,device.reads);assertTrue(model.requests.isEmpty())
        assertTrue(log.events.any{it.first=="waiting_capability_setup"})
        loop.resume();runCurrent();assertEquals("마이크와 도우미 준비",model.requests.single().goal)
    }
    @Test fun `plan and grounded guide arrive in one model request`() = runTest {
        val device=Device(screen());val log=Recorder();val plan=listOf(PlanStep("시간과 요일 조절","in_progress"),PlanStep("저장하고 결과 확인","pending"))
        val model=Model{r,i->guide(r,i).copy(plan=plan)};val loop=AgentLoop(backgroundScope,model,device,log)
        loop.start("조건에 맞게 설정");runCurrent()
        assertEquals(Phase.GUIDING,loop.state.value.phase);assertEquals(1,model.requests.size);assertEquals(plan,loop.state.value.plan)
        assertTrue(log.events.any{it.first=="plan_updated"});assertEquals(2,device.reads)
        loop.userFinished();advanceTimeBy(500);runCurrent()
        assertEquals(4,device.reads) // one post-action read plus mandatory grounding, without a duplicate pre-model read
        assertEquals(plan,model.requests.last().plan)
    }
    @Test fun `combined question keeps all user choices through the next turn`() = runTest {
        val plan=listOf(PlanStep("시간 선택","in_progress"),PlanStep("요일과 저장","pending"))
        val model=Model{r,i->if(i==1)question(i).copy(plan=plan)else guide(r,i)}
        val loop=AgentLoop(backgroundScope,model,Device(screen()),Recorder());loop.start("알람 설정");runCurrent()
        assertEquals(1,model.requests.size);loop.answer("평일 오전 7시 30분");runCurrent()
        assertEquals(2,model.requests.size)
        assertEquals(plan,model.requests.last().plan);assertEquals("평일 오전 7시 30분",model.requests.last().userAnswers.single().answer)
    }
    @Test fun `invalid combined plan and changed target cannot mutate the accepted plan`() = runTest {
        val device=Device(screen());val model=Model{r,i->when(i){
            1->guide(r,i).copy(plan=listOf(PlanStep("a","in_progress"),PlanStep("b","in_progress")))
            2->{device.current=screen(2,pkg="other.app");guide(r,i).copy(plan=listOf(PlanStep("invalid old screen","completed")))}
            else->question(i)}}
        val loop=AgentLoop(backgroundScope,model,device,Recorder());loop.start("현재 목표");runCurrent()
        assertEquals(Phase.QUESTION,loop.state.value.phase);assertTrue(loop.state.value.plan.isEmpty());assertNull(loop.state.value.target)
    }
    @Test fun `explicit observe result is consumed once without a second tree collection`() = runTest {
        val device=Device(screen());val model=Model{r,i->if(i==1)ToolCall("o1",Tool.OBSERVE,"화면 재확인")else question(i)}
        val loop=AgentLoop(backgroundScope,model,device,Recorder());loop.start("현재 화면 확인");runCurrent()
        assertEquals(2,device.reads);assertEquals(2,model.requests.size);assertEquals(Phase.QUESTION,loop.state.value.phase)
    }

    @Test fun `input waits for explicit completion and retains goal`() = runTest {
        val device=Device(screen(nodes=listOf(node(editable=true)))); val log=Recorder()
        val model=Model { r,i -> if(i==1) guide(r,i,Action.INPUT) else question(i) }
        val loop=AgentLoop(backgroundScope,model,device,log)
        loop.start("메시지 작성하기");runCurrent()
        device.current=device.current.copy(id=2,elements=listOf(node(editable=true).copy(hasInput=true)))
        loop.onInteraction(UserInteraction(1,"sample.app",4,"0/1","sample:id/control","text"));runCurrent()
        assertEquals(Phase.GUIDING,loop.state.value.phase);assertEquals(1,model.requests.size)
        loop.userFinished();runCurrent()
        assertEquals(2,model.requests.size)
        assertEquals(StepFeedback.PRAISE,loop.state.value.stepFeedback)
        advanceTimeBy(900);runCurrent()
        assertEquals(Phase.QUESTION,loop.state.value.phase)
        assertEquals("메시지 작성하기",model.requests.last().goal)
        assertEquals("user_confirmed_action",model.requests.last().history.single().result.status)
    }
    @Test fun `unrelated content change does not cancel an in-flight model response`() = runTest {
        val deferred=CompletableDeferred<ToolCall>();val device=Device(screen());val log=Recorder()
        val model=Model {_,_->deferred.await()};val loop=AgentLoop(backgroundScope,model,device,log)
        loop.start("검색하기");runCurrent()
        val original=model.requests.single()
        device.current=screen(2,nodes=listOf(node(),node(2,"새 배너")))
        loop.onObservation(device.current)
        deferred.complete(guide(original,1));runCurrent()
        assertEquals(Phase.GUIDING,loop.state.value.phase);assertEquals(1,model.requests.size)
        assertEquals(node().bounds,loop.state.value.target)
    }
    @Test fun `late response cannot revive a paused session`() = runTest {
        val deferred=CompletableDeferred<ToolCall>();val device=Device(screen())
        val model=Model {_,_->withContext(NonCancellable){deferred.await()}}
        val loop=AgentLoop(backgroundScope,model,device,Recorder())
        loop.start("검색하기");runCurrent();val request=model.requests.single()
        loop.pause();deferred.complete(guide(request,1));runCurrent()
        assertEquals(Phase.PAUSED,loop.state.value.phase);assertNull(loop.state.value.target)
        assertTrue(device.spoken.isEmpty())
    }
    @Test fun `changed window rejects old target and returns failure to model`() = runTest {
        val device=Device(screen());val log=Recorder()
        val model=Model {r,i->if(i==1){device.current=screen(2,pkg="other.app");guide(r,i)}else question(i)}
        val loop=AgentLoop(backgroundScope,model,device,log)
        loop.start("검색하기");runCurrent()
        assertEquals(Phase.QUESTION,loop.state.value.phase)
        assertEquals("tool_error",model.requests.last().history.single().result.status)
        assertNull(loop.state.value.target)
    }
    @Test fun `question answer returns to the same goal and plan`() = runTest {
        val model=Model {_,i->when(i){1->ToolCall("c1",Tool.UPDATE_PLAN,"전체 계획",plan=listOf(PlanStep("알람 시간 결정","in_progress"),PlanStep("저장","pending")));else->question(i)}}
        val loop=AgentLoop(backgroundScope,model,Device(screen()),Recorder())
        loop.start("알람 맞추기");runCurrent();loop.answer("오전 7시");advanceTimeBy(500);runCurrent()
        assertEquals("알람 맞추기",model.requests.last().goal)
        assertEquals(2,model.requests.last().plan.size)
        assertEquals("오전 7시",model.requests.last().history.last().result.answer)
    }
    @Test fun `legacy open app is redirected to manual navigation and never launched`() = runTest {
        val device=Device(screen());val model=Model {_,i->if(i==1)ToolCall("c1",Tool.OPEN_APP,"앱 선택",packageName="sample.clock",instruction="시계를 열어주세요.")else question(i)}
        val log=Recorder();val loop=AgentLoop(backgroundScope,model,device,log)
        loop.start("알람 맞추기");runCurrent();assertEquals(0,device.opened)
        assertEquals(Phase.QUESTION,loop.state.value.phase)
        assertEquals("manual_app_navigation_required",log.results().first().status)
        assertEquals("sample.app",model.requests.last().screen.packageName)
        loop.userFinished();runCurrent();assertEquals(0,device.opened)
    }
    @Test fun `more than eight user steps continue without resetting goal`() = runTest {
        val device=Device(screen());val model=Model{r,i->guide(r,i)};val loop=AgentLoop(backgroundScope,model,device,Recorder())
        loop.start("긴 작업");runCurrent()
        repeat(11){loop.userFinished();advanceTimeBy(500);runCurrent()}
        assertEquals(12,model.requests.size);assertEquals(Phase.GUIDING,loop.state.value.phase)
        assertTrue(model.requests.all{it.goal=="긴 작업"})
    }
    @Test fun `model final claim without evidence never completes`() = runTest {
        val model=Model{r,i->ToolCall("c$i",Tool.FINISH,"끝남",snapshotId=r.screen.id)}
        val loop=AgentLoop(backgroundScope,model,Device(screen()),Recorder())
        loop.start("메시지 전송");runCurrent();assertEquals(Phase.ERROR,loop.state.value.phase)
    }
    @Test fun `completion evidence is revalidated in the current screen`() = runTest {
        val device=Device(screen());val model=Model{r,i->if(i==1){device.current=screen(2,pkg="other.app");ToolCall("c1",Tool.FINISH,"결과",r.screen.id,evidenceNodeIds=listOf(1))}else question(i)}
        val loop=AgentLoop(backgroundScope,model,device,Recorder());loop.start("설정 확인");runCurrent()
        assertEquals(Phase.QUESTION,loop.state.value.phase);assertEquals("tool_error",model.requests.last().history.last().result.status)
    }
    @Test fun `pause during post-action observation records interruption instead of losing the action`() = runTest {
        val log=Recorder();val model=Model{r,i->guide(r,i)};val loop=AgentLoop(backgroundScope,model,Device(screen()),log)
        loop.start("검색");runCurrent();loop.userFinished();loop.pause();advanceTimeBy(600);runCurrent()
        assertEquals(Phase.PAUSED,loop.state.value.phase)
        assertEquals("interrupted",log.results().last().status)
        assertEquals(1,log.results().size)
    }
    @Test fun `timeout produces a retryable error state`() = runTest {
        val model=Model{_,_->delay(60000);question(1)};val loop=AgentLoop(backgroundScope,model,Device(screen()),Recorder())
        loop.start("검색");runCurrent();advanceTimeBy(46000);runCurrent()
        assertEquals(Phase.ERROR,loop.state.value.phase)
    }
    @Test fun `a replaced request cannot log its late timeout in the new session`() = runTest {
        val log=Recorder()
        val model=Model{_,index->
            if(index==1)withContext(NonCancellable){withTimeout(50){awaitCancellation()}}
            else question(index)
        }
        val loop=AgentLoop(backgroundScope,model,Device(screen()),log)
        loop.start("첫 요청")
        runCurrent()
        loop.start("두 번째 요청")
        advanceTimeBy(60)
        runCurrent()
        assertEquals("두 번째 요청",loop.state.value.goal)
        assertEquals(Phase.QUESTION,loop.state.value.phase)
        assertFalse(log.events.any{it.first=="timeout"})
    }
    @Test fun `input cleared and screen change alone never finish a task`() = runTest {
        val device=Device(screen(nodes=listOf(node(editable=true).copy(hasInput=true))))
        val loop=AgentLoop(backgroundScope,Model{r,i->guide(r,i,Action.INPUT)},device,Recorder())
        loop.start("문자 보내기");runCurrent()
        loop.onObservation(screen(2,nodes=listOf(node(editable=true).copy(hasInput=false))))
        assertEquals(Phase.GUIDING,loop.state.value.phase)
    }

    @Test fun `a sent message can complete with stable repeated chat rows and dismiss cleanly`() = runTest {
        val app = "com.kakao.talk"
        val send = node(label="전송").copy(resource="$app:id/send_button_layout")
        val input = node(2,editable=true).copy(resource="$app:id/message_edit_text",hasInput=true)
        val oldMessage = node(3,"메시지 본문 숨김").copy(resource="$app:id/message",role="TextView",clickable=false)
        val newMessage = oldMessage.copy(id=4,path="0/4",bounds=NodeBounds(620,250,1040,350))
        val before = screen(pkg=app,nodes=listOf(send,input,oldMessage))
        val sent = before.copy(id=2,visualGeneration=2,elements=listOf(input.copy(hasInput=false),oldMessage,newMessage))
        val device = Device(before)
        val recorder = Recorder()
        val model = Model { request, index ->
            if (index == 1) guide(request,index)
            else ToolCall("done",Tool.FINISH,"보낸 메시지가 채팅에 표시됐어요.",request.screen.id,
                evidenceNodeIds=listOf(newMessage.id))
        }
        val loop = AgentLoop(backgroundScope,model,device,recorder)
        loop.start("카카오톡에서 나에게 메시지 보내기")
        runCurrent()
        // KakaoTalk can replace the send control without reporting a source click.
        device.current = sent.copy(id=3)
        loop.onObservation(sent)
        advanceTimeBy(500)
        runCurrent()

        assertEquals(Phase.COMPLETE,loop.state.value.phase)
        assertEquals(listOf("content_changed","completed_with_evidence"), recorder.results().map { it.status })
        assertEquals(2,model.requests.size)
        loop.stop()
        assertEquals(Phase.STOPPED,device.rendered.phase)
        assertEquals("completed",recorder.events.last().first)
    }
    @Test fun `same resource on another row does not consume the guide`() = runTest {
        val device=Device(screen(nodes=listOf(node(),node(2,"다른 항목"))))
        val model=Model{r,i->guide(r,i)};val loop=AgentLoop(backgroundScope,model,device,Recorder())
        loop.start("검색");runCurrent()
        loop.onInteraction(UserInteraction(1,"sample.app",4,"0/2","sample:id/control","click"));runCurrent()
        assertEquals(Phase.GUIDING,loop.state.value.phase);assertEquals(1,model.requests.size)
    }
    @Test fun `new session cancels old results and preserves new goal`() = runTest {
        val deferred=CompletableDeferred<ToolCall>();val model=Model{_,i->if(i==1)withContext(NonCancellable){deferred.await()}else question(i)}
        val loop=AgentLoop(backgroundScope,model,Device(screen()),Recorder())
        loop.start("옛 목표");runCurrent();loop.start("새 목표");runCurrent();deferred.complete(question(1));runCurrent()
        assertEquals("새 목표",loop.state.value.goal);assertEquals(Phase.QUESTION,loop.state.value.phase)
    }
    @Test fun `rejected model shape returns explicit feedback without losing goal`() = runTest {
        val model=Model{r,i->if(i==1)throw ModelOutputFailure("invalid_json")else guide(r,i)}
        val loop=AgentLoop(backgroundScope,model,Device(screen()),Recorder())
        loop.start("검색하기");runCurrent()
        assertEquals(Phase.GUIDING,loop.state.value.phase)
        assertEquals("invalid_json",model.requests.last().lastModelError)
        assertEquals("검색하기",model.requests.last().goal)
    }
    @Test fun `model rejection retries are bounded`() = runTest {
        val model=Model{_,_->throw ModelOutputFailure("invalid_json")}
        val loop=AgentLoop(backgroundScope,model,Device(screen()),Recorder())
        loop.start("검색하기");runCurrent()
        assertEquals(3,model.requests.size);assertEquals(Phase.ERROR,loop.state.value.phase)
    }
    @Test fun `user choices survive after their original exchange leaves the rolling history`() = runTest {
        val model=Model{r,i->if(i==1)question(i)else guide(r,i)}
        val loop=AgentLoop(backgroundScope,model,Device(screen()),Recorder())
        loop.start("조건을 유지하는 긴 작업");runCurrent();loop.answer("오전 7시");advanceTimeBy(500);runCurrent()
        repeat(27){loop.userFinished();advanceTimeBy(500);runCurrent()}
        assertTrue(model.requests.last().omittedExchanges>0)
        assertEquals(UserAnswer("몇 시로 할까요?","오전 7시"),model.requests.last().userAnswers.single())
    }
    @Test fun `current visual result can finish when accessibility observation is incomplete`() = runTest {
        val device=Device(screen().copy(complete=false))
        val model=Model{r,i->if(i==1)ToolCall("capture",Tool.CAPTURE_SCREEN,"이미지 확인")else
            ToolCall("visual_done",Tool.FINISH,"이미지의 결과 확인",r.screen.id,region=NodeBounds(10,20,200,100),instruction="안내를 마쳤어요.")}
        val loop=AgentLoop(backgroundScope,model,device,Recorder());loop.start("공개 이미지 결과 확인");runCurrent()
        assertEquals(Phase.COMPLETE,loop.state.value.phase)
    }
    @Test fun `changed image cannot establish visual completion`() = runTest {
        val device=Device(screen().copy(complete=false))
        val model=Model{r,i->when(i){1->ToolCall("capture",Tool.CAPTURE_SCREEN,"이미지 확인");2->{device.current=device.current.copy(visualGeneration=2)
            ToolCall("visual_done",Tool.FINISH,"예전 이미지",r.screen.id,region=NodeBounds(10,20,200,100))};else->question(i)}}
        val loop=AgentLoop(backgroundScope,model,device,Recorder());loop.start("공개 이미지 결과 확인");runCurrent()
        assertEquals(Phase.QUESTION,loop.state.value.phase);assertEquals("tool_error",model.requests.last().history.last().result.status)
    }
    @Test fun `a complete new window wakes a click before the fallback and the next target is read live`() = runTest {
        val device = Device(screen())
        val model = Model { request, i -> guide(request, i) }
        val loop = AgentLoop(backgroundScope, model, device, Recorder())
        loop.start("검색")
        runCurrent()
        assertEquals(2, device.reads)
        loop.onInteraction(UserInteraction(1, "sample.app", 4, "0/1", "sample:id/control", "click"))
        advanceTimeBy(180)
        val changed = screen(id = 2).copy(windowId = 9)
        device.current = changed
        loop.onObservation(changed)
        runCurrent()
        assertEquals(2, model.requests.size)
        assertSame(changed, model.requests.last().screen)
        assertEquals(2, device.reads)
        // While the app shows its brief praise, the result vanishes. Reject the model's stale target.
        device.current = changed.copy(id = 3, elements = emptyList())
        advanceTimeBy(850)
        runCurrent()
        assertEquals("tool_error", model.requests[2].history.last().result.status)
        assertNull(loop.state.value.target)
    }

    @Test fun `old incomplete and same-window reads cannot wake a click`() = runTest {
        val device = Device(screen())
        val model = Model { request, i -> guide(request, i) }
        val loop = AgentLoop(backgroundScope, model, device, Recorder())
        loop.start("검색")
        runCurrent()
        loop.onInteraction(UserInteraction(1, "sample.app", 4, "0/1", "sample:id/control", "click"))
        val changed = screen(id = 2).copy(windowId = 9)
        loop.onObservation(changed.copy(id = 1))
        loop.onObservation(changed.copy(complete = false))
        loop.onObservation(changed.copy(windowId = 4))
        advanceTimeBy(449)
        runCurrent()
        assertEquals(1, model.requests.size)
        assertEquals(2, device.reads)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(3, device.reads)
        assertEquals(Phase.GUIDING, loop.state.value.phase)
        assertEquals(1, model.requests.size)
    }

    @Test fun `new window during user wait returns an interruption result and preserves the goal`() = runTest {
        val device=Device(screen());val model=Model{r,i->if(i==1)guide(r,i)else question(i)}
        val loop=AgentLoop(backgroundScope,model,device,Recorder());loop.start("원래 목표");runCurrent()
        device.current=device.current.copy(id=2,windowId=9,packageName="public.popup")
        loop.onObservation(device.current);runCurrent()
        assertEquals(2, device.reads)
        assertEquals(Phase.QUESTION,loop.state.value.phase)
        assertEquals("screen_changed",model.requests.last().history.last().result.status)
        assertEquals("원래 목표",model.requests.last().goal)
    }

    private fun routeScreen(id: Long, title: String, window: Int = 4) =
        screen(id, "com.android.settings", listOf(node(label = title))).copy(windowId = window)

    private fun finishAt(request: AgentRequest, index: Int) = ToolCall("f$index", Tool.FINISH, "결과 확인",
        request.screen.id, instruction = "안내를 마쳤어요.", evidenceNodeIds = listOf(request.screen.elements.first().id))

    @Test fun manuallyConfirmingWithoutClickNeverLearnsEvenAfterValidCompletion() = runTest {
        val source = routeScreen(1, "글자 크기와 스타일")
        val destination = routeScreen(2, "글꼴", window = 7)
        val goal = "디스플레이에서 글꼴 메뉴 열어줘"
        val memory = RouteMemory.inMemory()
        val device = Device(source)
        val model = Model { r, i -> if (r.screen.id == 1L) guide(r, i) else finishAt(r, i) }
        val recorder = Recorder()
        val loop = AgentLoop(backgroundScope, model, device, recorder, memory)
        loop.start(goal)
        runCurrent()
        assertNotNull("Fixture is eligible for a genuinely observed transition",
            memory.stage(goal, source, loop.state.value.pending!!, destination))
        device.current = destination
        loop.userFinished()
        advanceUntilIdle()
        advanceTimeBy(600)
        runCurrent()
        assertEquals(Phase.COMPLETE, loop.state.value.phase)
        assertNull(memory.lookup(goal, source))
        assertFalse(recorder.events.any { it.first == "route_saved" })
    }

    @Test fun pausingAfterAnObservedClickDropsProvisionalRouteEvenIfResumeFinishes() = runTest {
        val source = routeScreen(1, "글자 크기와 스타일")
        val destination = routeScreen(2, "글꼴", window = 7)
        val goal = "디스플레이에서 글꼴 메뉴 열어줘"
        val memory = RouteMemory.inMemory()
        val device = Device(source)
        val model = Model { r, i ->
            if (r.screen.id == 1L) guide(r, i)
            else {
                if (i == 2) delay(3_000)
                finishAt(r, i)
            }
        }
        val loop = AgentLoop(backgroundScope, model, device, Recorder(), memory)
        loop.start(goal)
        runCurrent()
        loop.onInteraction(UserInteraction(1, source.packageName, source.windowId, "0/1", null, "click"))
        device.current = destination
        loop.onObservation(destination)
        runCurrent()
        assertEquals(2, model.requests.size)
        loop.pause()
        loop.resume()
        runCurrent()
        assertEquals(Phase.COMPLETE, loop.state.value.phase)
        assertNull(memory.lookup(goal, source))
    }

    @Test fun sourceChangingBetweenLookupAndDrawReplansOnTheNewScreenWithoutShowingTheOldGuide() = runTest {
        val source = routeScreen(1, "글자 크기와 스타일")
        val destination = routeScreen(2, "글꼴", window = 7)
        val changed = routeScreen(3, "화면 모드")
        val goal = "디스플레이에서 글꼴 메뉴 열어줘"
        val memory = RouteMemory.inMemory()
        val request = AgentRequest(goal, emptyList(), source, emptyList(), 0, null)
        val step = requireNotNull(memory.stage(goal, source, guide(request, 1), destination))
        assertTrue(memory.commit(listOf(step)))
        val device = object : Device(source) {
            override suspend fun observe(): Observation {
                if (reads > 0) current = changed
                return super.observe()
            }
        }
        val recorder = Recorder()
        val model = Model { _, i -> question(i) }
        val loop = AgentLoop(backgroundScope, model, device, recorder, memory)
        loop.start(goal)
        runCurrent()
        assertSame(changed, model.requests.single().screen)
        assertEquals(Phase.QUESTION, loop.state.value.phase)
        assertNull(memory.lookup(goal, source))
        assertTrue(recorder.events.any { it.first == "route_invalid" })
        assertFalse(recorder.events.any { it.first == "route_hit" })
    }

    @Test fun publicCategoryReplaysAfterVerifiedCheckoutWhilePaymentStepsAlwaysUseModel() = runTest {
        val goal = "치킨을 주문하고 싶어요"
        fun page(id: Long, window: Int, nodes: List<Element>) =
            screen(id, "sample.food", nodes).copy(windowId = window)
        val home = page(1, 4, listOf(node(label = "치킨")))
        val category = page(2, 5, listOf(node(label = "주문하기")))
        val checkout = page(3, 6, listOf(node(label = "결제하기"),
            node(id = 2, label = "결제 정보").copy(clickable = false, role = "TextView")))
        val receipt = page(4, 7, listOf(node(label = "주문 접수").copy(clickable = false, role = "TextView")))
        val device = Device(home)
        val model = Model { r, i ->
            if (r.screen.windowId == receipt.windowId) finishAt(r, i) else guide(r, i)
        }
        val memory = RouteMemory.inMemory()
        val log = Recorder()
        val loop = AgentLoop(backgroundScope, model, device, log, memory)
        fun clickTo(to: Observation, serial: Long) {
            val from = device.current
            loop.onInteraction(UserInteraction(serial, from.packageName, from.windowId, "0/1", null, "click"))
            device.current = to
            loop.onObservation(to)
            runCurrent()
            advanceTimeBy(900)
            runCurrent()
        }
        loop.start(goal)
        runCurrent()
        clickTo(category, 1)
        clickTo(checkout, 2)
        clickTo(receipt, 3)
        assertEquals(Phase.COMPLETE, loop.state.value.phase)
        assertTrue(log.events.any { it.first == "route_saved" })
        assertNotNull(memory.lookup(goal, home))
        assertNull(memory.lookup(goal, category))
        assertNull(memory.lookup(goal, checkout))

        device.current = home.copy(id = 5)
        val calls = model.requests.size
        loop.start(goal)
        runCurrent()
        assertEquals(calls, model.requests.size)
        assertTrue(log.events.any { it.first == "route_hit" })
        clickTo(category.copy(id = 6), 4)
        assertEquals(calls + 1, model.requests.size)
        assertEquals(category.windowId, model.requests.last().screen.windowId)
    }

    @Test fun unidentifiedClickNeedsOneFreshClickMatchingNewTypedMenuAndNativeFinish() = runTest {
        val title = "글자 크기와 스타일"
        val source = routeScreen(1, title)
        val goal = "글꼴 고르는 메뉴 열어줘"
        val heading = node(label = title).copy(clickable = false, role = "TextView", resource = "android:id/action_bar_title")
        val destination = routeScreen(2, title, window = 7).copy(elements = listOf(heading))
        val unbound = UserInteraction(1, source.packageName, source.windowId, null, null, "click", unidentifiedClick = true)
        for (case in listOf("positive", "no_click", "old_click", "different_click", "two_clicks", "changed_source", "ordinary_text", "more_steps")) {
            val device = Device(source)
            val log = Recorder()
            val memory = RouteMemory.inMemory()
            val model = Model { r, i ->
                when {
                    r.screen.windowId == source.windowId -> guide(r, i)
                    case == "more_steps" -> question(i)
                    else -> finishAt(r, i)
                }
            }
            val loop = AgentLoop(backgroundScope, model, device, log, memory)
            loop.start(goal)
            runCurrent()
            when (case) {
                "no_click" -> Unit
                "old_click" -> loop.onInteraction(unbound.copy(clickAgeMs = 1_001L))
                "different_click" -> loop.onInteraction(unbound.copy(path = "0/999", unidentifiedClick = false))
                "two_clicks" -> {
                    loop.onInteraction(unbound)
                    loop.onInteraction(unbound.copy(serial = 2))
                }
                else -> loop.onInteraction(unbound)
            }
            if (case == "positive" || case == "changed_source") {
                val elements = if (case == "positive") source.elements else source.elements + node(2, "다른 공개 메뉴")
                device.current = source.copy(id = 2, elements = elements)
                loop.onObservation(device.current)
            }
            device.current = if (case == "ordinary_text") destination.copy(elements = listOf(heading.copy(resource = "sample:id/row_title"))) else destination.copy(id = 3)
            loop.onObservation(device.current)
            runCurrent()
            // Corroboration must not enter the 850ms step-praise hold.
            assertEquals(case, if (case == "more_steps") Phase.QUESTION else Phase.COMPLETE, loop.state.value.phase)
            assertTrue(case, model.requests.last().history.last().result.status == "screen_changed")
            if (case == "positive") {
                assertTrue(log.events.any { it.first == "route_saved" })
                assertNotNull(memory.lookup(goal, source))
                device.current = source.copy(id = 3)
                loop.start(goal)
                runCurrent()
                assertTrue(log.events.any { it.first == "route_hit" })
                loop.onInteraction(unbound.copy(serial = 2))
                device.current = destination.copy(id = 4)
                loop.onObservation(device.current)
                runCurrent()
                assertTrue(log.events.none { it.first == "route_invalid" })
                assertEquals(Phase.COMPLETE, loop.state.value.phase)
            } else {
                assertNull(case, memory.lookup(goal, source))
                assertFalse(case, log.events.any { it.first == "route_saved" })
            }
        }
    }
}
