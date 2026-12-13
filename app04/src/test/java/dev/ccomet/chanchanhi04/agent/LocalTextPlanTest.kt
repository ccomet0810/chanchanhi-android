package dev.ccomet.chanchanhi04.agent

import com.example.aplassistmvp0.accessibility.NodeBounds
import org.junit.Assert.*
import org.junit.Test

class LocalTextPlanTest {
    private val picker = LocalTextPlan.assistant("찬찬히")
    private val row = NodeBounds(80,560,260,638)
    private fun line(label:String, top:Int) = LocalTextPlan.Line(label,NodeBounds(80,top,260,top+78))
    private val heading = line("기본 디지털 어시스턴트 앱",110)
    private val other = line("없음",300)
    private val app = line("찬찬히",560)
    private fun find(vararg rows:LocalTextPlan.Line) = picker.locate(rows.toList(),1080,2340)

    @Test fun pickerRequiresTheRightWindowAndAUniqueExactChoice() {
        assertTrue(picker.permits("com.google.android.permissioncontroller"))
        assertFalse(picker.permits("com.android.systemui"))
        assertFalse(picker.permits("other.app"))
        assertTrue(picker.permitsWindow(null,heading.text))
        assertFalse(picker.permitsWindow(null,"설정"))
        assertFalse(picker.permitsWindow("other.app",heading.text))
        assertFalse(LocalTextPlan.general("설정")!!.permitsWindow(null,heading.text))
        assertEquals(row,find(heading,other,app))
        assertNull(find(heading,app))
        assertNull(find(other,app))
        assertNull(find(heading,other,line("찬찬히 체험판",560)))
        assertNull(find(heading,other,app,line("찬찬히",720)))
        assertNull(find(heading,other,line("찬찬히",2320)))
        for (text in listOf("변경","취소","확인","허용","동의","비밀번호","인증 번호","결제 정보")) {
            assertNull(text,find(heading,other,app,line(text,970)))
        }
    }
    @Test fun automaticReadingNeedsTheExpectedContext() {
        val menu = requireNotNull(LocalTextPlan.general("설정에서 다크 모드 예약"))
        assertTrue(menu.needsObservedWindow)
        assertTrue(menu.permits("com.android.settings"))
        for (pkg in listOf("com.kakao.talk","com.android.contacts","com.android.dialer","com.kakaobank.channel",
            "com.google.android.permissioncontroller","com.android.systemui")) assertFalse(pkg,menu.permits(pkg))
        assertFalse(picker.needsObservedWindow)
        assertTrue(picker.picker)
        assertFalse(menu.picker)
    }
    @Test fun navigationLabelsCannotApproveAChangeOrLeaveTheirOwnApp() {
        assertNull(LocalTextPlan.gallery(emptySet()))
        val plan = requireNotNull(LocalTextPlan.gallery(setOf("앱 실행")))
        assertFalse(plan.permits("com.android.systemui"))
        assertTrue(plan.permits(GalleryRoutineGuide.PACKAGE))
        assertEquals(row,plan.locate(listOf(line("앱 실행",560)),1080,2340))
        assertNull(plan.locate(listOf(line("앱 실행",560),line("저장",970)),1080,2340))
    }
    @Test fun aToolbarGlyphNeedsIndependentWindowAndListEvidence() {
        val partial = line("← 기본 디지털 어시스턴트 앱",100)
        val rows = listOf(partial,line("첫 번째",310),app,line("찬찬히 체험판",850))
        assertNull(picker.locate(rows,1080,2340))
        assertNull(picker.locate(rows,1080,2340,"일반 설정"))
        assertNull(picker.locate(rows.dropLast(1),1080,2340,heading.text))
        assertEquals(row,picker.locate(rows,1080,2340,heading.text))
        assertNull(picker.locate(rows + line("확인",1700),1080,2340,heading.text))
    }
    @Test fun otherGoalsAreRestrictedToUnambiguousNavigation() {
        assertNull(LocalTextPlan.general("인증번호를 입력해 줘"))
        val plan = requireNotNull(LocalTextPlan.general("설정에서 글자 크기를 찾고 싶어요"))
        assertFalse(plan.permits("com.kakaobank.channel"))
        assertFalse(plan.permits("com.android.permissioncontroller"))
        assertTrue(plan.permits("com.android.settings"))
        assertEquals(row,plan.locate(listOf(line("글자 크기",560)),1080,2340))
        assertNull(plan.locate(listOf(line("글자 크기",560),line("설정",110)),1080,2340))
    }
}
