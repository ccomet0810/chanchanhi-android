package dev.ccomet.chanchanhi04.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ccomet.chanchanhi04.voice.VoicePhase
import dev.ccomet.chanchanhi04.voice.VoiceState
import dev.ccomet.chanchanhi04.voice.NoSpeechMessage

enum class VoiceSecondary(val label:String,val glyph:Glyph){
    STOP("듣기 중지",Glyph.PAUSE),RETRY("다시 말하기",Glyph.MIC),ALLOW_MICROPHONE("마이크 허용하기",Glyph.MIC)
}

/** Presentation only. Recognition, editing and submitting remain owned by VoiceInputActivity. */
data class VoicePanelPresentation(val title:String,val active:Boolean,val secondary:VoiceSecondary?,val voiceNotice:String){
    companion object{
        fun forState(phase:VoicePhase,message:String="",microphoneAllowed:Boolean=true,stale:Boolean=false):VoicePanelPresentation{
            val title=when(phase){
                VoicePhase.STARTING,VoicePhase.LISTENING,VoicePhase.TEXT,VoicePhase.ERROR->""
                VoicePhase.PROCESSING->"입력을 마무리해요"
                VoicePhase.REVIEW->"내용을 확인해주세요"
                VoicePhase.CLOSED->"음성 입력을 마쳤어요"
            }
            val secondary=when{
                stale->null
                phase in setOf(VoicePhase.STARTING,VoicePhase.LISTENING)->VoiceSecondary.STOP
                phase in setOf(VoicePhase.PROCESSING,VoicePhase.REVIEW,VoicePhase.TEXT,VoicePhase.ERROR)->if(microphoneAllowed)VoiceSecondary.RETRY else VoiceSecondary.ALLOW_MICROPHONE
                else->null
            }
            return VoicePanelPresentation(title,phase in setOf(VoicePhase.STARTING,VoicePhase.LISTENING,VoicePhase.PROCESSING),
                secondary,message.takeIf{phase==VoicePhase.ERROR}.orEmpty())
        }
    }
}

/** The fixed heading and the bottom sheet have independent space when the keyboard opens. */
@Composable internal fun VoiceInputLayout(
    onSettings:()->Unit,onClose:()->Unit,modifier:Modifier=Modifier,reveal:Float=1f,compact:Boolean=false,content:@Composable ()->Unit
){
    Column(modifier,verticalArrangement=Arrangement.spacedBy(Foundation.HeadingGapDp.dp)){
        BoxWithConstraints(Modifier.fillMaxWidth().graphicsLayer{alpha=reveal}){
            val actionWidth=minOf(106.dp,maxWidth*.31f)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),verticalAlignment=Alignment.CenterVertically){
                if(compact)CompactIconAction("설정",Glyph.SETTINGS,onSettings,style=CompactIconStyle.SURFACE)
                else VoiceHeaderAction("설정",Glyph.SETTINGS,onSettings,Modifier.width(actionWidth).fillMaxHeight())
                Text("찬찬히",Modifier.weight(1f).padding(horizontal=4.dp),color=Color.White,textAlign=TextAlign.Center,
                    style=(if(compact)MaterialTheme.typography.bodySmall else MaterialTheme.typography.titleMedium).copy(fontWeight=FontWeight.SemiBold,letterSpacing=.3.sp))
                if(compact)CompactIconAction("닫기",Glyph.CLOSE,onClose,style=CompactIconStyle.SURFACE)
                else VoiceHeaderAction("닫기",Glyph.CLOSE,onClose,Modifier.width(actionWidth).fillMaxHeight())
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds(),contentAlignment=Alignment.BottomCenter){content()}
    }
}

@Composable internal fun CompactVoiceInputPanel(state:VoiceState,canSubmit:Boolean,microphoneAllowed:Boolean,stale:Boolean,
    onSubmit:()->Unit,onSecondary:(VoiceSecondary)->Unit,modifier:Modifier=Modifier,focused:Boolean=false,editor:@Composable (Modifier)->Unit){
    val presentation=VoicePanelPresentation.forState(state.phase,state.message,microphoneAllowed,stale)
    val action=presentation.secondary
    Column(modifier,verticalArrangement=Arrangement.spacedBy(CompactLayout.Gap)){
        if(presentation.voiceNotice.isNotBlank()&&presentation.voiceNotice!=NoSpeechMessage){
            Surface(shape=MaterialTheme.shapes.medium,color=Color(Foundation.VoiceSurface)){
                Box(Modifier.padding(horizontal=12.dp,vertical=6.dp)){CompactNotice(presentation.voiceNotice)}
            }
        }
        CompactComposer(onSubmit,canSubmit,onVoice=action?.let{{onSecondary(it)}},
            voiceLabel=action?.label.orEmpty(),voiceGlyph=action?.glyph?:Glyph.MIC,focused=focused,overlay=true,editor=editor)
    }
}

@Composable private fun VoiceHeaderAction(label:String,glyph:Glyph,action:()->Unit,modifier:Modifier){
    OutlinedButton(action,modifier=modifier.heightIn(min=Foundation.HeaderTouchDp.dp),
        shape=RoundedCornerShape(Foundation.GuideCommandRadiusDp.dp),
        border=BorderStroke(Foundation.BorderDp.dp,Color(Foundation.GuidePanelBorder)),
        colors=ButtonDefaults.outlinedButtonColors(containerColor=Color(Foundation.VoiceSurface),contentColor=Color(Foundation.Ink)),
        contentPadding=PaddingValues(horizontal=4.dp,vertical=6.dp)){
        AppGlyph(glyph,color=Color(Foundation.Ink))
        Spacer(Modifier.width(Foundation.HeadingGapDp.dp))
        Text(label,style=MaterialTheme.typography.labelSmall.copy(fontWeight=FontWeight.SemiBold),textAlign=TextAlign.Center)
    }
}

/** One layout for live speech and the offline introduction, including review and retry controls. */
@Composable fun VoiceInputPanel(
    state:VoiceState,canSubmit:Boolean,onSubmit:()->Unit,onSecondary:(VoiceSecondary)->Unit,
    modifier:Modifier=Modifier,microphoneAllowed:Boolean=true,
    stale:Boolean=false,smoothWaveform:Boolean=true,waveformGain:Float?=null,sendModifier:Modifier=Modifier,
    editor:@Composable ()->Unit
){
    val presentation=VoicePanelPresentation.forState(state.phase,state.message,microphoneAllowed,stale)
    AssistantSurface(modifier){
        Column(Modifier.padding(Foundation.PanelPaddingDp.dp)){
            if(presentation.title.isNotBlank()){
                Text(presentation.title,style=MaterialTheme.typography.titleSmall.copy(fontWeight=FontWeight.Bold),modifier=Modifier.layout{measurable,constraints->
                    val limit=if(constraints.hasBoundedHeight)(constraints.maxHeight*Foundation.VoiceTitleMaxHeightFraction).toInt()else constraints.maxHeight
                    val text=measurable.measure(constraints.copy(minHeight=0,maxHeight=limit))
                    layout(text.width,text.height){text.placeRelative(0,0)}
                }.verticalScroll(rememberScrollState()).semantics{liveRegion=LiveRegionMode.Polite})
                Spacer(Modifier.height(Foundation.HeadingGapDp.dp))
            }
            Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState())){editor()}
            Spacer(Modifier.height(Foundation.GapDp.dp))
            VoiceActions(presentation.secondary,presentation.voiceNotice,onSecondary,onSubmit,canSubmit,sendModifier,
                state.phase==VoicePhase.LISTENING,state.levels,smoothWaveform,waveformGain?:1f)
        }
    }
}

@Composable private fun VoiceActions(
    voice:VoiceSecondary?,notice:String,onVoice:(VoiceSecondary)->Unit,onSubmit:()->Unit,canSubmit:Boolean,sendModifier:Modifier,
    recording:Boolean,levels:List<Float>,smoothWaveform:Boolean,waveformGain:Float
){
    Column(verticalArrangement=Arrangement.spacedBy(Foundation.HeadingGapDp.dp)){
        LargeAction("전송",Glyph.SEND,onSubmit,modifier=sendModifier,enabled=canSubmit,overlay=true)
        if(notice.isNotBlank()&&notice!=NoSpeechMessage){
            Text(notice,Modifier.fillMaxWidth().semantics{liveRegion=LiveRegionMode.Polite},
                style=MaterialTheme.typography.bodySmall,color=Color(Foundation.Muted),textAlign=TextAlign.Center)
        }
        if(voice!=null){
            val status=when{
                recording->Modifier.semantics{stateDescription="녹음 중"}
                notice==NoSpeechMessage->Modifier.semantics{stateDescription=notice}
                else->Modifier
            }
            val indicator:(@Composable ()->Unit)?=if(recording){{VoiceWaveform(levels,smoothWaveform,waveformGain)}}else null
            LargeAction(voice.label,voice.glyph,{onVoice(voice)},modifier=status,secondary=true,overlay=true,trailing=indicator)
        }
    }
}

@Composable fun VoiceDraftEditor(
    value:TextFieldValue,onValueChange:(TextFieldValue)->Unit,modifier:Modifier=Modifier,answering:Boolean=false,
    enabled:Boolean=true,readOnly:Boolean=false,maxLines:Int=4,interactionSource:MutableInteractionSource?=null
){
    OutlinedTextField(value,onValueChange,
        placeholder={Text(if(answering)"답변을 적어주세요"else"하고 싶은 일을 적어주세요",color=Color(Foundation.Muted))},
        modifier=modifier.fillMaxWidth(),interactionSource=interactionSource,enabled=enabled,readOnly=readOnly,shape=MaterialTheme.shapes.medium,
        colors=OutlinedTextFieldDefaults.colors(focusedContainerColor=Color(Foundation.OverlayFieldFocused),
            unfocusedContainerColor=Color(Foundation.OverlayField)),
        minLines=minOf(Foundation.VoicePreviewLines,maxLines),maxLines=maxLines,
        textStyle=MaterialTheme.typography.bodyMedium.copy(platformStyle=PlatformTextStyle(includeFontPadding=false),
            lineHeightStyle=LineHeightStyle(LineHeightStyle.Alignment.Center,LineHeightStyle.Trim.None)))
}
