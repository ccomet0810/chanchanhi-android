package dev.ccomet.chanchanhi04.qa

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.app.UiAutomation
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import dev.ccomet.chanchanhi04.BuildConfig
import dev.ccomet.chanchanhi04.agent.Phase
import dev.ccomet.chanchanhi04.agent.AgentModel
import dev.ccomet.chanchanhi04.agent.AgentRequest
import dev.ccomet.chanchanhi04.agent.ToolCall
import dev.ccomet.chanchanhi04.agent.ObservationUnavailable
import dev.ccomet.chanchanhi04.setup.AssistantPicker
import dev.ccomet.chanchanhi04.setup.SetupRequirement
import dev.ccomet.chanchanhi04.setup.SetupPermissions
import dev.ccomet.chanchanhi04.setup.waitingForAssistantChoice
import dev.ccomet.chanchanhi04.platform.AppRuntime
import org.junit.Assume.assumeTrue
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.aplassistmvp0.accessibility.NodeBounds
import dev.ccomet.chanchanhi04.agent.LocalTextPlan
import dev.ccomet.chanchanhi04.platform.LocalScreenText
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Synthetic by default. The optional test only reads Display settings or the assistant chooser. */
@RunWith(AndroidJUnit4::class)
class LocalScreenTextDeviceTest {
    private suspend fun locate(duplicate: Boolean): NodeBounds? {
        val bitmap = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888)
        try {
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 60f
                typeface = Typeface.DEFAULT
                textLocale = Locale.KOREAN
            }
            Canvas(bitmap).apply {
                drawColor(Color.WHITE)
                drawText("기본 디지털 어시스턴트 앱", 72f, 210f, ink)
                drawText("없음", 180f, 480f, ink)
                drawText("찬찬히", 180f, 760f, ink)
                drawText("Google", 180f, 1040f, ink)
                if (duplicate) drawText("찬찬히", 180f, 1320f, ink)
            }
            return LocalScreenText.find(bitmap, LocalTextPlan.assistant("찬찬히"))
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun koreanPickerTargetsOnlyTheUniqueAppRow() = runBlocking {
        val row = checkNotNull(locate(duplicate = false)) { "Missing the Korean assistant option" }
        // Allow font-dependent glyph bounds while requiring the original display coordinates.
        assertTrue("Target misses the label: $row", 260 in row.left until row.right && 738 in row.top until row.bottom)
        assertTrue("Target spans other choices: $row", row.top > 480 && row.bottom < 980)
        assertNull("Ambiguous options must not produce a target", locate(duplicate = true))
    }

    @Test fun guideOnFirstAssistantLaunch() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("runColdPicker") == "true")
        assumeTrue(BuildConfig.BUILD_TYPE == "practice" && android.os.Build.VERSION.SDK_INT >= 34)
        val runner = InstrumentationRegistry.getInstrumentation()
        val app = runner.targetContext
        val ui = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        runner.runOnMainSync { AppRuntime.initialize(app) }
        // Android stops the package when instrumentation starts. Allow the tester to
        // enable just the practice service in Settings after this runner has attached.
        val until = SystemClock.elapsedRealtime() + 45000
        while (AppRuntime.service == null && SystemClock.elapsedRealtime() < until) Thread.sleep(100)
        val service = checkNotNull(AppRuntime.service)
        val original = SetupPermissions.read(app)
        check(!original.assistant && original.screen)
        val label = app.packageManager.getApplicationLabel(app.applicationInfo).toString()
        val host = Intent(app,dev.ccomet.chanchanhi04.MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        app.startActivity(host)
        val ready=SystemClock.elapsedRealtime()+8000
        while(ui.rootInActiveWindow?.packageName?.toString()!=app.packageName && SystemClock.elapsedRealtime()<ready)Thread.sleep(100)
        check(ui.rootInActiveWindow?.packageName?.toString()==app.packageName)
        check(!AppRuntime.screenConsentAccepted)
        try {
            val started=SystemClock.elapsedRealtime()
            runner.runOnMainSync {
                AppRuntime.acceptScreenConsent()
                AppRuntime.acceptLocalReading()
                check(SetupPermissions.open(app,SetupRequirement.ASSISTANT))
                // No preload: match the app's two consecutive calls in launchExperimentGuide.
                AppRuntime.startCapabilityGuide(SetupRequirement.ASSISTANT)
            }
            val state=AppRuntime.loop.state
            while(state.value.target==null && SystemClock.elapsedRealtime()-started<11000)Thread.sleep(90)
            val elapsed=SystemClock.elapsedRealtime()-started
            Thread.sleep(750)
            val target=checkNotNull(state.value.target){"No pointer: ${state.value.phase} ${state.value.readIssue} ${state.value.message}"}
            ui.clearCache()
            val root=checkNotNull(ui.rootInActiveWindow)
            check(root.packageName.toString() in AssistantPicker.controllers)
            val row=root.findAccessibilityNodeInfosByText(label).single{it.text?.toString()==label}
            val expected=android.graphics.Rect().also(row::getBoundsInScreen)
            check(expected.contains((target.left+target.right)/2,(target.top+target.bottom)/2))
            runner.runOnMainSync {check(service.overlayDiagnostics()["highlightAttached"]==true)}
            check(original==SetupPermissions.read(app))
            runner.sendStatus(0,android.os.Bundle().apply{putString("stream","Picker target verified on first launch in ${elapsed}ms\n")})
        } finally {
            runner.runOnMainSync {
                AppRuntime.stopExperimentGuide()
                AppRuntime.preferences.edit().remove("screen-disclosure-accepted").remove("local-screen-reading-v1").apply()
            }
            app.startActivity(host)
        }
    }

    @Test fun readSettingsWindowLocally() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("runLocalDisplay") == "true")
        assumeTrue(BuildConfig.BUILD_TYPE == "practice" && android.os.Build.VERSION.SDK_INT >= 34)
        val runner = InstrumentationRegistry.getInstrumentation()
        val app = runner.targetContext
        val ui = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        runner.runOnMainSync { AppRuntime.initialize(app) }
        check(!AppRuntime.screenConsentAccepted)
        val picker = InstrumentationRegistry.getArguments().getString("localPicker") == "true"
        val checkDialog = picker && InstrumentationRegistry.getArguments().getString("checkAssistantSheet") == "true"
        val action = if (picker) Settings.ACTION_VOICE_INPUT_SETTINGS else Settings.ACTION_DISPLAY_SETTINGS
        val until = SystemClock.elapsedRealtime() + 25000
        while (AppRuntime.service == null && SystemClock.elapsedRealtime() < until) Thread.sleep(200)
        val service = checkNotNull(AppRuntime.service) { "Needs the practice service for this test" }
        app.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Thread.sleep(1200)
        val firstPage = checkNotNull(ui.rootInActiveWindow)
        if (picker && firstPage.packageName?.toString() in AssistantPicker.controllers &&
            firstPage.findAccessibilityNodeInfosByText("기본 앱").any { it.text?.toString() == "기본 앱" }) {
            // Some One UI versions open the parent menu. Only open the assistant category.
            val entry = firstPage.findAccessibilityNodeInfosByText("디지털 어시스턴트 앱")
                .single { it.text?.toString() == "디지털 어시스턴트 앱" }
            val row = generateSequence(entry) { it.parent }.first { it.isClickable }
            check(row.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            Thread.sleep(1200)
        }
        val root = checkNotNull(ui.rootInActiveWindow)
        val label = if (picker) app.packageManager.getApplicationLabel(app.applicationInfo).toString() else "다크 모드 예약"
        check(if (picker) root.packageName.toString() in AssistantPicker.controllers else root.packageName == "com.android.settings")
        val found = root.findAccessibilityNodeInfosByText(label).filter { it.text?.toString() == label }
        check(found.size == 1) { "Expected a unique QA row in Settings. Found ${found.size}, picker=$picker" }
        val expected = android.graphics.Rect().also(found.single()::getBoundsInScreen)
        try {
            if (!picker) runner.runOnMainSync {
                AppRuntime.installTestModel(object : AgentModel {
                    override suspend fun next(request: AgentRequest): ToolCall =
                        throw ObservationUnavailable("active_root_unavailable")
                })
            }
            val loop = AppRuntime.loop
            if (!picker) {
                // The old disclosure only covered a user-requested capture.
                runner.runOnMainSync {
                    AppRuntime.preferences.edit().putBoolean("screen-disclosure-accepted",true).apply()
                    loop.start(label)
                }
                val waitUntil = SystemClock.elapsedRealtime() + 6000
                while (loop.state.value.phase == Phase.THINKING && SystemClock.elapsedRealtime() < waitUntil)
                    Thread.sleep(90)
                runner.runOnMainSync {
                    val state = loop.state.value
                    check(state.readIssue == "active_root_unavailable" && state.target == null)
                    check(!service.hasLocalRead && AppRuntime.localReadPlan(state) == null)
                    loop.stop()
                }
            }
            val started = SystemClock.elapsedRealtime()
            runner.runOnMainSync {
                AppRuntime.preferences.edit().putBoolean("screen-disclosure-accepted",true).apply()
                AppRuntime.acceptLocalReading()
                if (picker) AppRuntime.startCapabilityGuide(SetupRequirement.ASSISTANT)
                else loop.start(label)
            }
            if (picker) {
                val first = SystemClock.elapsedRealtime()+6000
                while (loop.state.value.phase == Phase.THINKING && SystemClock.elapsedRealtime()<first) Thread.sleep(90)
                runner.runOnMainSync {
                    if (loop.state.value.phase == Phase.GUIDING)
                        loop.onObservationUnavailable(ObservationUnavailable(AssistantPicker.UNAVAILABLE))
                }
            }
            val deadline = started + 10000
            while (loop.state.value.target == null && SystemClock.elapsedRealtime() < deadline) Thread.sleep(90)
            val elapsed = SystemClock.elapsedRealtime() - started
            Thread.sleep(550)
            val result = loop.state.value
            val bounds = checkNotNull(result.target) {
                "Expected automatic pointer: ${result.phase} ${result.readIssue} ${result.message} " +
                    "observed=${result.screen?.windowId==root.windowId} eligible=${AppRuntime.localReadPlan(result)!=null}"
            }
            check(expected.contains((bounds.left+bounds.right)/2,(bounds.top+bounds.bottom)/2))
            check(result.phase == Phase.PAUSED && result.pending == null && result.screen?.elements?.isEmpty() == true)
            check(ui.rootInActiveWindow?.windowId == root.windowId)
            runner.runOnMainSync {
                val overlay = service.overlayDiagnostics()
                check(overlay["shown"] == true && overlay["highlightAttached"] == true)
                check((overlay["bottom"] as Int) <= bounds.top || (overlay["top"] as Int) >= bounds.bottom)
                service.onAccessibilityEvent(AccessibilityEvent(AccessibilityEvent.TYPE_WINDOWS_CHANGED))
                service.onAccessibilityEvent(AccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply {
                    packageName = app.packageName
                })
            }
            Thread.sleep(if (picker && !checkDialog) 15700L else 550L)
            runner.runOnMainSync {
                check(loop.state.value === result && service.overlayDiagnostics()["highlightAttached"] == true) {
                    "Unchanged window lost the automatic pointer"
                }
            }
            if (checkDialog) {
                // Explicitly enabled on the reference S23 where this row opens a separate
                // confirmation. Never press any Android permission/role confirmation button.
                check(android.os.Build.MODEL == "SM-S911N" && app.packageName == "dev.ccomet.chanchanhi.practice")
                check(!SetupPermissions.read(app).assistant)
                val pickerRoot = checkNotNull(ui.rootInActiveWindow)
                check(pickerRoot.windowId == root.windowId && pickerRoot.packageName.toString() in AssistantPicker.controllers)
                check(pickerRoot.findAccessibilityNodeInfosByText("기본 디지털 어시스턴트 앱").isNotEmpty())
                val row = pickerRoot.findAccessibilityNodeInfosByText(label).single { it.text?.toString() == label }
                val option = generateSequence(row) { it.parent }.first { it.isClickable }
                check(option.className == "android.widget.RadioButton" && !option.isChecked)
                check(option.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val timeout = SystemClock.elapsedRealtime()+3500
                while (!loop.state.value.waitingForAssistantChoice && SystemClock.elapsedRealtime()<timeout)
                    Thread.sleep(40)
                fun verifyHidden() {
                    runner.runOnMainSync {
                        val state = loop.state.value
                        val d = service.overlayDiagnostics()
                        check(state.waitingForAssistantChoice && !service.hasLocalRead && state.target == null &&
                            d["attached"] == false && d["chromeAttached"] == false) {
                            "Expected unobstructed confirmation. phase=${state.phase} issue=${state.readIssue} shown=${d["shown"]}"
                        }
                    }
                }
                verifyHidden()
                Thread.sleep(1600)
                verifyHidden()
                val sheet = checkNotNull(ui.rootInActiveWindow)
                check(sheet.packageName.toString() in AssistantPicker.controllers && sheet.windowId != pickerRoot.windowId)
                check(sheet.findAccessibilityNodeInfosByText("변경").any { it.text?.toString()=="변경" })
                check(!SetupPermissions.read(app).assistant)
                runner.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                val back = SystemClock.elapsedRealtime()
                while (loop.state.value.target == null && SystemClock.elapsedRealtime() < back + 9000) Thread.sleep(80)
                val returned = loop.state.value
                val box = checkNotNull(returned.target) { "No pointer after going back: ${returned.phase} ${returned.readIssue}" }
                check(returned.sessionId == result.sessionId && !SetupPermissions.read(app).assistant)
                check(expected.contains((box.left+box.right)/2,(box.top+box.bottom)/2))
                Thread.sleep(400)
                runner.runOnMainSync { check(service.overlayDiagnostics()["highlightAttached"] == true) }
                runner.sendStatus(0,android.os.Bundle().apply {
                    putString("stream","System dialog clear, automatic return after ${SystemClock.elapsedRealtime()-back}ms, assistant unchanged\n")
                })
            }
            if (picker) {
                app.startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                val leaving = SystemClock.elapsedRealtime() + 3500
                while (loop.state.value.target != null && SystemClock.elapsedRealtime() < leaving) Thread.sleep(90)
                Thread.sleep(450)
                runner.runOnMainSync {
                    check(loop.state.value.target == null && !service.hasLocalRead &&
                        service.overlayDiagnostics()["highlightAttached"] != true) { "Pointer followed the user to another window" }
                }
            }
            runner.sendStatus(0,android.os.Bundle().apply {
                putString("stream","Automatic pointer after ${elapsed}ms, picker=$picker, stable\n")
            })
        } finally {
            runner.runOnMainSync {
                AppRuntime.stopExperimentGuide()
                AppRuntime.preferences.edit().remove("screen-disclosure-accepted").remove("local-screen-reading-v1").apply()
            }
        }
    }
}
