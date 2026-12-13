package dev.ccomet.chanchanhi04.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ccomet.chanchanhi04.setup.SetupRequirement
import dev.ccomet.chanchanhi04.setup.SetupSnapshot

internal object CompactLayout{
    val Gutter=Foundation.PagePaddingDp.dp
    val Gap=Foundation.HeadingGapDp.dp
    val Touch=Foundation.HeaderTouchDp.dp
    val Icon=Foundation.CompactIconDp.dp
    val Chevron=16.dp
    val IconBackground=36.dp
    val SectionGap=16.dp
}

internal enum class CompactIconStyle { PLAIN, SURFACE, PRIMARY }

@Composable private fun compactBody()=MaterialTheme.typography.bodySmall.copy(fontSize=16.sp,lineHeight=22.sp)

@Composable internal fun CompactSettingsTheme(content:@Composable ()->Unit){
    val type=MaterialTheme.typography
    MaterialTheme(typography=type.copy(
        headlineSmall=type.headlineSmall.copy(fontSize=22.sp,lineHeight=30.sp),
        titleLarge=type.titleLarge.copy(fontSize=20.sp,lineHeight=28.sp),
        titleMedium=type.titleMedium.copy(fontSize=18.sp,lineHeight=24.sp),
        titleSmall=type.titleSmall.copy(fontSize=16.sp,lineHeight=22.sp),
        bodyLarge=type.bodyLarge.copy(fontSize=16.sp,lineHeight=24.sp),
        bodyMedium=type.bodyMedium.copy(fontSize=16.sp,lineHeight=24.sp),
        bodySmall=type.bodySmall.copy(fontSize=14.sp,lineHeight=20.sp),
        labelLarge=type.labelLarge.copy(fontSize=14.sp,lineHeight=20.sp,fontWeight=FontWeight.SemiBold),
        labelMedium=type.labelMedium.copy(fontSize=14.sp,lineHeight=20.sp,fontWeight=FontWeight.SemiBold),
        labelSmall=type.labelSmall.copy(fontSize=14.sp,lineHeight=20.sp)
    ),content=content)
}

@Composable internal fun SettingsPageAction(label:String,glyph:Glyph,onClick:()->Unit,compact:Boolean,
    enabled:Boolean=true,secondary:Boolean=false){
    if(!compact){
        LargeAction(label,glyph,onClick,enabled=enabled,secondary=secondary)
        return
    }
    val modifier=Modifier.fillMaxWidth().heightIn(min=54.dp)
    val content:@Composable RowScope.()->Unit={Text(label,style=MaterialTheme.typography.titleSmall)}
    if(secondary)OutlinedButton(onClick,modifier,enabled=enabled,shape=MaterialTheme.shapes.medium,content=content)
    else Button(onClick,modifier,enabled=enabled,shape=MaterialTheme.shapes.medium,content=content)
}

@Composable internal fun CompactIconAction(label:String,glyph:Glyph,action:()->Unit,
    style:CompactIconStyle=CompactIconStyle.PLAIN,enabled:Boolean=true,overlay:Boolean=false){
    val palette=MaterialTheme.colorScheme
    val background=when(style){
        CompactIconStyle.PLAIN->Color.Transparent
        CompactIconStyle.SURFACE->Color(Foundation.VoiceSurface)
        CompactIconStyle.PRIMARY->if(overlay)Color(if(enabled)Foundation.OverlayPrimary else Foundation.OverlayDisabled)
            else if(enabled)palette.primary else palette.surfaceVariant
    }
    val ink=when{
        !enabled->palette.onSurfaceVariant.copy(alpha=.5f)
        style==CompactIconStyle.PRIMARY->palette.onPrimary
        else->palette.onSurface
    }
    IconButton(action,Modifier.size(CompactLayout.Touch).semantics{contentDescription=label},enabled=enabled){
        Box(Modifier.size(CompactLayout.IconBackground).background(background,CircleShape),contentAlignment=Alignment.Center){
            Icon(painterResource(glyph.resource),contentDescription=null,modifier=Modifier.size(CompactLayout.Icon),tint=ink)
        }
    }
}

@Composable internal fun CompactComposer(
    onSend:()->Unit,sendEnabled:Boolean,modifier:Modifier=Modifier,
    voiceLabel:String="말로 입력하기",voiceGlyph:Glyph=Glyph.MIC,onVoice:(()->Unit)?=null,
    focused:Boolean=false,overlay:Boolean=false,
    editor:@Composable (Modifier)->Unit
){
    Surface(modifier.fillMaxWidth(),shape=RoundedCornerShape(24.dp),
        color=if(overlay)Color(Foundation.VoiceSurface) else MaterialTheme.colorScheme.surface,
        border=BorderStroke(1.dp,if(focused)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)){
        Row(Modifier.fillMaxWidth().padding(4.dp),verticalAlignment=Alignment.Bottom){
            editor(Modifier.weight(1f))
            if(onVoice!=null)CompactIconAction(voiceLabel,voiceGlyph,onVoice)
            CompactIconAction("전송",Glyph.SEND,onSend,style=CompactIconStyle.PRIMARY,enabled=sendEnabled,overlay=overlay)
        }
    }
}

@Composable private fun CompactFieldBody(value:String,hint:String,inner:@Composable ()->Unit){
    Box(Modifier.fillMaxWidth().heightIn(min=CompactLayout.Touch).padding(start=12.dp,end=CompactLayout.Gap,top=12.dp,bottom=12.dp),
        contentAlignment=Alignment.CenterStart){
        if(value.isEmpty())Text(hint,style=compactBody(),color=MaterialTheme.colorScheme.onSurfaceVariant)
        inner()
    }
}

@Composable internal fun CompactVoiceEditor(value:TextFieldValue,onChange:(TextFieldValue)->Unit,
    modifier:Modifier,interactions:MutableInteractionSource,answering:Boolean,enabled:Boolean,onSend:()->Unit){
    BasicTextField(value,onChange,modifier,enabled=enabled,maxLines=4,
        textStyle=compactBody().copy(color=MaterialTheme.colorScheme.onSurface),
        cursorBrush=SolidColor(MaterialTheme.colorScheme.primary),
        interactionSource=interactions,keyboardOptions=KeyboardOptions(imeAction=ImeAction.Send),
        keyboardActions=KeyboardActions(onSend={if(value.text.isNotBlank())onSend()}),
        decorationBox={CompactFieldBody(value.text,if(answering)"답변 입력"else"하고 싶은 일 입력",it)})
}

@Composable internal fun CompactHomePage(goal:String,onGoal:(String)->Unit,continuingGoal:String?,recovering:Boolean,
    notice:String,connectionError:String?,onSettings:()->Unit,onSpeak:()->Unit,onSend:()->Unit,onResume:()->Unit,
    onNew:()->Unit,onEnd:()->Unit,onReconnect:()->Unit,onExperiment:(()->Unit)?=null){
    val interactions=remember{MutableInteractionSource()}
    val focused by interactions.collectIsFocusedAsState()
    AppPage("찬찬히",onSettings=onSettings,compactHeader=true,actions=if(continuingGoal==null){
        {
            CompactComposer(onSend,goal.isNotBlank(),onVoice=onSpeak,focused=focused){field->
                BasicTextField(goal,onGoal,field.semantics{contentDescription="하고 싶은 일"},maxLines=4,
                    textStyle=compactBody().copy(color=MaterialTheme.colorScheme.onSurface),
                    cursorBrush=SolidColor(MaterialTheme.colorScheme.primary),interactionSource=interactions,
                    keyboardOptions=KeyboardOptions(imeAction=ImeAction.Send),
                    keyboardActions=KeyboardActions(onSend={if(goal.isNotBlank())onSend()}),
                    decorationBox={CompactFieldBody(goal,"하고 싶은 일 입력",it)})
            }
        }
    }else null){
        LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(top=if(continuingGoal==null)32.dp else CompactLayout.SectionGap,bottom=CompactLayout.SectionGap),
            verticalArrangement=Arrangement.spacedBy(20.dp)){
            if(continuingGoal==null)item{
                Text("무엇을 도와드릴까요?",style=MaterialTheme.typography.headlineSmall.copy(fontSize=24.sp,lineHeight=32.sp))
            }else item{
                Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surface,
                    border=BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant)){
                    Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        Text(continuingGoal,style=MaterialTheme.typography.titleSmall)
                        TextButton(onResume){Text(if(recovering)"다시 시도하기"else"안내 이어가기")}
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            TextButton(onNew,Modifier.weight(1f)){Text("새 요청")}
                            TextButton(onEnd,Modifier.weight(1f)){Text(UiCopy.EndGuidance)}
                        }
                    }
                }
            }
            if(onExperiment!=null&&continuingGoal==null&&!focused&&goal.isBlank())item{ExperimentInvite(true,onExperiment)}
            if(notice.isNotBlank())item{CompactNotice(notice)}
            if(connectionError!=null)item{CompactNotice(connectionError);TextButton(onReconnect){Text("다시 연결하기")}}
        }
    }
}

@Composable internal fun CompactNotice(message:String){
    Text(message,Modifier.semantics{liveRegion=LiveRegionMode.Polite},style=MaterialTheme.typography.bodySmall,
        color=MaterialTheme.colorScheme.error)
}

@Composable internal fun CompactPermissionSettings(setup:SetupSnapshot,screenConnected:Boolean,onOpen:(SetupRequirement)->Unit){
    val screenReady=setup.screen&&screenConnected
    CompactSetting(SetupRequirement.SCREEN.title,Glyph.SHIELD,
        if(screenReady)null else ({onOpen(SetupRequirement.SCREEN)}),
        when{screenReady->"연결됨";setup.screen->"연결 확인 필요";else->"설정 필요"})
    CompactSetting(SetupRequirement.MICROPHONE.title,Glyph.MIC,
        if(setup.microphone)null else ({onOpen(SetupRequirement.MICROPHONE)}),
        if(setup.microphone)"허용됨"else"설정 필요")
    CompactSetting(SetupRequirement.ASSISTANT.title,Glyph.ASSISTANT,
        if(setup.assistant)null else ({onOpen(SetupRequirement.ASSISTANT)}),
        if(setup.assistant)"사용 중"else"설정 필요")
}

@Composable internal fun CompactSettingGroup(title:String?=null,modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit){
    Column(modifier,verticalArrangement=Arrangement.spacedBy(CompactLayout.Gap)){
        if(title!=null)Text(title,Modifier.padding(start=12.dp),style=MaterialTheme.typography.labelMedium.copy(fontSize=14.sp,lineHeight=20.sp),
            color=MaterialTheme.colorScheme.onSurfaceVariant)
        Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surface,
            border=BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant)){
            val verticalPadding=if(title==null)0.dp else 4.dp
            Column(Modifier.fillMaxWidth().padding(vertical=verticalPadding),content=content)
        }
    }
}

@Composable internal fun CompactSetting(label:String,glyph:Glyph,onClick:(()->Unit)?,status:String?=null,selected:Boolean?=null){
    val interaction=when{
        onClick==null->Modifier.semantics(mergeDescendants=true){}
        selected!=null->Modifier.selectable(selected,role=Role.RadioButton,onClick=onClick)
        else->Modifier.clickable(role=Role.Button,onClick=onClick)
    }
    val palette=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min=60.dp).then(interaction)
        .background(if(selected==true)palette.primaryContainer else Color.Transparent).padding(horizontal=16.dp,vertical=10.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Icon(painterResource(glyph.resource),null,Modifier.size(CompactLayout.Icon),
            tint=if(selected==true)palette.primary else palette.onSurfaceVariant)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
            Text(label,style=compactBody())
            if(status!=null)Text(status,style=MaterialTheme.typography.labelSmall.copy(fontSize=14.sp,lineHeight=18.sp),
                color=palette.onSurfaceVariant)
        }
        val checked=onClick==null||selected==true
        Box(Modifier.size(CompactLayout.Icon),contentAlignment=Alignment.Center){
            if(checked||selected==null){
                Icon(painterResource(if(checked)Glyph.CHECK.resource else Glyph.CHEVRON.resource),null,
                    Modifier.size(if(checked)CompactLayout.Icon else CompactLayout.Chevron),
                    tint=if(checked)palette.primary else palette.onSurfaceVariant)
            }
        }
    }
}
