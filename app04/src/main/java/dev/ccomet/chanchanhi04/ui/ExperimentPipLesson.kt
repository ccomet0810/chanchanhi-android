package dev.ccomet.chanchanhi04.ui

import android.animation.ValueAnimator
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.ccomet.chanchanhi04.setup.PermissionLesson
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable internal fun LessonPlacementPage(compact:Boolean,withoutWindow:()->Unit){
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
        .safeDrawingPadding().verticalScroll(rememberScrollState()).padding(22.dp),
        verticalArrangement=Arrangement.spacedBy(18.dp)){
        ExperimentHeading("작은 창을 위로 끌어 주세요",compact,"위로 옮기면 설정이 열려요.")
        ExperimentAction("설정만 열기",compact,withoutWindow,glyph=Glyph.SETTINGS,secondary=true)
    }
}

/** A motion cue inside the actual draggable window. No simulated button or extra confirmation. */
@Composable internal fun MoveLessonCue(){
    val context=LocalContext.current
    val palette=MaterialTheme.colorScheme
    var progress by remember{mutableFloatStateOf(0f)}
    LaunchedEffect(Unit){
        if(!ValueAnimator.areAnimatorsEnabled() ||
            context.getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled)return@LaunchedEffect
        val start=withFrameMillis{it}
        while(isActive){
            val fraction=withFrameMillis{(it-start)%1600L}/1600f
            progress=(1f-kotlin.math.cos(fraction*2f*Math.PI.toFloat()))/2f
            delay(30)
        }
    }
    Column(Modifier.fillMaxSize().background(palette.primary),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.Center){
        AppGlyph(Glyph.NEXT, Modifier.size(44.dp).graphicsLayer{translationY= -18.dp.toPx()*progress}.rotate(-90f),
            color=palette.onPrimary)
        Text("위로 이동",color=palette.onPrimary,fontSize=16.sp,lineHeight=22.sp,fontWeight=FontWeight.Bold)
    }
}

/** Continue the preview's full animated phone at its last frame, without player controls. */
@Composable
internal fun ExperimentPipLesson(pinned:Boolean,initialPosition:Long,onPosition:(Long)->Unit){
    val lesson=remember{PermissionLesson.accessibilityOnly(android.os.Build.MANUFACTURER)}
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val context=LocalContext.current
    val motion=remember{
        ValueAnimator.areAnimatorsEnabled() &&
            !context.getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled
    }
    var elapsed by remember(initialPosition){mutableLongStateOf(lesson.positionAt(initialPosition,true))}
    // The small window stays STARTED while Settings, not this activity, has input focus.
    LaunchedEffect(lifecycle,pinned,initialPosition){
        if(!pinned||!lifecycle.isAtLeast(Lifecycle.State.STARTED))return@LaunchedEffect
        var before=withFrameMillis{it}
        while(isActive){
            delay(if(motion)24L else 200L)
            val now=withFrameMillis{it}
            elapsed=lesson.positionAt(elapsed+(now-before),true)
            before=now
            onPosition(elapsed)
        }
    }
    val index=lesson.indexAt(elapsed)
    val step=lesson.steps[index]
    ScreenSetupPhoneScene(checkNotNull(step.screen),lesson.progressAt(elapsed),Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
        motion=motion,experimentStep=step,smallWindow=true)
}
