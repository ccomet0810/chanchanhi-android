package dev.ccomet.chanchanhi04.ui

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

internal const val LOCAL_CAPTURE_NOTICE =
    "글자를 읽지 못하면 화면을 자동으로 캡처해 휴대폰 안에서만 누를 곳을 찾아요. 이때 캡처한 화면은 저장하거나 보내지 않아요."

/** The detailed information remains in the scrollable body's link, outside fixed navigation. */
@Composable fun SetupAccessActions(next:String,onNext:()->Unit,onPrevious:(()->Unit)?=null)=JourneyActions(next,onNext,onPrevious=onPrevious)

/** The details link belongs to the final item of scrollable content, above fixed navigation. */
@Composable fun AccessInformationLink(onDetails:()->Unit){
    TextButton(onDetails,modifier=Modifier.fillMaxWidth().heightIn(min=Foundation.TouchDp.dp)){Text("화면 정보 처리 안내 보기")}
}

/** Read-only page, available offline and before accessibility or disclosure consent. */
@Composable fun AccessDetailsScreen(compact:Boolean=false,onBack:()->Unit){
    val context=LocalContext.current
    val policy=remember{context.assets.open("privacy-policy.txt").bufferedReader().use{it.readText()}}
    SettingsPage("화면 정보 처리 안내",onBack,compact=compact){
        val gap=if(compact)CompactLayout.SectionGap else 20.dp
        LazyColumn(verticalArrangement=Arrangement.spacedBy(gap),contentPadding=PaddingValues(bottom=gap)){
            item{Text("안내 중에는 접근성 기능으로 다른 앱의 화면 글자와 버튼 위치, 현재 앱과 필요한 앱 목록을 읽어요. $LOCAL_CAPTURE_NOTICE")}
            item{Text("접근성 기능으로 읽은 글자와 버튼 정보는 감지한 개인정보를 가린 뒤 ccomet.dev와 OpenAI에 보내요. 일부 개인정보가 남을 수 있어요. 연구 참여에 동의한 기록은 연구 서버에도 보관해요.")}
            item{Text("찬찬히가 대신 누르거나 입력하지 않으며 사용자가 직접 조작해요. 언제든 안내를 종료하거나 Android 설정에서 화면 안내를 끌 수 있어요.")}
            item{Text("개인정보처리방침",style=MaterialTheme.typography.titleLarge)}
            item{Text(policy)}
        }
    }
}
