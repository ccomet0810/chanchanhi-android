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
