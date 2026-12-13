package dev.ccomet.chanchanhi04.qa

import android.os.Bundle
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.aplassistmvp0.accessibility.NodeBounds
import com.example.aplassistmvp0.guide.V04Model
import dev.ccomet.chanchanhi04.agent.Action
import dev.ccomet.chanchanhi04.agent.AgentRequest
import dev.ccomet.chanchanhi04.agent.Element
import dev.ccomet.chanchanhi04.agent.Observation
import dev.ccomet.chanchanhi04.agent.Tool
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Measures the production model client with hand-written public inputs, without opening or reading any window. */
@RunWith(AndroidJUnit4::class)
class PublicSettingsNetworkTest {
    private class Timing {
        var route = "no_model_response"
        var bridgeMs = 0L
        var upstreamMs: Long? = null
        var packetBuildMs: Long? = null
        var payloadBytes: Int? = null
        var inputTokens: Int? = null
        var outputTokens: Int? = null
        var decisionAttemptMs = 0L

        fun record(kind: String, value: Any?) {
            when (kind) {
                "decision_tap" -> {
                    val fields = value as? Map<*, *> ?: return
                    decisionAttemptMs = (fields["elapsedMs"] as? Number)?.toLong() ?: 0L
                    if (fields["result"] == "selected") {
                        route = "decisions"
                        bridgeMs = decisionAttemptMs
                        upstreamMs = (fields["serverTiming"] as? JSONObject)?.duration("upstreamMs")
                    }
                }
                "model_transport" -> {
                    val fields = value as? Map<*, *> ?: return
                    packetBuildMs = (fields["packetBuildMs"] as? Number)?.toLong()
                    payloadBytes = (fields["payloadBytes"] as? Number)?.toInt()
                }
                "model_response" -> {
                    val fields = value as? JSONObject ?: return
                    route = "model"
                    bridgeMs = fields.optLong("elapsedMs")
                    val usage = fields.optJSONObject("usage")
                    inputTokens = usage?.optInt("input_tokens", -1)?.takeIf { it >= 0 }
                    outputTokens = usage?.optInt("output_tokens", -1)?.takeIf { it >= 0 }
                    upstreamMs = fields.optJSONObject("serverTiming")?.duration("upstreamMs")
                }
            }
        }

        private fun JSONObject.duration(key: String): Long? = optLong(key, -1).takeIf { it in 0..120_000 }
    }

    @Test fun actualNetworkWithPublicSettings() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString("runPublicSettingsNetwork") == "true")
        check(instrumentation.targetContext.packageName == "dev.ccomet.chanchanhi.practice")
        val rounds = (arguments.getString("rounds")?.toIntOrNull() ?: 1).coerceIn(1, 3)
        val labels = listOf("화면 모드", "글자 크기와 스타일", "화면 크게/작게", "화면 자동 꺼짐 시간", "내비게이션 바")
        val nodes = labels.mapIndexed { index, label ->
            val top = 180 + 120 * index
            Element(index + 1, "0/$index", null, "Button", label, NodeBounds(24, top, 920, top + 100),
                enabled = true, visible = true, clickable = true, editable = false, scrollable = false,
                hasInput = null, checked = null, selected = null, state = null)
        }
        val screen = Observation(5, "com.android.settings", 1, 1, 1, 960, 1200, true, nodes)
        val questions = listOf(
            "exact" to "글자 크기와 스타일을 열어줘",
            "paraphrase" to "휴대폰 글씨를 더 크게 보고 싶어요"
        )
        var timing = Timing()
        val compare = arguments.getString("comparePackets") == "true"
        val modes = if (compare) listOf("baseline", "compact") else listOf("configured")
        val models = modes.associateWith { mode ->
            if (mode == "configured") V04Model(instrumentation.targetContext) { timing::record }
            else V04Model(instrumentation.targetContext, compactFirstCloud = mode == "compact") { timing::record }
        }
        if (compare) models.values.forEach { it.preparePrivacy() }
        val used = mutableSetOf<String>()
        var matchedAll = true
        repeat(rounds) { round ->
            val samples = if (round % 2 == 0) questions else questions.reversed()
            for ((kind, goal) in samples) {
                val baselineFirst = ((round % 2 == 0) == (kind == "exact"))
                val order = if (baselineFirst) modes else modes.reversed()
                for ((position, mode) in order.withIndex()) {
                    timing = Timing()
                    val started = SystemClock.elapsedRealtime()
                    val call = try {
                        models.getValue(mode).next(AgentRequest(goal, emptyList(), screen, emptyList(), 0, null,
                            sessionId = "public-settings-$kind-$round-$mode"))
                    } catch (_: Exception) {
                        null
                    }
                    val elapsed = SystemClock.elapsedRealtime() - started
                    val matched = call?.tool == Tool.GUIDE && call.action == Action.TAP && call.nodeId == 2
                    matchedAll = matchedAll && matched
                    val measurement = JSONObject().put("round", round + 1).put("case", kind)
                        .put("mode", mode).put("positionInPair", position + 1).put("firstForClient", used.add(mode))
                        .put("route", timing.route).put("totalMs", elapsed).put("bridgeMs", timing.bridgeMs)
                        .put("decisionAttemptMs", timing.decisionAttemptMs)
                        .put("upstreamMs", timing.upstreamMs ?: JSONObject.NULL)
                        .put("packetBuildMs", timing.packetBuildMs ?: JSONObject.NULL)
                        .put("payloadBytes", timing.payloadBytes ?: JSONObject.NULL)
                        .put("inputTokens", timing.inputTokens ?: JSONObject.NULL)
                        .put("outputTokens", timing.outputTokens ?: JSONObject.NULL)
                        .put("responseReceived", call != null).put("targetMatched", matched)
                    instrumentation.sendStatus(0, Bundle().apply { putString("publicSettingsLatency", measurement.toString()) })
                }
            }
        }
        assertTrue("Inspect the per-sample targetMatched and responseReceived results", matchedAll)
    }
}
