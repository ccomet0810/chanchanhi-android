package dev.ccomet.chanchanhi04.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import dev.ccomet.chanchanhi04.setup.*

/** One onboarding shell owns every permission step and the single combined completion. */
@Composable fun PermissionsOnboardingPage(
    journey:PermissionJourney,screenGranted:Boolean,screenConnected:Boolean,
    microphone:MicrophonePermissionStatus,screenUi:ScreenSetupPresentation,
    onSettings:()->Unit,onScreenSetup:()->Unit,onRequestMicrophone:()->Unit,onMicrophoneSettings:()->Unit,
    onComplete:()->Unit,onPrevious:()->Unit,microphoneRequestEnabled:Boolean=true,notice:String="",
    screenOnly:Boolean=false,onHelp:(()->Unit)?=null,onDirectScreenSetup:(()->Unit)?=null
){
    val configuration=LocalConfiguration.current
    val compact=compactPageActions()||configuration.screenHeightDp<Foundation.CompactContentHeightDp+120
    val headerBack=onPrevious.takeIf{compact}
    val footerBack=onPrevious.takeUnless{compact}
    if(screenOnly){
        BackHandler(onBack=onPrevious)
        AppPage("찬찬히",onBack=headerBack,onSettings=onSettings,actions={
            Column{
                if(!journey.complete&&onHelp!=null)InformationTextLink("설정이 안 돼요",onHelp)
                JourneyActions(if(journey.complete)"안내 시작하기" else if(screenUi.waiting)screenUi.action else "접근성 설정 열기",
                    if(journey.complete)onComplete else onScreenSetup,enabled=!screenUi.waiting,onPrevious=footerBack)
            }
        }){
            PagedBody(Modifier.fillMaxSize()){
                if(journey.complete)PageHeading("화면 안내가 켜졌어요")
                else{
                    PageHeading("화면 안내 켜기","휴대폰에서 누를 곳을 표시하려면 한 번만 켜주세요.")
                    ScreenSetupStatus(screenUi)
                    if(notice.isNotBlank())Text(notice,style=MaterialTheme.typography.bodyMedium)
                    if(!screenUi.waiting)ScreenAccessInstructions()
                }
            }
        }
        return
    }
    val pending=journey.stage==PermissionStage.MICROPHONE&&microphone==MicrophonePermissionStatus.PENDING
    val screenStep=journey.stage in setOf(PermissionStage.PIP,PermissionStage.ACCESSIBILITY)
    BackHandler(!pending,onPrevious)
    val button=when(journey.stage){
        PermissionStage.PIP->"작은 창 허용하기"
        PermissionStage.ACCESSIBILITY->screenUi.action
        PermissionStage.MICROPHONE->when(microphone){
            MicrophonePermissionStatus.PENDING->"허용 여부 확인 중"
            MicrophonePermissionStatus.SETTINGS->"앱 권한 확인하기"
            MicrophonePermissionStatus.RETRY->"마이크 다시 허용하기"
            else->"마이크 허용하기"
        }
        PermissionStage.COMPLETE->"다음"
    }
    val action=when(journey.stage){
        PermissionStage.PIP,PermissionStage.ACCESSIBILITY->onScreenSetup
        PermissionStage.MICROPHONE->if(microphone==MicrophonePermissionStatus.SETTINGS)onMicrophoneSettings else onRequestMicrophone
        PermissionStage.COMPLETE->onComplete
    }
    val enabled=when(journey.stage){
        PermissionStage.PIP->true
        PermissionStage.ACCESSIBILITY->!screenUi.waiting
        PermissionStage.MICROPHONE->!pending&&microphoneRequestEnabled
        PermissionStage.COMPLETE->true
    }
    val hints:@Composable ()->Unit={
        if(journey.stage==PermissionStage.PIP)Text("허용을 켜고 뒤로 가세요.",Modifier.fillMaxWidth().padding(bottom=Foundation.GapDp.dp),
            style=MaterialTheme.typography.bodyMedium)
        if(journey.stage==PermissionStage.ACCESSIBILITY)ScreenSetupStatus(screenUi)
        if(journey.stage==PermissionStage.MICROPHONE)MicrophonePreparationHint(microphone)
        if(notice.isNotBlank())Text(notice,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.error)
    }
    AppPage("찬찬히",onBack=headerBack.takeUnless{pending},onSettings=onSettings,actions={Column{
        if(!compact)hints()
        JourneyActions(button,action,enabled,onPrevious=footerBack,previousEnabled=!pending)
    }}){
        if(compact){
            PagedBody(Modifier.fillMaxSize()){
                JourneyProgress("권한 설정",journey.current,3,journey.completed)
                if(journey.complete)PageHeading("설정을 모두 마쳤어요")
                else{
                    PageHeading(if(screenStep)"화면 안내 준비" else "마이크 준비")
                    if(journey.stage==PermissionStage.ACCESSIBILITY&&!screenUi.waiting)ScreenAccessInstructions()
                    hints()
                    if(screenStep&&!screenUi.waiting&&onDirectScreenSetup!=null)InformationTextLink("작은 창 없이 설정하기",onDirectScreenSetup)
                    if(screenStep&&onHelp!=null)InformationTextLink("설정이 안 돼요",onHelp)
                }
            }
            return@AppPage
        }
        JourneyProgress("권한 설정",journey.current,3,journey.completed)
        if(!journey.complete){PageHeading("앱 권한 설정하기",when(journey.stage){
            PermissionStage.PIP->"다른 화면에도 안내를 띄워요. 설정 이름은 ‘사진 속 사진(PIP)’이에요."
            PermissionStage.ACCESSIBILITY->"누를 곳을 표시하려면 화면 안내를 켜요."
            PermissionStage.MICROPHONE->"하고 싶은 일을 말로 요청할 때 사용해요."
            PermissionStage.COMPLETE->null
        })
        Spacer(Modifier.height(Foundation.SectionGapDp.dp))}
        if(screenStep&&!screenUi.waiting&&onDirectScreenSetup!=null)InformationTextLink("작은 창 없이 설정하기",onDirectScreenSetup)
        if(screenStep&&onHelp!=null)InformationTextLink("설정이 안 돼요",onHelp)
        when(journey.stage){
            PermissionStage.PIP,PermissionStage.ACCESSIBILITY->ScreenPreparationContent(
                false,connecting=journey.stage==PermissionStage.ACCESSIBILITY&&screenGranted&&!screenConnected,
                modifier=Modifier.weight(1f),onboarding=true)
            PermissionStage.MICROPHONE->MicrophonePreparationContent(microphone,Modifier.weight(1f))
            PermissionStage.COMPLETE->SetupSuccess(Modifier.weight(1f).fillMaxWidth(),title="설정을 모두 마쳤어요")
        }
    }
}
