package dev.ccomet.chanchanhi04.qa

import android.app.KeyguardManager
import android.app.UiAutomation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.aplassistmvp0.accessibility.NodeBounds
import dev.ccomet.chanchanhi04.MainActivity
import dev.ccomet.chanchanhi04.agent.*
import dev.ccomet.chanchanhi04.platform.AppRuntime
import dev.ccomet.chanchanhi04.ui.Foundation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Actual accessibility window over a public fixture; no AI action or participant answer. */
@RunWith(AndroidJUnit4::class)
class OverlayViewportDeviceTest {
    private val i=InstrumentationRegistry.getInstrumentation()
    private val context=i.targetContext
    private lateinit var automation:UiAutomation
    private fun ui(block:()->Unit)=i.runOnMainSync(block)
    private fun await(message:String,condition:()->Boolean){val until=SystemClock.uptimeMillis()+10000;while(SystemClock.uptimeMillis()<until){if(condition())return;Thread.sleep(100)};error(message)}
    private fun nodes():List<AccessibilityNodeInfo>{
        automation.clearCache();val result=mutableListOf<AccessibilityNodeInfo>()
        fun visit(node:AccessibilityNodeInfo?){node?:return;result+=node;repeat(node.childCount){visit(node.getChild(it))}}
        automation.windows.forEach{visit(it.root)};return result
    }
    private fun bounds(node:AccessibilityNodeInfo)=Rect().also{node.getBoundsInScreen(it)}
    private fun capture(name:String){Thread.sleep(250);automation.takeScreenshot()?.let{bitmap->
        File(context.getExternalFilesDir(null),"overlay-viewport-checks/$name.png").apply{parentFile?.mkdirs()}.outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
    }}
    @Test fun shortenedGuidanceAndQuestionWindowsKeepTheirButtonsReachable(){
        assumeTrue(InstrumentationRegistry.getArguments().getString("runOverlayBounds")=="true")
        check(!context.getSystemService(KeyguardManager::class.java).isKeyguardLocked){"Owner must unlock the phone"}
        automation=i.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        automation.serviceInfo=automation.serviceInfo.apply{flags=flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS}
        ui{AppRuntime.initialize(context)}
        check(AppRuntime.loop.state.value.phase in setOf(Phase.IDLE,Phase.STOPPED,Phase.COMPLETE)){"Do not interrupt an active guide"}
        fun shell(command:String)=automation.executeShellCommand(command).use{android.os.ParcelFileDescriptor.AutoCloseInputStream(it).use{stream->stream.readBytes().toString(Charsets.UTF_8).trim()}}
        val component=context.packageName+"/dev.ccomet.chanchanhi04.platform.ScreenService"
        val enabled=shell("settings get secure enabled_accessibility_services")
        check(component in enabled.split(':')){"Screen service must already be approved"}
        // Instrumentation restarts the app process, which can leave an approved
        // service unbound. Restore the exact existing grant list after rebinding.
        if(AppRuntime.service==null){
            try{shell("settings put secure enabled_accessibility_services "+enabled.split(':').filter{it!=component}.joinToString(":").ifEmpty{"null"});Thread.sleep(350)}
            finally{shell("settings put secure enabled_accessibility_services $enabled")}
        }
        await("Approved screen service must be connected"){AppRuntime.service!=null}
        val service=AppRuntime.service!!;val owner=AppRuntime.study.state.value
        try{
            i.context.startActivity(Intent(i.context,PublicFixtureActivity::class.java).putExtra("dynamic",false).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            await("Public fixture missing"){automation.rootInActiveWindow?.packageName?.toString()==i.context.packageName}
            val screen=runBlocking{service.observe()}
            val display=context.resources.displayMetrics
            val target=NodeBounds(0,display.heightPixels/2,display.widthPixels,display.heightPixels/2+display.heightPixels/10)
            val question="‘디지털 어시스턴트 앱’ 아래에 Google이 보이는 항목을 눌렀을 때 어떤 화면이 나타나나요?"
            for(phase in listOf(Phase.GUIDING,Phase.QUESTION)){
                val call=if(phase==Phase.QUESTION)ToolCall("public-question",Tool.ASK_USER,"공개 화면 배치 검사",question=question,options=listOf("앱 선택 목록이 열림","화면이 바뀌지 않음","다른 화면이 열림"))
                    else ToolCall("public-guide",Tool.GUIDE,"공개 화면 배치 검사",action=Action.TAP,instruction="‘디지털 어시스턴트 앱’을 눌러주세요.")
                ui{service.suppressGuidance(false);service.render(AgentState("public-viewport",phase,"공개 화면 배치 검사",if(phase==Phase.QUESTION)question else call.instruction!!,pending=call,screen=screen,target=target))}
                await("Overlay instruction missing"){nodes().any{it.isVisibleToUser&&it.text?.toString()==if(phase==Phase.QUESTION)question else call.instruction}}
                capture("${phase.name.lowercase()}-start")
                val handle=nodes().first{it.contentDescription?.toString()=="안내창 위아래로 이동"&&it.isVisibleToUser}
                val fixedHandle=bounds(handle)
                assertTrue("Fixed handle must remain an interactive movement control",handle.isClickable)
                val diagnostics=service.overlayDiagnostics();val geometry=diagnostics["viewport"]as Map<*,*>
                assertEquals("Viewport escapes the overlay's measured border",true,geometry["withinWindow"])
                File(context.getExternalFilesDir(null),"overlay-viewport-checks/${phase.name.lowercase()}-geometry.json").apply{parentFile?.mkdirs()}.writeText(org.json.JSONObject(diagnostics).toString(2))
                if(phase==Phase.QUESTION){
                    fun more()=nodes().firstOrNull{it.isVisibleToUser&&it.isEnabled&&it.text?.toString()=="설명 이어 읽기"}
                    fun scrollState():Map<*,*> {
                        var metrics:Map<*,*> = emptyMap<String,Any>()
                        ui{metrics=service.overlayDiagnostics()["viewport"] as Map<*,*>}
                        return metrics
                    }
                    await("Overflow must expose a labelled button without a swipe"){more()!=null}
                    repeat(10){
                        val metrics=scrollState()
                        if(metrics["canScrollForward"]!=true)return@repeat
                        val next=more()?:return@repeat
                        val before=metrics["scrollY"] as Int
                        val hit=bounds(next)
                        shell("input tap ${hit.centerX()} ${hit.centerY()}")
                        await("More button at $hit must advance the visible contents from $before"){
                            (scrollState()["scrollY"] as Int)>before
                        }
                    }
                }
                await("End action must be visible after scrolling"){nodes().any{it.text?.toString()=="안내 종료"&&it.isVisibleToUser}}
                capture("${phase.name.lowercase()}-end")
                val finalHandle=nodes().first{it.contentDescription?.toString()=="안내창 위아래로 이동"&&it.isVisibleToUser}
                assertEquals("Body scrolling moved the handle",fixedHandle,bounds(finalHandle))
                val finalState=service.overlayDiagnostics();val finalGeometry=finalState["viewport"]as Map<*,*>
                assertEquals(geometry["headerTop"],finalGeometry["headerTop"])
                assertEquals(geometry["headerBottom"],finalGeometry["headerBottom"])
                assertEquals(true,finalGeometry["withinWindow"])
                val top=finalState["top"]as Int
                val viewport=Rect(0,top+(finalGeometry["top"]as Int),display.widthPixels,top+(finalGeometry["bottom"]as Int))
                val end=bounds(nodes().first{it.text?.toString()=="안내 종료"&&it.isVisibleToUser})
                assertTrue("End guidance must stay above the scrollable card",end.bottom<=viewport.top)
                if(phase==Phase.QUESTION){
                    val choice=bounds(nodes().first{it.isVisibleToUser&&it.text?.toString()=="다른 화면이 열림"})
                    assertTrue("The choice must stay inside the guide card",Rect.intersects(viewport,choice))
                }
            }
            ui{service.render(AgentState())}
            fun publicButton(label:String)=nodes().firstOrNull{it.isVisibleToUser&&it.isClickable&&it.text?.toString()==label}
            i.context.startActivity(Intent(i.context,PublicFixtureActivity::class.java).putExtra("decisionFixture",true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            await("Public Settings search fixture missing"){publicButton("설정 검색")!=null&&publicButton("공지사항")!=null}
            val observed=runBlocking{service.observe()}
            val search=observed.elements.single{it.label=="설정 검색"&&it.clickable}
            assertTrue("The full-width button must be grounded within the display: ${search.bounds}",
                search.bounds.left in 0 until observed.width/10&&
                    search.bounds.right in (observed.width-observed.width/10)..observed.width)
            val searchBounds=bounds(publicButton("설정 검색")!!)
            val otherBounds=bounds(publicButton("공지사항")!!)
            val displayBounds=bounds(publicButton("화면 표시")!!)
            // Sample away from the text, outline and animated fingertip.
            fun brightness(rect:Rect):Int=automation.takeScreenshot()!!.let{bitmap->
                val pixel=bitmap.getPixel(rect.left+rect.width()/8,rect.centerY());bitmap.recycle()
                android.graphics.Color.red(pixel)+android.graphics.Color.green(pixel)+android.graphics.Color.blue(pixel)
            }
            capture("search-before")
            val searchBefore=brightness(searchBounds)
            val otherBefore=brightness(otherBounds)
            val displayBefore=brightness(displayBounds)
            val checking="바뀐 화면을 확인하고 있어요."
            fun thinking(feedback:StepFeedback?=null){
                ui{service.render(AgentState("public-viewport",Phase.THINKING,"공개 설정 검색 안내",checking,stepFeedback=feedback))}
            }
            fun visible(label:String)=nodes().any{it.isVisibleToUser&&it.text?.toString()==label}
            thinking()
            await("Thinking must dim background controls"){
                brightness(otherBounds)<otherBefore*.8&&brightness(displayBounds)<displayBefore*.8
            }
            capture("thinking")
            await("Thinking should only display its title"){visible("생각 중이에요")&&!visible(checking)}
            assertTrue("The waiting backdrop must leave the app behind it legible",brightness(otherBounds)>otherBefore*.6)
            shell("input tap ${otherBounds.centerX()} ${otherBounds.centerY()}")
            shell("input tap ${displayBounds.centerX()} ${displayBounds.centerY()}")
            assertNotNull("Thinking backdrop let a tap through",publicButton("공지사항"))
            assertNotNull("Thinking backdrop let a tap through",publicButton("화면 표시"))
            thinking(StepFeedback.PRAISE)
            await("Step acknowledgement must be shown by itself"){visible("잘하셨어요!")&&!visible("생각 중이에요")&&!visible(checking)}
            capture("step-praise")
            thinking(StepFeedback.WAITING)
            await("Longer waits must replace the acknowledgement"){visible("잠시만 기다려주세요")&&!visible("잘하셨어요!")}
            capture("step-waiting")

            val longGuide="설정 목록에서 필요한 항목을 찾아주세요. ".repeat(5).trim()
            fun layout():Map<String,Any?>{
                var result=emptyMap<String,Any?>()
                ui{result=service.overlayDiagnostics()}
                return result
            }
            for(edge in listOf("bottom","top","bottom")){
                thinking()
                await("Thinking card missing before checking the $edge anchor"){visible("생각 중이에요")}
                if(layout()["anchor"]!=edge){
                    var grip:Rect?=null
                    await("The grip bounds must match the resized card before tapping"){
                        val card=layout()
                        val headerTop=(card["viewport"] as Map<*,*>)["headerTop"] as Int
                        val header=nodes().firstOrNull{it.contentDescription?.toString()=="안내창 위아래로 이동"&&it.isVisibleToUser}
                        grip=header?.let(::bounds)
                        grip?.top==(card["top"] as Int)+headerTop
                    }
                    val hit=checkNotNull(grip)
                    shell("input tap ${hit.centerX()} ${hit.centerY()}")
                    try{await("Tap must dock the card at $edge"){layout()["anchor"]==edge}}
                    catch(error:IllegalStateException){
                        capture("anchor-tap-failure")
                        throw IllegalStateException("${error.message}: hit=$hit, actual=${service.overlayDiagnostics()}",error)
                    }
                }
                Thread.sleep(250)
                val short=layout()
                ui{service.render(AgentState("public-viewport",Phase.GUIDING,"공개 크기 변경",longGuide,screen=observed))}
                await("Long instruction must increase the height"){
                    (layout()["height"] as Int)>(short["height"] as Int)+20
                }
                assertEquals("Growing moved the anchored $edge edge",short[edge],layout()[edge])
                thinking()
                await("Shorter state must shrink the card at $edge"){
                    visible("생각 중이에요")&&layout()["height"]==short["height"]
                }
                assertEquals("Shrinking moved the anchored $edge edge",short[edge],layout()[edge])
            }
            val tap=ToolCall("public-search-tap",Tool.GUIDE,"공개 설정 검색 안내",action=Action.TAP,instruction="‘설정 검색’을 눌러주세요.")
            ui{service.render(AgentState("public-viewport",Phase.GUIDING,"공개 설정 검색 안내",tap.instruction!!,
                pending=tap,screen=observed,target=search.bounds))}
            await("Search tap instruction missing"){nodes().any{it.isVisibleToUser&&it.text?.toString()==tap.instruction}}
            capture("search-tap")
            File(context.getExternalFilesDir(null),"overlay-viewport-checks/search-geometry.json").writeText(
                org.json.JSONObject(service.overlayDiagnostics()).apply{
                    put("buttonBounds",searchBounds.flattenToString())
                    put("screenWidth",observed.width)
                    put("screenHeight",observed.height)
                }.toString(2)
            )
            await("Tap highlight must leave the target bright and dim the rest of the screen"){
                brightness(searchBounds)==searchBefore&&brightness(otherBounds)<otherBefore-150
            }
            val placed=service.overlayDiagnostics()
            val gap=(Foundation.GapDp*display.density).toInt()
            val handBottom=searchBounds.centerY()+(Foundation.FocusHandReachDp*display.density).toInt()
            assertTrue("The panel must clear the button and the hand in this fixture",
                (placed["bottom"] as Int)<=searchBounds.top-gap||(placed["top"] as Int)>=maxOf(handBottom,searchBounds.bottom)+gap)
            assertNull("Ordinary tap instructions use a text-only card",publicButton("했어요"))
            val settings=bounds(publicButton("설정")!!)
            shell("input tap ${settings.centerX()} ${settings.centerY()}")
            capture("settings-menu")
            await("The settings menu must expose replay, reporting and manual confirmation"){
                listOf("다시 듣기","오류 신고","했어요").all{publicButton(it)!=null}
            }
            shell("input keyevent 4")
            await("The settings menu must dismiss with Back"){publicButton("다시 듣기")==null}
            shell("input tap ${otherBounds.centerX()} ${otherBounds.centerY()}")
            await("A tap in the dimmed area must reach the other button"){
                nodes().any{it.text?.toString()=="공지사항"&&!it.isClickable}
            }
            shell("input tap ${searchBounds.centerX()} ${searchBounds.centerY()}")
            await("The highlighted button must receive the real tap"){
                nodes().any{it.text?.toString()=="설정 검색"&&!it.isClickable}
            }
            val list=NodeBounds(0,observed.height*16/100,observed.width,observed.height*92/100)
            val listInstruction="목록에서 필요한 항목을 찾아 눌러주세요."
            ui{service.render(AgentState("public-viewport",Phase.GUIDING,"긴 목록 안내",listInstruction,
                pending=tap.copy(callId="public-list-tap",instruction=listInstruction),screen=observed,target=list))}
            await("An almost full-screen target must leave room to read the instruction"){
                val card=layout()
                val viewport=card["viewport"] as Map<*,*>
                val center=(list.top+list.bottom)/2
                visible(listInstruction)&&(viewport["height"] as Int)>=Foundation.GuideSp*display.scaledDensity&&
                    ((card["top"] as Int)>center||(card["bottom"] as Int)<center)
            }
            capture("large-target-readable")
            ui{service.render(AgentState("public-viewport",Phase.COMPLETE,"공개 설정 검색 안내","설정 검색을 열었어요."))}
            await("Verified completion must show praise and clear the highlight"){
                val visible=nodes().filter{it.isVisibleToUser}.map{it.text?.toString()}
                "잘하셨어요!" in visible&&"설정 검색을 열었어요." !in visible&&service.overlayDiagnostics()["highlightAttached"]==false
            }
            capture("complete")
            assertEquals(owner,AppRuntime.study.state.value)
        }finally{
            ui{service.render(AgentState())}
            context.startActivity(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        }
    }
}
