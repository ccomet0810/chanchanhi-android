package dev.ccomet.chanchanhi04.agent

import com.example.aplassistmvp0.accessibility.NodeBounds
import dev.ccomet.chanchanhi04.privacy.PrivacyGateway
import dev.ccomet.chanchanhi04.privacy.PseudonymVault
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DecisionTapGuideTest {
    private fun button(id: Int, label: String) = Element(
        id, "0/$id", "public.fixture:id/button$id", "Button", label,
        NodeBounds(20, 20 + id * 100, 400, 100 + id * 100), true, true,
        true, false, false, null, null, null, null,
    )

    private fun request(vararg nodes: Element) = AgentRequest(
        "공지사항 열기", emptyList(),
        Observation(50, "public.fixture", 2, 4, 8, 500, 900, true, nodes.toList()),
        emptyList(), 0, null,
    )

    @Test fun directNavigationUnderstandsExplicitUniqueControlsAcrossApps() {
        for ((label, goal) in listOf("글자 크기와 스타일" to "글자 크기와 스타일을 열어줘",
            "이용 안내" to "이 화면에서 ‘이용 안내’ 메뉴를 눌러 주세요.", "도시 목록" to "도시 목록 열기",
            "화면 크게/작게" to "화면 크게/작게 버튼을 눌러줘")) {
            val first = request(button(1, label), button(2, "도움말")).copy(goal = goal)
            val call = checkNotNull(DirectNavigation.guide(first))
            assertEquals(1, call.nodeId)
            assertEquals(Action.TAP, call.action)
            assertEquals(first.screen.id, call.snapshotId)
        }
        val row = button(1, "재생 목록 · 항목 3개").copy(role = "LinearLayout")
        val heading = button(8, "재생 목록").copy(path = "0/1/0", clickable = false, role = "TextView", resource = "android:id/title")
        val namedRow = request(row, heading).copy(goal = "재생 목록을 열어줘")
        assertEquals(1, DirectNavigation.guide(namedRow)?.nodeId)
        assertNull(DirectNavigation.guide(request(row).copy(goal = namedRow.goal)))
        val toggle = heading.copy(id = 9, path = "0/1/1", role = "Switch", checked = 0)
        assertNull(DirectNavigation.guide(request(row, heading, toggle).copy(goal = namedRow.goal)))
    }

    @Test fun directNavigationDelegatesAmbiguitySensitiveControlsAndLaterTurns() {
        val first = request(button(1, "이용 안내")).copy(goal = "이용 안내를 열어줘")
        for (goal in listOf("이용 안내는 열지 말아줘", "이용 안내를 열고 설정 바꿔줘", "안내 열어줘", "도와줘",
            "이용 안내를 열지 말고 고객 센터를 열어줘", "이용 안내 또는 다른 메뉴를 눌러줘")) {
            assertNull(goal, DirectNavigation.guide(first.copy(goal = goal)))
        }
        val duplicate = request(button(1, "이용 안내"), button(2, "이용 안내")).copy(goal = first.goal)
        assertNull(DirectNavigation.guide(duplicate))
        val edit = button(2, "입력").copy(editable = true)
        assertNull(DirectNavigation.guide(request(button(1, "이용 안내"), edit).copy(goal = first.goal)))
        for (title in listOf("계정 해제", "삭제", "결제", "허용", "확인", "새 비밀번호", "계속", "적용", "승인", "완료", "사용 중지", "전화번호")) {
            assertNull(title, DirectNavigation.guide(request(button(1, title)).copy(goal = "$title 버튼을 눌러줘")))
        }
        for (item in listOf(first.copy(screen = first.screen.copy(complete = false)),
            first.copy(screen = first.screen.copy(packageName = "com.example.banking")),
            first.copy(screen = first.screen.copy(privateRegions = listOf(NodeBounds(0,0,30,30)))),
            first.copy(taskContext = "기기 권한 확인"), first.copy(omittedExchanges = 2),
            first.copy(history = listOf(Exchange(ToolCall("prior", Tool.OBSERVE, "확인"), ToolResult("prior", "observed", "읽음")))))) {
            assertNull(DirectNavigation.guide(item))
        }
    }

    private fun response(choice: String = "node_1", confidence: Double = .96, runnerUp: Double = .03): JSONObject {
        val scores = JSONArray()
            .put(JSONObject().put("value", "node_1").put("probability", .97))
            .put(JSONObject().put("value", "use_terra").put("probability", runnerUp))
        val answer = JSONObject().put("name", "next").put("type", "choice")
            .put("choice", choice).put("confidence", confidence).put("probabilities", scores)
        return JSONObject().put("model", "gpt-6-luna").put("billingMode", "paid_api")
            .put("answers", JSONArray().put(answer))
    }

    @Test fun selectsOnlyAnEligibleVisibleTapWithAClearLead() {
        val request = request(button(1, "공지사항"), button(2, "결제"))
        val choice = checkNotNull(DecisionTapGuide.prepare(request))
        assertEquals(setOf("node_1"), choice.targets.keys)
        val call = checkNotNull(DecisionTapGuide.guide(request, choice, response()) { "‘$it’을 눌러주세요." })
        assertEquals(Action.TAP, call.action)
        assertEquals(50L, call.snapshotId)
        assertEquals(1, call.nodeId)
        assertEquals("‘공지사항’을 눌러주세요.", call.instruction)
        for (rejected in listOf(response("use_terra"), response("node_999"), response(confidence = .60), response(runnerUp = .90))) {
            assertNull(DecisionTapGuide.guide(request, choice, rejected) { it })
        }
    }

    @Test fun givesIncompleteEditableAndAmbiguouslyLabelledScreensToTerra() {
        val original = request(button(1, "공지사항"))
        assertNull(DecisionTapGuide.prepare(original.copy(screen = original.screen.copy(complete = false))))
        assertNull(DecisionTapGuide.prepare(request(button(1, "공지사항"), button(2, "검색어").copy(editable = true))))
        assertNull(DecisionTapGuide.prepare(request(button(1, "공지사항"), button(2, "공지사항"))))
        assertNull(DecisionTapGuide.prepare(original.copy(plan = listOf(PlanStep("다음 단계", "in_progress")))))
    }

    @Test fun privateLabelsAreRedactedInBothFastPathInputsAndChoiceDescriptions() {
        val phone = "010-5555-0123"
        val source = request(button(1, phone)).copy(goal = "$phone 연락처 열기")
        val vault = PseudonymVault()
        val shielded = PrivacyGateway().protect(source, vault).request
        val choice = checkNotNull(DecisionTapGuide.prepare(shielded))
        val payload = choice.bytes.toString(Charsets.UTF_8)
        assertFalse(payload.contains(phone))
        assertTrue(payload.contains("[전화번호1]"))
        PrivacyGateway.assertClean(payload)
        val call = checkNotNull(DecisionTapGuide.guide(shielded, choice, response()) { it })
        assertEquals(1, call.nodeId)
        assertEquals(phone, vault.restore(call.instruction))
    }
}
