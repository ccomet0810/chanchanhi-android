package dev.ccomet.chanchanhi04.qa

import android.app.KeyguardManager
import android.app.UiAutomation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.aplassistmvp0.guide.V04Model
import dev.ccomet.chanchanhi04.MainActivity
import dev.ccomet.chanchanhi04.agent.*
import dev.ccomet.chanchanhi04.platform.AppRuntime
import dev.ccomet.chanchanhi04.ui.Foundation
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Measures the real accessibility outline on the device, over public fixture content only. */
@RunWith(AndroidJUnit4::class)
class GuidanceLatencyDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var automation: UiAutomation

    private fun ui(action: () -> Unit) = instrumentation.runOnMainSync(action)
    private fun waitFor(message: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 45_000
        while (SystemClock.uptimeMillis() < end) {
            if (condition()) return
            Thread.sleep(35)
        }
        error(message)
    }

    @Test fun actualOutlineLatencyForTerraAndDecisionsFirst() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("runGuidanceLatency") == "true")
        check(!context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) { "Unlock the phone before the test." }
        automation = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        ui { AppRuntime.initialize(context) }
        val owner = AppRuntime.study.state.value
        fun shell(command: String) = automation.executeShellCommand(command).use {
            ParcelFileDescriptor.AutoCloseInputStream(it).use { input -> input.readBytes().toString(Charsets.UTF_8).trim() }
        }
        val component = context.packageName + "/dev.ccomet.chanchanhi04.platform.ScreenService"
        val enabled = shell("settings get secure enabled_accessibility_services")
        check(component in enabled.split(':')) { "This test uses the already approved screen service." }
        if (AppRuntime.service == null) {
            try {
                val rest = enabled.split(':').filter { it != component }.joinToString(":").ifEmpty { "null" }
                shell("settings put secure enabled_accessibility_services $rest")
                Thread.sleep(350)
            } finally {
                shell("settings put secure enabled_accessibility_services $enabled")
            }
        }
        waitFor("Screen service did not connect") { AppRuntime.service != null }
        val service = checkNotNull(AppRuntime.service)
        val results = JSONArray()
        val report = File(context.cacheDir, "guidance-latency-public.json")
        val device = object : DevicePort {
            override suspend fun observe() = service.observe().also {
                check(it.packageName == instrumentation.context.packageName) { "Public fixture left the foreground." }
            }
            override suspend fun capture(): ScreenImage = error("This benchmark uses text observations only.")
            override fun installedApps(): List<AppEntry> = emptyList()
            override fun render(state: AgentState) = service.render(state)
            override fun speak(message: String) {}
            override fun stopSpeech() {}
            override val imagesAllowed = false
        }
        val recorder = object : SessionRecorder {
            override fun begin(sessionId: String, goal: String) {}
            override fun event(kind: String, value: Any?) {}
        }
        fun launchFixture(requiresInput: Boolean) {
            instrumentation.context.startActivity(Intent(instrumentation.context, PublicFixtureActivity::class.java)
                .putExtra("decisionFixture", true).putExtra("requiresInput", requiresInput)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            waitFor("Fixture is not active") {
                automation.rootInActiveWindow?.packageName?.toString() == instrumentation.context.packageName
            }
            instrumentation.waitForIdleSync()
        }
        fun sample(hybrid: Boolean, goal: String, label: String, action: Action, round: Int) {
            val routes = CopyOnWriteArrayList<String>()
            val model = V04Model(context, hybrid = hybrid) {
                { kind, value ->
                    if (kind == "decision_tap") routes += (value as Map<*, *>)["result"].toString()
                    if (kind == "model_response") routes += "terra"
                }
            }
            val loop = AgentLoop(AppRuntime.scope, model, device, recorder)
            try {
                var started = 0L
                ui {
                    service.suppressGuidance(false)
                    started = SystemClock.elapsedRealtime()
                    loop.start(goal)
                }
                var draw: Long? = null
                waitFor("No outline for $label in hybrid=$hybrid, route=$routes") {
                    val state = loop.state.value
                    check(state.phase != Phase.ERROR) { "Guide failed: ${state.message}" }
                    ui {
                        val diagnostics = service.overlayDiagnostics()
                        if (diagnostics["shown"] == true && diagnostics["highlightAttached"] == true) {
                            draw = (diagnostics["gesture"] as? Map<*, *>)?.get("outlineDrawMs") as? Long
                        }
                    }
                    draw?.let { it >= started } == true
                }
                val state = loop.state.value
                val node = state.screen?.elements?.firstOrNull { it.id == state.pending?.nodeId }
                check(node?.label?.trim() == label && state.pending?.action == action) {
                    "Expected $action on $label, got ${state.pending?.action} on ${node?.label}. Route=$routes"
                }
                val target = checkNotNull(state.target)
                val outset = (Foundation.FocusCutoutPaddingDp * context.resources.displayMetrics.density).roundToInt()
                val centerX = (target.left + target.right) / 2
                val centerY = (target.top + target.bottom) / 2
                val checkpoints = listOf(centerX to target.top - outset, centerX to target.bottom + outset,
                    target.left - outset to centerY, target.right + outset to centerY)
                val green = Foundation.GuideHighlight
                fun hasOutline(frame: Bitmap): Boolean = checkpoints.any { (cx, cy) ->
                    ((cx - 6).coerceAtLeast(0)..(cx + 6).coerceAtMost(frame.width - 1)).any { x ->
                        ((cy - 6).coerceAtLeast(0)..(cy + 6).coerceAtMost(frame.height - 1)).any { y ->
                            val pixel = frame.getPixel(x, y)
                            abs(Color.red(pixel) - Color.red(green)) + abs(Color.green(pixel) - Color.green(green)) +
                                abs(Color.blue(pixel) - Color.blue(green)) < 45
                        }
                    }
                }
                // onDraw can run before SurfaceFlinger presents the new frame.
                val captureDeadline = SystemClock.uptimeMillis() + 750
                var verified = false
                while (!verified && SystemClock.uptimeMillis() < captureDeadline) {
                    val frame = checkNotNull(automation.takeScreenshot())
                    try { verified = hasOutline(frame) } finally { frame.recycle() }
                    if (!verified) Thread.sleep(60)
                }
                check(verified) { "The captured frame does not contain the real outline at $target." }
                results.put(JSONObject().put("round", round).put("mode", if (hybrid) "hybrid" else "terra")
                    .put("target", label).put("elapsedMs", checkNotNull(draw) - started).put("route", JSONArray(routes)))
                report.writeText(results.toString(2))
            } finally {
                ui { loop.stop() }
            }
        }
        try {
            launchFixture(false)
            val repetitions = InstrumentationRegistry.getArguments().getString("latencyRounds")?.toIntOrNull()?.coerceIn(1, 3) ?: 3
            repeat(repetitions) { round ->
                listOf("설정 검색", "공지사항").forEachIndexed { index, label ->
                    val modes = if ((round + index) % 2 == 0) listOf(false, true) else listOf(true, false)
                    for (hybrid in modes) sample(hybrid, "현재 화면에서 ‘$label’ 버튼을 눌러 열고 싶어요.", label, Action.TAP, round + 1)
                }
            }
            launchFixture(true)
            sample(true, "시험 검색어 입력란에 가나다를 입력하고 싶어요.", "시험 검색어", Action.INPUT, 0)
            check(results.getJSONObject(results.length() - 1).getJSONArray("route").toString() == "[\"ineligible\",\"terra\"]")
            check(AppRuntime.study.state.value == owner)
        } finally {
            ui { service.render(AgentState()) }
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
