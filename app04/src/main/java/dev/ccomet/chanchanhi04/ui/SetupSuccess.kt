package dev.ccomet.chanchanhi04.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import dev.ccomet.chanchanhi04.setup.SetupRequirement

@Composable internal fun PermissionSettingsCompletion(requirement:SetupRequirement){
    val title=when(requirement){
        SetupRequirement.SCREEN->"화면 안내가 켜졌어요"
        SetupRequirement.MICROPHONE->"마이크가 켜졌어요"
        SetupRequirement.ASSISTANT->"버튼으로 부르기가 설정됐어요"
    }
    Surface(shape=MaterialTheme.shapes.medium,color=MaterialTheme.colorScheme.primaryContainer){
        Row(Modifier.fillMaxWidth().heightIn(min=56.dp).padding(horizontal=16.dp,vertical=12.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            AppGlyph(Glyph.CHECK,Modifier.size(CompactLayout.Icon),MaterialTheme.colorScheme.primary)
            Text(title,style=MaterialTheme.typography.titleSmall)
        }
    }
}

/** One completion treatment shared by permissions and survey completion. */
@Composable fun SetupSuccess(modifier:Modifier=Modifier,title:String="화면 안내가 켜졌어요",message:String="잘하셨어요!"){
    BoxWithConstraints(modifier,contentAlignment=Alignment.Center){
        val content=if(constraints.hasBoundedHeight)Modifier.fillMaxSize()else Modifier.fillMaxWidth().heightIn(min=Foundation.SuccessMinHeightDp.dp)
        Column(content,verticalArrangement=Arrangement.spacedBy(Foundation.SectionGapDp.dp,Alignment.CenterVertically),horizontalAlignment=Alignment.CenterHorizontally){
            AppGlyph(Glyph.CHECK,Modifier.size(Foundation.HeroIconDp.dp))
            Text(title,style=MaterialTheme.typography.headlineSmall,textAlign=TextAlign.Center)
            Text(message,style=MaterialTheme.typography.bodyLarge,textAlign=TextAlign.Center)
        }
    }
}
