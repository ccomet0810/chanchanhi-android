package dev.ccomet.chanchanhi04.setup

import android.graphics.Rect
import kotlin.math.abs

internal enum class PipPracticeProgress {
    PREPARING, MOVE, RESIZE, COMPLETE, UNAVAILABLE
}

/** Tracks the guide's own window. A resize can change its position without a drag. */
internal class PipPracticeTracker(private val density: Float) {
    private var anchor: Rect? = null
    private var moved = false
    private var resized = false

    fun observe(bounds: Rect, supportsDoubleTap: Boolean): PipPracticeProgress {
        val previous = anchor
        if (previous == null) {
            anchor = Rect(bounds)
        } else {
            val sizeChange = abs(bounds.width() - previous.width())
            if (sizeChange >= 28 * density) {
                resized = true
                anchor = Rect(bounds)
            } else if (sizeChange <= 3 * density &&
                maxOf(abs(bounds.centerX() - previous.centerX()), abs(bounds.centerY() - previous.centerY())) >= 28 * density) {
                moved = true
                anchor = Rect(bounds)
            }
        }
        return when {
            !moved -> PipPracticeProgress.MOVE
            supportsDoubleTap && !resized -> PipPracticeProgress.RESIZE
            else -> PipPracticeProgress.COMPLETE
        }
    }
}
