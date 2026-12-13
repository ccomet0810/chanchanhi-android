package dev.ccomet.chanchanhi04.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import dev.ccomet.chanchanhi04.setup.*
import dev.ccomet.chanchanhi04.ScreenSetupHelp
import dev.ccomet.chanchanhi04.platform.AppRuntime

/** AppOps is not Compose state; observe the return from its native Settings screen. */
@Composable internal fun rememberPipAllowed():Boolean{
    val context=LocalContext.current
    val owner=LocalLifecycleOwner.current
    var allowed by remember(context){mutableStateOf(ScreenSetupHelp.allowed(context))}
    DisposableEffect(context,owner){
        val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_RESUME)allowed=ScreenSetupHelp.allowed(context)}
        owner.lifecycle.addObserver(observer)
        onDispose{owner.lifecycle.removeObserver(observer)}
    }
    return allowed
}

@Composable internal fun rememberScreenSetupPresentation(granted:Boolean,connecting:Boolean=false,settingsVisited:Boolean=false):ScreenSetupPresentation {
    val allowed=rememberPipAllowed()
    val flow by AppRuntime.setup.state.collectAsState()
    val attempted=settingsVisited||flow.phase!=SetupPhase.IDLE&&SetupRequirement.SCREEN in flow.requirements
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    var timedOut by remember(connecting){mutableStateOf(false)}
    LaunchedEffect(connecting,lifecycle){
        if(!connecting){timedOut=false;return@LaunchedEffect}
        if(lifecycle.isAtLeast(Lifecycle.State.RESUMED)){
            kotlinx.coroutines.delay(ScreenConnectionWaitMs);timedOut=true
        }
    }
    return screenSetupPresentation(granted||connecting,granted,attempted,allowed,connectionPaused=flow.phase==SetupPhase.PAUSED,connectionTimedOut=timedOut)
}

@Composable internal fun ScreenAccessInstructions(){
    Text("접근성에서 ‘설치된 앱’ 또는 ‘설치된 서비스’를 찾아주세요.",style=MaterialTheme.typography.bodyLarge)
    val service = stringResource(dev.ccomet.chanchanhi04.R.string.accessibility_name)
    Text("‘$service’를 켠 뒤 이 앱으로 돌아오세요.",style=MaterialTheme.typography.bodyLarge)
}

@Composable internal fun ScreenAccessHelpPage(onBack:()->Unit,onRetry:()->Unit,onPreview:()->Unit,compactSettings:Boolean=false){
    var page by rememberSaveable{mutableIntStateOf(0)}
    val accessibilityName=stringResource(dev.ccomet.chanchanhi04.R.string.accessibility_name)
    val previous:()->Unit={if(page>0)page-=1 else onBack()}
    val compact=compactSettings||compactPageActions()
    val label=if(page<2)"다음 도움말" else "설정 다시 열기"
    val next:()->Unit={if(page<2)page++ else onRetry()}
    BackHandler(page>0,onBack=previous)
    SettingsPage("화면 안내 도움말",if(compact)previous else onBack,compact=compactSettings,actions={
        if(compactSettings)SettingsPageAction(label,Glyph.NEXT,next,compact=true)
        else JourneyActions(label,next,onPrevious=previous.takeUnless{compact})
    }){
        key(page){PagedBody(Modifier.fillMaxSize(),showPager=!compactSettings){
            when(page){
                0->{PageHeading("찬찬히가 목록에 없어요");ScreenAccessInstructions()}
                1->{PageHeading("허용을 누를 수 없어요")
                    Text("휴대폰에 ‘제한된 설정’이 뜨면 설치 방법을 확인해주세요. 테스트에 참여 중이면 그 문구를 진행자에게 보여주세요.",style=MaterialTheme.typography.bodyLarge)}
                2->{PageHeading("켰는데 연결이 안 돼요")
                    Text("접근성에서 ${accessibilityName}가 켜져 있는지 보고 돌아오세요. 돌아오면 연결을 다시 확인해요.",style=MaterialTheme.typography.bodyLarge)}
            }
            InformationTextLink("안내 예시 보기",onPreview)
        }}
    }
}

@Composable fun ScreenSetupStatus(state:ScreenSetupPresentation){
    if(state.message.isNotBlank())Text(state.message,Modifier.fillMaxWidth().padding(bottom=Foundation.GapDp.dp),
        style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The lesson remains in the app while the user prepares to open Android Settings. */
@Composable fun ScreenPreparationContent(granted:Boolean,connecting:Boolean=false,modifier:Modifier=Modifier,onboarding:Boolean=false){
    val context=LocalContext.current
    val direct=remember(context){SetupPermissions.opensServiceDetails(context)}
    val supported=remember(context){ScreenSetupHelp.supported(context)}
    val allowed=rememberPipAllowed()
    val needsPip=supported&&!allowed
    if(!onboarding){
        val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
        val connectionCycle by AppRuntime.screenConnectionCycle.collectAsState()
        var previewCycle by rememberSaveable{mutableStateOf<String?>(null)}
        LaunchedEffect(allowed,granted,connecting,lifecycle,connectionCycle){
            // Reopening after a completed-then-revoked permission starts a new preview.
            if(supported&&allowed&&!granted&&!connecting&&previewCycle!=connectionCycle&&lifecycle.isAtLeast(Lifecycle.State.RESUMED)){
                previewCycle=connectionCycle
                ScreenSetupHelp.showChecklist(context)
            }
        }
        DisposableEffect(Unit){onDispose{ScreenSetupHelp.dismissPreview()}}
    }
    if(!granted){
        val heading:@Composable ()->Unit={if(!onboarding)PageHeading("앱 권한 설정하기","휴대폰에서 누를 곳을 표시할 수 있게 화면 안내를 켜요.")}
        if(needsPip)ScreenSetupPreview(direct,modifier,heading=heading,pipPermission=true)
        else PermissionLessonPreview(PermissionLesson.accessibility(startWithSettings=true),modifier,heading=heading,captionBeforeScene=true,autoPlay=!onboarding)
        return
    }
    Column(modifier,verticalArrangement=Arrangement.spacedBy(Foundation.SectionGapDp.dp)){
        if(granted)SetupSuccess(Modifier.weight(1f,fill=false).fillMaxWidth())
        else if(connecting)Text("화면 안내에 연결하고 있어요.",style=MaterialTheme.typography.bodyLarge)
    }
}
