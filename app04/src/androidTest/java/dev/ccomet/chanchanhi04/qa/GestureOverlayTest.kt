package dev.ccomet.chanchanhi04.qa

import android.app.KeyguardManager
import android.app.UiAutomation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieDrawable
import com.example.aplassistmvp0.accessibility.NodeBounds
import dev.ccomet.chanchanhi04.MainActivity
import dev.ccomet.chanchanhi04.agent.*
import dev.ccomet.chanchanhi04.platform.AppRuntime
import dev.ccomet.chanchanhi04.platform.GestureFocusView
import dev.ccomet.chanchanhi04.ui.Foundation
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GestureOverlayTest {
    private val i=InstrumentationRegistry.getInstrumentation()
    private val context=i.targetContext
    private fun ui(block:()->Unit)=i.runOnMainSync(block)
    private fun await(message:String,condition:()->Boolean){val end=SystemClock.uptimeMillis()+12000;while(SystemClock.uptimeMillis()<end){if(condition())return;Thread.sleep(100)};error(message)}
    @Test fun allElevenRetargetedAssetsRenderDifferentNonemptyFrames(){
        val out=File(context.getExternalFilesDir(null),"gesture-checks").apply{mkdirs()}
        for(asset in GestureMapping.assets){
            val source=context.assets.open("gestures/$asset.json").bufferedReader().use{it.readText()}
            val cue=GestureCue(asset,ContactPoint(240f,220f),if(asset.startsWith("swipe")||asset in setOf("drag_drop","hold_drag"))ContactPoint(360f,420f)else ContactPoint(240f,220f))
            val parsed=LottieCompositionFactory.fromJsonStringSync(GestureRetargeter.build(source,cue,720,1280,2f),null)
            assertNull("$asset parse failed",parsed.exception);val drawable=LottieDrawable();drawable.setComposition(requireNotNull(parsed.value));drawable.setBounds(0,0,720,1280)
            val hand=Foundation.GestureHandSurface
            var hasHandColor=false
            val hashes=listOf(.18f,.5f,.74f).mapIndexed{index,progress->
                val bitmap=Bitmap.createBitmap(720,1280,Bitmap.Config.ARGB_8888);drawable.progress=progress;drawable.draw(Canvas(bitmap))
                val pixels=IntArray(720*1280);bitmap.getPixels(pixels,0,720,0,0,720,1280);assertTrue("$asset blank",pixels.count{it ushr 24>20}>200)
                if(index==1)File(out,"$asset.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
                hasHandColor=hasHandColor||pixels.any{pixel-> Color.alpha(pixel)==255&&
                    abs(Color.red(pixel)-Color.red(hand))<=1&&abs(Color.green(pixel)-Color.green(hand))<=1&&abs(Color.blue(pixel)-Color.blue(hand))<=1}
                pixels.contentHashCode().also{bitmap.recycle()}
            };assertTrue("$asset did not animate",hashes.distinct().size>1)
            assertTrue("$asset did not render the foundation hand fill",hasHandColor)
        }
    }
    @Test fun tapHandUsesScreenPixelsWhenTheOverlayIsShorterThanTheDisplay(){
        val target=NodeBounds(170,450,550,750)
        val screen=Observation(1,"fixture",1,1,1,720,1500,true,emptyList())
        lateinit var focus:GestureFocusView
        ui{
            focus=GestureFocusView(context)
            focus.measure(View.MeasureSpec.makeMeasureSpec(720,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(960,View.MeasureSpec.EXACTLY))
            focus.layout(0,0,720,960)
            focus.target(AgentState(phase=Phase.GUIDING,pending=ToolCall("tap",Tool.GUIDE,"fixture",action=Action.TAP),screen=screen,target=target))
        }
        try{
            await("Tap composition did not load"){
                var ready=false;ui{ready=focus.diagnostics()["ready"]==true};ready
            }
            val bitmap=Bitmap.createBitmap(720,960,Bitmap.Config.ARGB_8888)
            try {
                ui{focus.draw(Canvas(bitmap))}
                val tip=(540..660).firstOrNull{bitmap.getPixel(360,it)==Foundation.GestureHandOutline}
                assertTrue("Rendered fingertip should touch y=600, found $tip",tip!=null&&abs(tip-600)<16)
            }finally{bitmap.recycle()}
        }finally{ui{focus.release()}}
    }
    @Test fun physicalTouchPassesThroughAndStopsOnlyTheBoundDemonstration(){
        assumeTrue(InstrumentationRegistry.getArguments().getString("runPublicGestures")=="true")
        check(!context.getSystemService(KeyguardManager::class.java).isKeyguardLocked){"Owner must unlock the phone"}
        val automation=i.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        automation.serviceInfo=automation.serviceInfo.apply{flags=flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS}
        fun shell(command:String)=automation.executeShellCommand(command).use{android.os.ParcelFileDescriptor.AutoCloseInputStream(it).use{input->input.readBytes().toString(Charsets.UTF_8).trim()}}
        ui{AppRuntime.initialize(context);AppRuntime.loop.stop()}
        val component=context.packageName+"/dev.ccomet.chanchanhi04.platform.ScreenService";val enabled=shell("settings get secure enabled_accessibility_services");check(component in enabled.split(':'))
        if(AppRuntime.service==null){try{shell("settings put secure enabled_accessibility_services "+enabled.split(':').filter{it!=component}.joinToString(":").ifEmpty{"null"});Thread.sleep(500)}finally{shell("settings put secure enabled_accessibility_services $enabled")}}
        await("Approved service must rebind"){AppRuntime.service!=null}
        val service=AppRuntime.service!!
        try{
            i.context.startActivity(Intent(i.context,PublicFixtureActivity::class.java).putExtra("dynamic",false).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            await("Public fixture must be foreground"){automation.rootInActiveWindow?.packageName?.toString()==i.context.packageName};Thread.sleep(400)
            // Direct rendering stands in for an explicitly resumed guide. Settings suppression
            // intentionally survives leaving MainActivity and must not depend on test ordering.
            ui{service.suppressGuidance(false)}
            val screen=runBlocking{service.observe()};val button=screen.elements.first{it.label.replace("\n"," ")=="다음 단계"}
            fun show(action:Action,id:String){val call=ToolCall(id,Tool.GUIDE,"공개 손동작 검증",screen.id,button.id,action=action,instruction=if(action==Action.LONG_PRESS)"버튼을 길게 눌러주세요."else"다음 단계 버튼을 눌러주세요.",expectedChange="시험 결과 화면");ui{service.render(AgentState("public-gestures",Phase.GUIDING,"공개 손동작 검증",call.instruction!!,pending=call,screen=screen,target=button.bounds))}}
            fun motion()=service.overlayDiagnostics()["gesture"] as? Map<*,*>
            show(Action.LONG_PRESS,"hold")
            try{await("Long press Lottie must run"){motion()?.get("ready")==true&&motion()?.get("running")==true}}
            catch(error:IllegalStateException){throw IllegalStateException("${error.message}: ${service.overlayDiagnostics()}, screen=${screen.width}x${screen.height}",error)}
            Thread.sleep(800) // Capture the contact-hold segment, rather than the initial transparent frame.
            automation.takeScreenshot()?.let{b->File(context.getExternalFilesDir(null),"gesture-checks/overlay-long-press.png").apply{parentFile?.mkdirs()}.outputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it)};b.recycle()}
            ui{service.hostVisible(true)};await("Hidden overlays must stop consuming animation frames"){motion()?.get("running")==false};ui{service.hostVisible(false)}
            show(Action.TAP,"tap");await("Tap Lottie must run"){motion()?.get("asset")=="tap"&&motion()?.get("running")==true}
            // A different public row activation may not dismiss this button's demonstration.
            val row=screen.elements.first{it.label=="공개 목록 1"};ui{service.render(AgentState("public-gestures",Phase.GUIDING,"공개 손동작 검증","다음 단계 버튼을 눌러주세요.",pending=ToolCall("tap",Tool.GUIDE,"공개 검증",action=Action.TAP),screen=screen,target=button.bounds))}
            fun touch(x:Float,y:Float){val time=SystemClock.uptimeMillis();for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){val e=MotionEvent.obtain(time,SystemClock.uptimeMillis(),action,x,y,0);e.source=InputDevice.SOURCE_TOUCHSCREEN;check(automation.injectInputEvent(e,true));e.recycle();Thread.sleep(60)}}
            touch((row.bounds.left+row.bounds.right)/2f,(row.bounds.top+row.bounds.bottom)/2f);Thread.sleep(300);assertEquals(false,motion()?.get("dismissed"))
            touch((button.bounds.left+button.bounds.right)/2f,(button.bounds.top+button.bounds.bottom)/2f)
            await("Bound activation must dismiss hand animation"){motion()?.get("dismissed")==true};assertEquals(false,motion()?.get("running"))
            assertEquals("Animation must not advance agent state",Phase.STOPPED,AppRuntime.loop.state.value.phase)
            await("Real fixture must receive touch through the overlay"){runBlocking{service.observe()}.elements.any{it.label=="시험 결과 화면"}}
            val inputScreen=runBlocking{service.observe()};val input=inputScreen.elements.first{it.editable}
            ui{service.render(AgentState("public-input",Phase.GUIDING,"공개 입력 포커스 검증","내용을 입력해주세요.",pending=ToolCall("input",Tool.GUIDE,"공개 검증",action=Action.INPUT),screen=inputScreen,target=input.bounds))}
            val inputCenterY=(input.bounds.top+input.bounds.bottom)/2
            try{await("Input must show a tap cue and be clear of the instruction window"){
                val layout=service.overlayDiagnostics()
                motion()?.get("asset")=="tap"&&motion()?.get("running")==true&&
                    (inputCenterY<(layout["top"] as Int)||inputCenterY>=(layout["bottom"] as Int))
            }}catch(error:IllegalStateException){throw IllegalStateException("${error.message}: ${service.overlayDiagnostics()}",error)}
            shell("input tap ${(input.bounds.left+input.bounds.right)/2} $inputCenterY")
            try{await("Editing must open the keyboard and stop repeated tapping"){
                automation.windows.any{it.type==AccessibilityWindowInfo.TYPE_INPUT_METHOD}&&motion()?.get("running")==false
            }}catch(error:IllegalStateException){throw IllegalStateException("${error.message}: ${service.overlayDiagnostics()}",error)}
            val typingScreen=runBlocking{service.observe()};val editor=typingScreen.elements.first{it.editable}
            val instruction="‘연락처 검색 또는 번호 입력’에 메시지를 받을 사람의 이름이나 전화번호를 입력해주세요. 필요한 정보를 입력한 뒤 입력을 마쳐주세요. ".repeat(4)
            ui{service.render(AgentState("public-input",Phase.GUIDING,"공개 입력 검증",instruction,pending=ToolCall("already-editing",Tool.GUIDE,"공개 검증",action=Action.INPUT),screen=typingScreen,target=editor.bounds))}
            await("An already focused input must leave the keyboard clear and stop the hand"){
                motion()?.get("typing")==true&&motion()?.get("ready")==true&&motion()?.get("running")==false
            }
            fun buttonBounds(label:String):android.graphics.Rect?{
                fun find(node:android.view.accessibility.AccessibilityNodeInfo?):android.view.accessibility.AccessibilityNodeInfo?{
                    node?:return null
                    if(node.text?.toString()==label&&node.isVisibleToUser&&node.isEnabled)return node
                    for(index in 0 until node.childCount)find(node.getChild(index))?.let{return it}
                    return null
                }
                automation.clearCache()
                return automation.windows.firstNotNullOfOrNull{find(it.root)}?.let{android.graphics.Rect().also(it::getBoundsInScreen)}
            }
            fun captureTyping(name:String){
                automation.takeScreenshot()?.let{b->File(context.getExternalFilesDir(null),"gesture-checks/$name.png").apply{parentFile?.mkdirs()}.outputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it)};b.recycle()}
            }
            fun guideWindowBounds():android.graphics.Rect?{
                val title="${context.getString(dev.ccomet.chanchanhi04.R.string.app_name)} 안내"
                val window=automation.windows.firstOrNull{
                    it.type==AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY&&it.title?.toString()==title
                }?:return null
                return android.graphics.Rect().also(window::getBoundsInScreen)
            }
            await("The keyboard layout must expose one of its reading actions"){
                buttonBounds("안내 보기")!=null||buttonBounds("설명 이어 읽기")!=null
            }
            val compact=buttonBounds("안내 보기")!=null
            if(compact){
                await("Compact confirmation must clear the focused editor"){
                    val overlay=service.overlayDiagnostics()
                    val clearsEditor=(overlay["bottom"] as Int)<=editor.bounds.top||(overlay["top"] as Int)>=editor.bounds.bottom
                    val action=buttonBounds("입력했어요")
                    clearsEditor&&action!=null&&action.height()>=Foundation.HeaderTouchDp*context.resources.displayMetrics.density-1&&buttonBounds("안내 보기")!=null
                }
                captureTyping("overlay-typing-collapsed")
                val read=checkNotNull(buttonBounds("안내 보기"))
                shell("input tap ${read.centerX()} ${read.centerY()}")
                await("Typing instructions did not expand"){service.overlayDiagnostics()["typingCollapsed"]==false&&buttonBounds("안내 접기")!=null}
            }
            try{await("Long text must page while keeping confirmation visible"){
                buttonBounds("설명 이어 읽기")!=null&&buttonBounds("입력했어요")!=null
            }}catch(error:IllegalStateException){
                captureTyping("overlay-typing-failure")
                throw IllegalStateException("${error.message}: ${service.overlayDiagnostics()}, next=${buttonBounds("설명 이어 읽기")}, confirm=${buttonBounds("입력했어요")}",error)
            }
            Thread.sleep(300)
            assertNull("The first page has no previous content",buttonBounds("앞부분 읽기"))
            await("Reading and confirmation controls must settle into separate rows"){
                val reading=buttonBounds("설명 이어 읽기")
                val confirm=buttonBounds("입력했어요")
                reading!=null&&confirm!=null&&reading.bottom<=confirm.top
            }
            val confirmation=checkNotNull(buttonBounds("입력했어요"))
            val ime=android.graphics.Rect().also(automation.windows.first{it.type==AccessibilityWindowInfo.TYPE_INPUT_METHOD}::getBoundsInScreen)
            assertTrue("Confirmation must be fully visible above keyboard: $confirmation, keyboard: $ime",
                confirmation.bottom<=ime.top&&confirmation.height()>=(if(compact)Foundation.HeaderTouchDp else Foundation.TouchDp)*context.resources.displayMetrics.density-1)
            await("The rendered guide window must leave both the keyboard and the editor clear"){
                val window=guideWindowBounds()
                window!=null&&window.bottom<=ime.top&&
                    (window.bottom<=editor.bounds.top||window.top>=editor.bounds.bottom)
            }
            captureTyping("overlay-typing")
            val more=checkNotNull(buttonBounds("설명 이어 읽기"))
            shell("input tap ${more.centerX()} ${more.centerY()}")
            try{await("Description must advance while confirmation stays in place"){
                val scroll=service.overlayDiagnostics()["viewport"] as? Map<*,*>
                (scroll?.get("scrollY") as? Int ?: 0)>0&&buttonBounds("앞부분 읽기")!=null&&buttonBounds("입력했어요")==confirmation
            }}catch(error:IllegalStateException){
                captureTyping("overlay-typing-page-failure")
                throw IllegalStateException("${error.message}: ${service.overlayDiagnostics()}, tapped=$more, previous=${buttonBounds("앞부분 읽기")}, before=$confirmation, confirm=${buttonBounds("입력했어요")}",error)
            }
            if(compact){
                val collapse=checkNotNull(buttonBounds("안내 접기"))
                shell("input tap ${collapse.centerX()} ${collapse.centerY()}")
                await("The compact bar must show the editor again"){service.overlayDiagnostics()["typingCollapsed"]==true&&buttonBounds("안내 보기")!=null}
            }
            assertEquals(Phase.STOPPED,AppRuntime.loop.state.value.phase)
            shell("input keyevent 4")
            try{
                await("Closing the keyboard must redock the guide below the former IME top, clear of the target"){
                    val layout=service.overlayDiagnostics()
                    val window=guideWindowBounds()
                    val safeBottom=layout["safeBottom"] as Int
                    layout["imeVisible"]==false&&layout["anchor"]=="bottom"&&window!=null&&
                        automation.windows.none{it.type==AccessibilityWindowInfo.TYPE_INPUT_METHOD}&&
                        window.bottom>ime.top&&abs(window.bottom-safeBottom)<=context.resources.displayMetrics.density*8&&
                        (window.bottom<=editor.bounds.top||window.top>=editor.bounds.bottom)
                }
            }catch(error:IllegalStateException){
                captureTyping("overlay-redock-failure")
                throw IllegalStateException("${error.message}: ${service.overlayDiagnostics()}, window=${guideWindowBounds()}, editor=${editor.bounds}, keyboard=$ime",error)
            }
            Thread.sleep(250) // Capture after the keyboard's last frame has been composited.
            captureTyping("overlay-keyboard-closed")
            ui{service.render(AgentState(phase=Phase.PAUSED))};assertEquals(false,service.overlayDiagnostics()["highlightAttached"])
        }finally{
            ui{service.render(AgentState());AppRuntime.loop.stop()}
            i.context.startActivity(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        }
    }
}
