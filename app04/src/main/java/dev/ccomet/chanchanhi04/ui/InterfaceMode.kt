package dev.ccomet.chanchanhi04.ui

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp

internal enum class InterfaceMode(val label:String,val description:String,val glyph:Glyph){
    LARGE("큰 글씨 모드","큰 글씨와 이름이 적힌 버튼",Glyph.INFO),
    COMPACT("기본 모드","한 줄 입력창과 아이콘 버튼",Glyph.RECENTS);

    fun save(context:Context){
        context.getSharedPreferences("v04",Context.MODE_PRIVATE).edit().putString(KEY,name).apply()
    }

    companion object{
        private const val KEY="interface-mode"
        fun read(context:Context):InterfaceMode?{
            val choice=context.getSharedPreferences("v04",Context.MODE_PRIVATE).getString(KEY,null)
            return entries.firstOrNull{it.name==choice}
        }
    }
}

@Composable internal fun InterfaceModePage(selected:InterfaceMode?,onBack:(()->Unit)?=null,onChoose:(InterfaceMode)->Unit){
    if(selected==InterfaceMode.COMPACT&&onBack!=null){
        SettingsPage("화면 모드",onBack,compact=true){
            PagedBody(Modifier.fillMaxSize().padding(top=CompactLayout.Gap),showPager=false){
                CompactSettingGroup(modifier=Modifier.selectableGroup()){
                    InterfaceMode.entries.forEach{mode->
                        CompactSetting(mode.label,mode.glyph,{onChoose(mode)},mode.description,selected=mode==selected)
                    }
                }
            }
        }
        return
    }
    ExperimentPage(false,if(onBack==null)"찬찬히" else "화면 모드",onBack=onBack,action={}){
            ExperimentHeading("어떤 화면이 편하세요?",false,"설정에서 언제든 바꿀 수 있어요.")
            InterfaceMode.entries.forEach{mode->
                val current=selected==mode
                Surface(onClick={onChoose(mode)},modifier=Modifier.fillMaxWidth().semantics{this.selected=current},
                    shape=MaterialTheme.shapes.large,color=if(current)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background,
                    border=if(current)BorderStroke(2.dp,MaterialTheme.colorScheme.primary)else null){
                    Row(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=24.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(14.dp)){
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)){
                            Text(mode.label,style=MaterialTheme.typography.titleMedium)
                            Text(mode.description,style=MaterialTheme.typography.bodySmall)
                        }
                        Box(Modifier.size(CompactLayout.Icon),contentAlignment=Alignment.Center){
                            Icon(painterResource(if(current)Glyph.CHECK.resource else Glyph.CHEVRON.resource),null,
                                Modifier.size(if(current)CompactLayout.Icon else CompactLayout.Chevron),
                                tint=if(current)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
    }
}
