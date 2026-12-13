package dev.ccomet.chanchanhi04.ui

import android.animation.ValueAnimator
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Appearance is independent of transcript, levels and recognition state. */
object AssistantMotion{
    const val EnterMs=420
    const val QuietMs=380
    const val AttackMs=260
    const val DockMs=650
    const val ScrimAlpha=.16f
    const val RevealDistanceDp=24
    fun reveal(ms:Long)=FastOutSlowInEasing.transform((ms.toFloat()/EnterMs).coerceIn(0f,1f))
    fun quietGain(ms:Long)=1f-FastOutSlowInEasing.transform((ms.toFloat()/QuietMs).coerceIn(0f,1f))
    fun attackGain(ms:Long)=FastOutSlowInEasing.transform((ms.toFloat()/AttackMs).coerceIn(0f,1f))
    fun dock(ms:Long)=FastOutSlowInEasing.transform((ms.toFloat()/DockMs).coerceIn(0f,1f))
}

/** Runs once for a new sheet, never again when a word or RMS sample arrives. */
@Composable fun rememberAssistantReveal():Float{
    val context=LocalContext.current
    val reduced=!ValueAnimator.areAnimatorsEnabled()||context.getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled
    var revealed by rememberSaveable{mutableStateOf(false)}
    val elapsed=remember{Animatable(if(revealed||reduced)1f else 0f)}
    LaunchedEffect(Unit){
        if(reduced)elapsed.snapTo(1f)else elapsed.animateTo(1f,tween(AssistantMotion.EnterMs,easing=LinearEasing))
        revealed=true
    }
    return AssistantMotion.reveal((elapsed.value*AssistantMotion.EnterMs).toLong())
}

/** Translation changes drawing only, so speech updates cannot start a new measurement animation. */
fun Modifier.assistantReveal(progress:Float)=graphicsLayer{
    val p=progress.coerceIn(0f,1f)
    translationY=AssistantMotion.RevealDistanceDp.dp.toPx()*(1f-p)
    alpha=p
}

@Composable fun AssistantScrim(progress:Float,modifier:Modifier,withHeader:Boolean=false){
    val reveal=progress.coerceIn(0f,1f)
    Box(modifier.drawWithCache{
        val shade=if(withHeader)Brush.verticalGradient(
            0f to Color(0x94142036),.14f to Color(0x71142036),.40f to Color(0x351D2D46),1f to Color(0x21151C33)
        )else Brush.linearGradient(
            0f to Color(Foundation.GuideScrimTop),.58f to Color(Foundation.GuideScrimMiddle),
            1f to Color(Foundation.GuideScrimBottom),end=Offset(size.width*.32f,size.height))
        val glow=if(withHeader)null else Brush.radialGradient(listOf(Color(Foundation.GuideScrimGlow),Color(Foundation.GuideScrimGlowEdge)),
            center=Offset(size.width*.88f,size.height*.15f),radius=(size.width*.93f).coerceAtLeast(1f))
        onDrawBehind{
            drawRect(shade,alpha=if(withHeader)reveal else AssistantMotion.ScrimAlpha*reveal)
            glow?.let{drawRect(it,alpha=AssistantMotion.ScrimAlpha*reveal*2/3)}
        }
    })
}
