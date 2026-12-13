package dev.ccomet.chanchanhi04.setup

import org.junit.Assert.*
import org.junit.Test

class VisualSetupPlacementTest {
    @Test fun bottomPermissionButtonMovesTheGuideAboveIt() {
        val p=VisualSetupAvoidance.place(48,920,340,580,800,880,12)
        assertTrue(p.avoidsTarget);assertTrue(p.top+p.height<=788)
    }
    @Test fun aMiddleTargetUsesAScrollableBandWhenNeitherEdgeFitsTheWholePanel() {
        val p=VisualSetupAvoidance.place(48,920,600,280,400,470,12)
        assertTrue(p.avoidsTarget);assertTrue(p.height<600)
        assertTrue(p.top+p.height<=388||p.top>=482)
    }
    @Test fun keyboardAndSystemInsetsClampTheEntirePanel() {
        val p=VisualSetupAvoidance.place(80,540,700,700)
        assertEquals(80,p.top);assertEquals(460,p.height)
    }
    @Test fun aPanelSeekingTheBottomCanMoveDownWhenTheKeyboardClosesWithoutCoveringTheTarget() {
        val open=VisualSetupAvoidance.place(48,550,180,550-180,410,475,12)
        val closed=VisualSetupAvoidance.place(48,920,180,920-180,410,475,12)
        assertTrue(open.avoidsTarget);assertTrue(open.top+open.height<=398)
        assertTrue(closed.avoidsTarget);assertEquals(920,closed.top+closed.height)
        assertTrue(closed.top>=487)
    }
    @Test fun aUserPositionIsPreservedWhileItIsSafe() {
        val p=VisualSetupAvoidance.place(48,920,200,360,800,880,12)
        assertEquals(360,p.top);assertEquals(200,p.height)
    }
    @Test fun targetsThatFillTheAvailableScreenAreReportedAsLimited() {
        assertFalse(VisualSetupAvoidance.place(48,920,200,48,0,1000,12).avoidsTarget)
    }
    @Test fun anOversizedListCannotCollapseTheInstructionToItsBottomMargin() {
        val p=VisualSetupAvoidance.place(308,2301,574,1727,376,2154,63,minimumHeight=460)
        assertEquals(460,p.height)
        assertEquals(2301,p.top+p.height)
        assertFalse(p.avoidsTarget)
        assertTrue(p.top>(376+2154)/2)
    }
    @Test fun aReadableBandStillKeepsTheWholeTargetClear() {
        val p=VisualSetupAvoidance.place(48,920,600,320,388,510,12,minimumHeight=250)
        assertEquals(VisualSetupPlacement(522,398,true),p)
    }
    @Test fun placementAlwaysFitsTheSafeAreaAndAvoidsATargetWhenItClaimsTo() {
        for(height in listOf(1,64,200,900))for(top in -100..1000 step 50)for(bottom in top+1..1100 step 137) {
            val p=VisualSetupAvoidance.place(48,920,height,700,top,bottom,12)
            assertTrue(p.height>0);assertTrue(p.top>=48);assertTrue(p.top+p.height<=920)
            if(p.avoidsTarget)assertTrue(p.top+p.height<=top-12||p.top>=bottom+12||bottom<=48||top>=920)
        }
    }
}
