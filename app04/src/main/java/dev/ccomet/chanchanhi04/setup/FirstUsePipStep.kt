package dev.ccomet.chanchanhi04.setup

import android.content.Context
import android.os.Build
import dev.ccomet.chanchanhi04.R

internal enum class FirstUsePipStep {
    INSTALLED_APPS, FIND_SERVICE, TURN_ON;

    fun label(context: Context): String = when (this) {
        INSTALLED_APPS -> if (context.resources.configuration.locales[0].language == "en")
            "Installed apps" else "설치된 앱"
        FIND_SERVICE -> context.getString(R.string.accessibility_name)
        TURN_ON -> if (isSamsung && context.resources.configuration.locales[0].language != "en")
            "위쪽 ‘사용 안 함’" else "화면 안내 스위치"
    }

    val instruction: String
        get() = if (this == TURN_ON) "켜고 ‘허용’을 누르세요" else "설정에서 눌러주세요"

    fun speech(context: Context): String = when (this) {
        INSTALLED_APPS -> "${label(context)}을 눌러주세요."
        FIND_SERVICE -> "목록에서 ${label(context)}를 눌러주세요."
        TURN_ON -> "${label(context)}을 켜고, 확인 창에서 허용을 눌러주세요."
    }

    fun move(change: Int): FirstUsePipStep? =
        entries.getOrNull(ordinal + change)?.takeIf { it.ordinal >= initial.ordinal }

    companion object {
        private val isSamsung get() = Build.MANUFACTURER.equals("samsung", ignoreCase = true)
        val initial get() = if (isSamsung) INSTALLED_APPS else FIND_SERVICE
    }
}
