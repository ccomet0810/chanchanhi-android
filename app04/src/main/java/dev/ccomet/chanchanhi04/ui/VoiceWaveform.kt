package dev.ccomet.chanchanhi04.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp

/** Stationary bars respond to recent sound level without replaying a moving history. */
@Composable fun VoiceWaveform(levels:List<Float>,smoothing:Boolean=true,gain:Float=1f){
    val mean=if(levels.isEmpty())0f else levels.takeLast(5).average().toFloat()
    val target=((mean-.14f)/.86f).coerceIn(0f,1f)*gain.coerceIn(0f,1f)
    val level=if(smoothing)animateFloatAsState(target,tween(180),label="voice-level").value else target
    Canvas(Modifier.size(width=22.dp,height=20.dp)){
        val stroke=2.5.dp.toPx()
        for(index in 0..2){
            val x=size.width*(index+1)/4
            val height=(if(index==1)6.dp else 4.dp).toPx()+level*(if(index==1)10.dp else 7.dp).toPx()
            drawLine(Color(Foundation.Green),Offset(x,(size.height-height)/2),Offset(x,(size.height+height)/2),stroke,StrokeCap.Round)
        }
    }
}
