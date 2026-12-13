package dev.ccomet.chanchanhi04.platform

import android.os.SystemClock
import android.util.Log
import dev.ccomet.chanchanhi04.BuildConfig
import dev.ccomet.chanchanhi04.agent.AgentRequest

/** Opt-in timing for the real home button. Only fixed stage names and durations enter logcat. */
internal object FirstGuideTiming {
    private const val TAG = "ChanFirstGuide"
    private var tapMs = 0L
    private var binding = false
    private var session: String? = null
    private var drawn = false
    private var settingsSession: String? = null
    private const val SETTINGS = "com.android.settings"

    fun onTap(action: () -> Unit) {
        if (!BuildConfig.DEBUG || !Log.isLoggable(TAG, Log.DEBUG)) {
            action()
            return
        }
        synchronized(this) {
            tapMs = SystemClock.elapsedRealtime()
            binding = true
            session = null
            drawn = false
            log("tap")
        }
        try {
            action()
        } finally {
            synchronized(this) { binding = false }
        }
    }

    @Synchronized fun bind(id: String) {
        if (!binding) return
        session = id
        settingsSession = if (Log.isLoggable("ChanBenchSettings", Log.DEBUG)) id else null
        binding = false
        log("session")
    }

    /** A tagged Settings trial stays restricted after drawing, until its guide ends. */
    @Synchronized fun checkSettingsFixture(request: AgentRequest) {
        if (settingsSession == null || settingsSession != request.sessionId) return
        val otherContent = request.screen.packageName != SETTINGS || request.image != null ||
            request.history.any { exchange ->
                val result = exchange.result
                (result.observation != null && result.observation.packageName != SETTINGS) ||
                    !result.apps.isNullOrEmpty()
            }
        if (otherContent) {
            log("fixture_blocked")
            error("설정 시험 화면을 벗어나 측정을 멈췄어요.")
        }
    }

    @Synchronized fun mark(id: String?, stage: String, upstreamMs: Long? = null) {
        if (id == null || id != session) return
        log(stage, upstreamMs)
    }

    /** Settings-only bench can verify learning after the first frame, without logging screen contents. */
    @Synchronized fun isSettingsTrial(id: String?) =
        id != null && id == settingsSession && Log.isLoggable(TAG, Log.DEBUG)

    @Synchronized fun route(id: String?, stage: String) {
        if (!isSettingsTrial(id)) return
        when (stage) {
            "route_hit", "route_saved", "route_invalid", "route_click_bound",
            "route_click_unidentified", "route_click_unmatched", "route_staged", "route_incomplete_tap",
            "route_ineligible_target", "route_ineligible_source", "route_ineligible_arrival", "route_stage_miss",
            "route_arrival_changed", "route_finish_changed", "route_commit_miss" -> log(stage)
        }
    }

    @Synchronized fun firstDraw(id: String): Boolean {
        if (id != session || drawn) return false
        drawn = true
        log("outline_draw")
        return true
    }

    @Synchronized fun frameCommitted(id: String) {
        if (id != session) return
        log("frame_commit")
        session = null
    }

    private fun log(stage: String, upstreamMs: Long? = null) {
        val upstream = upstreamMs?.takeIf { it in 0..120_000L }?.let { " upstreamMs=$it" }.orEmpty()
        Log.d(TAG, "run=$tapMs stage=$stage ms=${SystemClock.elapsedRealtime() - tapMs}$upstream")
    }
}
