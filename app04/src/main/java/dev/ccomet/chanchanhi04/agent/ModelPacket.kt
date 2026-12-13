package dev.ccomet.chanchanhi04.agent

import org.json.JSONArray
import org.json.JSONObject

data class ModelPacket(val bytes:ByteArray,val context:JSONObject,val visibleNodeIds:Set<Int>,val complete:Boolean,val buildPasses:Int=1)

/** Budget actual encoded bytes, including the image, schema and escaped context. Never drop user facts. */
object ModelPackets {
    private val nodeDefaults = mapOf(
        "enabled" to true, "visible" to true, "clickable" to false, "editable" to false, "scrollable" to false,
        "resource" to JSONObject.NULL, "checked" to JSONObject.NULL, "selected" to JSONObject.NULL,
        "state" to JSONObject.NULL, "value" to JSONObject.NULL, "hasInput" to JSONObject.NULL
    )

    private fun omitNodeDefaults(screen: JSONObject) {
        val nodes = screen.getJSONArray("nodes")
        screen.put("nodeDefaults", JSONObject(nodeDefaults))
        for (index in 0 until nodes.length()) {
            val node = nodes.getJSONObject(index)
            nodeDefaults.forEach { (key, default) -> if (node.get(key) == default) node.remove(key) }
        }
    }

    fun build(request:AgentRequest,schema:JSONObject,instructions:String,model:String,
              formatName:String="guidance_turn_v04", compactFirstCloud:Boolean=false):ModelPacket {
        // Use the original request so dropping exchanges for the size budget cannot turn a later step into a first step.
        val compactNodes = compactFirstCloud && request.image == null && request.history.isEmpty() &&
            request.omittedExchanges == 0 && request.plan.isEmpty() && request.userAnswers.isEmpty() &&
            request.lastModelError == null && request.screen.elements.size >= 3
        val prompt = if (compactNodes) instructions +
            "\n각 화면 요소에서 생략한 필드는 screen.nodeDefaults의 값과 같다. null은 알 수 없음이다. " +
            "첫 응답의 summary와 expectedChange는 짧은 한 구절씩, 사용자 안내는 한 문장으로 쓴다." else instructions
        var passes=0
        fun encode(current:AgentRequest):ModelPacket? {
            passes++
            val context=AgentJson.request(current)
            if (compactNodes) omitNodeDefaults(context.getJSONObject("screen"))
            val encoded=context.toString()
            if (compactNodes) {
                // Research review compares request nodes against full observations across snapshots.
                // Keep its established event format while transmitting the equivalent compact encoding.
                val screen = context.getJSONObject("screen")
                screen.remove("nodeDefaults")
                val nodes = screen.getJSONArray("nodes")
                for (index in 0 until nodes.length()) {
                    val node = nodes.getJSONObject(index)
                    nodeDefaults.forEach { (key, value) -> if (!node.has(key)) node.put(key, value) }
                }
            }
            val content:Any=current.image?.let {image->JSONArray().put(JSONObject().put("type","input_text").put("text",encoded))
                .put(JSONObject().put("type","input_image").put("detail","high").put("image_url","data:${image.mime};base64,${image.base64}"))} ?: encoded
            val payload=JSONObject().put("model",model).put("store",false).put("stream",true).put("service_tier","default")
                .put("reasoning",JSONObject().put("effort","low")).put("instructions",prompt)
                .put("input",JSONArray().put(JSONObject().put("role","user").put("content",content)))
                .put("text",JSONObject().put("format",JSONObject().put("type","json_schema").put("name",formatName)
                    .put("strict",true).put("schema",schema)))
            val bytes=payload.toString().toByteArray(Charsets.UTF_8)
            return if(encoded.length<=58000 && bytes.size<=250000) ModelPacket(bytes,context,current.screen.elements.map{it.id}.toSet(),current.screen.complete,passes) else null
        }
        encode(request)?.let{return it}
        val withoutHistory=request.copy(history=emptyList(),omittedExchanges=request.omittedExchanges+request.history.size)
        val fullScreen=encode(withoutHistory)
        if(fullScreen!=null) {
            var best:ModelPacket=fullScreen;var low=1;var high=request.history.size-1
            while(low<=high){val keep=(low+high)/2
                val candidate=encode(request.copy(history=request.history.takeLast(keep),omittedExchanges=request.omittedExchanges+request.history.size-keep))
                if(candidate!=null){best=candidate;low=keep+1}else high=keep-1
            }
            return best.copy(buildPasses=passes)
        }
        fun withNodes(keep:Int)=withoutHistory.copy(screen=request.screen.copy(elements=request.screen.elements.take(keep),
            complete=false,omitted=request.screen.omitted+request.screen.elements.size-keep))
        var low=1;var high=request.screen.elements.size-1;var best:ModelPacket?=null
        while(low<=high){val keep=(low+high)/2;val candidate=encode(withNodes(keep))
            if(candidate!=null){best=candidate;low=keep+1}else high=keep-1
        }
        return best?.copy(buildPasses=passes) ?: throw IllegalStateException("목표와 답변 정보가 너무 길어요. 새 요청으로 나누어 안내해주세요.")
    }
}
