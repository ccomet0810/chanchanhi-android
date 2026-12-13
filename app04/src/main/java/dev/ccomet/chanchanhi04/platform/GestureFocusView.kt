package dev.ccomet.chanchanhi04.platform

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieDrawable
import com.example.aplassistmvp0.accessibility.NodeBounds
import dev.ccomet.chanchanhi04.agent.*
import dev.ccomet.chanchanhi04.ui.Foundation
import kotlinx.coroutines.*

/** Displays the scrim and gesture independently of the controls and the agent's progress. */
internal class GestureFocusView @JvmOverloads constructor(context:Context,private val changed:()->Unit={}):View(context){
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var load:Job?=null
    private val drawable=LottieDrawable().apply{callback=this@GestureFocusView;repeatCount=LottieDrawable.INFINITE;speed=Foundation.GestureSpeed}
    private val density get()=resources.displayMetrics.density
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE}
    private val scrimPaint=Paint()
    private val glowPaint=Paint()
    private val origin=IntArray(2)
    private val rectangle=RectF()
    private val cutout=Path()
    private var bounds:NodeBounds?=null
    private var cue:GestureCue?=null
    private var signature=""
    private var outlineDrawMs:Long?=null
    private var callId:String?=null
    private var sessionId = ""
    private var dismissed=false
    private var ready=false
    private var failed=false
    private var outline=true
    private var thinking=false
    private var guidanceVisible=false
    private var drawEffects=true
    private var scrimAlpha=0
    private var scrimTarget=0
    private var scrimAnimator:ValueAnimator?=null
    private var exclusion:NodeBounds?=null
    private var keyboard:Rect?=null
    private var typing=false
    init{importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS;isClickable=false;isFocusable=false}
    fun target(value:AgentState,requestInput:Boolean=false){
        sessionId = value.sessionId
        val call=value.pending;val screen=value.screen
        if(callId!=call?.callId){callId=call?.callId;dismissed=false}
        thinking=value.phase==Phase.THINKING
        guidanceVisible=requestInput||value.phase !in setOf(Phase.IDLE,Phase.STOPPED)
        bounds=if(value.phase==Phase.GUIDING&&screen!=null)GestureMapping.visibleBounds(value.target,screen.width,screen.height)else null
        val next=if(value.phase==Phase.GUIDING&&screen!=null)GestureMapping.resolve(call?.action,bounds,screen.width,screen.height,call?.gesturePath)else null
        cue=next;outline=next?.outline?:true
        val key="${callId}:${value.target}:$next:${screen?.width}:${screen?.height}:$density"
        if(signature!=key){
            signature=key;outlineDrawMs=null;load?.cancel();drawable.cancelAnimation();drawable.clearComposition();ready=false;failed=false
            if(next!=null&&screen!=null)load=scope.launch{
                val result=withContext(Dispatchers.Default){runCatching{
                    val source=context.assets.open("gestures/${next.asset}.json").bufferedReader().use{it.readText()}
                    val json=GestureRetargeter.build(source,next,screen.width,screen.height,density)
                    LottieCompositionFactory.fromJsonStringSync(json,null).let{it.value?:throw(it.exception?:IllegalArgumentException("Invalid gesture asset"))}
                }}
                if(signature!=key)return@launch
                result.onSuccess{
                    drawable.setComposition(it)
                    // The composition uses screen pixels. The overlay may be shorter than the display.
                    drawable.setBounds(0,0,screen.width,screen.height)
                    ready=true;updatePlayback()
                }.onFailure{failed=true}
                invalidate();changed()
            }
        }
        updateScrim();updatePlayback();invalidate()
    }
    private val highlightedBounds get()=bounds?.takeIf{outline}
    private fun updateScrim(){
        val alpha=when{
            thinking->Foundation.ThinkingScrimAlpha
            guidanceVisible->Foundation.FocusScrimAlpha
            else->0
        }
        if(alpha==scrimTarget)return
        scrimTarget=alpha
        scrimAnimator?.cancel()
        if(!drawEffects||!isShown||!ValueAnimator.areAnimatorsEnabled()){
            scrimAlpha=alpha;invalidate();return
        }
        scrimAnimator=ValueAnimator.ofInt(scrimAlpha,alpha).apply{
            duration=Foundation.GuideTransitionMs
            addUpdateListener{scrimAlpha=it.animatedValue as Int;invalidate()}
            start()
        }
    }
    fun dismiss(){if(dismissed)return;dismissed=true;drawable.cancelAnimation();invalidate();changed()}
    fun exclusion(value:NodeBounds?){if(exclusion!=value){exclusion=value;invalidate()}}
    fun updateKeyboard(value:Rect?,editingTarget:Boolean){
        if(keyboard==value&&typing==editingTarget)return
        keyboard=value
        typing=editingTarget
        updatePlayback();invalidate()
    }
    fun showEffects(value:Boolean){
        if(drawEffects==value)return
        drawEffects=value
        if(!value){scrimAnimator?.cancel();scrimAlpha=scrimTarget}
        updatePlayback();invalidate()
    }
    override fun onTouchEvent(event:MotionEvent):Boolean=thinking
    private fun updatePlayback(){
        if(!ready)return
        if(!isShown||!drawEffects||dismissed||typing){drawable.pauseAnimation();return}
        if(!ValueAnimator.areAnimatorsEnabled()){drawable.pauseAnimation();drawable.progress=.42f}
        else if(!drawable.isAnimating)drawable.resumeAnimation()
    }
    override fun onVisibilityChanged(changedView:View,visibility:Int){super.onVisibilityChanged(changedView,visibility);if(isAttachedToWindow)updatePlayback()}
    override fun onAttachedToWindow(){super.onAttachedToWindow();updatePlayback()}
    override fun onDetachedFromWindow(){drawable.pauseAnimation();super.onDetachedFromWindow()}
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
        super.onSizeChanged(w,h,oldw,oldh)
        if(w<=0||h<=0)return
        scrimPaint.shader=LinearGradient(
            0f,0f,w*.32f,h.toFloat(),
            intArrayOf(Foundation.GuideScrimTop,Foundation.GuideScrimMiddle,Foundation.GuideScrimBottom),
            floatArrayOf(0f,.58f,1f),Shader.TileMode.CLAMP)
        glowPaint.shader=RadialGradient(w*.88f,h*.15f,w*.93f,
            Foundation.GuideScrimGlow,Foundation.GuideScrimGlowEdge,Shader.TileMode.CLAMP)
    }
    override fun verifyDrawable(who:Drawable)=who===drawable||super.verifyDrawable(who)
    override fun onDraw(canvas:Canvas){
        super.onDraw(canvas)
        if(!drawEffects)return
        getLocationOnScreen(origin)
        val highlight=highlightedBounds
        val radius=Foundation.FocusRadiusDp*density
        if(highlight!=null){
            rectangle.set((highlight.left-origin[0]).toFloat(),(highlight.top-origin[1]).toFloat(),
                (highlight.right-origin[0]).toFloat(),(highlight.bottom-origin[1]).toFloat())
            val padding=Foundation.FocusCutoutPaddingDp*density
            rectangle.inset(-padding,-padding)
        }
        if(scrimAlpha>0){
            val save=canvas.save()
            if(highlight!=null){
                cutout.rewind()
                cutout.addRoundRect(rectangle,radius,radius,Path.Direction.CW)
                canvas.clipOutPath(cutout)
            }
            keyboard?.let{canvas.clipOutRect(it.left-origin[0].toFloat(),it.top-origin[1].toFloat(),
                it.right-origin[0].toFloat(),it.bottom-origin[1].toFloat())}
            scrimPaint.alpha=scrimAlpha
            canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),scrimPaint)
            glowPaint.alpha=scrimAlpha*2/3
            canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),glowPaint)
            canvas.restoreToCount(save)
        }
        if(highlight!=null){
            paint.color=Foundation.Surface
            paint.strokeWidth=(Foundation.FocusStrokeDp+2*Foundation.FocusHaloDp)*density
            canvas.drawRoundRect(rectangle,radius,radius,paint)
            paint.color=Foundation.GuideHighlight;paint.strokeWidth=Foundation.FocusStrokeDp*density
            canvas.drawRoundRect(rectangle,radius,radius,paint)
            if (outlineDrawMs == null && isShown) {
                outlineDrawMs = SystemClock.elapsedRealtime()
                val drawnSession = sessionId
                if (FirstGuideTiming.firstDraw(drawnSession) && android.os.Build.VERSION.SDK_INT >= 29 && isHardwareAccelerated) {
                    viewTreeObserver.registerFrameCommitCallback { FirstGuideTiming.frameCommitted(drawnSession) }
                }
            }
        }
        if(!ready||dismissed||typing)return
        val save=canvas.save()
        exclusion?.let{canvas.clipOutRect(it.left-origin[0].toFloat(),it.top-origin[1].toFloat(),it.right-origin[0].toFloat(),it.bottom-origin[1].toFloat())}
        keyboard?.let{canvas.clipOutRect(it.left-origin[0].toFloat(),it.top-origin[1].toFloat(),it.right-origin[0].toFloat(),it.bottom-origin[1].toFloat())}
        canvas.translate(-origin[0].toFloat(),-origin[1].toFloat());drawable.draw(canvas);canvas.restoreToCount(save)
    }
    fun diagnostics():Map<String,Any?> = mapOf("asset" to cue?.asset,"ready" to ready,"running" to drawable.isAnimating,"dismissed" to dismissed,"failed" to failed,"reducedMotion" to !ValueAnimator.areAnimatorsEnabled(),"outlineDrawMs" to outlineDrawMs,
        "target" to bounds?.let{listOf(it.left,it.top,it.right,it.bottom)},"window" to listOf(origin[0],origin[1],width,height),"typing" to typing)
    fun release(){scrimAnimator?.cancel();load?.cancel();scope.cancel();drawable.cancelAnimation();drawable.clearComposition();drawable.callback=null}
}
