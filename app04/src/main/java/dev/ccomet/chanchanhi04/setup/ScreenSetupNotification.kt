package dev.ccomet.chanchanhi04.setup

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import dev.ccomet.chanchanhi04.BuildConfig
import dev.ccomet.chanchanhi04.R
import dev.ccomet.chanchanhi04.platform.AppRuntime
import java.util.UUID

/** Trial setup. A notification action records the user's confirmation, never a Settings click. */
internal object ScreenSetupNotification {
    private const val channelId = "screen-setup"
    private const val notificationId = 4204
    private const val lifetimeMs = 10 * 60_000L
    private const val next = "screen-setup.next"
    private const val previous = "screen-setup.previous"
    private const val dismissed = "screen-setup.dismissed"

    private enum class Step { INSTALLED_APPS, OPEN_SERVICE, ENABLE }

    private data class Session(val id: String, val step: Step, val expiresAt: Long)

    private val samsung get() = Build.MANUFACTURER.equals("samsung", ignoreCase = true)
    private val firstStep get() = if (samsung) Step.INSTALLED_APPS else Step.OPEN_SERVICE
    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)
    private fun state(context: Context) = context.getSharedPreferences("screen-setup-notification", Context.MODE_PRIVATE)

    fun available(context: Context): Boolean {
        val manager = manager(context)
        manager.createNotificationChannel(NotificationChannel(channelId, "화면 안내 설정", NotificationManager.IMPORTANCE_HIGH))
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(channelId)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun start(context: Context) {
        val session = Session(UUID.randomUUID().toString(), firstStep, System.currentTimeMillis() + lifetimeMs)
        state(context).edit().putString("id", session.id).putString("step", session.step.name)
            .putLong("expires", session.expiresAt).apply()
        show(context, session)
    }

    fun cancel(context: Context) {
        val state = state(context)
        if (!state.contains("id")) return
        state.edit().clear().apply()
        manager(context).cancel(notificationId)
    }

    fun onAction(context: Context, intent: Intent) {
        val state = state(context)
        val id = state.getString("id", null) ?: return
        val path = intent.data?.pathSegments ?: return
        if (path.firstOrNull() != id) return
        if (intent.action == dismissed || SetupPermissions.read(context).screen) {
            cancel(context)
            return
        }
        val expires = state.getLong("expires", 0)
        if (expires <= System.currentTimeMillis()) {
            cancel(context)
            return
        }
        val current = Step.entries.firstOrNull { it.name == state.getString("step", null) } ?: return
        if (path.getOrNull(1) != current.name) return
        val step = when (intent.action) {
            next -> when (current) {
                Step.INSTALLED_APPS -> Step.OPEN_SERVICE
                Step.OPEN_SERVICE -> Step.ENABLE
                Step.ENABLE -> return
            }
            previous -> when (current) {
                Step.ENABLE -> Step.OPEN_SERVICE
                Step.OPEN_SERVICE -> firstStep
                Step.INSTALLED_APPS -> return
            }
            else -> return
        }
        state.edit().putString("step", step.name).apply()
        show(context, Session(id, step, expires))
    }

    private fun show(context: Context, session: Session) {
        // Only the practice manifest declares this permission and the action receiver.
        if (BuildConfig.BUILD_TYPE != "practice") return
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.POST_NOTIFICATIONS
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED) return cancel(context)
        val samsungKorean = samsung && context.resources.configuration.locales[0].language != "en"
        val heading = when (session.step) {
            Step.INSTALLED_APPS -> if (samsungKorean) "설치된 앱" else "Installed apps"
            Step.OPEN_SERVICE -> context.getString(R.string.accessibility_name)
            Step.ENABLE -> if (samsungKorean) "위쪽 ‘사용 안 함’ 켜기" else "화면 안내 스위치 켜기"
        }
        val enable = session.step == Step.ENABLE
        val instruction = if (enable) "확인 창에서 ‘허용’을 눌러주세요" else "설정에서 이 항목을 눌러주세요"
        val image = when (session.step) {
            Step.INSTALLED_APPS -> ContextCompat.getDrawable(context, R.drawable.ic_setup_installed_apps)
            Step.OPEN_SERVICE -> context.packageManager.getApplicationIcon(context.applicationInfo)
            Step.ENABLE -> null
        }?.toBitmap(144, 144)
        val confirmation = if (enable) null else pending(context, session, next)
        val compact = RemoteViews(context.packageName, R.layout.screen_setup_notification_compact).apply {
            setTextViewText(R.id.setup_notification_heading, heading)
            showImage(image)
            setViewVisibility(R.id.setup_notification_next, if (confirmation == null) View.GONE else View.VISIBLE)
            if (confirmation != null) setOnClickPendingIntent(R.id.setup_notification_next, confirmation)
        }
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ms_accessibility_new)
            .setContentTitle(heading)
            .setContentText(instruction)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(compact)
            .setCustomBigContentView(card(context, heading, instruction, image, 24f))
            .setCustomHeadsUpContentView(card(context, heading, instruction, image, 19f))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter((session.expiresAt - System.currentTimeMillis()).coerceAtLeast(1L))
            .setDeleteIntent(pending(context, session, dismissed))
        if (confirmation != null) {
            builder.addAction(R.drawable.ms_check, "눌렀어요", confirmation)
        }
        if (session.step != firstStep) {
            builder.addAction(R.drawable.ms_arrow_back, "이전 안내", pending(context, session, previous))
        }
        try {
            @Suppress("NotificationPermission") // The release manifest deliberately omits it.
            manager(context).notify(notificationId, builder.build())
        } catch (_: SecurityException) {
            cancel(context)
        }
        if (!context.getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled) {
            AppRuntime.initialize(context)
            AppRuntime.say(if (enable) "$heading. $instruction." else "$heading 항목을 눌러주세요.")
        }
    }

    private fun card(context: Context, heading: String, instruction: String, image: Bitmap?, sizeSp: Float): RemoteViews =
        RemoteViews(context.packageName, R.layout.screen_setup_notification).apply {
            setTextViewText(R.id.setup_notification_heading, heading)
            setTextViewTextSize(R.id.setup_notification_heading, TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextViewText(R.id.setup_notification_instruction, instruction)
            showImage(image)
        }

    private fun RemoteViews.showImage(image: Bitmap?) {
        setViewVisibility(R.id.setup_notification_image, if (image == null) View.GONE else View.VISIBLE)
        if (image != null) setImageViewBitmap(R.id.setup_notification_image, image)
    }

    private fun pending(context: Context, session: Session, action: String): PendingIntent {
        val intent = Intent(context, ScreenSetupNotificationReceiver::class.java)
            .setAction(action)
            .setData(Uri.Builder().scheme("chanchanhi").authority("screen-setup")
                .appendPath(session.id).appendPath(session.step.name).build())
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }
}

class ScreenSetupNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ScreenSetupNotification.onAction(context, intent)
    }
}
