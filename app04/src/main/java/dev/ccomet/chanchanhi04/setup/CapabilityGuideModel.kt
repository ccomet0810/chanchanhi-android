package dev.ccomet.chanchanhi04.setup

import dev.ccomet.chanchanhi04.agent.*

data class CapabilityGuideContext(
    val goal:String,
    val appLabel:String,
    val appPackage:String,
    val verifyInvocation:Boolean,
    val settingsPackages:Set<String> = emptySet(),
)

/** Resolve an exact app in a known OS picker locally. Other screens use the observed AI flow.
 * Only the runtime's OS/service callbacks may complete a capability task. */
class CapabilityGuideModel(private val delegate:AgentModel,private val context:()->CapabilityGuideContext?,
    private val snapshot:()->SetupSnapshot,private val report:(String)->Unit={}):AgentModel{
    override suspend fun next(request:AgentRequest):ToolCall{
        val active=context()?.takeIf{it.goal==request.goal}?:return delegate.next(request)
        val actual=snapshot()
        AssistantPicker.guide(active,request.screen,actual)?.let{
            report("assistant_picker")
            return it
        }
        report("ai_observed_screen")
        val result=delegate.next(request.copy(taskContext=CapabilityTaskContext.describe(active,actual)))
        if(result.tool==Tool.FINISH)throw ModelOutputFailure("capability_finish_requires_os_verification; continue from taskContext or ask_user; invocation requires actual service callback")
        return result
    }
}

object CapabilityTaskContext{
    fun describe(context:CapabilityGuideContext,actual:SetupSnapshot)=buildString{
        appendLine("설정 작업 목표: 현재 설치된 우리 앱을 기본 디지털 도우미로 선택한다.")
        appendLine("대상 앱의 실제 Android 라벨=${context.appLabel}; package=${context.appPackage}. 비슷한 이름이나 예전 앱을 같은 앱으로 간주하지 않는다. 후보의 정체가 모호하면 확인한다.")
        appendLine("제품이 OS에서 확인한 상태: 화면 안내=${actual.screen}; 마이크=${actual.microphone}; 우리 앱이 기본 디지털 도우미=${actual.assistant}.")
        appendLine("마이크는 앱 내부 native RECORD_AUDIO 요청으로 준비하는 별도 온보딩이다. 이 작업에서 마이크 설정이나 권한 화면으로 안내하지 않는다.")
        appendLine("현재 화면에 디지털 어시스턴트 앱, 기기 도우미 앱, 기본 앱처럼 해당 기기에서 쓰는 메뉴가 있으면 바로 안내한다. 메뉴를 찾기 어려울 때만 설정의 검색을 제안한다.")
        appendLine("대상과 이름이 다른 앱을 누르도록 안내하지 않는다. 확인창의 승인·거절은 사용자에게 맡긴다. 확인 버튼을 가리키지 않는다.")
        appendLine("설정 첫 화면으로 돌아갈 필요는 없다. 현재 하위 화면, 별도 검색 앱, 다른 검색 결과 명칭, 검색이 없는 화면, 중간 팝업에서도 관측으로 판단한다. 기종별 버튼명이나 패키지 규칙을 가정하지 않는다.")
        appendLine("이미 우리 앱이 기본 도우미면 다시 선택하거나 권한을 끄지 않는다. 다른 앱을 열거나 설정을 자동 변경하지 않고 사용자가 조작하게 안내한다.")
        appendLine("클릭 사건, 타이머, 애니메이션 종료, 사용자의 했어요만으로 성공을 단정하지 않는다. 새 관측과 OS 상태를 확인한다. 읽지 못한 화면이나 버튼은 지어내지 않고 필요한 사실을 묻거나 멈춘다.")
        appendLine("홈/뒤로 안내가 반복되면 같은 경로를 계속 요구하지 말고 원인을 확인하고 재계획한다. 목표를 완료했다고 finish로 선언하지 않는다. 완료는 앱이 OS 상태로 검증한다.")
        if(context.verifyInvocation)appendLine("추가 목표: 실제 우리 앱의 도우미 호출까지 확인한다. OS에서 우리 앱이 기본 도우미인 것을 확인한 뒤 휴대폰의 도우미 호출 동작을 안내한다. 옆 버튼 길게 누르기는 경로 힌트이며 실제 기기 동작은 확인한다. 실제 VoiceInteractionSession.onShow 콜백만 호출 완료 근거다. 사용자 답변이나 화면 표시로 대체하지 않는다.")
    }
    fun selectAssistant(appLabel:String)="‘기본 앱’에서는 ‘디지털 어시스턴트 앱’을, 도우미 목록에서는 ‘$appLabel’을 선택해 주세요."
    fun findAssistant(appLabel:String)="‘디지털 어시스턴트 앱’이나 ‘기기 도우미 앱’을 찾아 누른 뒤 ‘$appLabel’을 선택해 주세요."
    const val CONFIRMATION="변경 창이 뜨면 내용을 읽고 직접 결정해 주세요. 설정이 바뀌면 자동으로 확인할게요."

    /** Describe the user's task without claiming to see a button or its location. */
    fun unavailableMessage(context:CapabilityGuideContext,actual:SetupSnapshot,reason:String?=null):String{
        if(actual.assistant&&context.verifyInvocation)return "찬찬히가 기본 어시스턴트로 설정됐어요. 옆 버튼을 길게 눌러 찬찬히를 열어주세요."
        if(actual.assistant)return "기본 도우미가 설정됐어요. 찬찬히로 돌아와 주세요."
        return when(reason){
            AssistantPicker.CONFIRM->CONFIRMATION
            AssistantPicker.OVERVIEW->"‘디지털 어시스턴트 앱’ 또는 ‘기기 도우미 앱’을 찾아 눌러 주세요."
            AssistantPicker.MISSING->"목록을 내려 ‘${context.appLabel}’을 찾아 주세요. 이름이 다른 앱은 누르지 마세요."
            AssistantPicker.AMBIGUOUS->"같은 이름의 앱이 여러 개예요. 어느 앱인지 확실하지 않으면 선택하지 마세요."
            AssistantPicker.CHECKED->"선택한 앱의 변경을 확인하고 있어요. 확인 창이 뜨면 내용을 읽고 직접 결정해 주세요."
            else->"이 화면은 읽을 수 없어요. ${selectAssistant(context.appLabel)}"
        }
    }
}
