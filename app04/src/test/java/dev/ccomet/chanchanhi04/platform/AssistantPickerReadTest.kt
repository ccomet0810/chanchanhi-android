package dev.ccomet.chanchanhi04.platform

import android.accessibilityservice.AccessibilityService
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantPickerReadTest {
    @Test fun onlyConsecutiveSamplesOfTheSameVerifiedWindowCanSettle() {
        val read = AssistantPickerRead()
        assertFalse(read.settled(null))
        assertFalse(read.settled(8))
        assertFalse(read.settled(null))
        assertFalse(read.settled(8))
        assertFalse(read.settled(9))
        assertTrue(read.settled(9))
        assertFalse(read.settled(null))
        assertFalse(read.settled(9))
    }

    @Test fun aLoadingListOrTransientFailureCanRetryAtMostTwice() {
        for (code in listOf(null, AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR,
            AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT)) {
            assertTrue(AssistantPickerRead.retry(1,code))
            assertTrue(AssistantPickerRead.retry(2,code))
            assertFalse(AssistantPickerRead.retry(3,code))
        }
    }

    @Test fun protectedOrInvalidWindowsNeverRetry() {
        for (code in listOf(AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW,
            AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY,
            AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_WINDOW,
            AccessibilityService.ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS,-1,999)) {
            assertFalse(AssistantPickerRead.retry(1,code))
        }
    }
}
