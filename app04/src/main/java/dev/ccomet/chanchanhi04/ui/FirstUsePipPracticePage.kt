package dev.ccomet.chanchanhi04.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.ccomet.chanchanhi04.setup.PipPracticeProgress

@Composable
internal fun FirstUsePipPracticePage(progress: PipPracticeProgress, onBack: () -> Unit, onContinue: () -> Unit) {
    BackHandler(onBack = onBack)
    var foundTarget by rememberSaveable { mutableStateOf(false) }
    val heading = when (progress) {
        PipPracticeProgress.PREPARING -> "작은 창을 열고 있어요"
        PipPracticeProgress.MOVE -> "작은 창을 끌어 옮겨보세요"
        PipPracticeProgress.RESIZE -> "작은 창을 두 번 눌러보세요"
        PipPracticeProgress.COMPLETE -> "작은 창을 옮기고 크기도 바꿨어요"
        PipPracticeProgress.UNAVAILABLE -> "접근성 설정으로 이동할 수 있어요"
    }
    val instruction = when (progress) {
        PipPracticeProgress.MOVE -> "창이 버튼을 가리면, 손가락을 댄 채 빈 곳으로 옮기세요."
        PipPracticeProgress.RESIZE -> "빠르게 두 번 누르면 커져요. 다시 두 번 누르면 작아져요."
        PipPracticeProgress.COMPLETE -> "설정에서 버튼이 가려져도 같은 방법으로 옮기면 돼요."
        PipPracticeProgress.PREPARING, PipPracticeProgress.UNAVAILABLE -> null
    }
    AppPage("작은 창 연습", onBack = onBack) {
        Box(Modifier.fillMaxSize()) {
            PagedBody(Modifier.fillMaxSize().padding(bottom = 86.dp)) {
                Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PageHeading(heading, instruction)
                }
                LargeAction("접근성 설정 열기", Glyph.SETTINGS, onContinue)
            }
            if (progress in setOf(PipPracticeProgress.MOVE,PipPracticeProgress.RESIZE,PipPracticeProgress.COMPLETE)) {
                OutlinedButton(
                    onClick = { foundTarget = true },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 48.dp).widthIn(min = 142.dp)
                ) {
                    Text(if (foundTarget) "버튼이 보여요" else "연습 버튼", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}
