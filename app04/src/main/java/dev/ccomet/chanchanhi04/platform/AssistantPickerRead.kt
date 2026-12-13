package dev.ccomet.chanchanhi04.platform

import android.accessibilityservice.AccessibilityService

/** Only feed the id of a verified, full-screen chooser. An absent sample breaks stability. */
internal class AssistantPickerRead {
    private var lastWindow: Int? = null

    fun settled(id: Int?): Boolean {
        val same = id != null && id == lastWindow
        lastWindow = id
        return same
    }

    companion object {
        const val MAX_ATTEMPTS = 3

        // A missing row can be a still-loading list. Only explicitly transient Android
        // failures are retried. Secure, invalid, inaccessible or unknown windows stop here.
        fun retry(attempt: Int, screenshotError: Int? = null): Boolean =
            attempt in 1 until MAX_ATTEMPTS && when (screenshotError) {
                null, AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR,
                AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> true
                else -> false
            }
    }
}
