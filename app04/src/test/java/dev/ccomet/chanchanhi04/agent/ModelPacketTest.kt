package dev.ccomet.chanchanhi04.agent

import com.example.aplassistmvp0.accessibility.NodeBounds
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ModelPacketTest {
    private val nodes=(1..350).map{id->Element(id,"0/$id","demo:id/item$id","Button","한글 설명과 긴 항목 ".repeat(30),
        NodeBounds(0,0,100,100),true,true,true,false,false,null,null,null,null)}
    private val screen=Observation(1,"public.demo",1,1,1,720,1280,true,nodes)
    @Test fun compactFirstCloudPreservesEveryNodeAndItsUnknownStates() {
        val controls = nodes.take(12).mapIndexed { index, node ->
            if (index == 1) node.copy(enabled = false, visible = false, clickable = false, editable = true,
                scrollable = true, resource = null, checked = 0, selected = false, hasInput = false,
                state = "꺼짐", value = "0") else node
        }
        val first = AgentRequest("화면을 읽기 좋게 바꾸고 싶어요", emptyList(), screen.copy(elements = controls),
            emptyList(), 0, null, taskContext = "기존 설정을 보존")
        val schema = JSONObject(javaClass.getResourceAsStream("/guidance-turn-motion.schema.json")!!.bufferedReader().use { it.readText() })
        fun packet(compact: Boolean) = ModelPackets.build(first, schema, "기존 안내 조건", "gpt-6.1-terra",
            "guidance_turn_v04_motion", compactFirstCloud = compact)
        val regular = packet(false)
        val compact = packet(true)
        assertTrue(compact.bytes.size < regular.bytes.size)
        assertEquals(regular.visibleNodeIds, compact.visibleNodeIds)
        val body = JSONObject(compact.bytes.toString(Charsets.UTF_8))
        val format = body.getJSONObject("text").getJSONObject("format")
        assertEquals("guidance_turn_v04_motion", format.getString("name"))
        assertTrue(format.getBoolean("strict"))
        assertEquals(schema.toString(), format.getJSONObject("schema").toString())
        val wire = JSONObject(body.getJSONArray("input").getJSONObject(0).getString("content"))
        assertEquals("chanchanhi/0.4", wire.getString("protocol"))
        assertEquals(first.taskContext, wire.getString("taskContext"))
        assertEquals(first.screen.id, wire.getJSONObject("screen").getLong("snapshotId"))
        val screen = wire.getJSONObject("screen")
        val defaults = screen.getJSONObject("nodeDefaults")
        val traceScreen = compact.context.getJSONObject("screen")
        assertFalse(traceScreen.has("nodeDefaults"))
        assertTrue(traceScreen.getJSONArray("nodes").getJSONObject(0).has("editable"))
        val oldNodes = regular.context.getJSONObject("screen").getJSONArray("nodes")
        val newNodes = screen.getJSONArray("nodes")
        assertEquals(oldNodes.length(), newNodes.length())
        for (i in 0 until oldNodes.length()) {
            val old = oldNodes.getJSONObject(i)
            val packed = newNodes.getJSONObject(i)
            for (key in old.keys()) {
                val decoded = if (packed.has(key)) packed.get(key) else defaults.get(key)
                val expected = old.get(key)
                if (expected is org.json.JSONArray) assertEquals(expected.toString(), decoded.toString())
                else assertEquals("node $i field $key", expected, decoded)
            }
        }
        assertFalse(newNodes.getJSONObject(0).has("checked"))
        assertEquals(0, newNodes.getJSONObject(1).getInt("checked"))
        assertFalse(newNodes.getJSONObject(1).getBoolean("hasInput"))
    }

    @Test fun laterTurnsAndRecoveryKeepTheirExistingWireFormat() {
        val first = AgentRequest("안내", emptyList(), screen.copy(elements = nodes.take(4)), emptyList(), 0, null)
        val call = ToolCall("old", Tool.OBSERVE, "화면 확인")
        val history = listOf(Exchange(call, ToolResult("old", "observed", "이전 화면", first.screen)))
        for (request in listOf(first.copy(history = history), first.copy(omittedExchanges = 1),
            first.copy(lastModelError = "invalid_tool_shape"), first.copy(plan = listOf(PlanStep("현재 조건", "in_progress"))),
            first.copy(userAnswers = listOf(UserAnswer("시간", "오전"))),
            first.copy(image = ScreenImage(first.screen, "AA==", 720, 1280)))) {
            fun payload(compact: Boolean) = ModelPackets.build(request, JSONObject(), "안내", "gpt-6.1-terra",
                compactFirstCloud = compact).bytes
            assertArrayEquals(payload(false), payload(true))
        }
    }

    @Test fun `image and Korean context fit the entire UTF8 transport budget`() {
        val answer=UserAnswer("몇 시로 할까요?","오전 7시")
        val request=AgentRequest("공개 화면 안내",listOf(PlanStep("시간 맞추기","in_progress")),screen,emptyList(),0,
            ScreenImage(screen,"A".repeat(163840),720,1280),userAnswers=listOf(answer),taskContext="actual app=chanchanhi-test; package=dev.ccomet.chanchanhi; assistant=false")
        val packet=ModelPackets.build(request,JSONObject().put("type","object"),"도구 안내","gpt-6.1-terra")
        assertTrue(packet.bytes.size<=250000)
        assertEquals("공개 화면 안내",packet.context.getString("goal"))
        assertEquals("오전 7시",packet.context.getJSONArray("userAnswers").getJSONObject(0).getString("answer"))
        assertEquals(request.taskContext,packet.context.getString("taskContext"))
        assertFalse(packet.complete)
        assertTrue(packet.context.getJSONObject("screen").getInt("omittedNodeCount")>0)
        assertTrue("packet budgeting must be logarithmic",packet.buildPasses<=12)
        println("PACKET_BUDGET_BENCH "+JSONObject().put("nodes",nodes.size).put("retained",packet.visibleNodeIds.size)
            .put("beforeSerializations",1+nodes.size-packet.visibleNodeIds.size).put("afterSerializations",packet.buildPasses).put("bytes",packet.bytes.size))
        assertTrue(JSONObject(packet.bytes.toString(Charsets.UTF_8)).getJSONArray("input").getJSONObject(0).getJSONArray("content").length()==2)
    }
    @Test fun `old observations may be clipped but answers and current plan remain`() {
        val call=ToolCall("old",Tool.OBSERVE,"이전 관찰")
        val exchange=Exchange(call,ToolResult("old","observed","이전 화면",screen))
        val request=AgentRequest("목표",listOf(PlanStep("현재 조건","in_progress")),screen.copy(elements=nodes.take(2)),List(24){exchange},0,null,
            userAnswers=listOf(UserAnswer("조건","사용자 선택")),taskContext="verified OS task facts")
        val packet=ModelPackets.build(request,JSONObject().put("type","object"),"안내","gpt-6.1-terra")
        assertTrue(packet.context.getInt("omittedExchanges")>0)
        assertEquals(request.taskContext,packet.context.getString("taskContext"))
        assertTrue(packet.complete)
        assertEquals("사용자 선택",packet.context.getJSONArray("userAnswers").getJSONObject(0).getString("answer"))
        assertEquals("현재 조건",packet.context.getJSONArray("plan").getJSONObject(0).getString("step"))
    }
}
