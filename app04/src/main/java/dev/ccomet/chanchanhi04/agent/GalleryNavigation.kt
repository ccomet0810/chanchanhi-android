package dev.ccomet.chanchanhi04.agent

/** Bound model proposals to navigation on the live screen, independently of One UI's menu order. */
internal object GalleryNavigation {
    private const val HOME = "com.sec.android.app.launcher"
    private const val QUICK = "com.android.systemui"
    private const val SETTINGS = "com.android.settings"
    val packages = setOf(HOME, QUICK, SETTINGS, GalleryRoutineGuide.PACKAGE)
    private val gears = setOf("settings_button", "qs_settings_button")
    private val stateful = setOf("CheckBox", "RadioButton", "Switch", "SwitchCompat", "ToggleButton", "SeekBar")
    private val protected = Regex("저장|삭제|제거|확인|완료|취소|허용|거부|초기화|자동\\s*회전|^(세로|가로|갤러리|실행|중지|적용|검색)$")
    private val protectedId = Regex("(^|_)(delete|remove|save|done|confirm|switch|toggle|checkbox|radio|search|cancel|execute|run|play)($|_)")

    private fun entry(pkg: String, node: Element) = when (pkg) {
        QUICK -> if (node.galleryKey in gears) node.galleryCaption in setOf("", "설정")
            else node.galleryCaption == "설정" && node.clickable && (node.role == "ImageButton" || node.galleryKey == "settings")
        HOME -> node.galleryCaption in setOf("설정", "모드 및 루틴", "모드와 루틴")
        else -> true
    }

    fun request(base: AgentRequest, rejection: String?): AgentRequest {
        val screen = base.screen
        // The shade and launcher can contain unrelated notifications and app names.
        val menu = if (screen.packageName == QUICK || screen.packageName == HOME)
            screen.copy(elements = screen.elements.filter { it.visible && entry(screen.packageName, it) }.map {
                it.copy(label = it.galleryCaption.ifBlank { "설정" }, state = null, value = null)
            })
        else screen
        val recent = base.history.takeLast(6).map {
            it.copy(result = it.result.copy(observation = null, apps = emptyList()))
        }
        return base.copy(galleryTask = true, screen = menu, history = recent,
            omittedExchanges = base.omittedExchanges + base.history.size - recent.size,
            taskContext = rejection, image = null)
    }

    fun rejection(screen: Observation, call: ToolCall): String? {
        if (call.tool == Tool.OBSERVE || call.tool == Tool.ASK_USER) return null
        if (call.tool != Tool.GUIDE || call.snapshotId != screen.id || call.region != null ||
            call.gesturePath != null || screen.packageName !in packages)
            return "현재 화면의 메뉴 안내만 가능합니다. 완료와 저장은 기기에서 확인합니다."
        if (call.action in setOf(Action.BACK, Action.HOME, Action.QUICK_SETTINGS)) {
            if (call.nodeId != null || screen.elements.any { it.visible && it.galleryCaption == "저장" })
                return "작성 중인 루틴을 나가지 말고 현재 화면에서 다음 항목을 찾으세요."
            return null
        }
        val invalid = "화면에 보이는 활성 메뉴 또는 스크롤 가능한 목록을 지정하세요."
        val id = call.nodeId ?: return invalid
        val node = Grounding.resolve(screen, screen, id) ?: return invalid
        if (!node.visible || !node.enabled || node.editable || !entry(screen.packageName, node)) return invalid
        if (call.action == Action.SWIPE_UP || call.action == Action.SWIPE_DOWN)
            return if (node.scrollable && screen.packageName != QUICK && screen.packageName != HOME) null else invalid
        if (call.action != Action.TAP || node.display?.heading == true || node.bounds.top < 0 ||
            node.bounds.bottom > screen.height || node.bounds.left < 0 || node.bounds.right > screen.width) return invalid
        val branch = screen.elements.filter { it.visible && (it == node || node.path.startsWith(it.path + "/") && it.clickable ||
            it.path.startsWith(node.path + "/")) }
        if (branch.any { !it.enabled && it.clickable || it.checked != null || it.role in stateful ||
                protected.containsMatchIn(it.galleryCaption) || protectedId.containsMatchIn(it.galleryKey.orEmpty()) ||
                it.galleryKey == "routine_main_item_title" })
            return "전역 설정, 스위치, 기존 루틴과 확정 버튼은 선택하지 않습니다. 다른 메뉴를 찾으세요."
        if (screen.packageName == SETTINGS && !node.label.contains("루틴") && !node.galleryCaption.contains("루틴"))
            return "설정에서는 모드 및 루틴 메뉴를 찾으세요. 보이지 않으면 목록을 움직이세요."
        return null
    }
}
