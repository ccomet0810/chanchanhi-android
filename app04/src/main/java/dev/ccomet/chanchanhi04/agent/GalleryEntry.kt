package dev.ccomet.chanchanhi04.agent

import java.util.UUID

// Container labels may be synthesized from children. Use only the node's own text or description.
private val galleryWhitespace = Regex("[\\s\\u00a0]+")
internal val Element.galleryCaption: String
    get() = (display?.text?.takeIf { it.isNotBlank() } ?: display?.description
        ?: if (display == null) label else "").trim().replace(galleryWhitespace, " ")
internal val Element.galleryKey get() = resource?.substringAfterLast('/')

/** Manual entry to Samsung Modes and Routines. Never select the global rotation tile. */
internal object GalleryEntry {
    private val settingsTitles = setOf("title", "preference_title", "settings_title")
    private val settingsLists = setOf("recycler_view", "recyclerview", "list", "preference_list")
    private val modes = setOf("모드 및 루틴", "모드와 루틴")
    private val above = setOf("연결", "기기 간 연결", "연결된 기기")
    private val below = setOf("소리 및 진동", "알림", "디스플레이", "배경화면 및 스타일", "테마", "홈 화면",
        "잠금화면 및 AOD", "보안 및 개인정보 보호", "위치", "안전 및 긴급", "계정 및 백업", "유용한 기능",
        "디지털 웰빙 및 자녀 보호 기능", "디바이스 케어", "애플리케이션", "일반", "접근성", "소프트웨어 업데이트",
        "사용 설명서", "휴대전화 정보", "태블릿 정보")

    fun guide(screen: Observation): ToolCall? {
        if (!screen.complete || screen.omitted != 0 || screen.packageName.isBlank()) return null
        val nodes = screen.elements.filter { it.visible && !it.bounds.isEmpty &&
            it.bounds.right > 0 && it.bounds.bottom > 0 && it.bounds.left < screen.width && it.bounds.top < screen.height }
        if (nodes.isEmpty() || nodes.any { it.role.endsWith("Dialog") || it.resource == "android:id/alertTitle" ||
                it.resource?.startsWith("android:id/button") == true }) return null

        fun step(action: Action, node: Element?, instruction: String, change: String): ToolCall? {
            if (node != null && (!node.enabled || node.editable || node.checked != null ||
                    Grounding.resolve(screen, screen, node.id) == null)) return null
            if (action == Action.TAP && node != null && (node.bounds.left < 0 || node.bounds.top < 0 ||
                    node.bounds.right > screen.width || node.bounds.bottom > screen.height ||
                    nodes.any { node.path.startsWith(it.path + "/") && it.clickable && (!it.enabled || it.checked != null) }))
                return null
            return ToolCall("gallery-entry-" + UUID.randomUUID(), Tool.GUIDE, "모드 및 루틴으로 이동해요.",
                snapshotId = screen.id, nodeId = node?.id, action = action, instruction = instruction,
                expectedChange = change, guideSource = GuideSource.GALLERY_ROUTINE)
        }

        fun settings(node: Element) = step(Action.TAP, node, "톱니바퀴 모양의 ‘설정’을 눌러 주세요.", "휴대폰 설정이 열려요.")
        when (screen.packageName) {
            "android", "com.android.permissioncontroller", "com.google.android.permissioncontroller",
            "com.android.packageinstaller", GalleryRoutineGuide.PACKAGE -> return null
            "com.sec.android.app.launcher" -> {
                val icons = nodes.filter { it.clickable && it.galleryCaption == "설정" }
                if (icons.isNotEmpty()) return settings(icons.singleOrNull() ?: return null)
            }
            "com.android.systemui" -> {
                // One UI exposes both a clickable View and its nested, non-clickable settings_button.
                val buttons = nodes.filter { it.galleryKey == "settings_button" || it.galleryKey == "qs_settings_button" }
                val gear = if (buttons.isNotEmpty()) buttons.singleOrNull() else
                    nodes.singleOrNull { it.clickable && it.galleryCaption == "설정" &&
                        (it.galleryKey == null || it.galleryKey == "settings" || it.role == "ImageButton") }
                if (gear == null || gear.galleryCaption.isNotBlank() && gear.galleryCaption != "설정") return null
                return settings(gear)
            }
            "com.android.settings" -> {
                val lists = nodes.filter { it.galleryKey in settingsLists || it.role == "RecyclerView" || it.role == "ListView" }
                val matches = nodes.filter { it.galleryCaption in modes }
                if (matches.isNotEmpty()) {
                    val title = matches.singleOrNull() ?: return null
                    // Some One UI builds expose a plain text child of a clickable preference.
                    if (title.galleryKey !in settingsTitles && !(title.resource == null && lists.any { list ->
                            nodes.any { row -> row.clickable && row.path.startsWith(list.path + "/") &&
                                (row === title || title.path.startsWith(row.path + "/")) }
                        })) return null
                    return step(Action.TAP, title, "‘${title.galleryCaption}’을 눌러 주세요.", "모드와 루틴을 관리하는 화면이 열려요.")
                }

                // Require multiple main-page rows in the same list. Never scroll a settings subpage blindly.
                val list = lists.singleOrNull { it.scrollable } ?: return null
                val labels = nodes.filter { it.galleryKey in settingsTitles && it.path.startsWith(list.path + "/") }
                    .map { it.galleryCaption }.toSet()
                val earlier = labels.intersect(above).size
                val later = labels.intersect(below).size
                val change = "‘모드 및 루틴’ 항목이 있는 쪽으로 이동해요."
                return when {
                    earlier >= 2 && later == 0 -> step(Action.SWIPE_UP, list, "목록을 위로 밀어 주세요.", change)
                    later >= 2 && earlier == 0 -> step(Action.SWIPE_DOWN, list, "목록을 아래로 밀어 주세요.", change)
                    else -> null
                }
            }
        }
        return step(Action.QUICK_SETTINGS, null, "화면 오른쪽 맨 위에서 아래로 쓸어내려 주세요.", "빠른 설정 창이 열려요.")
    }
}
