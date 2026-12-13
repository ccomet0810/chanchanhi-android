package dev.ccomet.chanchanhi04.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.graphics.text.LineBreaker
import android.transition.Fade
import android.transition.TransitionManager
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.EditText
import androidx.core.widget.TextViewCompat
import kotlin.math.ceil
import kotlin.math.roundToInt

private fun Context.dp(value:Int)=(resources.displayMetrics.density*value).toInt()
enum class ActionStyle { PRIMARY, SECONDARY, TEXT, PAGE, GUIDE_CHROME }

/** One native sheet surface for live guidance and the introduction's offline presentation. */
fun nativeGuidancePanel(context:Context,paddingDp:Int=Foundation.GuidePanelPaddingDp)=SpacedColumn(context).apply{
    val padding=context.dp(paddingDp)
    setPadding(padding,padding,padding,padding)
    background=GradientDrawable(GradientDrawable.Orientation.TL_BR,
        intArrayOf(Foundation.GuideSurfaceLight,Foundation.GuideSurfaceTint)).apply{
        cornerRadius=context.dp(Foundation.SheetRadiusDp).toFloat()
        setStroke(context.dp(Foundation.BorderDp).coerceAtLeast(1),Foundation.GuidePanelBorder)
    }
    elevation=context.dp(Foundation.PanelElevationDp).toFloat()
}

/** The handle and step confirmation belong to the surface, outside the scrollable body. */
fun nativeGuidanceWindow(context:Context,header:NativeSheetHeader,content:SpacedColumn,
    confirmation:NativeActionButton?=null,maxHeight:(()->Int)?=null)=
    NativeGuidanceWindow(context,header,content,confirmation,maxHeight)

class NativeGuidanceWindow(context:Context,val header:NativeSheetHeader,private var content:SpacedColumn,
    confirmation:NativeActionButton?=null,private val maxHeight:(()->Int)?=null):FrameLayout(context){
    val scrollViewport=ScrollView(context).apply{
        isFillViewport=false;clipToPadding=true
        scrollBarStyle=View.SCROLLBARS_INSIDE_INSET;isScrollbarFadingEnabled=false
    }
    private val normalBottomPadding=content.paddingBottom
    private val surface=LinearLayout(context).apply{
        orientation=LinearLayout.VERTICAL;background=content.background;elevation=content.elevation;clipToOutline=true
        setPadding(content.paddingLeft,0,content.paddingRight,content.paddingBottom)
        if(android.os.Build.VERSION.SDK_INT>=28){outlineAmbientShadowColor=Foundation.GuidePanelShadow;outlineSpotShadowColor=Foundation.GuidePanelShadow}
    }
    private val previous=NativeActionButton(context,"앞부분 읽기",Glyph.BACK,ActionStyle.PAGE){pageBackward()}
    private val more=NativeActionButton(context,"설명 이어 읽기",Glyph.NEXT,ActionStyle.PAGE){pageForward()}
    private val pager=LinearLayout(context).apply{
        gravity=Gravity.CENTER_VERTICAL
        addView(previous,LinearLayout.LayoutParams(0,LayoutParams.WRAP_CONTENT,1f))
        addView(more,LinearLayout.LayoutParams(0,LayoutParams.WRAP_CONTENT,1f))
        visibility=GONE
    }
    private var compactCommands:Pair<NativeActionButton,NativeActionButton>?=null
    private var typingCollapsed=false
    private val footer=FrameLayout(context).apply{setPadding(0,context.dp(Foundation.GapDp),0,0)}
    private val typingActions=LinearLayout(context).apply{
        gravity=Gravity.CENTER_VERTICAL
        visibility=GONE
    }
    init{
        addBody(content)
        surface.addView(header,LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT))
        surface.addView(scrollViewport,LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT))
        surface.addView(pager,LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT))
        surface.addView(footer,LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT))
        surface.addView(typingActions,LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT))
        setConfirmation(confirmation)
        val inset=context.dp(Foundation.PanelShadowInsetDp)
        setPadding(inset,inset,inset,inset);clipChildren=false;clipToPadding=false
        addView(surface,LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT))
        scrollViewport.setOnScrollChangeListener{_,_,_,_,_->updatePager()}
    }
    private fun pageStep()=(scrollViewport.height-context.dp(Foundation.HeadingGapDp)).coerceAtLeast(1)
    private fun pageBackward(){scrollViewport.scrollBy(0,-pageStep())}
    private fun pageForward(){scrollViewport.scrollBy(0,pageStep())}
    private fun updatePager(){
        val hasPrevious=scrollViewport.scrollY>0
        val hasMore=content.height>scrollViewport.height+scrollViewport.scrollY
        previous.visibility=if(hasPrevious)VISIBLE else GONE
        more.visibility=if(hasMore)VISIBLE else GONE
        pager.visibility=if(!typingCollapsed&&(hasPrevious||hasMore||compactCommands!=null))VISIBLE else GONE
    }
    private fun addBody(body:SpacedColumn) {
        body.background=null
        body.elevation=0f
        body.setPadding(0,0,0,0)
        scrollViewport.addView(body)
    }
    private fun setConfirmation(action:NativeActionButton?){
        footer.removeAllViews()
        footer.visibility=if(action==null||compactCommands!=null)GONE else VISIBLE
        if(action!=null)footer.addView(action,LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT))
    }
    fun replaceBody(body:SpacedColumn, animate:Boolean,confirmation:NativeActionButton?=null) {
        TransitionManager.endTransitions(scrollViewport)
        if (animate && ValueAnimator.areAnimatorsEnabled()) {
            TransitionManager.beginDelayedTransition(scrollViewport, Fade().setDuration(Foundation.GuideTransitionMs))
        }
        scrollViewport.removeView(content)
        content=body
        addBody(body)
        setConfirmation(confirmation)
        pager.visibility=if(compactCommands==null||typingCollapsed)GONE else VISIBLE
        scrollViewport.scrollTo(0,0)
    }
    internal fun thinkingSurface(enabled:Boolean){
        (surface.background as? GradientDrawable)?.colors=intArrayOf(
            Foundation.GuideSurfaceLight,if(enabled)Foundation.ThinkingSurfaceTint else Foundation.GuideSurfaceTint)
    }
    internal fun animateEntrance(){
        if(!ValueAnimator.areAnimatorsEnabled())return
        surface.alpha=.7f
        surface.animate().alpha(1f).setDuration(Foundation.GuideTransitionMs).start()
    }
    internal fun compactConfirmation(commands:Pair<NativeActionButton,NativeActionButton>?,
        toggle:NativeActionButton?=null,confirm:NativeActionButton?=null,collapsed:Boolean=false){
        compactCommands?.let{(settings,end)->pager.removeView(settings);pager.removeView(end)}
        typingActions.removeAllViews()
        compactCommands=commands
        val value=commands!=null
        typingCollapsed=value&&collapsed
        scrollViewport.visibility=if(typingCollapsed)GONE else VISIBLE
        footer.visibility=if(!value&&footer.childCount>0)VISIBLE else GONE
        typingActions.visibility=if(value)VISIBLE else GONE
        commands?.let{(settings,end)->
            val size=context.dp(Foundation.HeaderTouchDp)
            if(!typingCollapsed){
                pager.addView(settings,0,LinearLayout.LayoutParams(size,LayoutParams.WRAP_CONTENT))
                pager.addView(end,LinearLayout.LayoutParams(size,LayoutParams.WRAP_CONTENT))
            }else typingActions.addView(settings,LinearLayout.LayoutParams(size,LayoutParams.WRAP_CONTENT))
            if(toggle!=null)typingActions.addView(toggle,LinearLayout.LayoutParams(0,LayoutParams.WRAP_CONTENT,1f))
            if(confirm!=null)typingActions.addView(confirm,LinearLayout.LayoutParams(0,LayoutParams.WRAP_CONTENT,1f))
            if(typingCollapsed)typingActions.addView(end,LinearLayout.LayoutParams(size,LayoutParams.WRAP_CONTENT))
        }
        val compact=context.dp(Foundation.CompactPanelPaddingDp)
        val inset=if(value)compact else context.dp(Foundation.PanelShadowInsetDp)
        header.visibility=if(value)GONE else VISIBLE
        setPadding(paddingLeft,inset,paddingRight,inset)
        surface.setPadding(surface.paddingLeft,0,surface.paddingRight,if(value)compact else normalBottomPadding)
        footer.setPadding(0,if(value)compact else context.dp(Foundation.GapDp),0,0)
        typingActions.setPadding(0,if(typingCollapsed)0 else compact,0,0)
        updatePager()
    }
    override fun onLayout(changed:Boolean,left:Int,top:Int,right:Int,bottom:Int){
        super.onLayout(changed,left,top,right,bottom)
        post{updatePager()}
    }
    // Cap the complete window while preserving a smaller exact WindowManager allocation.
    override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int){
        val limit=maxHeight?.invoke()?.coerceAtLeast(0)
        val mode=MeasureSpec.getMode(heightMeasureSpec)
        val bounded=when{
            limit==null||mode==MeasureSpec.EXACTLY->heightMeasureSpec
            mode==MeasureSpec.UNSPECIFIED->MeasureSpec.makeMeasureSpec(limit,MeasureSpec.AT_MOST)
            else->MeasureSpec.makeMeasureSpec(minOf(limit,MeasureSpec.getSize(heightMeasureSpec)),MeasureSpec.AT_MOST)
        }
        scrollViewport.layoutParams.height=if(MeasureSpec.getMode(bounded)==MeasureSpec.UNSPECIFIED)LayoutParams.WRAP_CONTENT else {
            val width=(MeasureSpec.getSize(widthMeasureSpec)-paddingLeft-paddingRight-surface.paddingLeft-surface.paddingRight).coerceAtLeast(0)
            val exactWidth=MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY)
            val unboundedHeight=MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED)
            // Reserve the natural height of the controls before measuring the scroll viewport.
            val controls=listOf(header,pager,footer,typingActions).sumOf{
                if(it.visibility==GONE)0 else {it.measure(exactWidth,unboundedHeight);it.measuredHeight}
            }
            val space=(MeasureSpec.getSize(bounded)-paddingTop-paddingBottom-surface.paddingTop-surface.paddingBottom-controls).coerceAtLeast(0)
            if(typingCollapsed)0 else {
                scrollViewport.measure(exactWidth,MeasureSpec.makeMeasureSpec(space,MeasureSpec.AT_MOST))
                scrollViewport.measuredHeight
            }
        }
        super.onMeasure(widthMeasureSpec,bounded)
    }
    /** Window-relative geometry, unaffected by the body's scroll offset. */
    fun viewportBounds()=android.graphics.Rect(surface.left+scrollViewport.left+scrollViewport.paddingLeft,
        surface.top+scrollViewport.top+scrollViewport.paddingTop,
        surface.left+scrollViewport.right-scrollViewport.paddingRight,
        surface.top+scrollViewport.bottom-scrollViewport.paddingBottom)
    fun headerBounds()=if(header.visibility==GONE)android.graphics.Rect() else
        android.graphics.Rect(surface.left+header.left,surface.top+header.top,surface.left+header.right,surface.top+header.bottom)
    internal fun minimumReadableHeight():Int{
        val confirmation=listOf(typingActions,footer).firstOrNull{it.visibility==View.VISIBLE}?.measuredHeight?:0
        val chrome=paddingTop+headerBounds().height()+confirmation+surface.paddingBottom+paddingBottom
        if(typingCollapsed)return chrome
        val instruction=content.getChildAt(0)
        val textLayout=(instruction as? TextView)?.layout
        val preview=if(textLayout!=null&&textLayout.lineCount>0){
            textLayout.getLineBottom(minOf(2,textLayout.lineCount)-1)
        }else instruction?.measuredHeight?:0
        val navigation=if(content.measuredHeight>preview||compactCommands!=null)
            maxOf(pager.measuredHeight,context.dp(Foundation.HeaderTouchDp)) else 0
        return chrome+preview+navigation
    }
    /** Keep the instruction and primary action visible when secondary actions can scroll. */
    internal fun primaryActionBottom():Int?{
        for(index in 0 until content.childCount){
            val action=content.getChildAt(index) as? NativeActionButton?:continue
            if(action.style==ActionStyle.PRIMARY&&action.visibility==View.VISIBLE&&action.height>0)
                return surface.top+scrollViewport.top+action.bottom+surface.paddingBottom+paddingBottom
        }
        return null
    }
}

fun nativeEndGuidanceButton(context:Context,action:()->Unit)=NativeActionButton(context,UiCopy.EndGuidance,Glyph.CLOSE,ActionStyle.GUIDE_CHROME,action)

private val emphasisTypeface:Typeface=if(android.os.Build.VERSION.SDK_INT>=28)
    Typeface.create(Typeface.SANS_SERIF,Foundation.EmphasisFontWeight,false)
else Typeface.create(Typeface.SANS_SERIF,Typeface.BOLD)

/** The instruction carries the emphasis; action importance never changes button geometry. */
fun nativeGuidanceMessage(context:Context,value:String,compact:Boolean=false):TextView=TextView(context).apply{
    text=value;textSize=(if(compact)Foundation.TextSp else Foundation.GuideSp).toFloat();typeface=emphasisTypeface
    setTextColor(Foundation.Ink);includeFontPadding=false;setLineSpacing(0f,Foundation.GuideLineSpacing)
    // Inlined value 2 is also Layout.BREAK_STRATEGY_BALANCED on API 23–28.
    @Suppress("InlinedApi")
    breakStrategy=LineBreaker.BREAK_STRATEGY_BALANCED
    androidx.core.view.ViewCompat.setAccessibilityHeading(this,true)
}

internal fun nativeGuidanceStatus(context:Context,message:String,compact:Boolean=false)=nativeGuidanceMessage(context,message,compact).apply{
    accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
}

internal fun SpacedColumn.addRoutineReturn(message:String,ended:Boolean,compact:Boolean,onReturn:()->Unit) {
    addView(if (ended) nativeGuidancePraise(context,compact,message) else nativeGuidanceMessage(context,message,compact))
    addView(NativeActionButton(context,"찬찬히로 돌아가기",Glyph.NEXT,ActionStyle.PRIMARY,onReturn))
}

internal fun nativeGuidancePraise(context:Context,compact:Boolean=false,message:String=dev.ccomet.chanchanhi04.agent.GuidancePraise)=LinearLayout(context).apply{
    orientation=LinearLayout.HORIZONTAL
    gravity=Gravity.CENTER_VERTICAL
    val size=context.dp(Foundation.EmphasisIconDp)
    addView(ImageView(context).apply{
        setImageDrawable(symbolDrawable(context,Glyph.CHECK,size))
        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
    },LinearLayout.LayoutParams(size,size).apply{marginEnd=context.dp(Foundation.IconGapDp)})
    addView(nativeGuidanceStatus(context,message,compact),
        LinearLayout.LayoutParams(0,android.view.ViewGroup.LayoutParams.WRAP_CONTENT,1f))
}

/** Native counterpart of LargeAction. A single accessible button with decorative icon and text. */
class NativeActionButton(context:Context,val label:String,val glyph:Glyph,val style:ActionStyle=ActionStyle.SECONDARY,action:()->Unit):LinearLayout(context){
    private val icon=ImageView(context)
    private val caption=TextView(context)
    private val guideChrome=style==ActionStyle.GUIDE_CHROME
    private var compactCaption=style==ActionStyle.PAGE
    init{
        orientation=HORIZONTAL
        gravity=if(style==ActionStyle.TEXT)Gravity.START or Gravity.CENTER_VERTICAL else Gravity.CENTER
        isClickable=true;isFocusable=true;importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_YES
        val paging=style==ActionStyle.PAGE
        minimumHeight=context.dp(if(paging||guideChrome)Foundation.HeaderTouchDp else Foundation.TouchDp)
        val padding=context.dp(if(paging)Foundation.HeadingGapDp else if(guideChrome)Foundation.GapDp else Foundation.ActionHorizontalPaddingDp)
        val vertical=context.dp(if(paging||guideChrome)Foundation.BorderDp else Foundation.ActionVerticalPaddingDp)
        setPadding(padding,vertical,padding,vertical)
        val contentColor=when(style){ActionStyle.PRIMARY->Foundation.Surface;ActionStyle.SECONDARY->Foundation.Green;else->Foundation.Ink}
        val iconSize=context.dp(if(paging||guideChrome)Foundation.CompactIconDp else Foundation.IconDp)
        icon.importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
        icon.setImageDrawable(symbolDrawable(context,glyph,iconSize,contentColor))
        addView(icon,LayoutParams(iconSize,iconSize).apply{marginEnd=context.dp(Foundation.IconGapDp)})
        caption.text=label;caption.textSize=(if(paging||guideChrome)Foundation.SecondaryTextSp else Foundation.ActionSp).toFloat();caption.typeface=emphasisTypeface
        caption.includeFontPadding=false;caption.gravity=Gravity.CENTER;caption.importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
        if(paging||guideChrome)caption.setSingleLine(true) else TextViewCompat.setLineHeight(caption,TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
            Foundation.ActionLineSp.toFloat(),resources.displayMetrics).roundToInt())
        val ink=ink(contentColor)
        caption.setTextColor(ink);caption.isDuplicateParentStateEnabled=true;icon.imageTintList=ink;icon.isDuplicateParentStateEnabled=true
        addView(caption,LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.WRAP_CONTENT))
        val states=StateListDrawable().apply{
            addState(intArrayOf(-android.R.attr.state_enabled),surface(Foundation.OverlayDisabled,false))
            addState(intArrayOf(android.R.attr.state_focused),surface(when(style){
                ActionStyle.PRIMARY->Foundation.OverlayPrimary
                ActionStyle.GUIDE_CHROME->Foundation.GuideSurfaceLight
                else->Foundation.OverlayFieldFocused
            },true))
            addState(intArrayOf(),surface(when(style){
                ActionStyle.PRIMARY->Foundation.OverlayPrimary
                ActionStyle.TEXT,ActionStyle.PAGE->Color.TRANSPARENT
                ActionStyle.GUIDE_CHROME->Foundation.GuideCommandSurface
                ActionStyle.SECONDARY->Foundation.OverlayField
            },style==ActionStyle.SECONDARY||guideChrome))
        }
        background=RippleDrawable(ColorStateList.valueOf(if(style==ActionStyle.PRIMARY)0x33FFFFFF else 0x2214532D),states,null)
        setOnClickListener{action()}
    }
    private fun ink(color:Int)=ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),intArrayOf(Foundation.Muted,color))
    internal fun fitCompactCaption(){
        compactCaption=true
        caption.setSingleLine(true)
        caption.setLineSpacing(0f,1f)
        minimumHeight=context.dp(Foundation.HeaderTouchDp)
        val horizontal=context.dp(Foundation.HeadingGapDp)
        setPadding(horizontal,0,horizontal,0)
    }
    internal fun showIconOnly(value:Boolean,compact:Boolean=false){
        val padding=context.dp(if(compact)Foundation.HeadingGapDp else if(guideChrome)Foundation.GapDp else Foundation.ActionHorizontalPaddingDp)
        if(paddingLeft!=padding)setPadding(padding,paddingTop,padding,paddingBottom)
        val height=context.dp(if(compact||guideChrome)Foundation.HeaderTouchDp else Foundation.TouchDp)
        if(minimumHeight!=height)minimumHeight=height
        val visibility=if(value)GONE else VISIBLE
        if(caption.visibility==visibility)return
        caption.visibility=visibility
        icon.layoutParams=(icon.layoutParams as LayoutParams).apply{marginEnd=if(value)0 else context.dp(Foundation.IconGapDp)}
    }
    override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int){
        if(compactCaption&&MeasureSpec.getMode(widthMeasureSpec)!=MeasureSpec.UNSPECIFIED){
            val available=(MeasureSpec.getSize(widthMeasureSpec)-paddingLeft-paddingRight).coerceAtLeast(1)
            val textSize=TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,Foundation.SecondaryTextSp.toFloat(),resources.displayMetrics)
            val labelWidth=caption.paint.measureText(label)*textSize/caption.textSize
            val params=icon.layoutParams as LayoutParams
            val withIcon=labelWidth+params.width+params.marginEnd<=available
            icon.visibility=if(withIcon)VISIBLE else GONE
            val textRoom=(available-context.dp(Foundation.CompactPanelPaddingDp)).coerceAtLeast(1)
            val fitted=if(labelWidth<=textRoom)textSize else textSize*textRoom/labelWidth
            if(caption.textSize!=fitted)caption.setTextSize(TypedValue.COMPLEX_UNIT_PX,fitted)
        }
        super.onMeasure(widthMeasureSpec,heightMeasureSpec)
    }
    private fun surface(color:Int,border:Boolean)=GradientDrawable().apply{
        setColor(color)
        cornerRadius=context.dp(if(guideChrome)Foundation.GuideCommandRadiusDp else Foundation.ButtonRadiusDp).toFloat()
        if(border)setStroke(context.dp(Foundation.BorderDp).coerceAtLeast(1),if(guideChrome&&color==Foundation.GuideCommandSurface)Foundation.GuidePanelBorder else Foundation.Outline)
    }
    /** Measure labels at the actual system font scale before deciding between two columns and a stack. */
    fun comfortableWidth():Int=ceil(caption.paint.measureText(label)).toInt()+
        paddingLeft+paddingRight+icon.layoutParams.width+context.dp(Foundation.IconGapDp)
    override fun getAccessibilityClassName():CharSequence="android.widget.Button"
    override fun onInitializeAccessibilityNodeInfo(info:AccessibilityNodeInfo){super.onInitializeAccessibilityNodeInfo(info);info.text=label;info.isClickable=true}
}

/** Transparent middle dividers are real layout space and automatically skip hidden children. */
open class SpacedColumn(context:Context,gapDp:Int=Foundation.GapDp):LinearLayout(context){
    init{orientation=VERTICAL;dividerDrawable=GradientDrawable().apply{setColor(Color.TRANSPARENT);setSize(1,context.dp(gapDp))};showDividers=SHOW_DIVIDER_MIDDLE}
    override fun generateDefaultLayoutParams()=LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT)
}
class NativeActionGroup(context:Context,private val first:NativeActionButton,private val second:NativeActionButton):LinearLayout(context){
    private var stacked:Boolean?=null
    init{addView(first);addView(second);showDividers=SHOW_DIVIDER_MIDDLE;importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO}
    override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int){
        val gap=context.dp(Foundation.GapDp);val need=maxOf(first.comfortableWidth(),second.comfortableWidth())*2+gap
        val vertical=context.resources.configuration.fontScale>=1.3f||MeasureSpec.getSize(widthMeasureSpec)<need
        if(stacked!=vertical){
            stacked=vertical;orientation=if(vertical)VERTICAL else HORIZONTAL
            dividerDrawable=GradientDrawable().apply{setColor(Color.TRANSPARENT);setSize(if(vertical)1 else gap,if(vertical)gap else 1)}
            for(button in listOf(first,second))button.layoutParams=if(vertical)LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT)else LayoutParams(0,LayoutParams.WRAP_CONTENT,1f)
        }
        super.onMeasure(widthMeasureSpec,heightMeasureSpec)
    }
}
/** Style the platform input used by the accessibility overlay without introducing a custom widget. */
fun nativeTextInput(context:Context,label:String):EditText=EditText(context).apply{
        hint=label;textSize=Foundation.TextSp.toFloat();setTextColor(Foundation.Ink);setHintTextColor(Foundation.Muted)
        minHeight=context.dp(Foundation.TouchDp);maxLines=4;includeFontPadding=false;setPadding(context.dp(16),context.dp(14),context.dp(16),context.dp(14))
        backgroundTintList=null
        background=StateListDrawable().apply{
            fun field(focused:Boolean)=GradientDrawable().apply{
                setColor(if(focused)Foundation.OverlayFieldFocused else Foundation.OverlayField)
                cornerRadius=context.dp(16).toFloat()
                setStroke(context.dp(if(focused)2 else 1).coerceAtLeast(1),if(focused)Foundation.Green else Foundation.Outline)
            }
            addState(intArrayOf(android.R.attr.state_focused),field(true));addState(intArrayOf(),field(false))
        }
}

/** A centered drag handle. */
class NativeSheetHeader(context:Context,move:()->Unit,onHandle:(View)->Unit):FrameLayout(context){
    val handle=FrameLayout(context).apply{
        contentDescription="안내창 위아래로 이동";isClickable=true;isFocusable=true;setOnClickListener{move()}
        addView(View(context).apply{
            background=GradientDrawable().apply{
                setColor(Foundation.Outline)
                cornerRadius=context.dp(Foundation.GuideGripHeightDp)/2f
            }
            importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
        },LayoutParams(context.dp(Foundation.GuideGripWidthDp),context.dp(Foundation.GuideGripHeightDp),Gravity.CENTER))
    }
    init{addView(handle,LayoutParams(LayoutParams.MATCH_PARENT,context.dp(Foundation.HeaderTouchDp)));onHandle(handle)}
    fun markerCenter():Float{val point=IntArray(2);handle.getLocationOnScreen(point);return point[0]+handle.width/2f}
}
