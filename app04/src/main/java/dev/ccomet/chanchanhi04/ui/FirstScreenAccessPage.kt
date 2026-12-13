package dev.ccomet.chanchanhi04.ui

import androidx.activity.compose.BackHandler
import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.ccomet.chanchanhi04.R
import dev.ccomet.chanchanhi04.platform.AppRuntime
import dev.ccomet.chanchanhi04.setup.ScreenSetupPresentation

@Composable
internal fun FirstScreenAccessPage(
    state: ScreenSetupPresentation, notice: String,
    onBack: () -> Unit, onDetails: () -> Unit, onHelp: () -> Unit,
    onNotificationSetup: (() -> Unit)? = null, onContinue: () -> Unit
) {
    val context = LocalContext.current
    val nextItem = if (Build.MANUFACTURER.equals("samsung", ignoreCase = true)) "설치된 앱" else stringResource(R.string.accessibility_name)
    val disclosure = "안내할 때 화면의 글자와 버튼 정보를 찬찬히 서버와 OpenAI에 보내요. $LOCAL_CAPTURE_NOTICE"
    var spoken by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!spoken && !context.getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled) {
            spoken = true
            AppRuntime.say("${disclosure.replace("OpenAI","오픈 에이아이")} 괜찮으면 아래 동의 버튼을 눌러 주세요.")
        }
    }
    BackHandler(onBack = onBack)
    val action = when {
        state.ready -> "동의하고 안내 시작하기"
        state.waiting -> state.action
        onNotificationSetup != null -> "동의하고 작은 창 연습하기"
        else -> "동의하고 설정 열기"
    }
    val compact = compactPageActions()
    AppPage("화면 안내 켜기", onBack = onBack, actions = {
        Column {
            JourneyActions(action, onContinue, enabled = !state.waiting)
            if (!compact && onNotificationSetup != null && !state.waiting) {
                InformationTextLink("동의하고 알림으로 안내받기", onNotificationSetup)
            }
        }
    }) {
        PagedBody(Modifier.fillMaxSize()) {
            if (compact) Text(disclosure, style = MaterialTheme.typography.bodyLarge)
            if (state.ready) PageHeading("화면 안내가 켜졌어요")
            else if (!state.waiting) {
                Text("다음 화면에서 찾아주세요", style = MaterialTheme.typography.titleMedium)
                Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppGlyph(Glyph.SHIELD)
                    Text(nextItem, style = MaterialTheme.typography.headlineLarge)
                }
            }
            ScreenSetupStatus(state)
            if (notice.isNotBlank()) Text(notice, style = MaterialTheme.typography.bodyMedium)
            if (!compact) Text(disclosure, style = MaterialTheme.typography.bodyLarge)
            if (onNotificationSetup != null && !state.waiting) {
                Text("설정을 열기 전에 작은 창을 옮기고 키워볼 수 있어요.",
                    style = MaterialTheme.typography.bodyMedium)
            }
            if (state.message.isNotBlank() && !state.waiting) InformationTextLink("설정이 안 돼요", onHelp)
            if (compact && onNotificationSetup != null && !state.waiting) {
                InformationTextLink("동의하고 알림으로 안내받기", onNotificationSetup)
            }
            AccessInformationLink(onDetails)
        }
    }
}
