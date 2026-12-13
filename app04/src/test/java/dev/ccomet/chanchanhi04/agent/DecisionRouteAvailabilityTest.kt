package dev.ccomet.chanchanhi04.agent

import com.example.aplassistmvp0.guide.BridgeConnectionConfig
import com.example.aplassistmvp0.guide.BridgeConnectionMode
import com.example.aplassistmvp0.guide.BridgeRequestFailure
import com.example.aplassistmvp0.guide.DecisionRouteAvailability
import org.junit.Assert.*
import org.junit.Test

class DecisionRouteAvailabilityTest {
    private val config = BridgeConnectionConfig(BridgeConnectionMode.HTTPS, "https://example.test", "test-only")

    @Test fun onlyAnExplicitDenialSkipsTheOptionalRouteForTheSameConnection() {
        var now = 100L
        val route = DecisionRouteAvailability { now }
        assertTrue(route.canAttempt(config))
        assertTrue(route.allowFallback(config, BridgeRequestFailure(503, "paid_guidance_disabled", "")))
        assertFalse(route.allowFallback(config, BridgeRequestFailure(403, "device_revoked", "")))
        assertFalse(route.allowFallback(config, BridgeRequestFailure(429, "daily_limit", "")))
        assertFalse(route.allowFallback(config, BridgeRequestFailure(400, "privacy_blocked", "")))
        assertTrue(route.canAttempt(config))

        assertTrue(route.allowFallback(config, BridgeRequestFailure(403, "paid_guidance_disabled", "")))
        assertFalse(route.canAttempt(config))
        assertTrue(route.canAttempt(config.copy(pairingToken = "different-test-token")))
        assertTrue(route.canAttempt(config.copy(endpoint = "https://another.test")))
        now += 299_999L
        assertFalse(route.canAttempt(config))
        now++
        assertTrue(route.canAttempt(config))
    }
}
