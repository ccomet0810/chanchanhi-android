package dev.ccomet.chanchanhi04.ui

import android.animation.ValueAnimator
import android.content.res.Configuration
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.airbnb.lottie.*
import dev.ccomet.chanchanhi04.agent.ContactPoint
import dev.ccomet.chanchanhi04.agent.GestureCue
import dev.ccomet.chanchanhi04.agent.GestureRetargeter
import dev.ccomet.chanchanhi04.voice.VoiceState
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.*
import androidx.compose.ui.graphics.Color
import java.util.Date
import java.text.SimpleDateFormat
import java.util.Locale

private object IntroPresentation{
    const val ScreenWidth=SimulationPhoneStyle.ScreenWidth
    const val Aspect=SimulationPhoneStyle.Aspect
    val MaxPhoneWidth=SimulationPhoneStyle.MaxWidth
    const val PhoneBackdrop=0xFFDBE3E6.toInt()
    val Description="하고 싶은 일을 말하면\n누를 곳을 알려드려요."
    const val AccessibleSummary="찬찬히 사용 시연. 옆 버튼을 길게 눌러 부르고, 말한 내용을 확인한 뒤 전송해요. 설정과 디스플레이에서 글자 크기 조절 위치를 안내하고 오른쪽으로 밀어 글자를 키워요. 실제 휴대폰 설정은 변경하지 않아요."
}

/** A single player owns the clock. Pausing freezes captions, artwork and the phone together. */
@Composable fun IntroductionPreview(showTitle:Boolean=true,modifier:Modifier=Modifier,onClose:(()->Unit)?=null){
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val context=LocalContext.current
    val accessibility=remember(context){context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)}
    var exploring by remember{mutableStateOf(accessibility.isTouchExplorationEnabled)}
    DisposableEffect(accessibility){
        val listener=android.view.accessibility.AccessibilityManager.TouchExplorationStateChangeListener{exploring=it}
        accessibility.addTouchExplorationStateChangeListener(listener)
        onDispose{accessibility.removeTouchExplorationStateChangeListener(listener)}
    }
    val reducedMotion=!ValueAnimator.areAnimatorsEnabled()||exploring
    var elapsed by rememberSaveable{mutableLongStateOf(0)}
    var playing by rememberSaveable{mutableStateOf(!reducedMotion)}
    LaunchedEffect(reducedMotion){if(reducedMotion)playing=false}
    LaunchedEffect(lifecycle,playing){
        if(!playing||!lifecycle.isAtLeast(Lifecycle.State.RESUMED))return@LaunchedEffect
        var previous=withFrameMillis{it}
        while(elapsed<IntroTimeline.durationMs){
            val now=withFrameMillis{it}
            elapsed=(elapsed+(now-previous).coerceAtLeast(0)).coerceAtMost(IntroTimeline.durationMs)
            previous=now
        }
        playing=false
    }
    val frame=IntroTimeline.at(elapsed)
    val complete=elapsed>=IntroTimeline.durationMs
    SimulationPlayerLayout(modifier,heading={
        if(showTitle)PageHeading("찬찬히 소개",IntroPresentation.Description,
            action=onClose?.let{close->{InformationTextLink("소개로 돌아가기",close)}})
        else Text(IntroPresentation.Description,style=MaterialTheme.typography.bodyLarge)
    },scene={IntroSimulation(frame,it,motionEnabled=!reducedMotion)},caption=frame.caption,controls={
        SimulationTransport(playing,complete,frame.step!=IntroStep.INVOKE,frame.step!=IntroStep.COMPLETE,
            onPrevious={elapsed=IntroTimeline.previous(elapsed)},onNext={elapsed=IntroTimeline.next(elapsed)},
            onToggle={if(complete)elapsed=0;playing=if(complete)true else !playing})
    })
}

/** Introduces the practical result immediately and starts the longer explanation on request. */
@Composable fun IntroductionOnboarding(modifier:Modifier=Modifier){
    var showVideo by rememberSaveable{mutableStateOf(false)}
    BackHandler(showVideo){showVideo=false}
    if(showVideo){
        IntroductionPreview(modifier=modifier,onClose={showVideo=false})
    }else{
        SimulationPlayerLayout(
            modifier,
            heading={
                PageHeading("누를 곳을 알려드려요","“글자를 키워줘”라고 말하거나 써보세요."){
                    InformationTextLink("예시 영상 보기"){showVideo=true}
                }
            },
            scene={IntroSimulation(IntroFrame(IntroStep.DISPLAY,.4f),it.clearAndSetSemantics{
                contentDescription="글자 크기 설정에서 다음에 누를 곳을 초록색 테두리로 표시한 예시"
            },motionEnabled=false)},
            caption=null,
            controls={},
        )
    }
}

/** The first tap works locally, before the user chooses whether to enable screen guidance. */
@Composable fun FirstUsePractice(modifier:Modifier=Modifier){
    var enlarged by rememberSaveable{mutableStateOf(false)}
    PagedBody(modifier.fillMaxWidth()){
        PageHeading("누를 곳을 알려드려요")
        Text(
            if(enlarged) "연습 메모의 글자가 커졌어요." else "‘글자 크게’를 눌러 보세요.",
            modifier=Modifier.semantics{liveRegion=LiveRegionMode.Polite},
            style=MaterialTheme.typography.bodyLarge
        )
        Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surface){
            Column(
                Modifier.fillMaxWidth().padding(Foundation.PanelPaddingDp.dp),
                verticalArrangement=Arrangement.spacedBy(Foundation.GapDp.dp)
            ){
                Text("연습 메모",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                Text("오늘은 산책하는 날",style=if(enlarged) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.bodyLarge)
                OutlinedButton(
                    onClick={enlarged=!enlarged},
                    modifier=Modifier.fillMaxWidth().heightIn(min=Foundation.TouchDp.dp),
                    shape=MaterialTheme.shapes.medium,
                    border=BorderStroke(
                        if(enlarged) Foundation.BorderDp.dp else Foundation.FocusStrokeDp.dp,
                        MaterialTheme.colorScheme.primary
                    )
                ){
                    Text(if(enlarged) "다시 연습하기" else "글자 크게",style=MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/** A locally rendered scene. It has no speech recognizer, network, permission or Settings action. */
@Composable fun IntroSimulation(frame:IntroFrame,modifier:Modifier=Modifier,motionEnabled:Boolean=true){
    BoxWithConstraints(modifier.clipToBounds().semantics{
        contentDescription=if(motionEnabled)"찬찬히 사용 시연. ${frame.step.caption}. 실제 휴대폰 설정은 변경하지 않아요."else IntroPresentation.AccessibleSummary
    },contentAlignment=Alignment.Center){
        val width=minOf(maxWidth-16.dp,maxHeight*IntroPresentation.Aspect,IntroPresentation.MaxPhoneWidth)
        var root by remember{mutableStateOf<LayoutCoordinates?>(null)}
        var size by remember{mutableStateOf(IntSize.Zero)}
        var focus by remember(frame.step){mutableStateOf<Rect?>(null)}
        var power by remember(frame.step){mutableStateOf<Rect?>(null)}
        fun measure(c:LayoutCoordinates):Rect?=root?.takeIf{it.isAttached}?.localBoundingBoxOf(c,false)?.let{Rect(round(it.left),round(it.top),round(it.right),round(it.bottom))}
        Box(Modifier.fillMaxSize().graphicsLayer{
            val camera=IntroCamera.at(frame,focus,size.width.toFloat(),size.height.toFloat(),motionEnabled)
            scaleX=camera.scale;scaleY=camera.scale;translationX=camera.x;translationY=camera.y;transformOrigin=TransformOrigin(0f,0f)
        }){
         Box(Modifier.fillMaxSize().onGloballyPositioned{root=it;size=it.size},contentAlignment=Alignment.Center){
          SimulationPhoneShell(width,powerActive=frame.step==IntroStep.INVOKE&&frame.progress in .2f.. .85f,onPowerPositioned={power=measure(it);if(frame.step==IntroStep.INVOKE)focus=power}){
            IntroScreen(frame,Modifier.fillMaxSize(),motionEnabled){focus=measure(it)}
          }
          if(frame.step==IntroStep.INVOKE&&frame.progress<.94f)power?.let{DemoHand(frame,it,null,size)}
         }
        }
    }
}

@Composable private fun IntroScreen(frame:IntroFrame,modifier:Modifier,motionEnabled:Boolean,onFocus:(LayoutCoordinates)->Unit){
    val context=LocalContext.current;val density=LocalDensity.current
    val configuration=LocalConfiguration.current
    BoxWithConstraints(modifier.background(if(frame.page==IntroPage.HOME)Color(IntroPresentation.PhoneBackdrop)else SamsungPreviewStyle.Background)){
        val scale=maxWidth.value/IntroPresentation.ScreenWidth
        val sceneContext=remember(context,configuration,scale){context.createConfigurationContext(Configuration(configuration).apply{fontScale=1f;densityDpi=(configuration.densityDpi*scale).roundToInt()})}
        CompositionLocalProvider(LocalContext provides sceneContext,LocalDensity provides Density(density.density*scale,1f)){
            var root by remember{mutableStateOf<LayoutCoordinates?>(null)}
            var size by remember{mutableStateOf(IntSize.Zero)}
            var target by remember(frame.step){mutableStateOf<Rect?>(null)}
            var focus by remember(frame.step){mutableStateOf<Rect?>(null)}
            var thumb by remember(frame.step){mutableStateOf<ContactPoint?>(null)}
            fun measured(c:LayoutCoordinates):Rect?=root?.takeIf{it.isAttached}?.localBoundingBoxOf(c,false)?.let{Rect(round(it.left),round(it.top),round(it.right),round(it.bottom))}
            fun targetModifier()=Modifier.onGloballyPositioned{target=measured(it);if(frame.step in setOf(IntroStep.REVIEW,IntroStep.FONT_SIZE))onFocus(it)}
            fun focusModifier()=Modifier.onGloballyPositioned{focus=measured(it);if(!frame.step.navigationStep)onFocus(it)}
            val time=currentStatusTime()
            val reveal=if(!motionEnabled&&frame.revealProgress>0f)1f else frame.revealProgress
            Column(Modifier.fillMaxSize()){
              Box{DemoStatusBar(time);AssistantScrim(reveal,Modifier.matchParentSize())}
              Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(0.dp))){
                Box(Modifier.fillMaxSize().onGloballyPositioned{root=it;size=it.size}){
                val stage=frame.overlayStep
                // A voice/agent overlay transition never replaces the underlying app page.
                Box(Modifier.fillMaxSize().graphicsLayer{compositingStrategy=CompositingStrategy.Offscreen}){
                key("app-page",frame.page){
                    when(frame.page){
                        IntroPage.SETTINGS,IntroPage.DISPLAY->SamsungSettingsScene(frame,::targetModifier)
                        IntroPage.FONT_SIZE->SamsungFontSizeScene(frame,targetModifier()){c->measured(c)?.let{b->thumb=ContactPoint(b.center.x,b.center.y)}}
                        IntroPage.HOME->DemoHome(time,if(stage==IntroStep.OPEN_SETTINGS)targetModifier()else Modifier,stage==IntroStep.OPEN_SETTINGS&&frame.showUserTouch)
                    }
                }
                }
                AssistantScrim(reveal,Modifier.matchParentSize(),withHeader=frame.voiceVisible)
                if(frame.voiceVisible){
                    VoiceInputLayout({},{},Modifier.fillMaxSize().padding(Foundation.SheetMarginDp.dp),reveal){
                        DemoListening(frame,Modifier.assistantReveal(reveal),if(stage==IntroStep.REVIEW)targetModifier()else Modifier,
                            if(stage==IntroStep.LISTENING)focusModifier()else Modifier)
                    }
                }else if(stage!=IntroStep.INVOKE){
                    val availableHeight=size.height
                    var sheetHeight by remember{mutableIntStateOf(0)}
                    AndroidView(factory={ctx->nativeDemoGuidance(ctx,frame)},modifier=Modifier.align(Alignment.BottomCenter)
                        .padding((Foundation.PagePaddingDp-Foundation.PanelShadowInsetDp).dp).fillMaxWidth()
                        .onGloballyPositioned{sheetHeight=it.size.height}
                        .graphicsLayer{translationY=-(availableHeight-sheetHeight).coerceAtLeast(0).toFloat()*frame.dockProgress}
                        .then(if(stage==IntroStep.THINKING)focusModifier()else Modifier),update={window->
                        if(window.tag!=stage){
                            window.tag=stage
                            window.replaceBody(nativeDemoGuidanceBody(window.context,frame),animate=motionEnabled)
                            window.thinkingSurface(stage==IntroStep.THINKING)
                        }
                    })
                }
                if(stage in setOf(IntroStep.REVIEW,IntroStep.FONT_SIZE)||stage.navigationStep){
                    target?.let{r->
                        if(stage!=IntroStep.REVIEW)Canvas(Modifier.matchParentSize()){drawGuideFocus(r)}
                        if(frame.showGestureGuide)DemoHand(frame,r,thumb,size)
                        if(frame.showUserTouch){
                            val point=if(stage==IntroStep.FONT_SIZE)thumb?:ContactPoint(r.center.x,r.center.y)else ContactPoint(r.center.x,r.center.y)
                            Canvas(Modifier.matchParentSize()){
                                val radius=Foundation.ContactIndicatorRadiusDp.dp.toPx()
                                drawCircle(Color(Foundation.GestureHandSurface),radius,Offset(point.x,point.y))
                                drawCircle(Color(Foundation.GestureContact),radius,Offset(point.x,point.y),style=Stroke(Foundation.FocusStrokeDp.dp.toPx()))
                            }
                        }
                    }
                }
                }
              }
              Box{DemoGalaxyNavigation();AssistantScrim(reveal,Modifier.matchParentSize())}
            }
            // Intercept illustrated controls while allowing the surrounding page to scroll.
            Box(Modifier.matchParentSize().pointerInput(Unit){detectTapGestures{}})
        }
    }
}

@Composable internal fun currentStatusTime():String{
    val context=LocalContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    fun read()=SimpleDateFormat(if(android.text.format.DateFormat.is24HourFormat(context))"HH:mm"else"h:mm",Locale.getDefault()).format(Date())
    var time by remember(context){mutableStateOf(read())}
    LaunchedEffect(context,lifecycle){
        if(!lifecycle.isAtLeast(Lifecycle.State.RESUMED))return@LaunchedEffect
        while(true){time=read();delay(60000-System.currentTimeMillis()%60000)}
    }
    return time
}

/** All dimensions belong to the same 400dp screen space as the simulated Android UI. */
@Composable internal fun DemoStatusBar(time:String){
    Box(Modifier.fillMaxWidth().height(40.dp).padding(horizontal=20.dp)){
        Text(time,Modifier.align(Alignment.CenterStart),fontSize=14.sp,fontWeight=androidx.compose.ui.text.font.FontWeight.Medium)
        Box(Modifier.align(Alignment.Center).size(12.dp).background(Color(Foundation.Ink),RoundedCornerShape(6.dp)))
    }
}

/** Samsung's decorative three-button system bar; it never changes the device's navigation settings. */
@Composable internal fun DemoGalaxyNavigation(){
    Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal=68.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
        for(glyph in listOf(Glyph.RECENTS,Glyph.HOME,Glyph.BACK)){
            AppGlyph(glyph,Modifier.size(Foundation.CompactIconDp.dp),Color(Foundation.Ink))
        }
    }
}

@Composable private fun DemoHome(time:String,settings:Modifier,pressed:Boolean=false){
    Column(Modifier.fillMaxSize().padding(24.dp),verticalArrangement=Arrangement.spacedBy(24.dp)){
        Text(time,style=MaterialTheme.typography.headlineLarge,modifier=Modifier.padding(top=16.dp))
        Row(horizontalArrangement=Arrangement.spacedBy(24.dp)){
            Column(settings,horizontalAlignment=Alignment.CenterHorizontally){Surface(shape=MaterialTheme.shapes.medium,color=Color(if(pressed)Foundation.Selected else Foundation.Surface)){Box(Modifier.size(Foundation.TouchDp.dp),contentAlignment=Alignment.Center){AppGlyph(Glyph.SETTINGS,Modifier.size(Foundation.EmphasisIconDp.dp))}};Text("설정",style=MaterialTheme.typography.bodySmall)}
            Column(horizontalAlignment=Alignment.CenterHorizontally){Surface(shape=MaterialTheme.shapes.medium,color=Color(Foundation.Surface)){Box(Modifier.size(Foundation.TouchDp.dp),contentAlignment=Alignment.Center){AppGlyph(Glyph.PHOTOS,Modifier.size(Foundation.EmphasisIconDp.dp))}};Text("갤러리",style=MaterialTheme.typography.bodySmall)}
        }
    }
}

@Composable private fun DemoListening(frame:IntroFrame,modifier:Modifier,send:Modifier,transcript:Modifier){
    val state=VoiceState(frame.voicePhase,frame.transcript,levels=frame.waveformLevels)
    VoiceInputPanel(state,state.text.isNotBlank(),{},{},modifier=modifier.fillMaxWidth(),smoothWaveform=false,waveformGain=frame.waveformGain,
        sendModifier=send){
        VoiceDraftEditor(TextFieldValue(state.text),{},modifier=transcript,readOnly=true)
    }
}

private fun nativeDemoGuidance(context:android.content.Context,frame:IntroFrame)=
    nativeGuidanceWindow(context,NativeSheetHeader(context,{},{}),nativeDemoGuidanceBody(context,frame)).apply{
        tag=frame.overlayStep
        thinkingSurface(frame.overlayStep==IntroStep.THINKING)
        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

private fun nativeDemoGuidanceBody(context:android.content.Context,frame:IntroFrame)=nativeGuidancePanel(context).apply{
    addView(when(frame.overlayStep){
        IntroStep.THINKING->nativeGuidanceStatus(context,UiCopy.Thinking)
        IntroStep.COMPLETE->nativeGuidancePraise(context)
        else->nativeGuidanceMessage(context,frame.instruction)
    })
    if(frame.overlayStep==IntroStep.FONT_SIZE)addView(NativeActionButton(context,"했어요",Glyph.CHECK,ActionStyle.PRIMARY){})
}

@Composable private fun BoxScope.DemoHand(frame:IntroFrame,target:Rect,thumb:ContactPoint?,size:IntSize){
    val context=LocalContext.current;val density=LocalDensity.current.density
    val slider=frame.step==IntroStep.FONT_SIZE
    val origin=if(slider)thumb?:ContactPoint(target.center.x,target.center.y)else ContactPoint(target.center.x,target.center.y)
    val bounds=com.example.aplassistmvp0.accessibility.NodeBounds(target.left.roundToInt(),target.top.roundToInt(),target.right.roundToInt(),target.bottom.roundToInt())
    fun normalized(x:Float,extent:Int)=((x/(extent-1).coerceAtLeast(1))*1000).roundToInt().coerceIn(0,1000)
    val end=ContactPoint((origin.x+(target.width-24*density)*.45f).coerceAtMost(target.right-1),origin.y)
    val path=if(slider)listOf(normalized(origin.x,size.width),normalized(origin.y,size.height),normalized(end.x,size.width),normalized(end.y,size.height))else null
    val cue=dev.ccomet.chanchanhi04.agent.GestureMapping.resolve(if(slider)dev.ccomet.chanchanhi04.agent.Action.ADJUST else if(frame.step==IntroStep.INVOKE)dev.ccomet.chanchanhi04.agent.Action.LONG_PRESS else dev.ccomet.chanchanhi04.agent.Action.TAP,bounds,size.width,size.height,path)
    val composition by produceState<LottieComposition?>(null,cue,size){
        value=if(cue==null||size.width<=0||size.height<=0)null else withContext(Dispatchers.Default){
            val source=context.assets.open("gestures/${cue.asset}.json").bufferedReader().use{it.readText()}
            LottieCompositionFactory.fromJsonStringSync(GestureRetargeter.build(source,cue,size.width,size.height,density),null).value
        }
    }
    AndroidView(factory={LottieAnimationView(it).apply{importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO;repeatCount=0}},modifier=Modifier.matchParentSize(),
        onRelease={it.cancelAnimation();it.setImageDrawable(null)},update={v->
            composition?.let{if(v.composition!==it)v.setComposition(it)
                v.progress=((frame.progress*frame.step.durationMs*Foundation.GestureSpeed)%it.duration/it.duration).coerceIn(0f,1f)
            }
            v.pivotX=origin.x;v.pivotY=origin.y;v.rotation=if(frame.step==IntroStep.INVOKE)-90f else 0f
        })
}
