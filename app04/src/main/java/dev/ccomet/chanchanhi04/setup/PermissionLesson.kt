package dev.ccomet.chanchanhi04.setup

/** Illustration timelines only. Runtime navigation continues to use observed screens and AI. */
enum class PermissionLessonStep(val caption:String,val durationMs:Long=4500L,val screen:ScreenSetupStep?=null,val pip:Int?=null,
    val smallHint:String?=null){
    PIP_ENLARGE("작은 창을 두 번 누르면 커져요",pip=0),
    PIP_RESIZE("두 손가락으로 크기를 바꿔요",pip=1),
    PIP_MOVE("버튼을 가리면 끌어서 옮겨요",pip=2),
    ACCESSIBILITY("${ScreenSetupStep.ACCESSIBILITY.instruction}.",screen=ScreenSetupStep.ACCESSIBILITY),
    SERVICE_LIST("찬찬히 화면 안내를 눌러주세요.",screen=ScreenSetupStep.APPS),
    SERVICE_SWITCH("사용 안 함의 오른쪽 버튼을 눌러주세요.",screen=ScreenSetupStep.SERVICE),
    SERVICE_ALLOW("허용을 눌러주세요.",screen=ScreenSetupStep.CONFIRM),
    SERVICE_GROUP("‘설치된 앱’을 여세요.\n찬찬히가 보이면 바로 누르세요.",screen=ScreenSetupStep.ACCESSIBILITY,
        smallHint="찬찬히가 보이면\n바로 누르세요"),
    SERVICE_ENTRY("‘찬찬히 화면 안내’를 누르세요.\n안 보이면 화면을 위로 밀어 보세요.",screen=ScreenSetupStep.APPS,
        smallHint="안 보이면\n위로 밀어 보세요"),
    SERVICE_DIRECT("‘찬찬히 화면 안내’를 누르세요.\n없으면 ‘설치된 앱’이나 ‘다운로드한 앱’을 열어 보세요.",screen=ScreenSetupStep.APPS,
        smallHint="없으면 ‘설치된 앱’이나\n‘다운로드한 앱’을 열어요"),
    SERVICE_TOGGLE("‘사용 안 함’ 줄을 누르세요.\n‘바로가기’는 그대로 두세요.",screen=ScreenSetupStep.SERVICE,
        smallHint="‘사용 안 함’ 줄을\n누르세요"),
    SERVICE_USE("화면 안내 스위치를 켜세요.\n‘바로가기’는 그대로 두세요.",screen=ScreenSetupStep.SERVICE,
        smallHint="‘바로가기’는\n그대로 두세요"),
    SERVICE_DECIDE("긴 안내문은 위로 밀어 읽으세요.\n허용할지는 직접 선택해 주세요.",screen=ScreenSetupStep.CONFIRM,
        smallHint="위로 밀어 읽고\n직접 선택하세요"),
    ASSISTANT_SEARCH("설정 검색창에 ‘어시스턴트’를 입력해주세요."),
    ASSISTANT_RESULT("디지털 어시스턴트 앱을 눌러주세요."),
    ASSISTANT_DEFAULT("기본 디지털 어시스턴트 앱을 눌러주세요."),
    ASSISTANT_CHOOSE("앱을 고르는 목록에서 ‘찬찬히’를 눌러주세요.")
}

data class PermissionLesson(val steps:List<PermissionLessonStep>,val initialIndex:Int=0,private val sceneMs:Long?=null){
    init{require(steps.isNotEmpty()&&initialIndex in steps.indices&&(sceneMs==null||sceneMs>0))}
    fun durationAt(index:Int)=sceneMs?:steps[index].durationMs
    val totalMs=steps.indices.sumOf{durationAt(it)}
    /** Both the app player and PiP use the same offset, including when a frame straddles replay. */
    fun positionAt(elapsedMs:Long,loop:Boolean):Long {
        val elapsed=elapsedMs.coerceAtLeast(0L)
        return if(loop)elapsed%totalMs else elapsed.coerceAtMost(totalMs)
    }
    fun startAt(index:Int)=(0 until index.coerceIn(0,steps.lastIndex)).sumOf{durationAt(it)}
    fun indexAt(elapsed:Long):Int{
        var end=0L
        for(index in steps.indices){end+=durationAt(index);if(elapsed<end)return index}
        return steps.lastIndex
    }
    fun progressAt(elapsed:Long):Float{
        val index=indexAt(elapsed)
        return ((elapsed-startAt(index)).toFloat()/durationAt(index)).coerceIn(0f,1f)
    }
    companion object{
        // Before accessibility is granted, the Settings layout cannot be observed. The
        // manufacturer selects an illustration only. Both paths explain the alternative.
        fun accessibilityOnly(manufacturer:String="samsung")=PermissionLesson(
            if(manufacturer.equals("samsung",ignoreCase=true))listOf(
                PermissionLessonStep.SERVICE_GROUP,PermissionLessonStep.SERVICE_ENTRY,
                PermissionLessonStep.SERVICE_TOGGLE,PermissionLessonStep.SERVICE_DECIDE)
            else listOf(PermissionLessonStep.SERVICE_DIRECT,PermissionLessonStep.SERVICE_USE,
                PermissionLessonStep.SERVICE_DECIDE),sceneMs=7500L)
        fun accessibility(startWithSettings:Boolean=false)=PermissionLesson(listOf(
            PermissionLessonStep.PIP_ENLARGE,PermissionLessonStep.PIP_RESIZE,PermissionLessonStep.PIP_MOVE,
            PermissionLessonStep.ACCESSIBILITY,PermissionLessonStep.SERVICE_LIST,
            PermissionLessonStep.SERVICE_SWITCH,PermissionLessonStep.SERVICE_ALLOW
        ),if(startWithSettings)3 else 0)
        fun assistant()=PermissionLesson(listOf(PermissionLessonStep.ASSISTANT_SEARCH,PermissionLessonStep.ASSISTANT_RESULT,
            PermissionLessonStep.ASSISTANT_DEFAULT,PermissionLessonStep.ASSISTANT_CHOOSE))
    }
}
