package dev.ccomet.chanchanhi04.setup

import org.junit.Assert.*
import org.junit.Test

class LessonWindowTest {
    @Test fun lowerCornerAndEntryAnimationCannotCoverConfirmationActions() {
        assertFalse(LessonWindow.clearOfActions(1668,2259,2340))
        assertFalse(LessonWindow.clearOfActions(0,2340,2340))
        assertFalse(LessonWindow.clearOfActions(0,0,2340))
        assertFalse(LessonWindow.clearOfActions(160,750,0))
        assertTrue(LessonWindow.clearOfActions(166,757,2340))
        assertTrue(LessonWindow.clearOfActions(45,485,1080))
    }
}
