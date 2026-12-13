package dev.ccomet.chanchanhi04.agent

import dev.ccomet.chanchanhi04.privacy.ScreenPrivacyPolicy
import java.util.UUID

/** First-turn only. The user must name the entire visible control and explicitly ask to open or tap it. */
internal object DirectNavigation {
    private val spaces = Regex("\\s+")
    private val command = Regex(
        """\s*(?:(?:버튼|메뉴|항목)\s*)?(?:을|를)?\s*(?:열기|누르기|(?:열어|눌러)\s*(?:줘요?|주세요|주십시오|보고 싶어요|보고 싶어)?)"""
    )
    private val titleCharacters = Regex("""[가-힣A-Za-z0-9][가-힣A-Za-z0-9 .·&()/-]{0,59}""")
    private val protectedLabel = Regex(
        "비밀번호|인증|보안|권한|개인정보|계정|로그인|로그아웃|비활성|활성화|차단|해제|취소|확인|적용|승인|완료|거부|거절|계속|다음|종료|주문|예약|구독|공유|업로드|다운로드|전화|통화|이체|출금|비우기|제거|사용 중지|덮어쓰기|업데이트|초대|게시|전달|복원|변경하기|수락|켜기|끄기|" +
            """\b(?:password|log\s?(?:in|out)|verify|confirm|continue|cancel|done|apply|accept|decline|approve|enable|disable|share|order|call|remove|erase|subscribe|upload|publish|invite)\b""",
        RegexOption.IGNORE_CASE
    )
    private val confirmation = setOf("확인", "동의", "허용", "예", "아니요", "허용 안 함", "allow", "confirm", "yes", "no")
    private val statefulRoles = setOf("Switch", "SwitchCompat", "CompoundButton", "ToggleButton", "CheckBox",
        "RadioButton", "SeekBar", "EditText", "Spinner")
    private val quotePairs = listOf("‘" to "’", "“" to "”", "'" to "'", "\"" to "\"")

    private fun namesControl(goal: String, title: String): Boolean {
        if (!titleCharacters.matches(title) || protectedLabel.containsMatchIn(title)) return false
        val plain = goal.startsWith(title) && command.matches(goal.substring(title.length))
        return plain || quotePairs.any { (open, close) ->
            val prefix = open + title + close
            goal.startsWith(prefix) && command.matches(goal.substring(prefix.length))
        }
    }

    fun guide(request: AgentRequest): ToolCall? {
        val screen = request.screen
        if (request.resolvedGoalPackage != null && request.resolvedGoalPackage != screen.packageName) return null
        if (!screen.complete || screen.omitted != 0 || request.image != null || request.taskContext != null ||
            request.history.isNotEmpty() || request.plan.isNotEmpty() || request.userAnswers.isNotEmpty() ||
            request.omittedExchanges != 0 || request.lastModelError != null || screen.privateRegions.isNotEmpty()) return null
        if (ScreenPrivacyPolicy.isSensitiveApp(screen.packageName) || ScreenPrivacyPolicy.isContactApp(screen.packageName) ||
            ScreenPrivacyPolicy.isMessagingApp(screen.packageName) || screen.packageName.contains("permissioncontroller")) return null
        val visible = screen.elements.filter { it.visible && !it.bounds.isEmpty }
        if (visible.any { it.editable || it.role.contains("Dialog", ignoreCase = true) ||
                it.clickable && it.label.trim().lowercase() in confirmation }) return null
        val goal = request.goal.trim().trimEnd('.', '!', '?').trimEnd().replace(spaces, " ")
            .removePrefix("현재 화면에서 ").removePrefix("이 화면에서 ")
        val matches = visible.filter { it.clickable }.mapNotNull { row ->
            val full = row.label.trim().replace(spaces, " ")
            val title = full.substringBefore(" · ")
            if (!namesControl(goal, title)) return@mapNotNull null
            row to title
        }
        val (row, title) = matches.singleOrNull() ?: return null
        if (!DecisionTapGuide.isSafeTapCandidate(row) || row.role in statefulRoles || !row.state.isNullOrBlank() ||
            protectedLabel.containsMatchIn(row.label) || Grounding.resolve(screen, screen, row.id) == null) return null

        val children = visible.filter { it.path.startsWith(row.path + "/") }
        if (children.any { it.clickable || it.checked != null || it.value != null || it.role in statefulRoles }) return null
        // Samsung preference rows may combine a heading and a summary. Bind only an actual descendant heading.
        if (row.label.trim().replace(spaces, " ") != title && children.none {
                it.label.trim().replace(spaces, " ") == title && it.resource?.substringAfterLast('/') == "title"
            }) return null
        return ToolCall("local-" + UUID.randomUUID(), Tool.GUIDE, "요청한 항목을 화면에서 확인했어요.",
            snapshotId = screen.id, nodeId = row.id, action = Action.TAP, instruction = "‘$title’을 눌러주세요.",
            expectedChange = "누른 뒤 열린 화면을 확인합니다.")
    }
}
