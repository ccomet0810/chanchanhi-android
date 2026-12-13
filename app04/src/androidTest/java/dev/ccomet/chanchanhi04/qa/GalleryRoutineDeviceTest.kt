package dev.ccomet.chanchanhi04.qa

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.KeyguardManager
import android.app.UiAutomation
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.aplassistmvp0.accessibility.AccessibilityTreeParser
import dev.ccomet.chanchanhi04.BuildConfig
import dev.ccomet.chanchanhi04.agent.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in Korean Samsung practice run. Only a fresh draft is opened. Never tap Save. */
@RunWith(AndroidJUnit4::class)
class GalleryRoutineDeviceTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val app = runner.targetContext
    private val routines = "com.samsung.android.app.routines"
    private val addCondition = "이 루틴이 시작되는 조건 추가하기"
    private val addAction = "이 루틴으로 실행할 동작 추가하기"
    private val route = GalleryRoutineGuide()
    private lateinit var ui: UiAutomation
    private var sequence = 0L

    private fun Element.matches(label: String, id: String? = null) =
        (id == null || resource?.substringAfterLast('/') == id) &&
            (display?.text?.trim() == label || display?.description?.trim() == label)

    private fun Observation.has(label: String, id: String? = null) = elements.any { it.matches(label, id) }

    private fun page(expected: String, pkg: String = routines, ready: Observation.() -> Boolean = { has(expected) }): Observation {
        val deadline = SystemClock.uptimeMillis() + 8500
        val metrics = app.resources.displayMetrics
        var previous: Observation? = null
        var detail = "window unavailable"
        do {
            Thread.sleep(420)
            // One UI keeps animating the empty Routines tab even when the controls are stable.
            try { ui.waitForIdle(200, 550) } catch (_: java.util.concurrent.TimeoutException) { }
            if (Build.VERSION.SDK_INT >= 33) ui.clearCache()
            val root = ui.rootInActiveWindow ?: continue
            if (root.packageName?.toString() != pkg) continue
            val tree = AccessibilityTreeParser().parse(root)
            val nodes = tree.allNodes.filter { n ->
                n.visibleToUser && !n.password && n.bounds.right > 0 && n.bounds.bottom > 0 &&
                    n.bounds.left < metrics.widthPixels && n.bounds.top < metrics.heightPixels
            }
            val elements = nodes.take(400).map { n ->
                Element(n.id, n.path, n.viewIdResourceName, n.className?.substringAfterLast('.') ?: "View",
                    n.displayLabel, n.bounds, n.enabled, n.visibleToUser, n.clickable, n.editable, n.scrollable,
                    n.hasInput, n.checked, n.selected, n.stateDescription,
                    display = ElementDisplay(n.text, n.contentDescription, n.parentPath, n.heading))
            }
            val screen = Observation(++sequence, pkg, root.windowId, 1, sequence, metrics.widthPixels, metrics.heightPixels,
                !tree.truncated && nodes.size == elements.size, elements, nodes.size - elements.size)
            if (screen.complete && screen.ready() && screen.sameContent(previous)) return screen
            previous = screen
            val visible = listOf(expected, "모드", "루틴", "루틴 만들기", addCondition, addAction, "앱 선택", "갤러리",
                "갤러리 삭제", "화면 방향", "자동 회전", "완료", "저장").distinct().filter { screen.has(it) }
            detail = "complete=${screen.complete} visible=$visible"
        } while (SystemClock.uptimeMillis() < deadline)
        error("Expected $pkg screen for $expected, $detail")
    }

    private fun Observation.guided(expected: String, action: Action): Element {
        val call = checkNotNull(route.guide(this)) {
            val controls = elements.filter { it.scrollable || it.matches(expected) || it.resource?.substringAfterLast('/') in
                setOf("action_search", "alertTitle", "button2") || it.role.endsWith("Dialog") }.map {
                "${it.path} ${it.role}/${it.resource} ${it.bounds} enabled=${it.enabled} unique=${Grounding.resolve(this,this,it.id)!=null}" }
            "No guide for $expected on screen $id, controls=$controls, hint=${route.help()}"
        }
        val target = elements.singleOrNull { it.id == call.nodeId }
        val info = "$expected screen=$id ${call.tool} ${call.action} node=${call.nodeId} id=${target?.resource}"
        check(call.tool == Tool.GUIDE && call.snapshotId == id && call.action == action && target != null) { info }
        runner.sendStatus(0, Bundle().apply { putString("stream", "$info\n") })
        return target
    }

    private fun Observation.live(element: Element): AccessibilityNodeInfo {
        var node = checkNotNull(ui.rootInActiveWindow)
        check(node.windowId == windowId && node.packageName?.toString() == packageName)
        for (index in element.path.split('/').drop(1)) node = checkNotNull(node.getChild(index.toInt()))
        check(node.refresh() && node.isEnabled && node.isVisibleToUser && !node.isEditable &&
            node.packageName?.toString() == packageName && node.viewIdResourceName == element.resource)
        return node
    }

    // The guide never authorizes a click. Independently resolve a unique exact label and its clickable row.
    private fun Observation.step(label: String, id: String? = null) {
        fun row(item: Element) = elements.filter { it.clickable && it.enabled &&
            (it.path == item.path || item.path.startsWith(it.path + "/")) }.maxByOrNull { it.path.length }
        val matches = elements.filter { it.enabled && it.matches(label, id) }
        val expected = checkNotNull(matches.mapNotNull(::row).distinctBy { it.path }.singleOrNull()) { "Ambiguous row: $label" }
        if (label != "저장 안 함") {
            check(row(guided(label, Action.TAP))?.path == expected.path) { "Wrong guide target for $label" }
        }
        val proof = live(matches.first { row(it)?.path == expected.path })
        check(proof.text?.toString()?.trim() == label || proof.contentDescription?.toString()?.trim() == label)
        if (label == "저장") return
        val button = live(expected)
        check(button.isClickable && button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { "Cannot tap $label" }
    }

    private fun chooseFromList(label: String, category: String? = null) {
        for (scroll in 0..6) {
            val screen = page(label) {
                !has("루틴 만들기") && elements.any { it.resource?.endsWith("/action_search")==true } &&
                    (has(label) || category != null && has(category) || elements.any { it.scrollable })
            }
            if (screen.has(label)) return screen.step(label)
            if (category != null && screen.has(category)) {
                screen.step(category)
                return page(label).step(label)
            }
            check(scroll < 6) { "Scroll limit for $label" }
            val list = screen.live(screen.guided(label, Action.SWIPE_UP))
            check(list.isScrollable && list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) { "Cannot scroll to $label" }
        }
    }

    @Test fun guideNewGalleryRoutineUntilSaveAndDiscard() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("runGalleryRoutine") == "true")
        assumeTrue(BuildConfig.BUILD_TYPE == "practice" && app.packageName.endsWith(".practice"))
        assumeTrue(Build.MANUFACTURER.equals("samsung", ignoreCase = true))
        check(!app.getSystemService(KeyguardManager::class.java).isKeyguardLocked)
        ui = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val original = ui.serviceInfo.flags
        try {
            ui.serviceInfo = ui.serviceInfo.apply {
                flags = original or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
            }
            check(ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME))
            val home = page("홈", "com.sec.android.app.launcher") { elements.isNotEmpty() }
            if (route.guide(home)?.action == Action.QUICK_SETTINGS) {
                check(ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS))
                page("설정", "com.android.systemui") { has("설정","settings_button") }.step("설정","settings_button")
            } else home.step("설정")
            page("모드 및 루틴", "com.android.settings").step("모드 및 루틴", "title")
            val tabs = page("루틴") { has("모드") && has("루틴") }
            if (!tabs.has("루틴 만들기", "menu_add_routine")) tabs.step("루틴", "title")
            page("루틴 만들기") { has("루틴 만들기", "menu_add_routine") }.step("루틴 만들기", "menu_add_routine")
            page(addCondition) { has("루틴 만들기") && has(addCondition) && has(addAction) }.step(addCondition)
            chooseFromList("앱 실행")
            page("갤러리") { has("앱 선택", "toolbar_custom_count_text") && has("갤러리", "title") &&
                !has("갤러리 삭제") }.step("갤러리", "title")
            page("완료") { has("갤러리 삭제") && has("완료", "done_button") }.step("완료", "done_button")
            page(addAction) { has("루틴 만들기") && has("갤러리") && has("앱 실행") && has(addAction) }.step(addAction)
            chooseFromList("화면 방향", "디스플레이")
            val auto = "rotation_radio_auto_rotate"
            val dialog = page("자동 회전") { has("화면 방향", "alertTitle") && has("자동 회전", auto) }
            val checked = dialog.elements.single { it.matches("자동 회전", auto) }.checked
            check(checked == 0 || checked == 1)
            if (checked == 0) dialog.step("자동 회전", auto)
            page("완료") { has("화면 방향", "alertTitle") && elements.any { it.matches("자동 회전", auto) && it.checked == 1 } }
                .step("완료", "button1")
            page("저장") { listOf("루틴 만들기", "앱 실행", "갤러리", "화면 방향", "자동 회전", "저장").all { has(it) } }.step("저장")
            check(ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
            // The parser redacts android:id/message. Verify the three specific actions after Back.
            page("저장 안 함") { has("취소", "button3") && has("저장", "button1") && has("저장 안 함", "button2") }
                .step("저장 안 함", "button2")
            page("루틴") { has("루틴 만들기", "menu_add_routine") }
        } finally {
            ui.serviceInfo = ui.serviceInfo.apply { flags = original }
        }
    }
}
