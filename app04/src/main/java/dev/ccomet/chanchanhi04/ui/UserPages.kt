package dev.ccomet.chanchanhi04.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.BackHandler
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.ccomet.chanchanhi04.setup.*
import dev.ccomet.chanchanhi04.study.*
import androidx.compose.ui.platform.LocalContext
import dev.ccomet.chanchanhi04.ScreenSetupHelp

@Composable fun InfoCard(content:@Composable ColumnScope.()->Unit){
    Surface(Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.large,color=Color.White,
        border=BorderStroke(1.dp,Color(Foundation.Divider))){
        Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
    }
}

/** Settings manages one capability. It does not replay the onboarding sequence. */
@Composable fun PermissionSettingsPage(requirement:SetupRequirement,granted:Boolean,onBack:()->Unit,onOpen:()->Unit,connecting:Boolean=false,
    settingsVisited:Boolean=false,notice:String="",onHelp:(()->Unit)?=null,onAlternate:(()->Unit)?=null,compact:Boolean=false){
    val screenUi=if(requirement==SetupRequirement.SCREEN)rememberScreenSetupPresentation(granted,connecting,settingsVisited)else null
    var showExample by rememberSaveable(requirement,granted){mutableStateOf(false)}
    val back=if(showExample)({showExample=false})else onBack
    BackHandler(showExample,onBack=back)
    SettingsPage(requirement.title,back,compact=compact,actions={Column{
        SettingsPageAction(if(granted)"확인"else if(connecting&&screenUi!=null)screenUi.action else if(screenUi!=null)"접근성 설정 열기" else "설정하기",
            if(granted)Glyph.CHECK else Glyph.SETTINGS,if(granted)onBack else onOpen,
            compact,enabled=screenUi?.waiting!=true)
    }}){
        if(granted){
            PagedBody(Modifier.fillMaxSize(),showPager=!compact){PermissionSettingsCompletion(requirement)}
            return@SettingsPage
        }
        if(showExample){
            val lesson=if(requirement==SetupRequirement.SCREEN)PermissionLesson.accessibility(startWithSettings=true)else PermissionLesson.assistant()
            PermissionLessonPreview(lesson,Modifier.fillMaxSize(),captionBeforeScene=true)
            return@SettingsPage
        }
        PagedBody(Modifier.fillMaxSize(),showPager=!compact){
            when(requirement){
                SetupRequirement.SCREEN->{
                    screenUi?.let{ScreenSetupStatus(it)}
                    if(screenUi?.waiting!=true)ScreenAccessInstructions()
                    if(onHelp!=null)InformationTextLink("설정이 안 돼요",onHelp)
                }
                SetupRequirement.ASSISTANT->{
                    Text("기본 디지털 어시스턴트를 찬찬히로 바꿔주세요.",style=MaterialTheme.typography.bodyLarge)
                    if(onAlternate!=null)InformationTextLink("기본 앱 설정 열기",onAlternate)
                }
                SetupRequirement.MICROPHONE->Text("하고 싶은 일을 말로 요청할 때 사용해요.",style=MaterialTheme.typography.bodyLarge)
            }
            if(requirement!=SetupRequirement.MICROPHONE)InformationTextLink("설정 예시 보기"){showExample=true}
            if(notice.isNotBlank())Text(notice,style=MaterialTheme.typography.bodyMedium)
        }
    }
}

/** This is a read-only replay; it never changes research progress or permission consent. */
@Composable fun IntroductionReviewPage(compact:Boolean=false,onBack:()->Unit){
    SettingsPage("찬찬히 소개",onBack,compact=compact){IntroductionPreview(showTitle=false,modifier=Modifier.fillMaxSize())}
}

@Composable internal fun NamedParticipantSettingsPage(name:String,compact:Boolean,onBack:()->Unit,
    onExperiment:(()->Unit)?=null,experimentStatus:String?=null,onSwitchParticipant:()->Unit){
    SettingsPage("참가 정보",onBack,compact=compact){
        PagedBody(Modifier.fillMaxSize().padding(top=CompactLayout.Gap),showPager=!compact){
            PageHeading(name,experimentStatus?:"이 이름으로 안내 기록이 저장돼요.")
            if(onExperiment!=null)SettingsPageAction("세 가지 과제 참여하기",Glyph.SCIENCE,onExperiment,compact)
            SettingsPageAction("다른 참가자로 시작",Glyph.NEXT,onSwitchParticipant,compact,secondary=true)
        }
    }
}

@Composable fun ParticipantSettingsPage(state:StudyState,onBack:()->Unit,onContinue:()->Unit,onDetails:()->Unit,onWithdraw:()->Unit,
    onEdit:()->Unit={},onFollowUpConsent:((Boolean)->Unit)?=null,followUpError:String="",compact:Boolean=false){
    var confirm by remember{mutableStateOf(false)}
    val active=state.participantId!=null&&state.phase !in setOf(StudyPhase.COMPLETE,StudyPhase.WITHDRAWN)
    if(confirm)AlertDialog(onDismissRequest={confirm=false},title={Text("참여를 중단할까요?")},
        text={DialogBody("지금까지의 기록은 보관돼요. 다시 참여하려면 진행자를 불러주세요.")},
        confirmButton={TextButton({confirm=false;onWithdraw()}){Text("참여 중단")}},dismissButton={TextButton({confirm=false}){Text("취소")}})
    SettingsPage("실험 참여 정보",onBack,compact=compact){LazyColumn(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(16.dp),contentPadding=PaddingValues(vertical=12.dp)){
        item{InfoCard{
            Text("기본정보",style=MaterialTheme.typography.titleMedium)
            val profile=state.profile?:state.profileAnswers
            if(profile==null)Text(if(state.participantId==null)"참여 동의 후 입력할 수 있어요."else"기본정보를 입력하고 있어요.")else{
                listOf("name" to "이름","age" to "나이","gender" to "성별","occupation" to "직업").forEach{(key,label)->
                    Row(horizontalArrangement=Arrangement.spacedBy(16.dp)){Text(label,Modifier.width(76.dp));Text(profile.optString(key).ifBlank{"입력 전"},Modifier.weight(1f))}
                }
            }
        }}
        item{InfoCard{Text("기록 동의",style=MaterialTheme.typography.titleMedium)
            Text("전송: "+if(state.participantId==null)"동의 전"else if(state.recordsConsent)"동의함"else"동의 철회")
            Text("이미지 기록: "+if(state.captureConsent)"동의함"else"동의하지 않음")
        }}
        item{InformationTextLink("수집 내용 자세히 보기",onDetails)}
        if(state.phase==StudyPhase.COMPLETE&&state.recordsConsent&&onFollowUpConsent!=null)item{
            FollowUpSharingOption(state.followUpConsent,onFollowUpConsent)
            if(followUpError.isNotBlank())Text(followUpError,color=MaterialTheme.colorScheme.error)
        }
        if(state.phase !in setOf(StudyPhase.COMPLETE,StudyPhase.WITHDRAWN))item{SettingsPageAction(if(state.phase==StudyPhase.PROFILE)"기본정보 입력 이어가기"else"실험 이어가기",Glyph.NEXT,onContinue,compact)}
        if(state.phase==StudyPhase.COMPLETE)item{SettingsPageAction("설문 응답 수정",Glyph.WRITE,onEdit,compact)}
        if(active)item{SettingsPageAction("참여 중단",Glyph.CLOSE,{confirm=true},compact,secondary=true)}
    }}
}

@Composable fun FollowUpSharingOption(checked:Boolean,onChecked:(Boolean)->Unit,enabled:Boolean=true){
    InfoCard {
        SettingsToggle("미션 이후 안내 기록 공유",null,checked,enabled,onChecked)
        Text("켜면 다음 요청부터 요청 내용, 화면 글자, AI 응답과 안내 순서를 연구 관리자에게 보내요. 화면 사진은 제외해요. 설정에서 언제든 끌 수 있어요.")
    }
}

/** Presentation-only home: the runtime owns all permission and research gates. */
@Composable fun HomePage(goal:String,onGoal:(String)->Unit,writing:Boolean,canGoBack:Boolean,continuingGoal:String?,recovering:Boolean,
    notice:String,connectionError:String?,onSettings:()->Unit,onBack:()->Unit,onSpeak:()->Unit,onWrite:()->Unit,onStart:()->Unit,
    onResume:()->Unit,onNew:()->Unit,onEnd:()->Unit,onReconnect:()->Unit,onExperiment:(()->Unit)?=null){
    val ime=WindowInsets.ime.getBottom(LocalDensity.current)>0
    val configuration=LocalConfiguration.current
    val compact = compactPageActions() || configuration.screenHeightDp < 500
    val editor=remember{FocusRequester()}
    val editing = writing && continuingGoal == null
    LaunchedEffect(editing) { if (editing) editor.requestFocus() }
    val compactEditor = compact && editing && ime
    val actions: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(Foundation.GapDp.dp)) {
            when {
                continuingGoal != null -> {
                    LargeAction(if (recovering) "다시 시도하기" else "안내 이어가기", Glyph.NEXT, onResume)
                    LargeAction("새로 요청하기", Glyph.WRITE, onNew, secondary = true)
                    LargeAction(UiCopy.EndGuidance, Glyph.CLOSE, onEnd, secondary = true)
                }
                writing -> {
                    LargeAction("안내 시작", Glyph.NEXT, onStart, enabled = goal.isNotBlank())
                    if (!ime) LargeAction("말로 요청하기", Glyph.MIC, onSpeak, secondary = true)
                }
                else -> {
                    LargeAction("말로 요청하기", Glyph.MIC, onSpeak)
                    LargeAction("글로 입력하기", Glyph.WRITE, onWrite, secondary = true)
                }
            }
        }
    }
    val inlineActions = compact && !editing
    AppPage("찬찬히", if (canGoBack) onBack else null, onSettings, showHeader = !compactEditor,
        actions = if (inlineActions) null else actions) {
        if (inlineActions) {
            PagedBody(Modifier.fillMaxSize()) {
                if (continuingGoal == null) PageHeading("무엇을 도와드릴까요?")
                else Text(continuingGoal, style = MaterialTheme.typography.titleMedium)
                actions()
                if (notice.isNotBlank()) Text(notice, color = MaterialTheme.colorScheme.error)
                if (connectionError != null && continuingGoal == null) {
                    Text(connectionError, color = MaterialTheme.colorScheme.error)
                    InformationTextLink("다시 연결하기", onReconnect)
                }
            }
        } else if (compact && editing) {
            PagedBody(Modifier.fillMaxSize(), showPager = !compactEditor) {
                OutlinedTextField(goal, onGoal,
                    modifier = Modifier.fillMaxWidth().focusRequester(editor).semantics { contentDescription = "하고 싶은 일" },
                    label = { Text("하고 싶은 일") }, minLines = if (ime) 1 else 2, maxLines = if (ime) 2 else 4,
                    textStyle = MaterialTheme.typography.bodyLarge)
                if (notice.isNotBlank()) Text(notice, color = MaterialTheme.colorScheme.error)
            }
        }else if(continuingGoal!=null)LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(vertical=20.dp)){
            item{InfoCard{Text(continuingGoal,style=MaterialTheme.typography.titleMedium);Text(if(recovering)"안내를 이어가지 못했어요."else"이어서 안내받을 수 있어요.")}}
        }else if(writing){
            LazyColumn(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(16.dp),contentPadding=PaddingValues(vertical=20.dp)){
                item{Text("하고 싶은 일을 적어주세요",style=MaterialTheme.typography.titleLarge)}
                item{OutlinedTextField(goal,onGoal,modifier=Modifier.fillMaxWidth().focusRequester(editor).semantics{contentDescription="하고 싶은 일"},
                    minLines=if(ime)2 else 4,maxLines=if(ime)4 else 6,textStyle=MaterialTheme.typography.bodyLarge)}
                if(notice.isNotBlank())item{Text(notice,color=MaterialTheme.colorScheme.error)}
            }
        }else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(20.dp, Alignment.CenterVertically)){
                Text("무엇을 도와드릴까요?",style=MaterialTheme.typography.headlineSmall)
                Text("휴대폰을 쓰다 막히는 일이 있으면 찬찬히에 말씀해주세요.",style=MaterialTheme.typography.bodyLarge,color=Color(Foundation.Muted))
                if(onExperiment!=null)ExperimentInvite(false,onExperiment)
                if(notice.isNotBlank())Text(notice,color=MaterialTheme.colorScheme.error)
                if(connectionError!=null){Text(connectionError,color=MaterialTheme.colorScheme.error);TextButton(onReconnect){Text("다시 연결하기")}}
            }
        }
    }
}
