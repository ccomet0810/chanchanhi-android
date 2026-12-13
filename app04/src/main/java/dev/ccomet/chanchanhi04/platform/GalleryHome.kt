package dev.ccomet.chanchanhi04.platform

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** Task 2 can leave the system role picker directly behind the experiment activity. */
internal object GalleryHome {
    fun open(activity: Activity): Set<String>? {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val launchers = activity.packageManager.queryIntentActivities(home, PackageManager.MATCH_DEFAULT_ONLY)
            .mapNotNull { it.activityInfo?.packageName }.toSet()
        if (launchers.isEmpty()) return null
        return try {
            activity.startActivity(home)
            launchers
        } catch (_: ActivityNotFoundException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    // Check only window ownership during the transition. Do not observe or record the old chooser.
    suspend fun awaitVisible(launchers: Set<String>, foreground: () -> String?): Boolean =
        withTimeoutOrNull(3000) {
            var previous: String? = null
            while (true) {
                val current = foreground()?.takeIf { it in launchers }
                if (current != null && current == previous) break
                previous = current
                delay(75)
            }
            true
        } ?: false
}
