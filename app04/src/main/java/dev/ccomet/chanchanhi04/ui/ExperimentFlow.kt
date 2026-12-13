package dev.ccomet.chanchanhi04.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import java.util.Locale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.ccomet.chanchanhi04.research.ExperimentState
import dev.ccomet.chanchanhi04.research.TaskExperiment

internal const val GALLERY_GOAL="갤러리에서 사진을 볼 때만 화면이 자동 회전하도록 설정하고 싶어요."
private val difficulties=listOf("매우 쉬웠어요","쉬웠어요","보통이었어요","어려웠어요","매우 어려웠어요")


@Composable internal fun ExperimentFlow(
    experiment:TaskExperiment,run:ExperimentState,compact:Boolean,screenReady:Boolean,assistantReady:Boolean,
    screenNotice:String="",onScreen:(Long,Boolean)->Unit,onDetails:()->Unit,onLaunch:(Int)->Boolean,
    onStop:()->Unit,onDone:()->Unit,onConsent:()->Unit={},delivery:String?=null
){
    val task=run.currentTask
    val ready=run.phase=="ready"
    val active=run.phase=="active"
    val enabled=(task==1&&screenReady)||(task==2&&assistantReady)
    var help by rememberSaveable(run.runId,task){mutableStateOf(false)}
    var launchFailed by rememberSaveable(run.runId,task){mutableStateOf(false)}
    // A second tap on the task choice must never record a completed experiment.
    // Returning from outside the activity enables self-report. It is not proof of success.
    var leftForGallery by rememberSaveable(run.runId,task){mutableStateOf(task==3 && active)}
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle,task,run.runId){
        val observer=LifecycleEventObserver { _, event ->
            if(task==3 && event==Lifecycle.Event.ON_STOP && experiment.state.value?.phase=="active")
                leftForGallery=true
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val context=LocalContext.current
    val appLabel=remember(context){context.packageManager.getApplicationLabel(context.applicationInfo).toString()}
    LaunchedEffect(task,run.phase,enabled){
        if(active&&enabled)experiment.finish("completed")
        if(run.phase=="rating")onStop()
    }
    // Debounce using the committed state. Only a request for guidance may leave this page.
    val begin:(String?)->Boolean={choice->
        val current=experiment.state.value
        if(current?.runId!=run.runId || current.currentTask!=task || current.phase!=run.phase)false
        else if(active)true
        else if(!ready || !experiment.begin(choice))false
        else {
            // Both first-task entry points follow the same participant disclosure.
            if(task==1)onConsent()
            true
        }
    }
    val showHelp:()->Unit={
        if(begin(null)&&experiment.helpOpened())help=true
    }
    val launchGuide:()->Unit={
        if(begin(if(task==3)"guided" else null)){
            launchFailed=!onLaunch(task)
            // Only requesting guidance opens Home. Choosing solo keeps the timer on this screen.
            if(task==3 && !launchFailed)leftForGallery=true
        }
    }
    // Back closes subpages only. A task or an unsubmitted rating stays exactly where it is.
    BackHandler{
        if(run.phase=="complete")onDone()
        else if(help)help=false
    }
    ExperimentTheme(compact){
        key(run.runId,task,run.phase){
            when{
                run.phase=="complete"->ExperimentPage(compact,"참여 완료",step=3,
                    action={ExperimentAction("마치기",compact,onDone,glyph=Glyph.CHECK)}){
                    Box(Modifier.size(if(compact)60.dp else 76.dp).background(MaterialTheme.colorScheme.primaryContainer,CircleShape),
                        contentAlignment=Alignment.Center){AppGlyph(Glyph.CHECK,Modifier.size(36.dp))}
                    ExperimentHeading("응답을 저장했어요",compact,"참여해 주셔서 고맙습니다.")
                    if(delivery!=null)Text(delivery,Modifier.semantics{liveRegion=LiveRegionMode.Polite},style=MaterialTheme.typography.titleSmall,
                        color=MaterialTheme.colorScheme.primary)
                    Text("변경한 설정은 그대로 유지돼요. 원하면 휴대폰 설정에서 되돌릴 수 있어요.",style=MaterialTheme.typography.bodyMedium)
                }
                run.phase=="rating"->DifficultyPage(run,compact){rating,text->experiment.rate(rating,text)}
                active&&task==1&&help->ExperimentHelpPage(compact,{help=false}){elapsed,pip->
                    help=false
                    onScreen(elapsed,pip)
                }
                ready||active->{
                    val already=ready&&enabled
                    val missingScreen=task>1&&!screenReady&&!already
                    val galleryHelp:@Composable ()->Unit={
                        if(missingScreen)ExperimentAction("화면 안내 다시 켜기",compact,{onScreen(0L,false)},glyph=Glyph.SETTINGS,secondary=true)
                        else ExperimentAction(if(run.current.guideShownAtMs!=null)"다시 안내받기" else "찬찬히 안내받기",
                            compact,launchGuide,secondary=true)
                    }
                    ExperimentPage(compact,"과제 $task / 3",task,action={
                        when{
                            already->ExperimentAction(if(task==1)"화면 안내 사용하기" else "다음으로",compact,{
                                if(task==1)onConsent()
                                experiment.finish("already_enabled")
                            })
                            task==1&&ready->ExperimentAction("혼자 시작하기",compact,{begin(null)},glyph=Glyph.PLAY)
                            task==1->Unit
                            task==2&&missingScreen->ExperimentAction("화면 안내 다시 켜기",compact,{onScreen(0L,false)},glyph=Glyph.SETTINGS)
                            task==2->ExperimentAction(if(active)"다시 안내받기" else "안내 시작하기",compact,launchGuide)
                            ready->Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
                                ExperimentAction("일단 혼자 해 볼게요",compact,{begin("solo")},secondary=true)
                                galleryHelp()
                            }
                            leftForGallery->Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
                                galleryHelp()
                                ExperimentAction("완료했어요",compact,{experiment.finish("self_reported")},glyph=Glyph.CHECK)
                            }
                        }
                    }){
                        val title=when(task){
                            1->"찬찬히 화면 안내 켜기"
                            2->"찬찬히를 디지털 어시스턴트로 설정하기"
                            else->"갤러리에서 사진을 볼 때만 자동 회전 켜기"
                        }
                        val body=when{
                            already->"이미 설정되어 있어요. 시간은 재지 않아요. 다음 화면의 평가는 선택이에요."
                            task==1&&ready->"휴대폰 설정에서 직접 찾아보세요. 먼저 하는 법을 봐도 돼요. 어느 쪽이든 누르면 시간이 기록돼요."
                            task==1->"홈 화면으로 나가 ‘설정’을 열어 주세요. 찬찬히 화면 안내를 켠 뒤 여기로 돌아오세요."
                            task==2&&missingScreen->"화면 안내 연결이 끊겼어요. 접근성에서 다시 켠 뒤 돌아오세요."
                            task==2->"휴대폰 설정이 열리면 ‘$appLabel’ 항목을 선택하세요. 변경 안내가 뜨면 읽고 직접 결정해 주세요."
                            ready->"안내를 받으면 홈 화면에서 시작해요. 혼자 하다가도 안내를 받을 수 있어요."
                            !leftForGallery->"홈 화면으로 나가 직접 해 보세요. 끝나면 찬찬히로 돌아오세요."
                            run.current.guidedAtMs!=null && run.current.guideShownAtMs==null->"안내가 안 보였다면 다시 눌러 주세요. 홈 화면에서 시작해요."
                            else->"루틴을 저장했다면 ‘완료했어요’를 눌러 주세요."
                        }
                        ExperimentHeading(title,compact,body)
                        if(active && task==3 && !leftForGallery)galleryHelp()
                        if(active&&(task==1||task==3))ExperimentTimer(experiment,compact)
                        if(task==1){
                            if(!already)ExperimentAction("하는 법 보기",compact,showHelp,glyph=Glyph.PLAY,secondary=true)
                            if(ready)Column{
                                Text("안내할 때 다른 앱의 화면 글자와 버튼 정보를 AI에 보내요. $LOCAL_CAPTURE_NOTICE",style=MaterialTheme.typography.bodyMedium)
                                TextButton(onDetails,contentPadding=PaddingValues(0.dp)){
                                    Text("화면 정보 처리 안내",style=MaterialTheme.typography.titleSmall)
                                }
                            }
                        }
                        if(!already&&task==2&&!missingScreen){
                            if(!launchFailed)AssistantGuideSample(compact,appLabel)
                            if(!launchFailed)Text("설정을 마치면 찬찬히로 돌아오세요.",style=MaterialTheme.typography.titleSmall)
                        }
                        if(task==3 && ready)Text("선택하면 시간을 재요.",
                            style=MaterialTheme.typography.bodyMedium)
                        if(screenNotice.isNotBlank()&&(task==1||missingScreen))Text(screenNotice,style=MaterialTheme.typography.bodyMedium)
                        if(launchFailed)Text("안내를 시작하지 못했어요. 화면 안내가 켜져 있는지 확인한 뒤 다시 눌러 주세요.",
                            color=MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable private fun ExperimentTimer(experiment:TaskExperiment,compact:Boolean){
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var seconds by remember(experiment){mutableLongStateOf(experiment.elapsedMs()/1000)}
    LaunchedEffect(experiment,lifecycle){
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){
            while(true){
                val elapsed=experiment.elapsedMs()
                seconds=elapsed/1000
                delay(1000-elapsed%1000)
            }
        }
    }
    val color=MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.large,color=color.background){
        Column(Modifier.padding(vertical=24.dp,horizontal=12.dp),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("시간 측정 중",style=MaterialTheme.typography.titleSmall,color=color.primary)
            Text(String.format(Locale.ROOT,"%02d:%02d",seconds/60,seconds%60),
                Modifier.clearAndSetSemantics{contentDescription="${seconds/60}분 ${seconds%60}초"},
                style=MaterialTheme.typography.headlineLarge.copy(fontFeatureSettings="tnum",
                    fontSize=if(compact)36.sp else 40.sp,lineHeight=50.sp),maxLines=1)
        }
    }
}

@Composable private fun DifficultyPage(run:ExperimentState,compact:Boolean,save:(Int?,String)->Unit){
    val task=run.currentTask
    val required=run.current.outcome in setOf("completed","self_reported")
    var rating by rememberSaveable{mutableStateOf<Int?>(null)}
    var comment by rememberSaveable{mutableStateOf("")}
    val type=MaterialTheme.typography
    ExperimentPage(compact,"과제 $task / 3",task,action={
        ExperimentAction(if(task==3)"응답 저장하기" else "다음 과제로",compact,{save(rating,comment)},
            enabled=!required||rating!=null,glyph=if(task==3)Glyph.CHECK else Glyph.NEXT)
    }){
        ExperimentHeading("얼마나 어려웠나요?",compact,taskLabels[task-1])
        if(!required)Text("직접 해 보지 않았다면 답하지 않고 넘어가도 돼요.",style=type.bodyMedium)
        DifficultyScale(compact,rating){value->rating=if(!required&&value==rating)null else value}
        OutlinedTextField(comment,{comment=it.take(500).dropLastWhile{c->c.isHighSurrogate()}},Modifier.fillMaxWidth(),
            label={Text("한마디 남기기 (선택)")},placeholder={Text("어떤 점이 기억에 남나요?")},
            supportingText={Text(if(comment.length<400)"개인정보는 적지 마세요." else "${comment.length} / 500자",
                style=type.bodySmall)},
            textStyle=type.bodyLarge,minLines=2,maxLines=5,
            keyboardOptions=KeyboardOptions(imeAction=ImeAction.Done),shape=MaterialTheme.shapes.medium)
    }
}

@Composable private fun DifficultyScale(compact:Boolean,rating:Int?,choose:(Int)->Unit){
    val palette=MaterialTheme.colorScheme
    val type=MaterialTheme.typography
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()){
        val gap=when{maxWidth>=300.dp->8.dp;maxWidth>=260.dp->4.dp;else->2.dp}
        val split=maxWidth<248.dp
        val digitSize=if(compact)20.sp else 26.sp
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
            difficulties.indices.chunked(if(split)3 else 5).forEach{items->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(gap)){
                    items.forEach{index->
                        val selected=rating==index+1
                        val bg by animateColorAsState(if(selected)palette.primary else palette.background,label="난이도")
                        Box(Modifier.weight(1f).heightIn(min=if(compact)56.dp else 68.dp)
                            .clip(MaterialTheme.shapes.medium).background(bg)
                            .selectable(selected,role=Role.RadioButton){choose(index+1)}
                            .semantics{contentDescription=difficulties[index]},contentAlignment=Alignment.Center){
                            Text((index+1).toString(),style=type.titleLarge.copy(fontSize=digitSize,lineHeight=if(compact)28.sp else 34.sp),
                                color=if(selected)palette.onPrimary else palette.onSurface)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Text("매우 쉬움",Modifier.weight(1f),style=type.bodySmall)
                Text("매우 어려움",Modifier.weight(1f),style=type.bodySmall,textAlign=TextAlign.End)
            }
            Text(rating?.let{difficulties[it-1]}?:"번호를 하나 골라 주세요",
                Modifier.semantics{liveRegion=LiveRegionMode.Polite},style=type.titleSmall,
                color=if(rating!=null)palette.primary else palette.onSurfaceVariant)
        }
    }
}
