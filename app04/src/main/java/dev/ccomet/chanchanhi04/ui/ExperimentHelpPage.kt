package dev.ccomet.chanchanhi04.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.ccomet.chanchanhi04.ScreenSetupHelp
import dev.ccomet.chanchanhi04.setup.PermissionLesson

/** Each visit is opt-in, even if PiP permission was granted on a previous visit. */
@Composable internal fun ExperimentHelpPage(compact:Boolean,back:()->Unit,open:(Long,Boolean)->Unit){
    val context=LocalContext.current
    val lesson=remember{PermissionLesson.accessibilityOnly(android.os.Build.MANUFACTURER)}
    val position=rememberSaveable{mutableLongStateOf(0L)}
    var choosing by rememberSaveable{mutableStateOf(false)}
    var awaitingPermission by rememberSaveable{mutableStateOf(false)}
    var permissionMissing by rememberSaveable{mutableStateOf(false)}
    val proceed:(Boolean)->Unit={pip->
        choosing=false
        awaitingPermission=false
        open(position.longValue,pip)
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){
        // Settings returns RESULT_CANCELED on some devices even after the switch was turned on.
        if(awaitingPermission){
            awaitingPermission=false
            if(ScreenSetupHelp.allowed(context))proceed(true)
            else permissionMissing=true
        }
    }
    Surface(color=MaterialTheme.colorScheme.surface){
        AppPage("",showHeader=false,compactHeader=true,actions={
            ExperimentAction("설정으로 이동하기",compact,{
                if(ScreenSetupHelp.supported(context)){
                    permissionMissing=false
                    choosing=true
                }else proceed(false)
            },glyph=Glyph.SETTINGS)
        }){
            ExperimentHeader(compact,"화면 안내 켜는 법",back)
            PermissionLessonPreview(lesson,Modifier.weight(1f).fillMaxWidth(),captionBeforeScene=true,
                loop=true,onPlayback={position.longValue=it},suspended=choosing,experiment=true)
        }
    }
    if(choosing&&!awaitingPermission)Dialog(onDismissRequest={choosing=false}){
        val allowed=ScreenSetupHelp.allowed(context)
        val intent=if(allowed)null else ScreenSetupHelp.permissionIntent(context)
        Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surface){
            Column(Modifier.verticalScroll(rememberScrollState()).padding(if(compact)20.dp else 18.dp),
                verticalArrangement=Arrangement.spacedBy(14.dp)){
                Text(if(permissionMissing||!allowed&&intent==null)"작은 창이 꺼져 있어요" else "작은 창으로 계속 볼까요?",
                    Modifier.semantics{heading()},style=MaterialTheme.typography.titleLarge)
                val body=when{
                    permissionMissing||!allowed&&intent==null->"작은 창 없이도 설정을 열 수 있어요. 필요하면 찬찬히로 돌아와 다시 보세요."
                    allowed->"아래 버튼이 보이도록 작은 창을 위로 옮기면 그림이 이어져요."
                    else->"설정 화면 위에 그림을 띄우려면 다음 화면에서 찬찬히의 작은 창을 허용하고 돌아오세요."
                }
                Text(body,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                if(allowed||intent!=null)ExperimentAction(if(allowed)"작은 창으로 보기" else "작은 창 허용하러 가기",
                    compact,{
                        if(allowed)proceed(true)
                        else if(intent!=null){
                            awaitingPermission=true
                            try{permission.launch(intent)}
                            catch(_:ActivityNotFoundException){awaitingPermission=false;permissionMissing=true}
                            catch(_:SecurityException){awaitingPermission=false;permissionMissing=true}
                        }
                    },glyph=Glyph.PIP,secondary=permissionMissing)
                ExperimentAction("설정만 열기",compact,{proceed(false)},glyph=Glyph.SETTINGS,
                    secondary=!permissionMissing&&(allowed||intent!=null))
            }
        }
    }
}

/** A single playback control. Each progress segment also seeks without changing pause state. */
@Composable internal fun ExperimentLessonControls(playing:Boolean,lesson:PermissionLesson,index:Int,progress:Float,
    toggle:()->Unit,seek:(Int)->Unit){
    val palette=MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center){
        Row(Modifier.widthIn(max=336.dp).fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            IconButton(toggle,Modifier.size(48.dp).semantics{contentDescription=if(playing)"일시정지" else "재생"}){
                Box(Modifier.size(38.dp).background(palette.primaryContainer,CircleShape),contentAlignment=Alignment.Center){
                    AppGlyph(if(playing)Glyph.PAUSE else Glyph.PLAY,color=palette.onPrimaryContainer)
                }
            }
            Spacer(Modifier.width(8.dp))
            lesson.steps.forEachIndexed{part,step->
                val active=part==index
                val fraction=when{part<index->1f;active->progress;else->0f}
                Box(Modifier.weight(1f).height(48.dp).clickable(role=Role.Button){seek(part)}
                    .semantics{contentDescription="${part+1}단계. ${step.caption}";selected=active}
                    .padding(horizontal=3.dp),contentAlignment=Alignment.CenterStart){
                    Box(Modifier.fillMaxWidth().height(if(active)6.dp else 4.dp)
                        .background(if(active)palette.primary.copy(alpha=.25f)else palette.outlineVariant,CircleShape)){
                        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(palette.primary,CircleShape))
                    }
                }
            }
        }
    }
}
