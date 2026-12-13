package dev.ccomet.chanchanhi04.agent

import java.util.UUID

/** Per-session guide. Identify controls on the current screen, never perform the action. */
internal class GalleryRoutineGuide {
    companion object {
        const val PACKAGE = "com.samsung.android.app.routines"
        private val create = setOf("루틴 만들기", "새 루틴 만들기", "루틴 추가")
        private val addCondition = setOf("이 루틴이 시작되는 조건 추가하기", "이 루틴이 시작되는 조건 추가", "조건 추가하기", "조건 추가")
        private val addAction = setOf("이 루틴으로 실행할 동작 추가하기", "이 루틴으로 실행할 동작 추가", "동작 추가하기", "동작 추가")
        private val conditionTitles = setOf("언제 실행할까요", "추천 조건", "모든 조건", "조건 선택")
        private val actionTitles = setOf("무엇을 할까요", "추천 동작", "모든 동작", "동작 선택")
        private val pickerCountIds = setOf("toolbar_custom_count_text", "selected_count", "selection_count")
        private val tabIds = setOf("title", "tab_title", "tab_text")
        private val dialogTitleIds = setOf("alertTitle", "dialog_title", "dialogTitle")
        private val doneIds = setOf("button1", "done_button", "button_done", "btn_done")
    }

    private enum class Page(val hint: String) {
        ENTRY("휴대폰 설정에서 ‘모드 및 루틴’을 찾아 주세요."),
        TABS("‘모드 및 루틴’에서 ‘루틴’을 누르고 ＋를 찾아 주세요."),
        CONDITION("조건 목록에서 ‘앱 실행’을 찾아 주세요."),
        APPS("‘갤러리’ 하나만 선택한 뒤 ‘완료’를 눌러 주세요."),
        ACTION("동작 목록에서 ‘디스플레이’의 ‘화면 방향’을 찾아 주세요."),
        ROTATION("루틴의 ‘화면 방향’에서 ‘자동 회전’을 선택해 주세요."),
        EDIT("새 루틴에서 조건은 ‘갤러리’ 앱 실행, 동작은 ‘화면 방향’ 자동 회전인지 확인해 주세요."),
        SAVE("루틴 저장을 마쳤다면 찬찬히로 돌아가 주세요.")
    }
    private var page = Page.ENTRY
    // A collapsed header can hide the title while scrolling, but only in the same list window.
    private var menuWindow: Int? = null
    private var proposedSave: String? = null
    private var saveTapped = false
    private val navigation = mutableListOf<RouteMemory.Step>()
    var savePresented = false
        private set
    var atRoutineList = false
        private set

    // A proposal can be discarded if the window changes before the pointer is displayed.
    fun presented(call: ToolCall) {
        if (call.callId == proposedSave) savePresented = true
    }

    fun tapped(call: ToolCall) {
        if (savePresented && call.callId == proposedSave) saveTapped = true
    }

    fun stage(step: RouteMemory.Step) {
        // A detour followed by a return to the same page replaces that branch.
        val earlier = navigation.indexOfFirst { it.from == step.from }
        if (earlier >= 0) navigation.subList(earlier, navigation.size).clear()
        if (navigation.size < 12) navigation += step
    }

    fun rememberIfSaved(list: Observation, memory: RouteMemory): Boolean {
        if (!saveTapped || !atRoutineList || list.elements.none {
                it.visible && it.galleryKey == "routine_main_item_title" && it.galleryCaption.contains("갤러리")
            }) return false
        // Swipes and private pickers separate independently verified navigation edges.
        var saved = false
        for (step in navigation) if (memory.commit(listOf(step))) saved = true
        navigation.clear()
        return saved
    }

    /** Only navigation is delegated. Never send app pickers, named drafts or confirmation dialogs. */
    fun localOnly(screen: Observation): Boolean {
        if (page == Page.SAVE || screen.packageName !in GalleryNavigation.packages) return true
        val nodes = screen.elements.filter { it.visible }
        if (nodes.any { it.galleryKey in dialogTitleIds || it.role.endsWith("Dialog") ||
                it.resource?.startsWith("android:id/button") == true || it.editable && it.hasInput == true }) return true
        if (screen.packageName != PACKAGE) return false
        if (nodes.any { it.galleryKey in pickerCountIds || it.galleryKey == "edit_routine_name" ||
                it.editable && (it.hasInput != false || it.galleryKey?.contains("search") != true) ||
                it.role in setOf("CheckBox", "RadioButton") ||
                it.galleryCaption in setOf("앱 선택", "완료", "확인", "루틴 편집", "루틴 수정") }) return true
        val draft = nodes.any { it.galleryCaption == "저장" || it.galleryCaption == "취소" }
        return draft && nodes.none { it.galleryCaption in addCondition || it.galleryCaption in addAction }
    }

    fun preparingNavigation() {
        visual = emptySet()
        hint = "다음 메뉴를 찾지 못했어요. 목록을 조금 움직인 뒤 다시 확인해 주세요."
    }
    fun recheckDraft(call: ToolCall, latest: Observation) {
        // A toolbar animation may invalidate the proposed Save. Run all draft checks
        // again, but never re-enter the creation path on a list or a different app.
        if (!savePresented && call.callId == proposedSave && latest.packageName == PACKAGE &&
            latest.elements.any { it.visible && it.galleryCaption == "저장" }) {
            proposedSave = null
            page = Page.EDIT
        }
    }
    private var hint = Page.ENTRY.hint
    private var visual = emptySet<String>()
    fun help(): String = hint
    fun visualTargets(): Set<String> = visual
    // Observation itself can fail before the next guide() call. Only non-mutating menu entries
    // are eligible, and a contradictory or ambiguous tree below clears this immediately.
    private fun Page.menuTargets() = when (this) {
        Page.TABS -> setOf("루틴")
        Page.CONDITION -> setOf("앱 실행")
        Page.ACTION -> setOf("화면 방향")
        else -> emptySet()
    }

    fun guide(screen: Observation): ToolCall? {
        val sameMenuWindow = menuWindow == screen.windowId
        menuWindow = null
        visual = emptySet()
        atRoutineList = false
        hint = if (savePresented) Page.SAVE.hint
            else "현재 화면에서 다음 항목을 확인하기 어려워요. 모드 및 루틴 화면에서 다시 확인해 주세요."
        val nodes = screen.elements.filter {
            it.visible && !it.bounds.isEmpty && it.bounds.left < screen.width && it.bounds.top < screen.height &&
                it.bounds.right > 0 && it.bounds.bottom > 0
        }
        fun one(vararg texts: String) = nodes.singleOrNull { it.galleryCaption in texts }
        fun has(text: String) = nodes.any { it.galleryCaption == text }
        val titles = nodes.filter { it.galleryKey in dialogTitleIds }
        val dialog = titles.isNotEmpty() || nodes.any {
            it.galleryKey == "button2" || it.role.endsWith("Dialog") || it.resource?.startsWith("android:id/button") == true }
        val complete = screen.complete && screen.omitted == 0
        if (page == Page.SAVE && (!savePresented || !complete || dialog || screen.packageName != PACKAGE)) return null
        if (screen.packageName != PACKAGE) {
            // Do not start the route over when a permission prompt or an external picker covers the draft.
            if (dialog || page != Page.ENTRY && screen.packageName != "com.android.settings") return null
            page = Page.ENTRY
            hint = page.hint
            val step = GalleryEntry.guide(screen)
            if (step == null && screen.packageName == "com.android.settings" &&
                !has("모드 및 루틴") && !has("모드와 루틴") && nodes.none { it.editable || it.checked != null })
                visual = setOf("모드 및 루틴")
            return step
        }

        fun show(node: Element?, message: String, next: Page, action: Action = Action.TAP): ToolCall? {
            if (!complete || node == null || !node.enabled || node.editable ||
                Grounding.resolve(screen, screen, node.id) == null) return null
            if (action == Action.TAP && (node.display?.heading == true || node.bounds.top < 0 || node.bounds.bottom > screen.height ||
                    node.bounds.left < 0 || node.bounds.right > screen.width ||
                    nodes.any { it.clickable && !it.enabled && node.path.startsWith(it.path + "/") })) return null
            page = next
            hint = next.hint
            visual = next.menuTargets()
            return ToolCall("gallery-" + UUID.randomUUID(), Tool.GUIDE, "갤러리 자동 회전 루틴을 만들어요.",
                snapshotId = screen.id, nodeId = node.id, action = action, instruction = message,
                expectedChange = next.hint, guideSource = GuideSource.GALLERY_ROUTINE)
        }
        fun scroll(label: String, next: Page): ToolCall? {
            val lists = nodes.filter { it.scrollable && it.enabled && it.bounds.bottom - it.bounds.top > screen.height / 4 }
            // One UI nests the actual list inside a full-screen scrollable app bar host.
            val list = lists.singleOrNull { parent -> lists.none { it.path.startsWith(parent.path + "/") } }
            return show(list, "‘$label’ 항목이 보일 때까지 목록을 위로 밀어 주세요.", next, Action.SWIPE_UP)
        }

        val tabs = nodes.filter { it.galleryKey in tabIds || it.role == "Tab" }
        val tab = tabs.singleOrNull { it.galleryCaption == "루틴" }
        val mode = tabs.singleOrNull { it.galleryCaption == "모드" }
        if (page == Page.SAVE) {
            // Back/cancel also lead to the list. End only the guide, never the experiment.
            if (mode != null && mode.selected != true && tab?.selected == true &&
                nodes.none { it.editable } && !has("저장") && !has("취소") && !has("완료") &&
                nodes.any { it.galleryKey == "routine_main_item_title" ||
                    it.galleryKey in setOf("menu_add_routine", "add_routine") && it.galleryCaption in create }) {
                atRoutineList = true
                return null
            }
            // One UI shows a name and icon picker after Save. Never read the name itself.
            val name = nodes.singleOrNull { it.editable } ?: return null
            if (name.galleryKey != "edit_routine_name" || !name.enabled ||
                one("루틴 이름")?.galleryKey != "edit_routine_name_category" ||
                one("취소") == null || has("저장")) return null
            if (name.hasInput != true) {
                hint = "루틴 이름을 입력하고 ‘완료’를 누른 뒤 돌아와 주세요."
                return null
            }
            val label = one("완료")?.takeIf { it.enabled } ?: return null
            val button = nodes.singleOrNull { it.galleryKey in doneIds && it.galleryKey != "button1" &&
                it.clickable && (it == label || label.path.startsWith(it.path + "/")) }
            return show(button, "루틴 이름을 확인하고 ‘완료’를 눌러 주세요.", Page.SAVE)
        }

        val done = one("완료", "확인")?.takeIf { it.galleryKey in doneIds || it.clickable && it.role == "Button" }
        // A renamed radio ID is acceptable only in a verified screen-orientation dialog.
        if (titles.singleOrNull()?.galleryCaption == "화면 방향" && one("화면 방향") != null) {
            page = Page.ROTATION
            hint = "‘자동 회전’이 선택됐는지 확인해 주세요."
            val auto = one("자동 회전", "자동회전") ?: return null
            val radio = nodes.singleOrNull { (it.galleryKey == "rotation_radio_auto_rotate" || it.role == "RadioButton") &&
                (it === auto || auto.path.startsWith(it.path + "/") || it.path.startsWith(auto.path + "/")) } ?: return null
            if (!auto.enabled || !radio.enabled) return null
            return when (radio.checked) {
                0 -> show(radio, "‘자동 회전’을 선택해 주세요.", Page.ROTATION)
                1 -> if (nodes.any { it !== radio && it.role == "RadioButton" && it.checked == 1 }) null
                    else done?.let { show(it, "‘${it.galleryCaption}’ 버튼을 눌러 주세요.", Page.EDIT) }
                else -> null
            }
        }
        if (dialog || nodes.any { it.editable && it.hasInput == true }) return null

        val counts = nodes.filter { it.galleryKey in pickerCountIds }
        if (counts.isNotEmpty() || has("앱 선택") && done != null) {
            page = Page.APPS
            hint = "갤러리 한 개만 선택했는지 확인해 주세요."
            val count = if (counts.isEmpty()) "앱 선택" else counts.singleOrNull()?.galleryCaption ?: return null
            val chips = nodes.filter { it.galleryCaption.endsWith(" 삭제") || it.galleryCaption.endsWith(" 제거") }
            if (count in setOf("1", "1개 선택", "1개 선택됨", "1개 앱 선택됨")) {
                if (chips.singleOrNull()?.galleryCaption !in setOf("갤러리 삭제", "갤러리 제거")) return null
                return done?.let { show(it, "갤러리 하나가 선택됐어요. ‘${it.galleryCaption}’ 버튼을 눌러 주세요.", Page.EDIT) }
            }
            if (done == null || count !in setOf("앱 선택", "0", "0개 선택", "0개 선택됨") ||
                has("선택된 앱") || chips.isNotEmpty() || nodes.any { it.checked == 1 }) return null
            if (!has("갤러리")) return scroll("갤러리", Page.APPS)
            val app = one("갤러리")?.takeIf { it.galleryKey in setOf("title", "app_name", "app_title") || it.clickable }
            return show(app, "‘갤러리’를 선택해 주세요. 앱을 사용하는 동안 적용돼요.", Page.APPS)
        }

        if (has("완료") || has("확인")) return null
        val fields = nodes.filter { it.editable }
        if (has("저장") || has("취소") && nodes.any { it.galleryCaption in create }) {
            if (fields.isNotEmpty()) return null
            page = Page.EDIT
            hint = "새 루틴의 조건과 동작을 확인해 주세요. 설정이 다르면 저장하지 마세요."
            if (nodes.count { it.galleryCaption in create } != 1 || !has("저장") || !has("취소") ||
                has("루틴 편집") || has("루틴 수정")) return null
            val emptyCondition = nodes.filter { it.galleryCaption in addCondition }
            val emptyAction = nodes.filter { it.galleryCaption in addAction }
            val conditions = nodes.filter { it.galleryCaption.endsWith("조건 삭제") || it.galleryCaption.endsWith("조건 제거") }
            val actions = nodes.filter { it.galleryCaption.endsWith("동작 삭제") || it.galleryCaption.endsWith("동작 제거") }
            if (conditions.isEmpty() && emptyCondition.isNotEmpty()) {
                if (emptyAction.size != 1 || actions.isNotEmpty()) return null
                return show(emptyCondition.singleOrNull(), "‘언제 실행할까요?’ 아래에서 조건을 추가해 주세요.", Page.CONDITION)
            }
            val appCondition = one("앱 실행", "앱 열기", "앱을 열 때")?.galleryCaption ?: return null
            if (one("갤러리") == null ||
                conditions.singleOrNull()?.galleryCaption !in setOf("$appCondition 조건 삭제", "$appCondition 조건 제거")) return null
            if (actions.isEmpty() && emptyAction.isNotEmpty()) {
                return show(emptyAction.singleOrNull(), "‘무엇을 할까요?’ 아래에서 동작을 추가해 주세요.", Page.ACTION)
            }
            if (one("화면 방향") == null || one("자동 회전", "자동회전") == null ||
                actions.singleOrNull()?.galleryCaption !in setOf("화면 방향 동작 삭제", "화면 방향 동작 제거") ||
                !has("루틴이 종료될 때") || one("동작 1개", "동작 1개 되돌리기") == null) return null
            val save = one("저장")?.takeIf { it.galleryKey in setOf("textview", "save_button", "button_save") ||
                it.role == "Button" && it.clickable }
            return show(save, "갤러리에서 자동 회전이 맞으면 ‘저장’을 눌러 주세요.", Page.SAVE)
                ?.also { proposedSave = it.callId }
        }

        if (mode != null && tab != null) {
            if (fields.isNotEmpty()) return null
            page = Page.TABS
            hint = page.hint
            val add = nodes.filter { it.galleryCaption in create &&
                (it.galleryKey in setOf("menu_add_routine", "add_routine") || it.clickable && it.role.endsWith("Button")) }
            if (add.isNotEmpty()) return show(add.singleOrNull(), "＋를 눌러 새 루틴을 만들어 주세요.", Page.EDIT)
            return show(tab.takeUnless { it.selected == true }, "‘루틴’을 눌러 주세요.", Page.TABS)
        }

        // A list heading can disappear on scroll. Only reuse the previous list type when the
        // search control is still present; never let a stale page choose between conflicting headings.
        // Some One UI versions keep an empty search field in both menus. Never treat
        // arbitrary editors, a search query, or the field's own label as list evidence.
        val conditions = nodes.any { !it.editable && it.galleryCaption.removeSuffix("?") in conditionTitles }
        val actions = nodes.any { !it.editable && (it.galleryCaption.removeSuffix("?") in actionTitles ||
            it.galleryCaption == "디스플레이" && (it.galleryKey == "collapsing_appbar_extended_subtitle" || it.display?.heading == true)) }
        if (conditions && actions) return null
        val field = fields.singleOrNull()
        if (fields.isNotEmpty()) {
            if (field == null || field.hasInput != false || !field.enabled) return null
            val searchField = field.galleryKey == "search_src_text" ||
                (field.galleryKey?.split('_')?.contains("search") == true &&
                    (field.role == "AutoCompleteTextView" || field.galleryCaption == "검색"))
            if (!searchField || !(conditions || actions || sameMenuWindow)) return null
        }
        val search = field != null || nodes.any { it.galleryKey == "action_search" || it.clickable && it.galleryCaption == "검색" }
        page = when {
            conditions -> Page.CONDITION
            actions -> Page.ACTION
            search && page == Page.APPS && has("앱 실행") -> Page.CONDITION
            search && page in setOf(Page.CONDITION, Page.ACTION) -> page
            else -> {
                if ((nodes.isEmpty() || !complete) && nodes.none { it.checked != null || it.galleryCaption in setOf("루틴", "앱 실행", "화면 방향") })
                    visual = page.menuTargets()
                return null
            }
        }
        if (complete) menuWindow = screen.windowId
        hint = page.hint
        val target = when (page) {
            Page.CONDITION -> {
                if (has("앱 실행")) return show(one("앱 실행"), "‘앱 실행’을 눌러 주세요.", Page.APPS)
                "앱 실행"
            }
            Page.ACTION -> {
                if (has("화면 방향")) return show(one("화면 방향"), "‘화면 방향’을 눌러 주세요.", Page.ROTATION)
                val display = one("디스플레이")
                if (display == null && has("디스플레이")) return null
                if (display != null && display.galleryKey != "collapsing_appbar_extended_subtitle" && display.display?.heading != true)
                    return show(display, "‘디스플레이’를 눌러 주세요.", Page.ACTION)
                "화면 방향"
            }
            else -> return null
        }
        val step = scroll(target, page)
        if (step == null && nodes.none { it.checked != null }) visual = page.menuTargets()
        return step
    }
}
