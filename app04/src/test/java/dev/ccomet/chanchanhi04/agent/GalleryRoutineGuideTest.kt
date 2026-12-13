package dev.ccomet.chanchanhi04.agent

import com.example.aplassistmvp0.accessibility.NodeBounds
import dev.ccomet.chanchanhi04.platform.gallerySavePlacement
import org.junit.Assert.*
import org.junit.Test

class GalleryRoutineGuideTest {
    private val route = GalleryRoutineGuide()
    private fun node(id: Int, text: String, key: String? = null) = Element(
        id, "0/$id", key?.let { "routine:id/$it" }, "TextView", text, NodeBounds(50,120,500,200),
        true,true,true,false,false,null,null,null,null)
    private fun page(vararg nodes: Element) =
        Observation(1,GalleryRoutineGuide.PACKAGE,5,6,7,1080,2340,true,nodes.toList())

    @Test fun noCompletionUnlessGalleryIsTheOnlyApp() {
        val count = node(1,"1","toolbar_custom_count_text")
        val gallery = node(2,"갤러리 삭제","item")
        val done = node(3,"완료","done_button")
        assertEquals(3,route.guide(page(count,gallery,done))?.nodeId)
        assertNull(route.guide(page(count.copy(label="2"),gallery,done)))
        assertNull(route.guide(page(count,gallery.copy(label="다른 앱 삭제"),done)))
        assertNull(route.guide(page(count,gallery,done.copy(enabled=false))))
        assertNull(route.guide(page(count,gallery,done).copy(omitted=1)))
    }

    @Test fun mustSeeCheckedRadioOnRoutineDialog() {
        val title = node(1,"화면 방향","alertTitle")
        val auto = node(2,"자동 회전","rotation_radio_auto_rotate")
        val done = node(3,"완료","button1")
        assertEquals(2,route.guide(page(title,auto.copy(checked=0),done))?.nodeId)
        assertEquals(3,route.guide(page(title,auto.copy(checked=1),done))?.nodeId)
        assertNull(route.guide(page(title,auto,done)))
        assertNull(route.guide(page(title,auto.copy(checked=1),done).copy(packageName="com.android.systemui")))
        assertNull(route.guide(page(title,auto.copy(checked=0),auto.copy(id=4,checked=1),done)))
    }

    private val labels = listOf("루틴 만들기","취소","앱 실행","갤러리","앱 실행 조건 삭제","화면 방향",
        "자동 회전","화면 방향 동작 삭제","루틴이 종료될 때","동작 1개")
    private val draft = labels.mapIndexed { index,text -> node(index,text) } + node(15,"저장","textview")

    @Test fun saveCardLeavesBothS23RowsAndTheSaveButtonVisibleOnlyWhenItFits() {
        val screen = page(*draft.map { node ->
            when (node.label) {
                "갤러리" -> node.copy(bounds=NodeBounds(140,488,430,525))
                "자동 회전" -> node.copy(bounds=NodeBounds(140,990,430,1026))
                "저장" -> node.copy(bounds=NodeBounds(560,2144,1040,2281))
                else -> node
            }
        }.toTypedArray())
        val save = requireNotNull(route.guide(screen))
        val text = requireNotNull(save.instruction)
        assertTrue("갤러리" in text && "자동 회전" in text && "저장" in text)
        val state = AgentState(phase=Phase.GUIDING,screen=screen,pending=save)
        val card = requireNotNull(state.gallerySavePlacement(350,2300,660,72))
        assertTrue(card.top >= 1087)
        assertTrue(card.top + card.height <= 2144 - 72)
        assertNull(state.gallerySavePlacement(350,2300,1000,72))
        assertNull(state.gallerySavePlacement(350,1500,660,72))
        assertNull(state.copy(pending=save.copy(guideSource=GuideSource.MODEL)).gallerySavePlacement(350,2300,660,72))
        assertNull(state.copy(pending=save.copy(nodeId=3)).gallerySavePlacement(350,2300,660,72))
    }

    @Test fun saveRequiresVerifiedNewDraftAndDoesNotStartAnotherRoutine() {
        for (label in labels) assertNull(route.guide(page(*draft.filterNot { it.label == label }.toTypedArray())))
        assertNull(route.guide(page(*draft.toTypedArray(),node(16,"다른 조건 삭제"))))
        assertNull(route.guide(page(*draft.toTypedArray(),node(17,"다른 동작 삭제"))))
        assertNull(route.guide(page(*draft.toTypedArray(),node(18,"루틴 편집"))))
        assertEquals(15,route.guide(page(*draft.toTypedArray()))?.nodeId)
        assertNull(route.guide(page(*draft.toTypedArray()).copy(id=8)))
        assertNull(route.guide(page(node(1,"설정")).copy(packageName="com.sec.android.app.launcher")))
        assertTrue(route.visualTargets().isEmpty())
        assertNull(route.guide(page(node(1,"변경사항을 저장할까요?"),node(2,"저장","button1"))))
        assertNull(route.guide(page(node(1,"루틴","title"),node(2,"모드","title"),
            node(3,"루틴 만들기","menu_add_routine"))))
    }

    @Test fun nameFormRequiresAnUnambiguousEnabledButtonAndNeverReadsTheName() {
        val title = node(1,"루틴 이름","edit_routine_name_category")
        val name = node(2,"","edit_routine_name").copy(editable=true,hasInput=true)
        val cancel = node(3,"취소")
        val parent = node(4,"완료","done_button").copy(role="FrameLayout",display=ElementDisplay(null,null,"0"))
        val label = node(5,"완료","textview").copy(clickable=false,path=parent.path+"/0",role="Button")
        val form = page(title,name,cancel,parent,label)
        assertNull(route.guide(form))
        val save = requireNotNull(route.guide(page(*draft.toTypedArray())))
        assertNull(route.guide(form))
        route.presented(save)
        assertEquals(parent.id,route.guide(form)?.nodeId)
        for (unsafe in listOf(form.copy(complete=false),form.copy(omitted=2),
            form.copy(packageName="android"),page(title,name,cancel,parent.copy(enabled=false),label),
            page(title,name,cancel,parent,label.copy(path="0/6")),
            page(title,name.copy(hasInput=false),cancel,parent,label),
            page(title,name,cancel,parent,label,node(6,"완료")),
            page(title,name,cancel,parent,label,node(6,"확인","alertTitle")))) {
            assertNull(route.guide(unsafe))
            assertFalse(route.atRoutineList)
            assertTrue(route.visualTargets().isEmpty())
        }
    }

    @Test fun returningDirectlyToListDoesNotRequireAnyParticularSavedName() {
        val mode = node(1,"모드","title")
        val tab = node(2,"루틴","title").copy(selected=true)
        val add = node(3,"루틴 만들기","menu_add_routine")
        route.presented(requireNotNull(route.guide(page(*draft.toTypedArray()))))
        val list = page(mode,tab,add)
        for (other in listOf(list.copy(complete=false),list.copy(packageName="com.android.settings"),
            page(mode,tab.copy(selected=false),add),page(mode,tab,add,node(4,"취소")),
            page(mode,tab,add,node(4,"변경사항을 버릴까요?","alertTitle")))) {
            assertNull(route.guide(other))
            assertFalse(route.atRoutineList)
        }
        assertNull(route.guide(list))
        assertTrue(route.atRoutineList)
    }

    @Test fun displayCategoryAndDirectRecommendationAreBothSupported() {
        val title = node(1,"무엇을 할까요?")
        val display = node(2,"디스플레이")
        val search = node(3,"검색","action_search")
        val option = node(4,"화면 방향")
        assertEquals(2,route.guide(page(title,display,search))?.nodeId)
        assertEquals(4,route.guide(page(title,display,search,option))?.nodeId)
        assertNull(route.guide(page(title,display,search,option,option.copy(id=5))))
        assertNull(route.guide(page(title,display,search,option.copy(bounds=NodeBounds(80,2170,600,2500)))))
    }

    @Test fun variantLabelsAndControlIdsStillRequireOneSelectedApp() {
        val mode = node(1,"모드","tab_title")
        val tab = node(2,"루틴","tab_title")
        val add = node(3,"새 루틴 만들기","add_routine")
        assertEquals(2, route.guide(page(mode,tab,node(5,"루틴","toolbar_title")))?.nodeId)
        assertEquals(3, route.guide(page(mode,tab.copy(selected=true),add))?.nodeId)
        assertTrue(route.visualTargets().isEmpty())
        val draft = arrayOf(node(1,"새 루틴 만들기"),node(2,"저장","button_save"),node(3,"취소"))
        assertEquals(4, route.guide(page(*draft,node(4,"조건 추가"),node(5,"동작 추가")))?.nodeId)
        assertEquals(setOf("앱 실행"),route.visualTargets())
        assertEquals(2, route.guide(page(node(1,"조건 선택"),node(2,"앱\n실행")))?.nodeId)
        assertTrue(route.visualTargets().isEmpty())
        val count = node(1,"0개 선택됨","selected_count")
        val done = node(2,"확인","button_done")
        val app = node(3,"갤러리","app_name")
        assertEquals(3, route.guide(page(count,done.copy(enabled=false),app))?.nodeId)
        val selected = count.copy(label="1개 선택됨")
        val chip = node(4,"갤러리 제거")
        assertNull(route.guide(page(selected,done,app)))
        assertNull(route.guide(page(selected,done,chip,node(5,"다른 앱 제거"))))
        assertTrue(route.visualTargets().isEmpty())
        assertEquals(2,route.guide(page(selected,done,chip))?.nodeId)
        assertEquals(5,route.guide(page(*draft,node(4,"앱 실행 조건 제거"),node(5,"동작 추가"),
            node(6,"갤러리"),node(7,"앱 실행")))?.nodeId)
        assertEquals(setOf("화면 방향"),route.visualTargets())
    }

    @Test fun radioRoleCanReplaceRenamedIdOnlyInAnUnambiguousDialog() {
        val title = node(1,"화면 방향","dialog_title")
        val radio = node(2,"자동회전","different_id").copy(role="RadioButton",checked=1)
        val button = node(3,"확인").copy(role="Button")
        assertNull(route.guide(page(title.copy(label="위치 권한"),radio,button)))
        assertNull(route.guide(page(title,radio,button,node(7,"위치 권한","alertTitle"))))
        assertNull(route.guide(page(title,radio.copy(role="Switch"),button)))
        assertNull(route.guide(page(title,radio,button,radio.copy(id=4,label="세로"))))
        assertTrue(route.visualTargets().isEmpty())
        assertEquals(3,route.guide(page(title,radio,button))?.nodeId)
    }

    @Test fun visualRecoveryOnlyOffersNavigationAndNeverOverridesAmbiguity() {
        assertNull(route.guide(page().copy(packageName="com.android.settings",complete=false)))
        assertEquals(setOf("모드 및 루틴"),route.visualTargets())
        val condition = node(1,"언제 실행할까요?")
        val action = node(2,"무엇을 할까요?")
        val item = node(3,"앱 실행")
        assertNull(route.guide(page(condition)))
        assertEquals(setOf("앱 실행"),route.visualTargets())
        assertNull(route.guide(page(condition,item,item.copy(id=9))))
        assertTrue(route.visualTargets().isEmpty())
        assertNull(route.guide(page(action)))
        assertEquals(setOf("화면 방향"),route.visualTargets())
        assertNull(route.guide(page(action,condition,item)))
        assertTrue(route.visualTargets().isEmpty())
        assertNull(route.guide(page(action,node(3,"권한 요청","alertTitle"))))
        assertTrue(route.visualTargets().isEmpty())
        assertEquals(3,route.guide(page(condition,item))?.nodeId)
        assertNull(route.guide(page().copy(complete=false)))
        assertTrue(route.visualTargets().isEmpty())
        assertNull(route.guide(page(item).copy(packageName="other.app")))
    }
}
