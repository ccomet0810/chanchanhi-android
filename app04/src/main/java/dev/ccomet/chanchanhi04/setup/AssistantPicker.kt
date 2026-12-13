package dev.ccomet.chanchanhi04.setup

import dev.ccomet.chanchanhi04.agent.*
import java.util.UUID

internal val AgentState.waitingForAssistantChoice: Boolean
    get() = phase == Phase.PAUSED && readIssue == AssistantPicker.CONFIRM

/** The picker is a system surface, not a replayable route. Never infer a button
 * location from a screenshot, item order or a previous OS version. */
internal object AssistantPicker {
    val controllers = setOf("com.android.permissioncontroller", "com.google.android.permissioncontroller")
    const val CONFIRM = "assistant_confirmation"
    const val OVERVIEW = "assistant_default_apps"
    const val MISSING = "assistant_not_visible"
    const val AMBIGUOUS = "assistant_ambiguous"
    const val CHECKED = "assistant_pending_confirmation"
    const val UNAVAILABLE = "assistant_picker_unavailable"

    private val titles = setOf(
        "기본 디지털 어시스턴트 앱", "디지털 어시스턴트 앱", "기본 디지털 도우미 앱", "디지털 도우미 앱",
        "기기 도우미 앱", "기기 도움 앱", "default digital assistant app", "digital assistant app", "assist app"
    ).mapTo(mutableSetOf()) { it.filterNot(Char::isWhitespace) }
    fun isTitle(text: String) = text.lowercase().filterNot(Char::isWhitespace) in titles
    private val overviewTitles = setOf("기본앱", "기본앱선택", "defaultapps", "choosedefaultapps")
    fun isOverviewTitle(text: String) = text.lowercase().filterNot(Char::isWhitespace) in overviewTitles
    private fun hasOverviewHeading(nodes: List<Element>) = nodes.any { node ->
        !node.clickable && !node.editable &&
            sequenceOf(node.display?.text, node.display?.description, node.label).any { it != null && isOverviewTitle(it) } &&
            nodes.none { it.clickable && node.path.startsWith(it.path + "/") }
    }
    private fun categoryTitle(node: Element) = node.role == "TextView" && node.display?.heading != true &&
        node.resource?.substringAfterLast('/') == "title" && isTitle(node.label)
    private val dialogIds = setOf("button1", "button2", "button3", "alertTitle", "buttonPanel")
    private val confirmationLabels = setOf("동의", "허용", "확인", "취소", "변경", "allow", "confirm", "cancel", "ok")
    private fun confirmation(node: Element) = node.resource?.substringAfterLast('/') in dialogIds ||
        (node.role == "Button" && node.label.trim().lowercase() in confirmationLabels)
    private fun choice(node: Element) = node.role == "RadioButton" || node.role == "CheckedTextView"

    // The permission controller can expose only its toolbar while it loads the installed apps.
    fun waitingForRows(screen: Observation): Boolean {
        if (screen.packageName !in controllers) return false
        val visible = screen.elements.filter { it.visible && !it.bounds.isEmpty }
        if (visible.any { choice(it) || confirmation(it) }) return false
        // The Default apps overview contains preferences, not radio buttons.
        return !(hasOverviewHeading(visible) && visible.any(::categoryTitle))
    }

    /** A null result leaves regular, readable navigation to the existing guide.
     * An unreadable or ambiguous picker must not be guessed by the AI. */
    fun guide(task: CapabilityGuideContext, screen: Observation, actual: SetupSnapshot): ToolCall? {
        val controller = screen.packageName in controllers
        if (screen.packageName !in task.settingsPackages) {
            if (controller) throw ObservationUnavailable(UNAVAILABLE)
            return null
        }
        val nodes = screen.elements.filter { it.visible && !it.bounds.isEmpty && !it.editable }
        if (nodes.any(::confirmation)) {
            throw ObservationUnavailable(CONFIRM)
        }
        val overview = controller && hasOverviewHeading(nodes)
        val hasTitle = nodes.any { node ->
            sequenceOf(node.display?.text, node.display?.description, node.label)
                .any { it != null && isTitle(it) }
        }
        val rows = nodes.filter(::choice)
        if (overview && rows.isNotEmpty()) throw ObservationUnavailable(UNAVAILABLE)
        if(!controller && !hasTitle)return null
        if ((!controller || overview) && rows.isEmpty()) {
            // One UI can present a parent menu in the permission controller itself.
            // A picker toolbar alone must never be mistaken for a clickable preference.
            val entries=nodes.filter{ (overview || it.resource=="android:id/title") && categoryTitle(it) }
            if(entries.isEmpty()) {
                if (overview) throw ObservationUnavailable(OVERVIEW)
                return null
            }
            val entry=entries.singleOrNull() ?: throw ObservationUnavailable(AMBIGUOUS)
            val parent=nodes.filter{entry.path.startsWith(it.path+"/")&&it.clickable}
                .maxByOrNull{it.path.length} ?: throw ObservationUnavailable(UNAVAILABLE)
            if(actual.assistant)throw ObservationUnavailable(CHECKED)
            if(!screen.complete || screen.omitted!=0 || !entry.enabled || !parent.enabled ||
                parent.checked != null || parent.role == "Switch" || entry.checked != null ||
                nodes.any{it.path.startsWith(parent.path+"/") && (it.checked!=null || it.role=="Switch")} ||
                entry.bounds.left<0 || entry.bounds.top<0 || entry.bounds.right>screen.width ||
                entry.bounds.bottom>screen.height || Grounding.resolve(screen,screen,entry.id)==null)
                throw ObservationUnavailable(UNAVAILABLE)
            return ToolCall("assistant-"+UUID.randomUUID(),Tool.GUIDE,"기본 도우미를 고르는 메뉴예요.",
                snapshotId=screen.id,nodeId=entry.id,action=Action.TAP,
                instruction="‘${entry.label}’ 항목을 눌러 주세요.",
                expectedChange="도우미로 설정할 수 있는 앱 목록이 열립니다.",
                guideSource=GuideSource.ASSISTANT_PICKER)
        }
        if (!hasTitle || rows.isEmpty() || !screen.complete || screen.omitted != 0)
            throw ObservationUnavailable(UNAVAILABLE)
        if (actual.assistant) throw ObservationUnavailable(CHECKED)

        // Samsung exposes the radio button as the whole row. AOSP uses a non-clickable
        // radio and title in sibling branches under one clickable preference.
        val candidates = rows.mapNotNull { radio ->
            val row=if(radio.clickable)radio else nodes.filter{
                it.clickable&&radio.path.startsWith(it.path+"/")&&it.role.endsWith("Layout")
            }.maxByOrNull{it.path.length}?:return@mapNotNull null
            if(row!==radio && rows.count{it.path.startsWith(row.path+"/")}!=1)return@mapNotNull null
            val title = nodes.filter { it.path.startsWith(row.path + "/") &&
                it.resource?.substringAfterLast('/') == "title" }
            when {
                title.isEmpty() && row===radio && row.label.trim() == task.appLabel -> row
                title.size == 1 && title.single().label.trim() == task.appLabel ->
                    if (row===radio && row.label.trim() == task.appLabel) row else title.single()
                else -> null
            }?.let { Triple(row,radio,it) }
        }
        if (candidates.isEmpty()) throw ObservationUnavailable(MISSING)
        val (row, radio, target) = candidates.singleOrNull() ?: throw ObservationUnavailable(AMBIGUOUS)
        if (radio.checked == 1 || radio.selected == true || row.selected == true) throw ObservationUnavailable(CHECKED)
        if (!row.enabled || !row.clickable || !radio.enabled || radio.checked != 0 || !target.enabled ||
            target.bounds.top < 0 || target.bounds.bottom > screen.height ||
            target.bounds.left < 0 || target.bounds.right > screen.width ||
            Grounding.resolve(screen, screen, target.id) == null) throw ObservationUnavailable(UNAVAILABLE)

        return ToolCall("assistant-" + UUID.randomUUID(), Tool.GUIDE, "설치한 앱과 이름이 일치하는 항목이에요.",
            snapshotId = screen.id, nodeId = target.id, action = Action.TAP,
            instruction = "‘${task.appLabel}’ 항목을 선택해 주세요. 확인 창이 뜨면 내용을 읽고 직접 결정해 주세요.",
            expectedChange = "기본 도우미가 변경되거나 확인 창이 열립니다.",
            guideSource = GuideSource.ASSISTANT_PICKER)
    }
}
