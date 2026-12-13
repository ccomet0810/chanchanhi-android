package com.example.aplassistmvp0.guide

/** The optional paid route is commissioned per installation. The ordinary route needs no such grant. */
internal class DecisionRouteAvailability(private val elapsedMs: () -> Long) {
    private var deniedConfig: BridgeConnectionConfig? = null
    private var retryAt = 0L

    @Synchronized fun canAttempt(config: BridgeConnectionConfig): Boolean =
        config != deniedConfig || elapsedMs() >= retryAt

    @Synchronized fun allowFallback(config: BridgeConnectionConfig, failure: BridgeRequestFailure): Boolean {
        if (failure.status == 403 && failure.code == "paid_guidance_disabled") {
            deniedConfig = config
            retryAt = elapsedMs() + 300_000L
        }
        // These refusals also apply to the ordinary endpoint. Do not send a second, larger request.
        return failure.code != "privacy_blocked" &&
            !(failure.status == 403 && failure.code == "device_revoked") &&
            !(failure.status == 429 && failure.code == "daily_limit")
    }
}
