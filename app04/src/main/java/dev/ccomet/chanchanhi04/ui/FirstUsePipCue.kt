package dev.ccomet.chanchanhi04.ui

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import dev.ccomet.chanchanhi04.R
import dev.ccomet.chanchanhi04.setup.FirstUsePipStep
import dev.ccomet.chanchanhi04.setup.PipPracticeProgress

/** One action to take in Settings, followed by a hint for opening Android's PiP controls. */
@Composable
internal fun FirstUsePipCue(step: FirstUsePipStep, pinned: Boolean, practice: PipPracticeProgress? = null) {
    val context = LocalContext.current
    val hasNext = practice == null && step.move(1) != null
    val label = when (practice) {
        PipPracticeProgress.RESIZE -> "빠르게 두 번 누르기"
        PipPracticeProgress.COMPLETE -> "연습을 마쳤어요"
        null -> step.label(context)
        else -> "이 창을 끌어 옮기기"
    }
    val instruction = when (practice) {
        PipPracticeProgress.RESIZE -> "두 번 더 누르면 작아져요"
        PipPracticeProgress.COMPLETE -> "접근성 설정을 열어주세요"
        null -> step.instruction
        else -> "가린 버튼이 보이도록 옮겨요"
    }
    val footer = when {
        hasNext -> "완료 후 이 창을 눌러 → 선택"
        practice != null -> "찬찬히 작은 창 연습"
        else -> "허용하면 안내가 닫혀요"
    }
    val pulse = remember(step) { Animatable(0f) }
    LaunchedEffect(pinned, step) {
        if (pinned && hasNext && ValueAnimator.areAnimatorsEnabled()) {
            repeat(2) {
                pulse.animateTo(.60f, tween(410))
                pulse.animateTo(0f, tween(520))
            }
        }
    }

    val panel = Color(0xFF14382B)
    val paper = Color(Foundation.Paper)
    Box(
        Modifier.fillMaxSize().background(panel)
            .clearAndSetSemantics { contentDescription = "찬찬히. $label. $instruction. $footer." },
        contentAlignment = Alignment.Center
    ) {
        Column(Modifier.fillMaxWidth().heightIn(max = 132.dp)) {
            Row(
                Modifier.fillMaxWidth().weight(1f).padding(horizontal = 9.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if(practice!=null)
                    AppGlyph(if(practice==PipPracticeProgress.COMPLETE) Glyph.CHECK else Glyph.PIP, Modifier.size(28.dp), Color(0xFF9FE0BA))
                else StepIllustration(step, Modifier.size(30.dp))
                Column(Modifier.weight(1f)) {
                    CueText(label, Color.White, FontWeight.Bold, 24, maxLines = 2)
                    CueText(instruction, Color(0xFFD6EBDC), FontWeight.Medium, 12)
                }
            }
            Row(
                Modifier.fillMaxWidth()
                    .background(paper)
                    .padding(horizontal = 5.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if(hasNext) {
                    CueText("완료 후 이 창 누르고", panel, FontWeight.Bold, 12)
                    AppGlyph(Glyph.NEXT, Modifier.offset(x = (pulse.value * 5).dp).size(17.dp), panel)
                    CueText("누르세요", panel, FontWeight.Bold, 12)
                } else CueText(footer, panel, FontWeight.Bold, 13)
            }
        }
    }
}

@Composable
private fun StepIllustration(step: FirstUsePipStep, modifier: Modifier) {
    val context = LocalContext.current
    when (step) {
        FirstUsePipStep.INSTALLED_APPS ->
            Image(painterResource(R.drawable.ic_setup_installed_apps), null, modifier)
        FirstUsePipStep.FIND_SERVICE -> {
            val icon = remember(context) {
                context.packageManager.getApplicationIcon(context.applicationInfo).toBitmap(96, 96).asImageBitmap()
            }
            Image(icon, null, modifier)
        }
        FirstUsePipStep.TURN_ON -> Box(
            modifier.background(Color(0xFF5AC38B), CircleShape),
            contentAlignment = Alignment.Center
        ) { AppGlyph(Glyph.CHECK, Modifier.size(18.dp), Color(0xFF14382B)) }
    }
}

@Composable
private fun CueText(text: String, color: Color, weight: FontWeight, size: Int, maxLines: Int = 1) {
    BasicText(text, style = TextStyle(
        color = color, fontWeight = weight, lineHeight = 1.07.em
    ), maxLines = maxLines, autoSize = TextAutoSize.StepBased(8.sp, size.sp, 1.sp))
}
