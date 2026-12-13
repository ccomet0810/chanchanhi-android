package dev.ccomet.chanchanhi04.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class EntryStep { NAME, CONSENT, DETAILS }

@Composable
fun ParticipantNamePage(compact:Boolean=false,existingName:String?=null,onBack:(()->Unit)?=null,join:suspend (String)->Unit){
    var step by rememberSaveable(existingName){mutableStateOf(if(existingName==null)EntryStep.NAME else EntryStep.CONSENT)}
    var name by rememberSaveable(existingName){mutableStateOf(existingName.orEmpty())}
    var consent by rememberSaveable(existingName){mutableStateOf(false)}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    val focus=LocalFocusManager.current
    val scope=rememberCoroutineScope()
    val valid=name.isNotBlank()&&name.none{it.isISOControl()||Character.getType(it)==Character.FORMAT.toInt()}
    val next:()->Unit={
        if(valid){
            focus.clearFocus()
            step=EntryStep.CONSENT
        }
    }
    val back:(()->Unit)?=when{
        busy->null
        step==EntryStep.DETAILS->({step=EntryStep.CONSENT})
        step==EntryStep.CONSENT&&existingName==null->({
            consent=false
            error=""
            step=EntryStep.NAME
        })
        else->onBack
    }
    // The first step is a local draft. Only an explicit, separate consent submits the name.
    val register:()->Unit={
        if(!busy&&consent&&valid&&step==EntryStep.CONSENT){
            busy=true
            error=""
            scope.launch{
                try{join(name.trim())}
                catch(cancelled:CancellationException){throw cancelled}
                catch(_:Exception){error="저장하지 못했어요. 인터넷을 확인하고 다시 눌러 주세요."}
                finally{busy=false}
            }
        }
    }

    BackHandler(enabled=busy||back!=null){back?.invoke()}
    ExperimentTheme(compact){
        when(step){
            EntryStep.NAME->ExperimentPage(compact,"참가자 정보",onBack=back,action={
                ExperimentAction("다음",compact,next,enabled=valid)
            }){
                ExperimentHeading("이름을 알려 주세요",compact)
                OutlinedTextField(name,{name=it.take(40).dropLastWhile{char->char.isHighSurrogate()}},
                    Modifier.fillMaxWidth(),singleLine=true,shape=MaterialTheme.shapes.medium,
                    label={Text("참가자 이름")},textStyle=MaterialTheme.typography.bodyLarge,
                    isError=name.isNotBlank()&&!valid,keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next),
                    keyboardActions=KeyboardActions(onNext={next()}))
                if(name.isNotBlank()&&!valid) Text("이름에 보이지 않는 문자가 있어요. 다시 입력해 주세요.",
                    style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.error)
            }
            EntryStep.CONSENT->ExperimentPage(compact,"참여 안내",onBack=back,pageToConsent=!consent,action={
                Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                    if(error.isNotEmpty())Text(error,Modifier.semantics{liveRegion=LiveRegionMode.Polite},
                        style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.error)
                    ExperimentAction(if(busy)"저장하는 중" else "참여 시작하기",compact,register,valid&&consent&&!busy)
                }
            }){
                ExperimentHeading("${name.trim()}님,",compact,"시작하기 전에 아래 내용을 읽어 주세요.")
                TaskOverview(compact)
                ConsentChoice(compact,consent,busy,{consent=it},{step=EntryStep.DETAILS})
            }
            EntryStep.DETAILS->ExperimentPage(compact,"개인정보 수집 안내",onBack=back,action={
                ExperimentAction("확인했어요",compact,{step=EntryStep.CONSENT})
            }){
                ExperimentHeading("어떤 정보를 쓰나요?",compact,
                    "휴대폰 설정에서 어디가 어려운지 알아보고 찬찬히의 안내를 개선해요.")
                PrivacySection("기록하는 내용",
                    "이름, 기기와 앱 정보, 화면 모드, 과제별 시간과 결과, 도움말을 연 시점과 횟수, 처음 선택한 방법, 찬찬히 호출·안내 시점, 난이도와 의견을 연구 서버(ccomet.dev)에 저장해요.")
                PrivacySection("찬찬히로 안내받을 때",
                    "과제가 끝난 뒤에도 이름과 요청, 화면 글자와 버튼 위치, AI 응답, 안내 과정과 오류를 기록해요. 개인정보를 가린 뒤 ccomet.dev와 OpenAI로 보내지만 일부 내용은 남을 수 있어요.")
                PrivacySection("자동 화면 캡처",
                    "접근성 기능으로 글자를 읽지 못하면 현재 앱 화면을 자동으로 캡처해 휴대폰에서 누를 곳을 찾아요. 캡처한 화면과 여기서 읽은 글자는 저장하거나 보내지 않아요.")
                PrivacySection("참여 중단과 삭제",
                    "동의하지 않으면 실험에 참여하지 않아요. 언제든 그만둘 수 있어요. 이전 기록은 분석과 검증을 마칠 때까지 보관한 뒤 삭제해요. 참여를 중단해도 이미 저장한 기록은 남아요.")
                PrivacySection("열람·삭제 및 동의 철회 문의","ccomet0810@gmail.com")
            }
        }
    }
}

@Composable private fun TaskOverview(compact:Boolean){
    val palette=MaterialTheme.colorScheme
    val type=MaterialTheme.typography
    Surface(color=palette.background,shape=MaterialTheme.shapes.large){
        Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(if(compact)12.dp else 16.dp)){
            taskLabels.forEachIndexed{index,label->
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    val badge=if(compact)28.dp else 36.dp
                    Box(Modifier.sizeIn(minWidth=badge,minHeight=badge).background(palette.primaryContainer,CircleShape),
                        contentAlignment=Alignment.Center){
                        Text((index+1).toString(),style=type.labelMedium,color=palette.primary)
                    }
                    Text(label,Modifier.weight(1f),style=type.titleSmall)
                }
            }
            Text("세 과제를 하나씩 해 보고, 매번 얼마나 어려웠는지 골라 주세요.",
                style=type.bodyMedium,color=palette.onSurfaceVariant)
        }
    }
}

@Composable private fun ConsentChoice(compact:Boolean,consent:Boolean,busy:Boolean,change:(Boolean)->Unit,details:()->Unit){
    val type=MaterialTheme.typography
    Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
        Text("안내를 개선하려고 이름, 기기 정보, 과제 시간과 도움 사용, 응답을 저장해요. 안내 중에는 요청, 화면 글자와 버튼 정보, AI 응답도 연구 서버로 보내요.",
            style=type.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        Text(LOCAL_CAPTURE_NOTICE,style=type.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(details,enabled=!busy,contentPadding=PaddingValues(0.dp)){
            Text("수집 항목과 보관 기간 보기",style=type.titleSmall)
        }
        Row(Modifier.fillMaxWidth().heightIn(min=if(compact)52.dp else 64.dp)
            .toggleable(consent,enabled=!busy,role=Role.Checkbox,onValueChange=change),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            Checkbox(consent,onCheckedChange=null,enabled=!busy)
            Text("개인정보 수집과 연구 참여에 동의해요",Modifier.weight(1f),style=type.titleSmall)
        }
    }
}

@Composable private fun PrivacySection(title:String,description:String){
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
        Text(title,style=MaterialTheme.typography.titleSmall)
        Text(description,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
