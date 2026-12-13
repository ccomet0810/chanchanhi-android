package dev.ccomet.chanchanhi04.qa

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.UiAutomation
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.ccomet.chanchanhi04.BuildConfig
import dev.ccomet.chanchanhi04.MainActivity
import dev.ccomet.chanchanhi04.agent.Phase
import dev.ccomet.chanchanhi04.platform.AppRuntime
import dev.ccomet.chanchanhi04.platform.GalleryHome
import dev.ccomet.chanchanhi04.research.ExperimentTime
import dev.ccomet.chanchanhi04.research.TaskExperiment
import dev.ccomet.chanchanhi04.ui.ChanchanhiTheme
import dev.ccomet.chanchanhi04.ui.ExperimentFlow
import dev.ccomet.chanchanhi04.ui.Foundation
import dev.ccomet.chanchanhi04.ui.NativeSheetHeader
import dev.ccomet.chanchanhi04.ui.addRoutineReturn
import dev.ccomet.chanchanhi04.ui.nativeGuidancePanel
import dev.ccomet.chanchanhi04.ui.nativeGuidanceWindow
import dev.ccomet.chanchanhi04.ui.InterfaceModePage
import dev.ccomet.chanchanhi04.ui.ParticipantNamePage
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** Opt-in practice harness. The participant, settings, clock and guidance callbacks are fixtures. */
@RunWith(AndroidJUnit4::class)
class TaskExperimentDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var automation: UiAutomation
    private lateinit var host: MainActivity
    private lateinit var mode: String

    private fun ui(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun nodes(): List<AccessibilityNodeInfo> {
        automation.clearCache()
        val result = mutableListOf<AccessibilityNodeInfo>()
        fun visit(node: AccessibilityNodeInfo?) {
            if (node == null || node.packageName?.toString() != context.packageName) return
            if (node.isVisibleToUser) result.add(node)
            repeat(node.childCount) { visit(node.getChild(it)) }
        }
        visit(automation.rootInActiveWindow)
        return result
    }

    private fun AccessibilityNodeInfo.matches(label: String) =
        text?.toString()?.lineSequence()?.any { it == label } == true || contentDescription?.toString() == label

    private fun await(description: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 12_000
        while (SystemClock.uptimeMillis() < end) {
            if (condition()) return
            Thread.sleep(90)
        }
        capture("failure")
        error("$mode: $description. Visible: " + nodes().mapNotNull { it.text ?: it.contentDescription }.joinToString())
    }

    private fun visible(label: String) = await(label) { nodes().any { it.matches(label) } }

    private fun checkConsentPaging() {
        // A clipped node ends at the viewport edge. A gap below the last row means
        // the whole consent choice is visible, regardless of screen size or scale.
        await("Show the participation button once the last consent row fits") {
            val page = nodes()
            val more = page.any { it.matches("아래 내용 보기") }
            val label = page.firstOrNull { it.matches("개인정보 수집과 연구 참여에 동의해요") }
            val row = label?.let { generateSequence(it) { n -> n.parent }.firstOrNull { n -> n.isCheckable } }
            val viewport = row?.let { generateSequence(it) { n -> n.parent }.firstOrNull { n -> n.isScrollable } }
            if (row != null && viewport != null) {
                val bounds = android.graphics.Rect().also(row::getBoundsInScreen)
                val visibleArea = android.graphics.Rect().also(viewport::getBoundsInScreen)
                if (!bounds.isEmpty && bounds.bottom < visibleArea.bottom)
                    assertFalse("Paging must not reveal only blank space", more)
            }
            if (more) {
                click("아래 내용 보기")
                automation.waitForIdle(250, 2_000)
            }
            !more
        }
    }

    private fun back() {
        assertTrue(automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
        instrumentation.waitForIdleSync()
        Thread.sleep(300)
    }

    private fun backKeepsTask(experiment: TaskExperiment, label: String) {
        val before = experiment.state.value
        back()
        visible(label)
        assertEquals(before, experiment.state.value)
        assertFalse(nodes().any {
            it.matches("참여를 그만할까요?") || it.matches("참여 중단 안내") || it.matches("참여 중단하기")
        })
    }

    // Both large type and a short display can move the field or action into the scrolling column.
    private fun act(label: String, find: (AccessibilityNodeInfo) -> Boolean, perform: (AccessibilityNodeInfo) -> Boolean) {
        var forward = true
        await(label) {
            val all = nodes()
            val target = all.firstOrNull(find)
            if (target != null) return@await perform(target)
            val container = all.firstOrNull { it.isScrollable && !it.isEditable }
            if (container != null) {
                val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                if (!container.performAction(action)) forward = !forward
                Thread.sleep(230)
            }
            false
        }
        instrumentation.waitForIdleSync()
        Thread.sleep(180)
    }

    private fun click(label: String) = act(label, { it.matches(label) }) { node ->
        var button = node
        while (!button.isClickable) button = button.parent ?: return@act false
        button.isEnabled && button.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun enter(text: String) {
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        act("text field", { it.isEditable }) { it.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) }
        await("entered text") { nodes().any { it.isEditable && it.text?.contains(text) == true } }
    }

    /** Capture only this window, excluding the system keyboard, notifications and other applications. */
    private fun capture(name: String) {
        instrumentation.waitForIdleSync()
        Thread.sleep(350)
        val view = host.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val done = CountDownLatch(1)
        var result = PixelCopy.ERROR_UNKNOWN
        PixelCopy.request(host.window, bitmap, { code -> result = code; done.countDown() }, Handler(Looper.getMainLooper()))
        check(done.await(4, TimeUnit.SECONDS) && result == PixelCopy.SUCCESS) { "Capture failed: $result" }
        try {
            val directory = File(context.getExternalFilesDir(null), "experiment-checks").apply { mkdirs() }
            File(directory, "$mode-$name.png").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun threeTasksInBothModes() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("runTaskExperiment") == "true")
        assumeTrue(BuildConfig.BUILD_TYPE == "practice" && context.packageName.endsWith(".practice"))
        check(!context.getSystemService(KeyguardManager::class.java).isKeyguardLocked)
        automation = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        ui { AppRuntime.initialize(context) }
        check(AppRuntime.loop.state.value.phase in setOf(Phase.IDLE, Phase.STOPPED, Phase.COMPLETE))
        val owner = AppRuntime.study.state.value
        val monitor = instrumentation.addMonitor(MainActivity::class.java.name, null, false)
        try {
            context.startActivity(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            host = monitor.waitForActivityWithTimeout(12_000) as? MainActivity ?: error("Missing MainActivity")
            exercise(compact = true)
            exercise(compact = false)
            checkLargeFontAndExistingSettings(1.45f)
            checkLargeFontAndExistingSettings(2f)
            assertEquals(owner, AppRuntime.study.state.value)
        } finally {
            if (::host.isInitialized) ui { host.setContent {}; host.finish() }
            instrumentation.removeMonitor(monitor)
        }
    }

    /** Exercise the real Android navigation separately from the in-activity survey fixtures. */
    @Test fun guidedStartActuallyOpensTheLauncher() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("runTaskExperiment") == "true")
        assumeTrue(BuildConfig.BUILD_TYPE == "practice" && context.packageName.endsWith(".practice"))
        check(!context.getSystemService(KeyguardManager::class.java).isKeyguardLocked)
        automation = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val monitor = instrumentation.addMonitor(MainActivity::class.java.name, null, false)
        try {
            context.startActivity(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            host = monitor.waitForActivityWithTimeout(12_000) as MainActivity
            mode = "guided-home"
            await("experiment foreground") {
                automation.clearCache()
                automation.rootInActiveWindow?.packageName?.toString() == context.packageName
            }
            lateinit var launchers: Set<String>
            ui { launchers = requireNotNull(GalleryHome.open(host)) }
            assertTrue(runBlocking {
                GalleryHome.awaitVisible(launchers) {
                    automation.clearCache()
                    automation.rootInActiveWindow?.packageName?.toString()
                }
            })
            await("experiment moved behind Home") { !host.hasWindowFocus() }
        } finally {
            if (::host.isInitialized) ui { host.finish() }
            instrumentation.removeMonitor(monitor)
        }
    }

    private fun exercise(compact: Boolean) {
        mode = if (compact) "compact" else "large"
        val elapsed = AtomicLong()
        val records = mutableMapOf<String, String>()
        val experiment = TaskExperiment(records::get, { key, raw -> records[key] = raw }) {
            val ms = elapsed.get()
            ExperimentTime(1_800_000_000_000 + ms, ms, 1)
        }
        val screenVisits = AtomicInteger()
        val disclosures = AtomicInteger()
        val done = AtomicBoolean()
        var screenReady by mutableStateOf(false)
        var assistantReady by mutableStateOf(false)
        var returning by mutableStateOf(false)
        val launches = mutableListOf<Int>()
        ui {
            host.setContent {
                ChanchanhiTheme {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        key(compact) {
                            val current by experiment.state.collectAsState()
                            val run = current
                            if (returning) {
                                // Render the real sheet in the practice activity without changing a phone routine.
                                Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                                    AndroidView(modifier = Modifier.fillMaxWidth(), factory = { context ->
                                        val padding = if (compact) Foundation.PanelPaddingDp else Foundation.GuidePanelPaddingDp
                                        val panel = nativeGuidancePanel(context,padding)
                                        panel.addRoutineReturn("루틴 안내가 끝났어요.",true,compact) { returning=false }
                                        nativeGuidanceWindow(context,NativeSheetHeader(context,{},{}),panel)
                                    })
                                }
                            } else if (run == null) ParticipantNamePage(compact = compact) { name ->
                                check(name == "공개 시험")
                                experiment.enroll("fixture-$mode", compact)
                            } else ExperimentFlow(
                                experiment, run, compact, screenReady, assistantReady,
                                onScreen = { _, pip ->
                                    assertEquals(!compact, pip)
                                    screenVisits.incrementAndGet()
                                }, onDetails = {}, onConsent = { disclosures.incrementAndGet() },
                                onLaunch = { task ->
                                    launches.add(task)
                                    experiment.guidanceStarted()
                                    elapsed.addAndGet(700)
                                    experiment.guideShown()
                                    returning = task == 3
                                    true
                                },
                                onStop = {}, onDone = { done.set(true) },
                            )
                        }
                    }
                }
            }
        }
        visible("이름을 알려 주세요")
        assertFalse(nodes().any { it.matches("참여 시작하기") })
        capture("01-join")
        enter("공개 시험")
        click("다음")
        visible("공개 시험님,")
        capture("11-consent")
        checkConsentPaging()
        click("이전")
        visible("이름을 알려 주세요")
        assertTrue(nodes().any { it.isEditable && it.text?.contains("공개 시험") == true })
        click("다음")
        visible("공개 시험님,")
        click("수집 항목과 보관 기간 보기")
        visible("어떤 정보를 쓰나요?")
        capture("02-details")
        click("확인했어요")
        click("개인정보 수집과 연구 참여에 동의해요")
        assertNull(experiment.state.value)
        click("참여 시작하기")
        visible("찬찬히 화면 안내 켜기")
        backKeepsTask(experiment, "찬찬히 화면 안내 켜기")
        assertFalse(nodes().any { it.matches("이 과제 건너뛰기") || it.matches("참여 그만하기") || it.matches("설정 열기") })
        capture("03-accessibility")
        if (compact) {
            click("혼자 시작하기")
            visible("시간 측정 중")
            assertEquals(0, screenVisits.get())
            elapsed.addAndGet(12_000)
            await("running clock") { nodes().any { it.matches("0분 12초") } }
            capture("12-solo-first")
        }
        click("하는 법 보기")
        visible("화면 안내 켜는 법")
        assertEquals(1, disclosures.get())
        back()
        visible("시간 측정 중")
        assertEquals("active", experiment.state.value?.phase)
        click("하는 법 보기")
        visible("화면 안내 켜는 법")
        assertEquals(1, disclosures.get())
        capture("04-help")
        elapsed.addAndGet(8_000)
        assertEquals(0,screenVisits.get())
        click("설정으로 이동하기")
        visible("작은 창으로 계속 볼까요?")
        capture("13-window")
        assertEquals(0,screenVisits.get())
        click(if(compact)"설정만 열기" else "작은 창으로 보기")
        await("return from help") { screenVisits.get() == 1 }
        ui { screenReady = true }
        visible("얼마나 어려웠나요?")
        click("어려웠어요")
        backKeepsTask(experiment, "얼마나 어려웠나요?")
        capture("05-rating")
        enter("메뉴를 찾기 어려웠어요")
        click("다음 과제로")

        visible("찬찬히를 디지털 어시스턴트로 설정하기")
        capture("06-assistant")
        click("안내 시작하기")
        await("assistant guidance") { experiment.state.value?.current?.guideShownAtMs == 700L }
        elapsed.addAndGet(9_300)
        ui { assistantReady = true }
        visible("얼마나 어려웠나요?")
        click("쉬웠어요")
        click("다음 과제로")

        visible("갤러리에서 사진을 볼 때만 자동 회전 켜기")
        capture("07-choice")
        click("일단 혼자 해 볼게요")
        visible("시간 측정 중")
        backKeepsTask(experiment, "시간 측정 중")
        assertEquals(listOf(2), launches)
        assertFalse(nodes().any { it.matches("완료했어요") })
        capture("08-solo")
        elapsed.addAndGet(30_000)
        click("찬찬히 안내받기")
        await("guidance after solo") { experiment.state.value?.current?.guideShownAtMs == 30_700L }
        assertEquals("active", experiment.state.value?.phase)
        visible("루틴 안내가 끝났어요.")
        visible("찬찬히로 돌아가기")
        assertFalse(nodes().any { it.matches("화면 다시 확인") || it.matches("완료했어요") })
        capture("08-return")
        click("찬찬히로 돌아가기")
        visible("다시 안내받기")
        assertEquals("active", experiment.state.value?.phase)
        assertNull(experiment.state.value?.current?.outcome)
        elapsed.addAndGet(9_300)
        visible("완료했어요")
        capture("08-confirm")
        click("완료했어요")
        visible("얼마나 어려웠나요?")
        click("매우 어려웠어요")
        enter("혼자 해 보다가 안내를 받았어요")
        capture("09-comment")
        click("응답 저장하기")
        visible("응답을 저장했어요")
        capture("10-complete")
        click("마치기")
        await("finish callback") { done.get() }

        val run = requireNotNull(experiment.state.value)
        File(context.getExternalFilesDir(null), "experiment-checks/$mode.json")
            .writeText(TaskExperiment.pending(records).single().toString())
        assertEquals(mode, run.mode)
        assertEquals("complete", run.phase)
        assertEquals(listOf(2, 3), launches)
        assertEquals(listOf("completed", "completed", "self_reported"), run.tasks.map { it.outcome })
        assertEquals(listOf(4, 2, 5), run.tasks.map { it.difficulty })
        assertEquals(listOf("메뉴를 찾기 어려웠어요", null, "혼자 해 보다가 안내를 받았어요"), run.tasks.map { it.comment })
        assertEquals(2, run.tasks[0].helpCount)
        assertEquals(if (compact) 12_000L else 0L, run.tasks[0].helpAtMs)
        assertEquals(if (compact) 20_000L else 8_000L, run.tasks[0].elapsedMs)
        assertEquals(10_000L, run.tasks[1].elapsedMs)
        assertEquals("solo", run.current.initialChoice)
        assertEquals(30_000L, run.current.guidedAtMs)
        assertEquals(40_000L, run.current.elapsedMs)
        val receipt = TaskExperiment.received(context, run)
        try {
            TaskExperiment.acknowledge(context, run.runId, run.revision - 1)
            assertFalse(runBlocking { withTimeout(3000) { receipt.first() } })
            TaskExperiment.acknowledge(context, run.runId, run.revision)
            assertTrue(runBlocking { withTimeout(3000) { receipt.first() } })
        } finally {
            // Only remove this test's fresh random receipt.
            context.getSharedPreferences("task-experiments-1", 0).edit().remove("ack-${run.runId}").apply()
        }
    }

    private fun checkLargeFontAndExistingSettings(fontScale:Float) {
        mode = if(fontScale==2f)"double" else "scaled"
        val records = mutableMapOf<String, String>()
        val experiment = TaskExperiment(records::get, { key, raw -> records[key] = raw }) {
            ExperimentTime(1_800_000_001_000, 1000, 1)
        }
        ui {
            host.setContent {
                ChanchanhiTheme {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                        val run by experiment.state.collectAsState()
                        val current=run
                        var entered by remember(experiment) { mutableStateOf(false) }
                        if(!entered) InterfaceModePage(null) { entered=true }
                        else if(current==null) ParticipantNamePage(compact=false,existingName="공개 시험") {
                            experiment.enroll("fixture-scaled",false)
                        }
                        else ExperimentFlow(experiment,current,false,true,true,
                            onScreen={_,_->error("Already enabled")},onDetails={},
                            onLaunch={true},onStop={},onDone={})
                    }
                }
            }
        }
        visible("큰 글씨 모드")
        capture("01-mode")
        click("큰 글씨 모드")
        visible("공개 시험님,")
        capture("11-consent")
        checkConsentPaging()
        click("개인정보 수집과 연구 참여에 동의해요")
        assertNull(experiment.state.value)
        click("참여 시작하기")
        click("화면 안내 사용하기")
        visible("얼마나 어려웠나요?")
        capture("02-rating")
        click("다음 과제로")
        click("다음으로")
        click("다음 과제로")
        visible("갤러리에서 사진을 볼 때만 자동 회전 켜기")
        visible("일단 혼자 해 볼게요")
        visible("찬찬히 안내받기")
        capture("03-choice")
        click("찬찬히 안내받기")
        visible("완료했어요")
        capture("04-return")
        click("완료했어요")
        click("매우 어려웠어요")
        click("응답 저장하기")
        visible("응답을 저장했어요")
        val tasks=requireNotNull(experiment.state.value).tasks
        assertTrue(tasks.take(2).all { it.outcome=="already_enabled" && it.elapsedMs==null && it.difficulty==null })
        assertEquals("guided",tasks.last().initialChoice)
        assertNull(tasks.last().guideShownAtMs)
    }
}
