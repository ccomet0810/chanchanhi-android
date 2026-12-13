package dev.ccomet.chanchanhi04.agent

import com.example.aplassistmvp0.accessibility.NodeBounds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RepeatDeliveryGuideTest {
    private val goal = "배민에서 치킨 목록을 보고 싶어"

    private fun page(id: Long, title: String, vararg choices: String, moved: Boolean = false): Observation {
        val labels = listOf(title) + choices
        val nodes = labels.mapIndexed { index, label ->
            val slot = if (moved) labels.size - index + 5 else index
            val top = 100 + slot * 85
            Element(slot + 1, "0/$slot", if (index == 0) "food:id/title" else "food:id/category",
                if (index == 0) "TextView" else "Button", label, NodeBounds(60,top,660,top + 70),
                enabled = true, visible = true, clickable = index != 0, editable = false, scrollable = false,
                hasInput = null, checked = null, selected = null, state = null)
        }
        return Observation(id,"demo.food",3,1,1,1080,1920,true,nodes)
    }

    private class MenuDevice(var page: Observation) : DevicePort {
        override suspend fun observe() = page
        override suspend fun capture(): ScreenImage = error("Text navigation should not request an image")
        override fun installedApps() = emptyList<AppEntry>()
        override fun render(state: AgentState) = Unit
        override fun speak(message: String) = Unit
        override fun stopSpeech() = Unit
        override val imagesAllowed = false
    }

    @Test fun repeatedRequestFindsMovedCategoriesAndReplansFromAnUnexpectedPage() = runTest {
        val home = page(1,"배달 홈","음식 카테고리","포장")
        val categories = page(2,"음식 종류","치킨","피자")
        val result = page(3,"치킨 가게 목록","가게 보기")
        val device = MenuDevice(home)
        val requests = mutableListOf<String>()
        val model = object : AgentModel {
            override suspend fun next(request: AgentRequest): ToolCall {
                val screen = request.screen
                val title = screen.elements.first().label
                requests += title
                val callId = "model-${requests.size}"
                if (title == "치킨 가게 목록") return ToolCall(callId, Tool.FINISH, "목록에 도착했어요",
                    snapshotId = screen.id, evidenceNodeIds = listOf(screen.elements.first().id))
                val choice = when (title) {
                    "배달 홈" -> "음식 카테고리"
                    "음식 종류" -> "치킨"
                    "새 분류 화면" -> "음식별로 찾기"
                    else -> error("Unexpected page: $title")
                }
                val target = screen.elements.single { it.label == choice }
                return ToolCall(callId,Tool.GUIDE,"화면 안내",snapshotId = screen.id,nodeId = target.id,
                    action = Action.TAP,instruction = "‘$choice’을 눌러주세요.",expectedChange = "목록이 열립니다.")
            }
        }
        val recorder = object : SessionRecorder {
            override fun begin(sessionId: String, goal: String) = Unit
            override fun event(kind: String, value: Any?) = Unit
        }
        val loop = AgentLoop(backgroundScope, model, device, recorder, RouteMemory.inMemory(), { true })
        var serial = 0L
        fun tap(label: String, next: Observation) {
            val current = device.page
            val target = current.elements.single { it.label == label }
            assertEquals(target.bounds, loop.state.value.target)
            device.page = next
            loop.onInteraction(UserInteraction(++serial, current.packageName,current.windowId,target.path,target.resource,"click"))
            advanceTimeBy(2000)
            runCurrent()
        }
        loop.start(goal)
        runCurrent()
        tap("음식 카테고리",categories)
        tap("치킨",result)
        assertEquals(Phase.COMPLETE,loop.state.value.phase)
        assertEquals(listOf("배달 홈","음식 종류","치킨 가게 목록"),requests)

        val movedHome = page(4,"배달 홈","음식 카테고리","포장",moved = true)
        device.page = movedHome
        loop.start(goal)
        runCurrent()
        tap("음식 카테고리",page(5,"음식 종류","치킨","피자",moved = true))
        assertEquals(3,requests.size)
        tap("치킨",result.copy(id = 6))
        assertEquals(Phase.COMPLETE,loop.state.value.phase)

        device.page = movedHome.copy(id = 7)
        loop.start(goal)
        runCurrent()
        val beforeChange = requests.size
        val replacement = page(8,"새 분류 화면","음식별로 찾기","가게 목록")
        tap("음식 카테고리",replacement)
        assertEquals(listOf("새 분류 화면"),requests.drop(beforeChange))
        assertEquals(replacement.elements.single { it.label == "음식별로 찾기" }.bounds,loop.state.value.target)
        tap("음식별로 찾기",result.copy(id = 9))
        assertEquals(Phase.COMPLETE,loop.state.value.phase)

        device.page = movedHome.copy(id = 10)
        val afterCorrection = requests.size
        loop.start(goal)
        runCurrent()
        tap("음식 카테고리",replacement.copy(id = 11))
        assertEquals(afterCorrection,requests.size)
        assertEquals(replacement.elements.single { it.label == "음식별로 찾기" }.bounds,loop.state.value.target)
    }
}
