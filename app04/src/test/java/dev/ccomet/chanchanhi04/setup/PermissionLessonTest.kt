package dev.ccomet.chanchanhi04.setup

import org.junit.Assert.*
import org.junit.Test

class PermissionLessonTest{
    @Test fun combinedLessonKeepsAllPipGesturesAndEveryAccessibilityStep(){
        val lesson=PermissionLesson.accessibility()
        assertEquals(listOf(0,1,2),lesson.steps.mapNotNull{it.pip})
        assertEquals(ScreenSetupTour.steps(false),lesson.steps.mapNotNull{it.screen})
        assertEquals(0,lesson.initialIndex)
        val settings=PermissionLesson.accessibility(startWithSettings=true)
        assertEquals(PermissionLessonStep.ACCESSIBILITY,settings.steps[settings.initialIndex])
        assertEquals(lesson.steps,settings.steps)
    }
    @Test fun everyBoundaryAndFinalReplayHasAReachableScene(){
        for(lesson in listOf(PermissionLesson.accessibility(),PermissionLesson.accessibilityOnly(),
            PermissionLesson.accessibilityOnly("Google"),PermissionLesson.assistant())){
            lesson.steps.indices.forEach{index->
                val start=lesson.startAt(index)
                assertEquals(index,lesson.indexAt(start))
                assertEquals(0f,lesson.progressAt(start),0f)
                assertEquals(index,lesson.indexAt(start+lesson.durationAt(index)-1))
            }
            assertEquals(lesson.steps.lastIndex,lesson.indexAt(lesson.totalMs))
            assertEquals(1f,lesson.progressAt(lesson.totalMs),0f)
            assertEquals(0,lesson.indexAt(0))
        }
    }
    @Test fun experimentPreviewAndSmallWindowShareOnlyTheAccessibilityTimeline(){
        val lesson=PermissionLesson.accessibilityOnly()
        assertEquals(ScreenSetupTour.steps(false),lesson.steps.map{it.screen})
        assertTrue(lesson.steps.all{it.pip==null})
        assertEquals(30000L,lesson.totalMs)
        assertEquals(0,lesson.indexAt(7499L))
        assertEquals(1,lesson.indexAt(7500L))
        assertEquals(.5f,lesson.progressAt(11250L),.0001f)
        assertEquals(4500L,PermissionLesson.accessibility().durationAt(3))
        assertEquals(4500L,PermissionLesson.assistant().durationAt(0))
        val frame=lesson.startAt(2)+1240L
        assertEquals(frame,lesson.positionAt(frame,true))
        assertEquals(2,lesson.indexAt(lesson.positionAt(frame,true)))
        assertEquals(frame,lesson.positionAt(5*lesson.totalMs+frame,true))
        assertEquals(0L,lesson.positionAt(lesson.totalMs,true))
        assertEquals(0L,lesson.positionAt(-5L,true))
        assertEquals(lesson.totalMs,lesson.positionAt(lesson.totalMs+99,false))
    }
    @Test fun experimentUsesTheSameDevicePathAndCaptionInPreviewAndPip(){
        val galaxy=PermissionLesson.accessibilityOnly("SaMsUnG")
        val direct=PermissionLesson.accessibilityOnly("Google")
        assertEquals(PermissionLesson.accessibilityOnly(),galaxy)
        assertEquals(PermissionLessonStep.SERVICE_GROUP,galaxy.steps.first())
        assertTrue(galaxy.steps.first().caption.contains("바로"))
        assertEquals(PermissionLessonStep.SERVICE_DIRECT,direct.steps.first())
        assertTrue(direct.steps.first().caption.contains("다운로드한 앱"))
        assertEquals(22500L,direct.totalMs)
        for(lesson in listOf(galaxy,direct)){
            val index=lesson.steps.lastIndex-1
            assertEquals(ScreenSetupStep.SERVICE,lesson.steps[index].screen)
            assertTrue(lesson.steps[index].caption.contains("바로가기"))
            assertTrue(lesson.steps.all{!it.smallHint.isNullOrBlank()})
            assertEquals(PermissionLessonStep.SERVICE_DECIDE,lesson.steps.last())
            assertTrue(lesson.steps.last().caption.contains("직접 선택"))
            val position=lesson.startAt(index)+1100L
            assertEquals(index,lesson.indexAt(lesson.positionAt(lesson.totalMs+position,true)))
        }
    }
    @Test fun assistantIllustrationShowsSearchAndTheRealSelectionGoal(){
        assertEquals(listOf(PermissionLessonStep.ASSISTANT_SEARCH,PermissionLessonStep.ASSISTANT_RESULT,
            PermissionLessonStep.ASSISTANT_DEFAULT,PermissionLessonStep.ASSISTANT_CHOOSE),PermissionLesson.assistant().steps)
        assertTrue(PermissionLesson.assistant().steps.all{it.pip==null&&it.screen==null})
    }
}
