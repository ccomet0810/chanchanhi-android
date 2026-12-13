package dev.ccomet.chanchanhi04.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntSize
import dev.ccomet.chanchanhi04.R
import kotlinx.coroutines.launch

internal val taskLabels=listOf("화면 안내 켜기","디지털 어시스턴트 설정","갤러리 자동 회전")

@Composable internal fun ExperimentTheme(compact:Boolean,content:@Composable ()->Unit){
    if(compact)CompactSettingsTheme(content) else content()
}

/** Leave the action in the scroll area in landscape, with the IME, or at very large font scales. */
@Composable internal fun ExperimentPage(
    compact:Boolean, label:String, step:Int=0, onBack:(()->Unit)?=null,
    action:@Composable ()->Unit, pageToConsent:Boolean=false, content:@Composable ColumnScope.()->Unit
){
    val scheme=MaterialTheme.colorScheme
    val entry=remember{Animatable(0f)}
    val scroll=rememberScrollState()
    val scope=rememberCoroutineScope()
    LaunchedEffect(Unit){entry.animateTo(1f,tween(210))}
    BoxWithConstraints(Modifier.fillMaxSize().background(scheme.surface)
        .windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.ime)),contentAlignment=Alignment.TopCenter){
        val pin=maxHeight>400.dp && maxHeight.value/LocalDensity.current.fontScale>350
        val highScale=LocalDensity.current.fontScale>=1.5f
        val bodyBottom=12.dp
        val bodyBottomPx=with(LocalDensity.current){bodyBottom.roundToPx()}
        val gutter=when{maxWidth<340.dp->14.dp; compact->24.dp; else->20.dp}
        Column(Modifier.widthIn(max=Foundation.MaxWidthDp.dp).fillMaxSize().padding(horizontal=gutter)){
            ExperimentHeader(compact,label,onBack)
            if(step>0)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                repeat(3){index->
                    val tint by animateColorAsState(if(index<step)scheme.primary else scheme.outlineVariant,label="진행")
                    Spacer(Modifier.weight(1f).height(if(compact)5.dp else 7.dp).background(tint,CircleShape))
                }
            }
            val footer:@Composable ()->Unit={
                Box(Modifier.fillMaxWidth().padding(top=12.dp,bottom=16.dp)){
                    // The scroll range includes the empty gap after the consent row.
                    if(pin && pageToConsent && scroll.viewportSize>0 && scroll.maxValue-scroll.value>bodyBottomPx)
                        ExperimentAction("아래 내용 보기",compact,{
                            if(!scroll.isScrollInProgress)scope.launch { scroll.animateScrollBy(scroll.viewportSize * .84f) }
                        },secondary=true)
                    else action()
                }
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
                .graphicsLayer{alpha=entry.value; translationY=(1-entry.value)*10.dp.toPx()}
                .padding(top=if(highScale)14.dp else if(compact)28.dp else 22.dp,bottom=bodyBottom),
                verticalArrangement=Arrangement.spacedBy(if(highScale)14.dp else if(compact)22.dp else 20.dp)){
                content()
                if(!pin)footer()
            }
            if(pin)footer()
        }
    }
}

@Composable internal fun ExperimentHeader(compact:Boolean,label:String,onBack:(()->Unit)?){
    val scheme=MaterialTheme.colorScheme
    val type=MaterialTheme.typography
    Row(Modifier.fillMaxWidth().heightIn(min=if(compact)60.dp else 68.dp),verticalAlignment=Alignment.CenterVertically){
        if (label == stringResource(R.string.app_name)) {
            Box(Modifier.weight(1f)) { BrandTitle(compact) }
        } else Text(label,Modifier.weight(1f),style=type.titleSmall,color=scheme.primary)
        if(onBack!=null){
            TextButton(onBack,Modifier.heightIn(min=48.dp),contentPadding=PaddingValues(horizontal=8.dp)){
                Text("이전",style=type.bodySmall,color=scheme.onSurfaceVariant)
            }
        }
    }
}

@Composable internal fun ExperimentHeading(title:String,compact:Boolean,body:String?=null){
    Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
        Text(title,Modifier.semantics{heading()},style=MaterialTheme.typography.headlineSmall.copy(
            fontSize=if(compact)26.sp else 31.sp,lineHeight=if(compact)35.sp else 42.sp,
            fontWeight=FontWeight.Bold),color=MaterialTheme.colorScheme.onSurface)
        if(!body.isNullOrBlank())Text(body,style=MaterialTheme.typography.bodyLarge,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable internal fun ExperimentAction(label:String,compact:Boolean,onClick:()->Unit,enabled:Boolean=true,
    glyph:Glyph=Glyph.NEXT,secondary:Boolean=false){
    SettingsPageAction(label,glyph,onClick,compact,enabled,secondary)
}

@Composable internal fun ExperimentInvite(compact:Boolean,onClick:()->Unit){
    ExperimentTheme(compact){
        val scheme=MaterialTheme.colorScheme
        Surface(onClick=onClick,shape=MaterialTheme.shapes.large,color=scheme.surface,
            border=BorderStroke(1.dp,scheme.outlineVariant)){
            Row(Modifier.fillMaxWidth().padding(18.dp),horizontalArrangement=Arrangement.spacedBy(14.dp),
                verticalAlignment=Alignment.CenterVertically){
                Box(Modifier.size(44.dp).background(scheme.primaryContainer,CircleShape),contentAlignment=Alignment.Center){
                    AppGlyph(Glyph.SCIENCE)
                }
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Text("세 가지 과제 참여하기",style=MaterialTheme.typography.titleSmall)
                    Text("참여 방법과 수집 정보 보기",style=MaterialTheme.typography.bodySmall,color=scheme.onSurfaceVariant)
                }
                AppGlyph(Glyph.CHEVRON,Modifier.size(18.dp),scheme.onSurfaceVariant)
            }
        }
    }
}

/** A short, non-interactive sample of the same focus ring and hand used during live guidance. */
@Composable internal fun AssistantGuideSample(compact:Boolean,appLabel:String){
    val scheme=MaterialTheme.colorScheme
    var size by remember{mutableStateOf(IntSize.Zero)}
    val scale=LocalDensity.current
    val progress=remember{Animatable(0f)}
    val motion=android.animation.ValueAnimator.areAnimatorsEnabled()
    LaunchedEffect(motion){
        if(motion)progress.animateTo(.55f,tween(1250,delayMillis=160))
    }
    Surface(Modifier.fillMaxWidth().clearAndSetSemantics{contentDescription="안내 예시. 손 모양과 테두리가 누를 항목을 알려줘요."},
        shape=MaterialTheme.shapes.large,color=scheme.background){
        Column(Modifier.padding(horizontal=18.dp).padding(top=18.dp)){
            Text("설정에서 이렇게 표시돼요",style=MaterialTheme.typography.labelSmall,color=scheme.onSurfaceVariant)
            Box(Modifier.fillMaxWidth().padding(top=10.dp).onSizeChanged{size=it}){
                Surface(Modifier.padding(horizontal=4.dp,vertical=8.dp).padding(bottom=58.dp),
                    color=scheme.surface,shape=MaterialTheme.shapes.medium){
                    Row(Modifier.fillMaxWidth().heightIn(min=if(compact)62.dp else 72.dp).padding(horizontal=18.dp,vertical=12.dp),
                        horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically){
                        AppGlyph(Glyph.ASSISTANT)
                        Text(appLabel,Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                        RadioButton(false,null)
                    }
                }
                if(size.width>0&&size.height>0){
                    val bounds=with(scale){Rect(4.dp.toPx(),8.dp.toPx(),size.width-4.dp.toPx(),size.height-66.dp.toPx())}
                    Canvas(Modifier.matchParentSize()){drawGuideFocus(bounds)}
                    Box(Modifier.matchParentSize()){
                        SetupTapHand(bounds,size,0f,fixedProgress=if(motion)progress.value else .55f)
                    }
                }
            }
        }
    }
}
