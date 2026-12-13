package com.example.aplassistmvp0.guide

/** Subscription-only messages for 0.4; no paid API or alternate-model fallback. */
internal object BridgeFailurePolicy {
    fun message(status:Int,code:String?):String = when {
        status in setOf(401,403) -> "이 기기에서 AI 안내를 연결할 수 없어요. 찬찬히 운영자에게 알려주세요."
        code=="privacy_blocked" -> "개인정보가 보여 안내를 멈췄어요. 해당 화면을 닫고 다시 시도해주세요."
        code=="guide_busy" -> "다른 AI 요청이 진행 중이에요. 잠시 뒤 이어가세요."
        code=="guide_rate_limit" -> "요청이 이어지고 있어요. 잠시 뒤 이어가세요."
        code=="invalid_model_request" -> "지금은 이 요청을 처리할 수 없어요. 같은 문제가 계속되면 찬찬히 운영자에게 알려주세요."
        code in setOf("invalid_model_result","invalid_guidance_v04_result","missing_completed") -> "AI 답변을 확인하지 못했어요. 현재 화면에서 다시 확인해주세요."
        status==409 -> "지금은 AI 안내를 시작할 수 없어요. 잠시 뒤 다시 시도해주세요."
        status==429 -> "지금은 AI 요청이 많아요. 잠시 뒤 다시 시도해주세요."
        else -> "AI 서버에 연결하지 못했어요. 인터넷 연결을 확인한 뒤 이어가세요."
    }
}
