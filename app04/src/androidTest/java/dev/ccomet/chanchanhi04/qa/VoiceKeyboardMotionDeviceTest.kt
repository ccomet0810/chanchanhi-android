package dev.ccomet.chanchanhi04.qa

import android.app.KeyguardManager
import android.app.UiAutomation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.ccomet.chanchanhi04.MainActivity
import dev.ccomet.chanchanhi04.ui.*
import dev.ccomet.chanchanhi04.voice.VoicePhase
import dev.ccomet.chanchanhi04.voice.VoiceState
import dev.ccomet.chanchanhi04.voice.NoSpeechMessage
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in host-only UI checks with a public draft. Does not run the agent or change OS settings. */
@RunWith(AndroidJUnit4::class)
class VoiceKeyboardMotionDeviceTest {
    private val i = InstrumentationRegistry.getInstrumentation()
    private val context = i.targetContext
    private lateinit var automation: UiAutomation
    private val hint = "하고 싶은 일을 적어주세요"
    private val draft = "가나다라 마바사아"

    private class HostState(initial:TextFieldValue) {
        val editor = mutableStateOf(initial)
        val issue = mutableStateOf("")
        val focus = FocusRequester()
        val focused = AtomicBoolean(false)
        val sheet = AtomicReference<androidx.compose.ui.geometry.Rect>()
        var keyboard: SoftwareKeyboardController? = null
        var host: MainActivity? = null
    }

    private fun prepare() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("runVoiceKeyboardUI") == "true")
        check(!context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) { "Owner must unlock the phone" }
        automation = i.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).apply {
            serviceInfo = serviceInfo.apply {
                flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            }
        }
    }

    private fun await(message: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 10000
        while (SystemClock.uptimeMillis() < end) {
            if (condition()) return
            Thread.sleep(40)
        }
        error(message)
    }

    private fun nodes(): List<AccessibilityNodeInfo> {
        automation.clearCache()
        val all = mutableListOf<AccessibilityNodeInfo>()
        fun visit(node: AccessibilityNodeInfo?) {
            node ?: return
            all += node
            repeat(node.childCount) { visit(node.getChild(it)) }
        }
        visit(automation.rootInActiveWindow)
        return all
    }

    private fun hasLabel(node: AccessibilityNodeInfo, label: String) =
        node.text?.toString() == label || node.contentDescription?.toString() == label

    private fun shown(label: String) = nodes().any { it.isVisibleToUser && hasLabel(it, label) }
    private fun ime() = automation.windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
    private fun screenshot(name: String) {
        val directory = File(context.getExternalFilesDir(null), "voice-keyboard-checks").apply { mkdirs() }
        automation.takeScreenshot()?.let { bitmap ->
            File(directory, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }

    private fun withPanel(fontScale: Float = 1f, maxHeightDp: Int? = null,
        emptyDraft: Boolean = false, compact: Boolean = false, block: (HostState) -> Unit) {
        prepare()
        val state = HostState(if(emptyDraft)TextFieldValue()else TextFieldValue(draft,TextRange(2,4)))
        val scenario = ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java))
        try {
            scenario.onActivity { host ->
                state.host = host
                host.setContent {
                    ChanchanhiTheme {
                        val keyboard = LocalSoftwareKeyboardController.current
                        SideEffect { state.keyboard = keyboard }
                        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(Foundation.SheetMarginDp.dp), contentAlignment = Alignment.BottomCenter) {
                            val density = LocalDensity.current
                            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                                VoiceInputLayout({}, {}, Modifier.fillMaxSize(), compact = compact) {
                                    val phase = if (state.issue.value.isBlank()) VoicePhase.TEXT else VoicePhase.ERROR
                                    val voice = VoiceState(phase, state.editor.value.text, state.issue.value)
                                    val ready = state.editor.value.text.isNotBlank()
                                    val panel = Modifier.widthIn(max = Foundation.MaxWidthDp.dp).fillMaxWidth()
                                        .then(if (maxHeightDp == null) Modifier else Modifier.heightIn(max = maxHeightDp.dp))
                                        .onGloballyPositioned { state.sheet.set(it.boundsInWindow()) }
                                    val input = Modifier.focusRequester(state.focus)
                                        .onFocusChanged { state.focused.set(it.isFocused) }
                                        .semantics { contentDescription = "공개 키보드 시험 입력" }
                                    if (compact) {
                                        val interactions = remember { MutableInteractionSource() }
                                        val focused by interactions.collectIsFocusedAsState()
                                        CompactVoiceInputPanel(voice, ready, true, false, {}, {}, panel, focused) { field ->
                                            CompactVoiceEditor(state.editor.value, { state.editor.value = it },
                                                field.then(input), interactions, answering = false, enabled = true, onSend = {})
                                        }
                                    } else {
                                        VoiceInputPanel(voice, ready, {}, {}, modifier = panel) {
                                            VoiceDraftEditor(state.editor.value, { state.editor.value = it }, modifier = input)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            await("Panel did not render") { state.sheet.get() != null && shown("전송") && shown("다시 말하기") }
            block(state)
        } finally {
            scenario.onActivity { state.keyboard?.hide(); it.setContent {} }
            scenario.close()
        }
    }

    @Test fun compactComposerKeepsButtonsAlignedWhenEditorGrows() = withPanel(compact = true) { state ->
        fun bounds(matches: (AccessibilityNodeInfo) -> Boolean): Rect? =
            nodes().firstOrNull { it.isVisibleToUser && matches(it) }?.let { Rect().also(it::getBoundsInScreen) }
        fun control(label: String) = bounds { hasLabel(it, label) }
        val density = context.resources.displayMetrics.density
        val closedSend = requireNotNull(control("전송"))
        val closedVoice = requireNotNull(control("다시 말하기"))
        assertEquals(closedSend.centerY(), closedVoice.centerY())
        assertEquals((48 * density + .5f).toInt(), closedSend.height())
        assertEquals(closedSend.height(), closedVoice.height())
        val header = requireNotNull(control("설정"))
        assertEquals(header.centerY(), requireNotNull(control("닫기")).centerY())

        i.runOnMainSync { state.focus.requestFocus(); state.keyboard?.show() }
        var previous: Rect? = null
        var stableFrames = 0
        await("The compact editor did not settle above the keyboard") {
            val send = control("전송")
            if (ime() != null && send != null && send.bottom < closedSend.top && send == previous) stableFrames++
            else stableFrames = 0
            previous = send
            stableFrames >= 3
        }
        val openSend = requireNotNull(control("전송"))
        val openVoice = requireNotNull(control("다시 말하기"))
        val singleLine = requireNotNull(bounds { it.isEditable })
        assertEquals(openSend.centerY(), openVoice.centerY())
        assertEquals(header, control("설정"))
        i.runOnMainSync { state.editor.value = TextFieldValue("첫 줄\n둘째 줄\n셋째 줄") }
        await("Three lines did not expand the compact editor") {
            (bounds { it.isEditable }?.height() ?: 0) > singleLine.height()
        }
        assertEquals(openSend, control("전송"))
        assertEquals(openVoice, control("다시 말하기"))
        screenshot("compact-ime-multiline.png")
    }

    @Test fun promptStaysInTheEditorAndRecognitionErrorsStayWithVoice() = withPanel(emptyDraft=true) { state ->
        val field=nodes().first{it.isEditable}
        val fieldBounds=Rect().also(field::getBoundsInScreen)
        val prompt=nodes().first{it.text?.toString()==hint||it.hintText?.toString()==hint}
        assertTrue(fieldBounds.contains(Rect().also(prompt::getBoundsInScreen)))
        assertFalse(shown("글씨 키우기")||shown("카메라 타이머"))
        i.runOnMainSync{state.issue.value=NoSpeechMessage}
        await("No speech must be announced on the retry action"){
            nodes().any{it.isClickable&&it.stateDescription?.toString()==NoSpeechMessage}
        }
        assertFalse(shown(NoSpeechMessage))
        val issue="인터넷 연결을 확인해주세요."
        i.runOnMainSync{state.issue.value=issue}
        await("Specific voice error not visible"){shown(issue)}
        val noticeBounds=Rect().also(nodes().first{it.text?.toString()==issue}::getBoundsInScreen)
        val retryBounds=Rect().also(nodes().first{it.text?.toString()=="다시 말하기"}::getBoundsInScreen)
        assertTrue("Specific error must stay next to the voice action",noticeBounds.top>=fieldBounds.bottom&&noticeBounds.bottom<=retryBounds.top)
    }

    @Test fun actualImeUsesOneInsetAndRestoresControlsWithoutReplacingTheEditor() = withPanel { state ->
        fun bounds(label: String) = Rect().also { rect ->
            nodes().first { it.isVisibleToUser && it.text?.toString() == label }.getBoundsInScreen(rect)
        }
        val settings = bounds("설정")
        val close = bounds("닫기")
        val wordmark = bounds("찬찬히")
        assertEquals(settings.top, close.top)
        assertEquals(settings.height(), close.height())
        assertTrue(settings.right < wordmark.centerX() && wordmark.centerX() < close.left)
        i.runOnMainSync { state.focus.requestFocus(); state.keyboard?.show() }
        await("Keyboard or voice action missing") { ime() != null && shown("다시 말하기") }
        assertEquals("Settings must keep its position with the IME open", settings, bounds("설정"))
        assertEquals("Close must keep its position with the IME open", close, bounds("닫기"))
        assertEquals("The wordmark must stay centered with the IME open", wordmark, bounds("찬찬히"))
        assertTrue("Editor disappeared", nodes().any{it.isEditable&&it.isVisibleToUser})
        assertTrue("Editing lost focus", state.focused.get())
        // Samsung may expose only the IME navigation strip through accessibility windows.
        // Use the same real root inset that lays out the host, then compare its coverage.
        val reportedBounds = Rect().also { ime()!!.getBoundsInScreen(it) }
        val keyboardBounds = Rect()
        val sendBounds = Rect()
        val voiceBounds = Rect()
        val density = context.resources.displayMetrics.density
        var previousGeometry="";var stableFrames=0
        await("IME and Compose geometry did not settle above the keyboard") {
            i.runOnMainSync {
                val host=state.host!!
                val insets=androidx.core.view.ViewCompat.getRootWindowInsets(host.window.decorView)!!
                val bottom=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime()).bottom
                val window=host.windowManager.maximumWindowMetrics.bounds
                keyboardBounds.set(window.left,window.bottom-bottom,window.right,window.bottom)
            }
            nodes().firstOrNull { it.text?.toString()=="전송" }?.getBoundsInScreen(sendBounds)
            nodes().firstOrNull { it.text?.toString()=="다시 말하기" }?.getBoundsInScreen(voiceBounds)
            val geometry="$keyboardBounds $sendBounds $voiceBounds"
            if(geometry==previousGeometry&&voiceBounds.height()>0&&voiceBounds.bottom<=keyboardBounds.top&&keyboardBounds.top-voiceBounds.bottom<64*density)stableFrames++ else stableFrames=0
            previousGeometry=geometry
            File(context.getExternalFilesDir(null),"voice-keyboard-checks/ime-coverage.txt").writeText("reported=$reportedBounds coverage=$keyboardBounds send=$sendBounds density=$density stableFrames=$stableFrames")
            stableFrames>=3
        }
        screenshot("actual-ime-open.png")
        assertTrue("Send covered by keyboard", sendBounds.height() > 0 && sendBounds.bottom <= keyboardBounds.top)
        assertTrue("Voice must stay beneath send and above the keyboard", voiceBounds.top>=sendBounds.bottom&&voiceBounds.bottom<=keyboardBounds.top)
        assertTrue("IME was applied twice or a phantom spacer remains", keyboardBounds.top - voiceBounds.bottom < 64 * density)
        screenshot("actual-ime-open.png")
        i.runOnMainSync { state.keyboard?.hide() }
        await("Closing the keyboard did not restore controls") { ime() == null && shown("닫기") && shown("다시 말하기") }
        assertTrue(state.focused.get())
        i.runOnMainSync { assertEquals(draft, state.editor.value.text); assertEquals(TextRange(2, 4), state.editor.value.selection) }
        screenshot("actual-ime-closed.png")
    }


    @Test fun actualAssistantActivityKeepsPublicDraftAndSelectionThroughTheRealIme(){
        prepare()
        val runtime=dev.ccomet.chanchanhi04.platform.AppRuntime
        i.runOnMainSync{runtime.initialize(context)}
        // Instrumentation replacement may leave the already-selected owner service binding.
        val services=android.provider.Settings.Secure.getString(context.contentResolver,android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val own=context.packageName+"/dev.ccomet.chanchanhi04.platform.ScreenService"
        check(own in services.split(':'))
        if(runtime.service==null){
            fun shellSetting(value:String)=automation.executeShellCommand("settings put secure enabled_accessibility_services $value").use{android.os.ParcelFileDescriptor.AutoCloseInputStream(it).use{r->r.readBytes()}}
            try{shellSetting(services.split(':').filter{it!=own}.joinToString(":").ifEmpty{"null"});Thread.sleep(500)}finally{shellSetting(services)}
        }
        await("Authorized screen service did not connect"){runtime.service!=null&&runtime.screenConnected.value}
        assumeTrue("Needs the owner's existing microphone grant",context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==android.content.pm.PackageManager.PERMISSION_GRANTED)
        assumeTrue("Needs the owner's existing assistant selection",android.service.voice.VoiceInteractionService.isActiveService(context,android.content.ComponentName(context,dev.ccomet.chanchanhi04.platform.AssistantService::class.java)))
        assumeTrue("Must not interrupt active guidance",runtime.loop.state.value.phase in setOf(dev.ccomet.chanchanhi04.agent.Phase.IDLE,dev.ccomet.chanchanhi04.agent.Phase.STOPPED,dev.ccomet.chanchanhi04.agent.Phase.COMPLETE)&&runtime.voiceAllowed())
        val events=AtomicReference<dev.ccomet.chanchanhi04.voice.VoiceEngine.Events>()
        val cancelled=java.util.concurrent.atomic.AtomicInteger()
        val engine=object:dev.ccomet.chanchanhi04.voice.VoiceEngine{
            override fun start(value:dev.ccomet.chanchanhi04.voice.VoiceEngine.Events){events.set(value)}
            override fun stop(){events.get()?.ended()}
            override fun cancel(){cancelled.incrementAndGet()}
        }
        val before=runtime.study.state.value
        val monitor=i.addMonitor(dev.ccomet.chanchanhi04.VoiceInputActivity::class.java.name,null,false)
        var activity:android.app.Activity?=null
        fun shell(command:String)=automation.executeShellCommand(command).use{android.os.ParcelFileDescriptor.AutoCloseInputStream(it).use{r->r.readBytes()}}
        try{
            i.runOnMainSync{dev.ccomet.chanchanhi04.voice.VoiceEngines.installForTest{engine}}
            i.context.startActivity(Intent(i.context,PublicFixtureActivity::class.java).putExtra("dynamic",false).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            shell("input keyevent 219") // Real system assistant callback, with an in-process public recognition fixture.
            activity=monitor.waitForActivityWithTimeout(12000)
            assertNotNull("System assistant did not open the real input Activity",activity)
            await("Fixture recognizer did not start"){events.get()!=null}
            i.runOnMainSync{events.get().ready();events.get().partial("가나다라")}
            await("Public live draft missing"){nodes().any{it.isEditable&&it.text?.toString()=="가나다라"}}
            var input=nodes().first{it.isEditable}
            input.performAction(AccessibilityNodeInfo.ACTION_FOCUS);input.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            await("Real editor did not keep the voice action available"){ime()!=null&&shown("전송")&&shown("닫기")&&shown("설정")&&shown("다시 말하기")&&cancelled.get()>0}
            input=nodes().first{it.isEditable}
            input.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION,android.os.Bundle().apply{putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT,2);putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT,2)})
            shell("input text X")
            await("Cursor correction moved or vanished"){nodes().any{it.isEditable&&it.text?.toString()=="가나X다라"}}
            i.runOnMainSync{events.get().partial("늦은 가상 결과");events.get().result("늦은 가상 결과")}
            assertTrue(nodes().any{it.isEditable&&it.text?.toString()=="가나X다라"});screenshot("actual-activity-ime-open.png")
            shell("input keyevent 4")
            await("Real Activity did not restore controls"){ime()==null&&shown("닫기")&&shown("다시 말하기")}
            assertTrue(nodes().any{it.isEditable&&it.text?.toString()=="가나X다라"});screenshot("actual-activity-ime-closed.png")
            assertEquals(before.runId,runtime.study.state.value.runId);assertEquals(before.phase,runtime.study.state.value.phase)
        }finally{
            i.runOnMainSync{activity?.finish();dev.ccomet.chanchanhi04.voice.VoiceEngines.installForTest(null)}
            i.removeMonitor(monitor)
        }
    }

    @Test fun largeFontInASmallViewportKeepsEditorAndSendReachable() = withPanel(fontScale = 2f, maxHeightDp = 300) {
        await("Compact panel must keep its actions visible") { shown("닫기") && shown("설정") && shown("다시 말하기") && shown("전송") }
        val input = nodes().first { it.isEditable }
        val inputBounds = Rect().also { input.getBoundsInScreen(it) }
        val sendBounds = Rect().also { bounds -> nodes().first { it.text?.toString() == "전송" }.getBoundsInScreen(bounds) }
        assertTrue("Editor lost all its viewport height", input.isVisibleToUser && inputBounds.height() > 0)
        assertTrue("Send lost its touch area", sendBounds.height() > 0)
        assertTrue("Editor and send overlap", inputBounds.bottom <= sendBounds.top)
        screenshot("small-viewport-font-2.png")
    }
}
