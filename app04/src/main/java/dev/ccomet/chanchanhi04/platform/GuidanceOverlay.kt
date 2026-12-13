package dev.ccomet.chanchanhi04.platform

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.graphics.Rect
import android.net.Uri
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.core.view.doOnPreDraw
import com.example.aplassistmvp0.accessibility.NodeBounds
import dev.ccomet.chanchanhi04.VoiceInputActivity
import dev.ccomet.chanchanhi04.agent.*
import dev.ccomet.chanchanhi04.setup.VisualSetupAvoidance
import dev.ccomet.chanchanhi04.setup.VisualSetupPlacement
import dev.ccomet.chanchanhi04.setup.CapabilityTaskContext
import dev.ccomet.chanchanhi04.setup.waitingForAssistantChoice
import dev.ccomet.chanchanhi04.ui.*
import kotlin.math.abs

/** Keep both values readable and leave the remaining space above Save for the pointing hand. */
internal fun AgentState.gallerySavePlacement(safeTop:Int, safeBottom:Int, height:Int, gap:Int):VisualSetupPlacement? {
    val call = pending ?: return null
    if (phase != Phase.GUIDING || call.guideSource != GuideSource.GALLERY_ROUTINE || call.action != Action.TAP) return null
    val page = screen?.takeIf { it.packageName == GalleryRoutineGuide.PACKAGE } ?: return null
    val save = page.elements.singleOrNull { it.id == call.nodeId && it.visible && it.galleryCaption == "저장" } ?: return null
    val gallery = page.elements.singleOrNull { it.visible && it.galleryCaption == "갤러리" } ?: return null
    val rotation = page.elements.singleOrNull {
        it.visible && it.galleryCaption.let { text -> text == "자동 회전" || text == "자동회전" }
    } ?: return null
    val top = maxOf(safeTop, maxOf(gallery.bounds.bottom, rotation.bounds.bottom) + gap)
    if (top + height > minOf(safeBottom, save.bounds.top - gap)) return null
    return VisualSetupPlacement(top,height,true)
}

/** Native accessibility windows. Only the thinking backdrop intercepts touches outside controls. */
class GuidanceOverlay(private val context: Context,private val measured:(Map<String,Any?>)->Unit = {}) {
    private data class PanelAnchor(val top:Boolean,val offset:Int) {
        fun viewTop(screenHeight:Int,panelHeight:Int)=if(top)offset else screenHeight-offset-panelHeight
    }
    private val wm = context.getSystemService(WindowManager::class.java)
    private fun dp(value: Int) = (value*context.resources.displayMetrics.density).toInt()
    private var panel: NativeGuidanceWindow? = null
    private var params: WindowManager.LayoutParams? = null
    private var focus: GestureFocusView? = null
    private var focusParams:WindowManager.LayoutParams?=null
    private var commands=emptyList<Pair<NativeActionButton,WindowManager.LayoutParams>>()
    private var commandsAtBottom=false
    private var compactTyping=false
    private var typingCollapsed=false
    private var imeVisible=false
    private var dockAfterKeyboardChange=false
    private var menu:View?=null
    private var key = ""
    private var atTop = false
    private var preferredAnchor:PanelAnchor?=null
    private var snappedCallId:String?=null
    private var draggingPanel=false
    private var panelHeightLimit:Int?=null
    private var measuringUnconstrained=false
    private var avoidanceLimited=false
    private var lastSafeArea:Pair<Int,Int>?=null
    private val hiddenReasons=mutableSetOf<String>()
    private val hidden get()=hiddenReasons.isNotEmpty()
    private var inputMode = false
    private var compactUi=false
    private var target: NodeBounds? = null
    private var state = AgentState()
    private var builtQuestion:Pair<String,String?>?=null
    private var assistantPathShown=false
    private val thinking get()=!inputMode&&state.phase==Phase.THINKING
    private val highlightActive get()=state.phase==Phase.PAUSED && target!=null ||
        state.phase==Phase.GUIDING&&(target!=null||state.pending?.action in setOf(Action.NOTIFICATIONS,Action.QUICK_SETTINGS))

    fun render(value: AgentState) {
        val previous=state
        if(value.phase!=Phase.PAUSED||value.sessionId!=previous.sessionId)assistantPathShown=false
        state = value; inputMode = false
        // Android owns the decision. Remove even the backdrop and floating controls so
        // neither a bottom sheet nor a centered system dialog can be obscured.
        if (value.waitingForAssistantChoice || value.phase in setOf(Phase.IDLE,Phase.STOPPED)) { close(); return }
        compactUi=InterfaceMode.read(context)==InterfaceMode.COMPACT
        val visibleTarget=value.screen?.let{GestureMapping.visibleBounds(value.target,it.width,it.height)}
        val targetChanged=target!=visibleTarget
        target=visibleTarget
        val displayed=if(thinking)value.thinkingMessage()else value.message
        val newKey = "${value.sessionId}:${value.phase}:${value.pending?.callId}:${value.readIssue}:$compactUi:$displayed"
        // Observations can change while the card and the highlighted geometry stay identical.
        if(newKey==key&&!targetChanged&&previous.pending==value.pending&&
            previous.screen?.width==value.screen?.width&&previous.screen?.height==value.screen?.height&&
            previous.screen?.windowId==value.screen?.windowId)return
        drawBackdrop(value)
        positionCommands()
        if (newKey != key) {
            dismissMenu();key = newKey
            val samePraise=previous.phase==Phase.THINKING&&previous.stepFeedback==StepFeedback.PRAISE&&value.phase==Phase.COMPLETE&&!value.routineReturn
            build(value,animate=!samePraise)
        }
        else if(targetChanged)restorePanelHeight()
        avoidTarget()
        reportPosition()
    }
    fun showInput() {
        val running = AppRuntime.loop.state.value
        if (running.phase !in setOf(Phase.IDLE,Phase.STOPPED,Phase.COMPLETE)) { render(running); return }
        inputMode = true; key = "input"; state = AgentState(); target=null
        compactUi=InterfaceMode.read(context)==InterfaceMode.COMPACT
        removeCommands()
        drawBackdrop(state)
        build(state)
    }
    private fun button(value:String,glyph:Glyph=Glyph.NEXT,primary:Boolean=false,action:()->Unit)=
        NativeActionButton(context,value,glyph,if(primary)ActionStyle.PRIMARY else ActionStyle.SECONDARY,action)
    private fun build(value: AgentState,recreateWindow:Boolean=false,animate:Boolean=true) {
        val previousGoal=if(inputMode)panel?.findViewWithTag<EditText>("guide-goal") else null
        val goalExpanded=(previousGoal?.parent as? View)?.visibility==View.VISIBLE
        val question=(value.sessionId to value.pending?.callId).takeIf{value.phase==Phase.QUESTION}
        val previousAnswer=if(question!=null&&builtQuestion==question)panel?.findViewWithTag<EditText>("guide-answer")else null
        val answerExpanded=previousAnswer?.visibility==View.VISIBLE
        val answerFocused=previousAnswer?.hasFocus()==true
        builtQuestion=question
        if(recreateWindow)removePanel()
        val box = nativeGuidancePanel(context,if(compactUi)Foundation.PanelPaddingDp else Foundation.GuidePanelPaddingDp)
        var confirmation:NativeActionButton?=null
        if (inputMode) {
            box.addView(nativeGuidanceMessage(context,"무엇을 도와드릴까요?",compactUi))
            box.addView(button("말로 요청하기",Glyph.MIC){voice()})
            val writing=SpacedColumn(context).apply{visibility=if(goalExpanded)View.VISIBLE else View.GONE}
            val input = nativeTextInput(context,"하고 싶은 일").apply {tag="guide-goal";setText(previousGoal?.text?.toString().orEmpty())}
            writing.addView(input)
            writing.addView(button("안내 시작",primary=true) {
                val goal=input.text.toString().trim()
                if(goal.isNotEmpty()){hideKeyboard(input);AppRuntime.start(goal)}
            })
            lateinit var write:NativeActionButton
            write=button("글로 입력하기",Glyph.WRITE){write.visibility=View.GONE;writing.visibility=View.VISIBLE;focusEditor(input)}
            if(goalExpanded)write.visibility=View.GONE
            box.addView(write)
            box.addView(writing)
        } else if (value.routineReturn) {
            box.addRoutineReturn(value.message, value.phase == Phase.COMPLETE, compactUi) {
                val active = AppRuntime.loop.state.value
                if (active.sessionId == value.sessionId && active.routineReturn) AppRuntime.finishGuide()
            }
        } else {
            box.addView(when(value.phase){
                Phase.THINKING -> if(value.stepFeedback==StepFeedback.PRAISE)nativeGuidancePraise(context,compactUi)
                    else nativeGuidanceStatus(context,value.thinkingMessage(),compactUi)
                Phase.COMPLETE -> nativeGuidancePraise(context,compactUi)
                Phase.ERROR -> nativeGuidanceMessage(context,"안내를 이어가지 못했어요.",compactUi)
                else -> nativeGuidanceMessage(context,value.message,compactUi)
            })
            when(value.phase) {
                Phase.QUESTION -> {
                    value.pending?.options?.forEach { option -> box.addView(button(option) { AppRuntime.loop.answer(option) }) }
                    val alternatives=SpacedColumn(context)
                    alternatives.addView(button("말로 답하기",Glyph.MIC){voice()})
                    val answer = nativeTextInput(context,"답변").apply {tag="guide-answer";setText(previousAnswer?.text?.toString().orEmpty());visibility=if(answerExpanded)View.VISIBLE else View.GONE}
                    val submit=button("답변 보내기",Glyph.SEND,primary=true){val text=answer.text.toString();if(text.isNotBlank()){hideKeyboard(answer);AppRuntime.loop.answer(text)}}.apply{visibility=if(answerExpanded)View.VISIBLE else View.GONE}
                    lateinit var write:NativeActionButton
                    write=button("글로 답하기",Glyph.WRITE){write.visibility=View.GONE;answer.visibility=View.VISIBLE;submit.visibility=View.VISIBLE;focusEditor(answer)}
                    if(answerExpanded)write.visibility=View.GONE
                    alternatives.addView(write)
                    alternatives.addView(answer);alternatives.addView(submit)
                    if(value.pending?.options?.isNotEmpty()==true){
                        alternatives.visibility=if(answerExpanded)View.VISIBLE else View.GONE
                        lateinit var other:NativeActionButton
                        other=button("다른 답변",Glyph.WRITE){other.visibility=View.GONE;alternatives.visibility=View.VISIBLE}
                        if(answerExpanded)other.visibility=View.GONE
                        box.addView(other)
                    }
                    box.addView(alternatives)
                    if(answerFocused)answer.post{focusEditor(answer)}
                }
                Phase.GUIDING -> if(needsConfirmation(value.pending)){
                    val label=if(value.pending?.action==Action.INPUT)"입력했어요" else "했어요"
                    confirmation=button(label,Glyph.CHECK,primary=true){AppRuntime.loop.userFinished()}
                }
                Phase.OPEN_APP -> box.addView(button("열었어요",Glyph.CHECK,primary=true) { AppRuntime.loop.userFinished() })
                Phase.PAUSED -> {
                    // Do not send the user back to the same protected chooser or cover a
                    // system confirmation with a control that looks like an approval.
                    val assistant=AppRuntime.canOpenAssistantRecoverySettings(value)
                    val automatic = value.readIssue == "reading_text" || value.target != null
                    if(!automatic && assistant){
                        if(assistantPathShown){
                            box.addView(button("기본 앱 설정 열기",Glyph.SETTINGS){AppRuntime.openAssistantRecoverySettings()})
                        }else{
                            box.addView(button("앱 목록이 안 보여요",Glyph.INFO){
                                if(AppRuntime.loop.state.value==value&&AppRuntime.canOpenAssistantRecoverySettings(value)){
                                    assistantPathShown=true
                                    val label=context.packageManager.getApplicationLabel(context.applicationInfo).toString()
                                    AppRuntime.loop.pause(CapabilityTaskContext.findAssistant(label))
                                    AppRuntime.loop.repeat()
                                }
                            })
                        }
                    }
                    if(!automatic)box.addView(button("화면 다시 확인",Glyph.REPEAT,primary=!assistant) { AppRuntime.resumeGuidance() })
                }
                Phase.ERROR -> box.addView(button("다시 시도하기",primary=true) { AppRuntime.resumeGuidance() })
                Phase.COMPLETE -> when {
                    AppRuntime.setupRequirement!=null ->
                        box.addView(button("찬찬히로 돌아가기",Glyph.NEXT,primary=true){AppRuntime.verifySetupStep()})
                    !dev.ccomet.chanchanhi04.BuildConfig.NAMED_PARTICIPANTS &&
                        AppRuntime.study.state.value.phase==dev.ccomet.chanchanhi04.study.StudyPhase.TASK ->
                        box.addView(button("설문으로 돌아가기",Glyph.NEXT,primary=true){AppRuntime.finishGuide()})
                    else -> box.addView(button("닫기",Glyph.CLOSE,primary=true){AppRuntime.finishGuide()})
                }
                else -> Unit
            }
        }
        if(inputMode)box.addView(button("닫기",Glyph.CLOSE){close()})
        val focusable = inputMode || value.phase == Phase.QUESTION
        val flags = (if (focusable) WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        val existing=panel
        if(existing!=null){
            params?.let{it.flags=flags;it.width=panelWidth()}
            existing.replaceBody(box,animate=animate&&!hidden&&existing.isShown,confirmation=confirmation)
            existing.thinkingSurface(thinking)
            restorePanelHeight()
            return
        }
        val header=NativeSheetHeader(context,{atTop=!atTop;snap()},::attachDrag)
        val p = WindowManager.LayoutParams(panelWidth(),
            -2,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,flags,PixelFormat.TRANSLUCENT).apply {
            val anchor=preferredAnchor?:PanelAnchor(atTop,offset(atTop))
            gravity = panelGravity(anchor.top)
            y = anchor.offset; softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            setTitle("${context.getString(dev.ccomet.chanchanhi04.R.string.app_name)} 안내")
            if(android.os.Build.VERSION.SDK_INT>=30) setFitInsetsTypes(0)
        }
        val scroll=nativeGuidanceWindow(context,header,box,confirmation){panelHeightLimit?:safeHeight()}
        scroll.thinkingSurface(thinking)
        if(compactTyping)updateCompactPanel(scroll)
        panel = scroll; params = p
        scroll.setOnApplyWindowInsetsListener { view, insets ->
            view.post { if(panel===view) safeInsetsChanged() }
            insets
        }
        scroll.addOnLayoutChangeListener {_,_,_,_,_,_,_,_,_->avoidTarget();reportPosition()}
        wm.addView(scroll,p)
        if(hidden) scroll.visibility = View.INVISIBLE
        else if(animate)scroll.animateEntrance()
        scroll.post { avoidTarget();reportPosition() }
    }
    private fun panelWidth():Int {
        val shadow=Foundation.PanelShadowInsetDp
        return (screenWidth()-dp((Foundation.PagePaddingDp-shadow)*2)).coerceAtMost(dp(Foundation.MaxWidthDp+shadow*2)).coerceAtLeast(1)
    }
    private fun needsConfirmation(call:ToolCall?):Boolean {
        if(call?.region!=null&&call.nodeId==null)return true
        return when(call?.action){
            Action.INPUT,Action.DOUBLE_TAP,Action.DRAG,Action.HOLD_DRAG,Action.ADJUST,Action.ZOOM_IN,Action.ZOOM_OUT->true
            else->false
        }
    }
    private fun positionCommands(){
        if(inputMode)return
        if (state.routineReturn) { removeCommands(); return }
        val creating=commands.isEmpty()
        if(creating){
            val settings=NativeActionButton(context,"설정",Glyph.SETTINGS,ActionStyle.GUIDE_CHROME){showMenu()}
            val end=nativeEndGuidanceButton(context){AppRuntime.finishGuide()}
            commands=listOf(settings,end).map{view->
                view to overlayParams(-2,-2,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,view.label)
            }
        }
        val rowWidth=(screenWidth()-dp(Foundation.PagePaddingDp*2)).coerceIn(1,dp(Foundation.MaxWidthDp))
        val side=(screenWidth()-rowWidth)/2
        val buttonSpace=(rowWidth-dp(Foundation.GapDp)).coerceAtLeast(2)
        val labelWidths=commands.map{it.first.comfortableWidth()}
        val equalWidth=labelWidths.max().takeIf{it<=buttonSpace/2}
        val iconsOnly=compactUi||labelWidths.sum()>buttonSpace
        val iconButtonWidth=dp(Foundation.HeaderTouchDp).coerceAtMost(buttonSpace/2)
        val margin=dp(Foundation.PagePaddingDp)
        val top=systemOffset(true)+margin
        val height=commandHeight()
        // Keep the top-right swipe cue clear of the floating end button.
        commandsAtBottom=highlightActive&&(state.pending?.action==Action.QUICK_SETTINGS ||
            target?.let{it.top<top+height+dp(Foundation.FocusCutoutPaddingDp)&&it.bottom>top}==true)
        val y=if(commandsAtBottom)systemOffset(false)+margin else top
        commands.forEachIndexed{index,(view,p)->
            val gravity=(if(commandsAtBottom)Gravity.BOTTOM else Gravity.TOP) or (if(index==0)Gravity.LEFT else Gravity.RIGHT)
            view.showIconOnly(iconsOnly)
            view.visibility=if(hidden||compactTyping)View.INVISIBLE else View.VISIBLE
            val width=if(iconsOnly)iconButtonWidth else equalWidth?:labelWidths[index]
            val changed=p.gravity!=gravity||p.width!=width||p.y!=y||p.x!=side
            p.gravity=gravity;p.width=width;p.y=y;p.x=side
            if(creating){
                view.addOnLayoutChangeListener{_,_,_,_,_,_,oldTop,_,oldBottom->if(view.height!=oldBottom-oldTop)safeInsetsChanged()}
                wm.addView(view,p)
            } else if(changed)wm.updateViewLayout(view,p)
        }
    }
    private fun commandHeight()=maxOf(dp(Foundation.HeaderTouchDp),commands.maxOfOrNull{it.first.height}?:0)
    private fun compactCommands():Pair<NativeActionButton,NativeActionButton>{
        lateinit var settings:NativeActionButton
        settings=NativeActionButton(context,"설정",Glyph.SETTINGS,ActionStyle.GUIDE_CHROME){showMenu(settings,aboveAnchor=true)}
        val end=nativeEndGuidanceButton(context){AppRuntime.finishGuide()}
        settings.showIconOnly(true,compact=true)
        end.showIconOnly(true,compact=true)
        return settings to end
    }
    private fun updateCompactPanel(window:NativeGuidanceWindow){
        if(!compactTyping){window.compactConfirmation(null);return}
        val toggle=NativeActionButton(context,if(typingCollapsed)"안내 보기" else "안내 접기",
            if(typingCollapsed)Glyph.INFO else Glyph.BACK,ActionStyle.PAGE){
            dismissMenu()
            typingCollapsed=!typingCollapsed
            updateCompactPanel(window)
            restorePanelHeight()
        }
        val confirm=button("입력했어요",Glyph.CHECK,primary=true){AppRuntime.loop.userFinished()}.apply{fitCompactCaption()}
        window.compactConfirmation(compactCommands(),toggle,confirm,typingCollapsed)
    }
    private fun dismissMenu(){
        val current=menu?:return
        menu=null
        wm.removeViewImmediate(current)
    }
    private fun showMenu(anchor:View?=commands.firstOrNull()?.first,aboveAnchor:Boolean=commandsAtBottom){
        if(menu!=null){dismissMenu();return}
        val menuAnchor=anchor?:return
        val entries=nativeGuidancePanel(context,Foundation.HeadingGapDp).apply{
            addView(NativeActionButton(context,"다시 듣기",Glyph.REPEAT,ActionStyle.TEXT){dismissMenu();AppRuntime.loop.repeat()})
            addView(NativeActionButton(context,"오류 신고",Glyph.REPORT,ActionStyle.TEXT){dismissMenu();reportIssue()})
            if(state.phase==Phase.GUIDING&&!needsConfirmation(state.pending)){
                addView(NativeActionButton(context,"했어요",Glyph.CHECK,ActionStyle.TEXT){dismissMenu();AppRuntime.loop.userFinished()})
            }
        }
        val width=minOf(dp(Foundation.GuideMenuMaxWidthDp),screenWidth()-dp(Foundation.PagePaddingDp*2)).coerceAtLeast(1)
        val location=IntArray(2).also(menuAnchor::getLocationOnScreen)
        val gap=dp(Foundation.HeadingGapDp)
        val available=if(aboveAnchor)location[1]-systemOffset(true)-gap
            else screenHeight()-systemOffset(false)-location[1]-menuAnchor.height-gap
        val viewport=object:ScrollView(context){
            override fun onTouchEvent(event:MotionEvent):Boolean {
                if(event.actionMasked==MotionEvent.ACTION_OUTSIDE){dismissMenu();return true}
                return super.onTouchEvent(event)
            }
            override fun dispatchKeyEvent(event:KeyEvent):Boolean {
                if(event.keyCode==KeyEvent.KEYCODE_BACK){
                    if(event.action==KeyEvent.ACTION_UP)dismissMenu()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply{
            addView(entries)
            measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(available.coerceAtLeast(1),View.MeasureSpec.AT_MOST))
        }
        val flags=WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        val p=overlayParams(width,viewport.measuredHeight,flags,"안내 설정 메뉴").apply{
            gravity=Gravity.TOP or Gravity.LEFT
            x=location[0]
            y=if(aboveAnchor)location[1]-gap-height else location[1]+menuAnchor.height+gap
        }
        wm.addView(viewport,p)
        menu=viewport
    }
    private fun reportIssue(){
        val address="ccomet0810@gmail.com"
        val draft=Intent(Intent.ACTION_SENDTO,Uri.parse("mailto:$address?subject=${Uri.encode("찬찬히 오류 신고")}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try{
            context.startActivity(draft)
            if(state.phase in setOf(Phase.THINKING,Phase.GUIDING,Phase.QUESTION,Phase.OPEN_APP)){
                AppRuntime.loop.pause("오류 신고를 작성한 뒤 안내를 이어갈 수 있어요.")
            }
        }catch(_:ActivityNotFoundException){
            Toast.makeText(context,"이메일 앱을 열 수 없어요. $address 로 신고해주세요.",Toast.LENGTH_LONG).show()
        }
    }
    private fun hideKeyboard(view: View) { context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(view.windowToken,0); view.clearFocus() }
    private fun focusEditor(input:EditText){input.post{if(input.isAttachedToWindow&&input.isShown){input.requestFocus();context.getSystemService(InputMethodManager::class.java).showSoftInput(input,InputMethodManager.SHOW_IMPLICIT)}}}
    private fun voice() {
        panel?.let(::hideKeyboard)
        context.startActivity(Intent(context,VoiceInputActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    private fun attachDrag(handle: View) {
        var startY = 0f; var initial = 0
        handle.setOnTouchListener { _, event ->
            val p = params ?: return@setOnTouchListener false
            val box=panel?:return@setOnTouchListener false
            when(event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startY=event.rawY;initial=windowPosition(box)[1];draggingPanel=false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val delta = event.rawY-startY
                    if(abs(delta)>dp(5)) draggingPanel = true
                    if(!draggingPanel)return@setOnTouchListener true
                    val top=offset(true);val bottom=(screenHeight()-offset(false)-box.height).coerceAtLeast(top)
                    p.gravity=panelGravity(true)
                    p.y=(initial+delta.toInt()).coerceIn(top,bottom)
                    wm.updateViewLayout(box,p);reportPosition();true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if(draggingPanel) {
                        draggingPanel=false
                        dockAfterKeyboardChange=false
                        atTop=p.y+box.height/2<screenHeight()/2
                        preferredAnchor=PanelAnchor(atTop,if(atTop)p.y else (screenHeight()-p.y-box.height).coerceAtLeast(0))
                        avoidTarget();reportPosition()
                    }
                    else if(event.actionMasked == MotionEvent.ACTION_UP) handle.performClick()
                    true
                }
                else -> false
            }
        }
    }
    private fun snap() {
        dockAfterKeyboardChange=false
        val p = params ?: return
        snappedCallId=state.pending?.callId
        preferredAnchor=null
        p.gravity = panelGravity(atTop)
        p.y = offset(atTop); panel?.let { wm.updateViewLayout(it,p) }
        restorePanelHeight()
        reportPosition()
    }
    private fun panelGravity(top:Boolean)=(if(top)Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL
    private fun windowPosition(view:View):IntArray {
        val point=IntArray(2).also(view::getLocationOnScreen)
        val p=params
        // Full-screen overlay coordinates are relative to the bottom edge in this gravity.
        if(p!=null&&(p.gravity and Gravity.VERTICAL_GRAVITY_MASK)==Gravity.BOTTOM)point[1]=screenHeight()-p.y-view.height
        return point
    }
    private fun screenWidth()=if(android.os.Build.VERSION.SDK_INT>=30)wm.currentWindowMetrics.bounds.width()else context.resources.displayMetrics.widthPixels
    private fun screenHeight()=if(android.os.Build.VERSION.SDK_INT>=30)wm.currentWindowMetrics.bounds.height()else context.resources.displayMetrics.heightPixels
    private fun offset(top:Boolean):Int {
        val system=systemOffset(top)
        return if(!compactTyping&&commands.isNotEmpty()&&top!=commandsAtBottom)system+dp(Foundation.PagePaddingDp*2)+commandHeight() else system
    }
    private fun systemOffset(top:Boolean):Int {
        if(android.os.Build.VERSION.SDK_INT>=30) {
            val metrics=wm.currentWindowMetrics
            val insets=metrics.windowInsets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            if(top)return insets.top
            return maxOf(dp(8),insets.bottom,imeBottomInset())
        }
        @Suppress("DEPRECATION") val insets=panel?.rootWindowInsets
        @Suppress("DEPRECATION")
        if(top)return maxOf(dp(24),insets?.systemWindowInsetTop?:dp(48))
        @Suppress("DEPRECATION") return maxOf(dp(8),insets?.systemWindowInsetBottom?:dp(32),imeBottomInset())
    }
    private fun safeHeight()=(screenHeight()-offset(true)-offset(false)).coerceAtLeast(1)
    private fun keyboardBounds(windows:List<AccessibilityWindowInfo> = (context as? AccessibilityService)?.windows.orEmpty()):Rect?=
        windows.firstOrNull{it.type==AccessibilityWindowInfo.TYPE_INPUT_METHOD}
            ?.let{Rect().also(it::getBoundsInScreen)}?.takeUnless{it.isEmpty}
    private fun imeBottomInset():Int {
        val keyboard=keyboardBounds()?.let{(screenHeight()-it.top).coerceAtLeast(0)}?:0
        if(android.os.Build.VERSION.SDK_INT<30)return keyboard
        val type=WindowInsets.Type.ime()
        val root=panel?.rootWindowInsets?.getInsets(type)?.bottom?:0
        return maxOf(keyboard,root,wm.currentWindowMetrics.windowInsets.getInsets(type).bottom)
    }
    private fun updateTypingCue(){
        val view=focus?:return
        val windows=(context as? AccessibilityService)?.windows.orEmpty()
        val keyboard=keyboardBounds(windows)
        val editorKeyboardVisible=keyboard!=null&&isTargetEditorFocused(windows)
        view.updateKeyboard(keyboard,editorKeyboardVisible)
        val compact=keyboard!=null&&editorKeyboardVisible&&keyboard.top-systemOffset(true)<dp(Foundation.CompactContentHeightDp)
        if(compactTyping!=compact){
            compactTyping=compact
            typingCollapsed=compact
            dismissMenu()
            panel?.let(::updateCompactPanel)
        }
    }
    private fun isTargetEditorFocused(windows:List<AccessibilityWindowInfo>):Boolean{
        val field=target?:return false
        if(state.phase!=Phase.GUIDING||state.pending?.action!=Action.INPUT)return false
        val editor=windows.firstOrNull{it.id==state.screen?.windowId}?.root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val editorBounds=editor?.takeIf{it.isEditable}?.let{Rect().also(it::getBoundsInScreen)}
        return editorBounds?.contains((field.left+field.right)/2,(field.top+field.bottom)/2)==true
    }
    private fun restorePanelHeight() {
        panelHeightLimit=null
        val view=panel?:return
        val layout=params?:return
        layout.height=WindowManager.LayoutParams.WRAP_CONTENT
        wm.updateViewLayout(view,layout)
        view.requestLayout()
        if(measuringUnconstrained)return
        measuringUnconstrained=true
        // Use the new height after compact controls or keyboard bounds have changed.
        // The old height can fit neither side of a target and force the wrong anchor.
        view.doOnPreDraw {
            if(panel===view){
                measuringUnconstrained=false
                avoidTarget()
                reportPosition()
            }
        }
    }
    fun safeInsetsChanged() {
        if(panel==null&&commands.isEmpty())return
        val keyboardNow=imeBottomInset()>0
        if(imeVisible!=keyboardNow){
            imeVisible=keyboardNow
            dockAfterKeyboardChange=true
            preferredAnchor=null
        }
        updateTypingCue()
        if(commands.isNotEmpty())positionCommands()
        val area=offset(true) to (screenHeight()-offset(false))
        if(lastSafeArea!=area){lastSafeArea=area;restorePanelHeight()}
        avoidTarget()
        reportPosition()
    }
    private fun avoidTarget() {
        val box = panel ?: return
        val p=params?:return
        if(box.height==0||draggingPanel||measuringUnconstrained) return
        val location=windowPosition(box)
        val height=screenHeight()
        val safeTop=offset(true);val safeBottom=(height-offset(false)).coerceAtLeast(safeTop+1)
        val desiredTop=if(dockAfterKeyboardChange)safeBottom-box.height
            else preferredAnchor?.viewTop(height,box.height)?:location[1]
        val rect=target?.takeIf{it.right>location[0]&&it.left<location[0]+box.width}
        val gap=dp(when{
            typingCollapsed->Foundation.HeadingGapDp
            rect!=null&&state.phase==Phase.GUIDING->Foundation.GuideTargetGapDp
            else->Foundation.GapDp
        })
        val minimum=box.minimumReadableHeight().coerceAtMost(box.height)
        val targetPlacement=VisualSetupAvoidance.place(safeTop,safeBottom,box.height,desiredTop,rect?.top,rect?.bottom,gap,minimum)
        val handPlacement=if(rect!=null&&preferredAnchor==null&&state.pending?.action==Action.TAP){
            val reach=dp(Foundation.FocusHandReachDp)
            val center=(rect.top+rect.bottom)/2
            val above=center+reach>height&&center>reach
            val handTop=if(above)minOf(rect.top,center-reach)else rect.top
            val handBottom=if(above)rect.bottom else maxOf(rect.bottom,center+reach)
            val primaryBottom=box.primaryActionBottom()?:box.height
            VisualSetupAvoidance.place(safeTop,safeBottom,box.height,desiredTop,handTop,handBottom,gap)
                .takeIf{it.avoidsTarget&&it.height>=minOf(primaryBottom,targetPlacement.height)}
        }else null
        val review=if(rect!=null && preferredAnchor==null && state.pending?.callId!=snappedCallId)
            state.gallerySavePlacement(safeTop,safeBottom,box.height,gap)
                ?.takeIf { !compactUi || desiredTop < it.top } else null
        val placement=review?:handPlacement?.takeIf{it.height>=minimum}?:targetPlacement
        avoidanceLimited=!placement.avoidsTarget
        val heightChanged=placement.height<box.height
        if(heightChanged){panelHeightLimit=placement.height;p.height=placement.height;box.requestLayout()}
        // Keep the current edge through a pure resize. Re-anchor only when the panel has to move.
        if(dockAfterKeyboardChange||(placement.top!=location[1]&&(rect!=null||preferredAnchor!=null)))
            atTop=placement.top+placement.height/2<(safeTop+safeBottom)/2
        val gravity=panelGravity(atTop)
        val y=if(atTop)placement.top else (height-placement.top-placement.height).coerceAtLeast(0)
        if(p.gravity!=gravity||p.y!=y||heightChanged) {
            p.gravity=gravity;p.y=y
            wm.updateViewLayout(box,p)
        }
    }
    private fun overlayParams(width:Int,height:Int,flags:Int,title:String)=WindowManager.LayoutParams(
        width,height,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        flags or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT
    ).apply{
        setTitle("찬찬히 $title")
        if(android.os.Build.VERSION.SDK_INT>=30)setFitInsetsTypes(0)
    }
    private fun backdropFlags():Int {
        val block=thinking&&hiddenReasons.all{it=="capture"}
        return WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            (if(block)0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
    }
    private fun drawBackdrop(value:AgentState) {
        val view=focus?:GestureFocusView(context,::reportPosition).also{
            val p=overlayParams(-1,-1,backdropFlags(),"화면 강조").apply{gravity=Gravity.TOP or Gravity.LEFT}
            focus=it;focusParams=p
            wm.addView(it,p)
        }
        // A one-shot local hint is visual only. The agent remains paused throughout.
        val visual = if (value.phase==Phase.PAUSED && value.target!=null)
            value.copy(phase=Phase.GUIDING,pending=ToolCall("local-text",Tool.GUIDE,"",action=Action.TAP))
        else value
        view.target(visual,inputMode)
        updateTypingCue()
        updateBackdropVisibility()
    }
    private fun updateBackdropVisibility(){
        val view=focus?:return
        val p=focusParams?:return
        val flags=backdropFlags()
        if(p.flags!=flags){p.flags=flags;wm.updateViewLayout(view,p)}
        view.showEffects(!hidden)
        val block=flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE==0
        view.visibility=if(hidden&&!block)View.INVISIBLE else View.VISIBLE
    }
    /** An observed activation stops the demonstration; the agent separately verifies the result. */
    fun onInteraction(event:UserInteraction,eventBounds:NodeBounds){
        val call=state.pending?:return;val screen=state.screen?:return;val b=state.target?:return
        if(state.phase!=Phase.GUIDING||event.packageName!=screen.packageName||event.windowId!=screen.windowId)return
        val node=screen.elements.firstOrNull{it.bounds==b}
        val bound=if(event.path!=null&&node!=null)event.path==node.path||event.path.startsWith(node.path+"/") else
            event.resource!=null&&event.resource==node?.resource&&screen.elements.count{it.resource==event.resource}==1
        val visual=call.region!=null&&!eventBounds.isEmpty&&eventBounds.left<=b.left+(b.right-b.left)/2&&eventBounds.right>b.left+(b.right-b.left)/2&&eventBounds.top<=b.top+(b.bottom-b.top)/2&&eventBounds.bottom>b.top+(b.bottom-b.top)/2
        if((bound||visual)&&event.kind in setOf("click","long_click","scroll","focus","text","selected"))focus?.dismiss()
    }
    private fun hideFor(reason:String,value:Boolean) {
        if(value)hiddenReasons.add(reason)else hiddenReasons.remove(reason)
        if(hidden)dismissMenu()
        val visibility=if(hidden)View.INVISIBLE else View.VISIBLE
        panel?.visibility=visibility
        commands.forEach{it.first.visibility=if(compactTyping)View.INVISIBLE else visibility}
        updateBackdropVisibility()
        reportPosition()
    }
    fun setHidden(value:Boolean)=hideFor("capture",value)
    fun setVoiceHidden(value:Boolean)=hideFor("voice",value)
    fun setHostHidden(value:Boolean)=hideFor("host",value)
    fun setSuppressed(value:Boolean)=hideFor("settings",value)
    fun configurationChanged() {
        // Wait for a fresh observation before restoring any screen-coordinate demonstration.
        dismissMenu()
        target=null
        focus?.target(state.copy(target=null,screen=null),inputMode)
        if(panel!=null){
            removeCommands()
            positionCommands()
            panelHeightLimit=null
            build(state,recreateWindow=true)
        }
    }
    private var reportPosted=false
    /** Report the laid-out size and its position in screen coordinates. */
    fun reportPosition(){
        if(reportPosted)return
        reportPosted=true
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            reportPosted=false
            val view=panel;val position=view?.let(::windowPosition)?:IntArray(2)
            if(view?.isShown==true && view.isAttachedToWindow &&
                view.width>0 && view.height>0 && AppRuntime.initialized){
                val run=AppRuntime.experiment.state.value
                if(run?.phase=="active"&&run.current.guidedAtMs!=null&&run.current.guideShownAtMs==null&&
                    (state.phase==Phase.GUIDING || (state.phase==Phase.PAUSED && state.target!=null)))
                    AppRuntime.experiment.guideShownFor(state.sessionId)
            }
            focus?.exclusion(view?.takeIf{it.isShown}?.let{NodeBounds(position[0],position[1],position[0]+it.width,position[1]+it.height)})
            measured(mapOf("visible" to (view?.isShown==true && view.isAttachedToWindow),
                "panel" to view?.let{listOf(position[0],position[1],position[0]+it.width,position[1]+it.height)},
                "gesture" to focus?.diagnostics(),"hiddenReasons" to hiddenReasons.sorted(),"phase" to state.phase.name.lowercase(),
                "callId" to state.pending?.callId,"instruction" to state.message,"target" to target,"anchor" to if(atTop)"top"else"bottom",
                "avoidanceLimited" to avoidanceLimited,"heightLimit" to panelHeightLimit,"viewport" to viewportDiagnostics()))
        }
    }
    fun diagnostics():Map<String,Any?> {
        val position=panel?.let(::windowPosition)?:IntArray(2)
        return mapOf("phase" to state.phase.name,"attached" to (panel?.isAttachedToWindow==true),
            "chromeAttached" to (focus?.isAttachedToWindow==true || commands.any { it.first.isAttachedToWindow } || menu?.isAttachedToWindow==true),
            "shown" to (panel?.isShown==true),"width" to (panel?.width ?: 0),"height" to (panel?.height ?: 0),"hidden" to hidden,
            "gesture" to focus?.diagnostics(),"top" to position[1],"bottom" to position[1]+(panel?.height ?: 0),"highlightAttached" to (highlightActive&&focus?.isAttachedToWindow==true),
            "anchor" to if(atTop)"top" else "bottom","avoidanceLimited" to avoidanceLimited,
            "imeVisible" to imeVisible,"safeBottom" to (screenHeight()-offset(false)),
            "typingCollapsed" to typingCollapsed,"viewport" to viewportDiagnostics())
    }
    private fun viewportDiagnostics():Map<String,Any?> {
        val window=panel?:return emptyMap()
        val scroll=window.scrollViewport;val viewport=window.viewportBounds();val header=window.headerBounds()
        return mapOf("top" to viewport.top,"bottom" to viewport.bottom,"height" to viewport.height().coerceAtLeast(0),
            "headerTop" to header.top,"headerBottom" to header.bottom,
            "contentHeight" to (scroll.getChildAt(0)?.height?:0),"scrollY" to scroll.scrollY,
            "canScrollForward" to scroll.canScrollVertically(1),"canScrollBackward" to scroll.canScrollVertically(-1),
            "withinWindow" to (viewport.top>=header.bottom&&viewport.bottom<=window.height-window.paddingBottom))
    }
    private fun removePanel() { panel?.let { runCatching { wm.removeViewImmediate(it) } }; panel = null; params = null; measuringUnconstrained=false }
    private fun removeCommands(){
        dismissMenu()
        commands.forEach{(button,_)->runCatching{wm.removeViewImmediate(button)}}
        commands=emptyList()
    }
    private fun removeChrome(){
        removeCommands()
        focus?.let{runCatching{wm.removeViewImmediate(it)};it.release()}
        focus=null;focusParams=null
    }
    fun close() {
        removePanel();removeChrome();key="";target=null;preferredAnchor=null;draggingPanel=false
        panelHeightLimit=null;avoidanceLimited=false;lastSafeArea=null;inputMode=false
        compactTyping=false;typingCollapsed=false;imeVisible=false;dockAfterKeyboardChange=false
    }

}
