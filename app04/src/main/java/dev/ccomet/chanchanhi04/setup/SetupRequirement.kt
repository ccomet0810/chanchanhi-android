package dev.ccomet.chanchanhi04.setup

/** Product capabilities, not app-specific button sequences. Only these goals can bypass the study gate. */
enum class SetupRequirement(val title:String,val instruction:String){
    SCREEN("화면 안내","접근성 설정에서 설치된 앱을 누른 뒤, 찬찬히 화면 안내를 켜주세요."),
    MICROPHONE("마이크","앱에서 표시하는 마이크 사용 요청을 확인해주세요."),
    ASSISTANT("버튼으로 부르기","기본 디지털 도우미 앱으로 찬찬히를 선택해주세요.");
    fun canUseAi(snapshot:SetupSnapshot)=this==ASSISTANT&&snapshot.screen&&!snapshot.granted(this)
    fun goal(appName:String)=when(this){
        SCREEN->"$appName 접근성 화면 안내를 켜도록 안내해주세요."
        MICROPHONE->"$appName 앱 안에서 마이크 사용 요청을 확인해주세요."
        ASSISTANT->"현재 화면에서 실제 설치된 ‘$appName’ 앱을 기본 디지털 도우미로 선택하도록 안내해주세요. 앱 목록이 이미 열렸다면 거기서 이어가세요. 경로 힌트로 ‘기본 앱’ 안의 ‘디지털 어시스턴트 앱’ 또는 ‘기기 도우미 앱’을 참고하되 실제로 보이는 항목만 안내하세요. 다른 이름의 앱은 선택하지 말고 확인창에서의 동의는 사용자에게 맡기세요. 이미 설정됐다면 다시 변경하지 마세요."
    }
}
data class SetupSnapshot(val screen:Boolean,val microphone:Boolean,val assistant:Boolean){
    val complete get()=screen&&microphone&&assistant
    fun granted(requirement:SetupRequirement)=when(requirement){SetupRequirement.SCREEN->screen;SetupRequirement.MICROPHONE->microphone;SetupRequirement.ASSISTANT->assistant}
}
