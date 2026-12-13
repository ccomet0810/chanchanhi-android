package dev.ccomet.chanchanhi04.platform

import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class GalleryHomeTest {
    @Test fun waitsPastTheOldChooserAndATransientHomeFrame() = runTest {
        val packages = listOf(null, "com.google.android.permissioncontroller", "home", "settings", "home", "home")
        var index = 0
        assertTrue(GalleryHome.awaitVisible(setOf("home")) { packages[index++] })
        assertEquals(packages.size, index)
    }

    @Test fun neverStartsOnTheOldTaskOrAnUnrelatedApp() = runTest {
        assertFalse(GalleryHome.awaitVisible(setOf("home")) { "com.android.settings" })
        assertFalse(GalleryHome.awaitVisible(setOf("home")) { null })
    }

    @Test fun cancelledLaunchCannotStartWhenHomeAppearsLater() = runTest {
        var foreground = "settings"
        var started = false
        val attempt = async(start=kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            started = GalleryHome.awaitVisible(setOf("home")) { foreground }
        }
        attempt.cancelAndJoin()
        foreground = "home"
        assertFalse(started)
    }
}
