package dev.ccomet.chanchanhi04.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ccomet.chanchanhi04.R
import kotlinx.coroutines.launch

/** Navigation belongs to the journey, not to the permission being displayed. */
enum class PageLayout { ONBOARDING, SETTINGS }

@Composable internal fun compactPageActions():Boolean =
    LocalConfiguration.current.screenWidthDp<340||LocalDensity.current.fontScale>=1.4f

@Composable fun OnboardingPage(onSettings:(()->Unit)?=null,actions:(@Composable ()->Unit)?=null,content:@Composable ColumnScope.()->Unit){
    AppPage("찬찬히",onSettings=onSettings,actions=actions,content=content)
}
@Composable fun SettingsPage(title:String,onBack:(()->Unit)?=null,actions:(@Composable ()->Unit)?=null,
    compact:Boolean=false,content:@Composable ColumnScope.()->Unit){
    if(compact)CompactSettingsTheme{AppPage(title,onBack=onBack,actions=actions,compactHeader=true,content=content)}
    else AppPage(title,onBack=onBack,actions=actions,content=content)
}
@Composable fun PreparationPage(layout:PageLayout,title:String,onBack:(()->Unit)?,actions:@Composable ()->Unit,
    compact:Boolean=false,content:@Composable ColumnScope.()->Unit){
    if(layout==PageLayout.ONBOARDING)OnboardingPage(actions=actions,content=content)
    else SettingsPage(title,onBack,actions,compact,content)
}

/** One safe-area owner, one header, one bottom action area on every application page. */
@Composable fun AppPage(title:String,onBack:(()->Unit)?=null,onSettings:(()->Unit)?=null,
    actions:(@Composable ()->Unit)?=null,showHeader:Boolean=true,compactHeader:Boolean=false,content:@Composable ColumnScope.()->Unit){
    val pageWidth=if(compactHeader)Modifier.widthIn(max=Foundation.MaxWidthDp.dp) else Modifier
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).union(WindowInsets.ime)),
        horizontalAlignment=Alignment.CenterHorizontally){
        if(showHeader)AppHeader(title,onBack,onSettings,compactHeader)
        Column(pageWidth.weight(1f).fillMaxWidth().padding(horizontal=Foundation.PagePaddingDp.dp).padding(top=Foundation.ContentTopDp.dp).clipToBounds(),content=content)
        if(actions!=null)Box(pageWidth.fillMaxWidth().padding(horizontal=Foundation.PagePaddingDp.dp).padding(top=Foundation.GapDp.dp,bottom=8.dp)){actions()}
    }
}

/** Keep the drawn lettering scalable and expose the same heading to screen readers. */
@Composable internal fun BrandTitle(compact: Boolean) {
    val name = stringResource(R.string.app_name)
    val height = with(LocalDensity.current) { (if (compact) 30.sp else 36.sp).toDp() }
    Image(
        painterResource(R.drawable.ic_brand_title),
        contentDescription = null,
        alignment = Alignment.CenterStart,
        modifier = Modifier.size(height * (451f / 144f), height).semantics {
            heading()
            text = AnnotatedString(name)
        }
    )
}

/** The text determines the bar height when the user's font size wraps a title. */
@Composable fun AppHeader(title: String, onBack: (() -> Unit)? = null, onSettings: (() -> Unit)? = null, compact:Boolean=false) {
    Surface(color = MaterialTheme.colorScheme.background) {
        val headerWidth=if(compact)Modifier.widthIn(max=Foundation.MaxWidthDp.dp) else Modifier
        Row(
            headerWidth.fillMaxWidth().heightIn(min = if(compact)56.dp else 64.dp).padding(horizontal = Foundation.PagePaddingDp.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onBack != null){
                if(compact)CompactIconAction("뒤로가기",Glyph.BACK,onBack)else HeaderIconButton("뒤로가기", Glyph.BACK, onBack)
            }
            Box(Modifier.weight(1f).padding(end = if (onSettings != null) Foundation.GapDp.dp else 0.dp)) {
                if (title == stringResource(R.string.app_name)) BrandTitle(compact)
                else Text(
                    title,
                    modifier = Modifier.padding(vertical = Foundation.HeadingGapDp.dp).semantics { heading() },
                    style = if(compact)MaterialTheme.typography.titleMedium.copy(fontSize=18.sp,lineHeight=24.sp) else MaterialTheme.typography.titleMedium
                )
            }
            if (onSettings != null){
                if(compact)CompactIconAction("설정",Glyph.SETTINGS,onSettings)else HeaderIconButton("설정", Glyph.SETTINGS, onSettings)
            }
        }
    }
}

@Composable private fun HeaderIconButton(label:String,glyph:Glyph,onClick:()->Unit){
    IconButton(onClick,Modifier.size(Foundation.HeaderTouchDp.dp).semantics{contentDescription=label}){AppGlyph(glyph)}
}

@Composable fun PageHeading(title:String,description:String?=null,action:(@Composable ()->Unit)?=null){
    Column(verticalArrangement=Arrangement.spacedBy(Foundation.HeadingGapDp.dp)){
        Text(title,style=MaterialTheme.typography.headlineSmall,modifier=Modifier.semantics{heading()})
        if(!description.isNullOrBlank())Text(description,style=MaterialTheme.typography.bodyLarge)
        if(action!=null)action()
    }
}

/** Keep the page controls in view when content at larger system sizes needs more room. */
@Composable internal fun PagedBody(modifier:Modifier=Modifier,showPager:Boolean=true,content:@Composable ColumnScope.()->Unit){
    val scroll=rememberScrollState()
    val scope=rememberCoroutineScope()
    val overlap=with(LocalDensity.current){Foundation.GapDp.dp.roundToPx()}
    var viewportHeight by remember{mutableIntStateOf(0)}
    Column(modifier){
        Column(Modifier.weight(1f).fillMaxWidth().onSizeChanged{viewportHeight=it.height}.verticalScroll(scroll),
            verticalArrangement=Arrangement.spacedBy(Foundation.GapDp.dp),content=content)
        if(showPager)ContentPager(scroll.canScrollForward,scroll.canScrollBackward){
            scope.launch{
                val next=if(scroll.canScrollForward)scroll.value+(viewportHeight-overlap).coerceAtLeast(1) else 0
                scroll.scrollTo(next.coerceAtMost(scroll.maxValue))
            }
        }
    }
}

@Composable internal fun LazyContentPager(scroll:LazyListState){
    val scope=rememberCoroutineScope()
    ContentPager(scroll.canScrollForward,scroll.canScrollBackward){
        scope.launch{
            if(scroll.canScrollForward)scroll.animateScrollBy(scroll.layoutInfo.viewportSize.height*.8f)
            else scroll.animateScrollToItem(0)
        }
    }
}

@Composable private fun ContentPager(forward:Boolean,backward:Boolean,onClick:()->Unit){
    val compact=compactPageActions()
    if(forward||backward)TextButton(onClick,Modifier.fillMaxWidth().heightIn(min=Foundation.HeaderTouchDp.dp)){
        val label=when{
            forward&&compact->"더 보기"
            forward->"아래 내용 더 보기"
            compact->"처음으로"
            else->"처음 내용 다시 보기"
        }
        Text(label,style=MaterialTheme.typography.labelMedium)
    }
}
