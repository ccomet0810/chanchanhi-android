package dev.ccomet.chanchanhi04.qa

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.KeyguardManager
import android.app.UiAutomation
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.aplassistmvp0.accessibility.AccessibilityTreeParser
import dev.ccomet.chanchanhi04.BuildConfig
import dev.ccomet.chanchanhi04.MainActivity
import dev.ccomet.chanchanhi04.platform.AppRuntime
import kotlinx.coroutines.runBlocking
import dev.ccomet.chanchanhi04.agent.*
import dev.ccomet.chanchanhi04.setup.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Read the live system picker without selecting any role, granting access, or storing its contents. */
@RunWith(AndroidJUnit4::class)
class AssistantPickerDeviceTest {
    @Test fun locateInstalledPracticeAppInSystemPicker(){
        assumeTrue(InstrumentationRegistry.getArguments().getString("runAssistantPicker")=="true")
        val runner=InstrumentationRegistry.getInstrumentation()
        val app=runner.targetContext
        assumeTrue(BuildConfig.BUILD_TYPE=="practice" && app.packageName.endsWith(".practice"))
        check(!app.getSystemService(KeyguardManager::class.java).isKeyguardLocked)
        val automation=runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val original=automation.serviceInfo.flags
        val actual=SetupPermissions.read(app)
        val name=app.packageManager.getApplicationLabel(app.applicationInfo).toString()
        val task=CapabilityGuideContext("test",name,app.packageName,false,SetupPermissions.settingsPackages(app))
        val host=Intent(app,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try{
            automation.serviceInfo=automation.serviceInfo.apply{
                flags=original or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                    AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
            }
            runner.runOnMainSync{AppRuntime.initialize(app)}
            app.startActivity(host)
            val readyBy=SystemClock.uptimeMillis()+10000
            while(automation.rootInActiveWindow?.packageName?.toString()!=app.packageName &&
                SystemClock.uptimeMillis()<readyBy)Thread.sleep(120)
            automation.waitForIdle(300,6000)
            // Instrumentation restarts the app, so an enabled service may still be binding.
            val lifecycleDeadline=SystemClock.uptimeMillis()+2200
            while(actual.screen && AppRuntime.service==null && SystemClock.uptimeMillis()<lifecycleDeadline)Thread.sleep(150)
            val service=AppRuntime.service
            check(AppRuntime.loop.state.value.phase in setOf(Phase.IDLE,Phase.STOPPED,Phase.COMPLETE))
            check(SetupPermissions.openDestination(app,SetupRequirement.ASSISTANT)==SettingsDestination.REQUESTED)
            val deadline=SystemClock.uptimeMillis()+6000
            while(automation.rootInActiveWindow?.packageName?.toString() !in task.settingsPackages &&
                SystemClock.uptimeMillis()<deadline)Thread.sleep(100)
            automation.waitForIdle(400,6000)
            for(page in 0..1){
                val root=checkNotNull(automation.rootInActiveWindow)
                val pkg=root.packageName.toString()
                check(pkg in task.settingsPackages){"System picker not visible"}
                if(service!=null){
                    val live=runBlocking { service.observe() }
                    assertEquals(pkg,live.packageName)
                    val instruction=checkNotNull(AssistantPicker.guide(task,live,actual))
                    if(pkg in AssistantPicker.controllers)assertEquals(name,live.elements.single{it.id==instruction.nodeId}.label)
                    assertEquals(GuideSource.ASSISTANT_PICKER,instruction.guideSource)
                    runner.sendStatus(0,Bundle().apply{putString("stream","Verified target using connected accessibility service\n")})
                }
                val viewport=Rect().also(root::getBoundsInScreen)
                val tree=AccessibilityTreeParser().parse(root)
                val nodes=tree.allNodes.filter{n->n.visibleToUser&&!n.password&&
                    n.bounds.right>0&&n.bounds.bottom>0&&n.bounds.left<viewport.right&&n.bounds.top<viewport.bottom}
                val elements=nodes.take(400).map{n->
                    Element(n.id,n.path,n.viewIdResourceName,n.className?.substringAfterLast('.')?:"View",
                        n.displayLabel,n.bounds,n.enabled,n.visibleToUser,n.clickable,n.editable,n.scrollable,
                        n.hasInput,n.checked,n.selected,n.stateDescription,display=ElementDisplay(n.text,n.contentDescription,n.parentPath))
                }
                val screen=Observation(1,pkg,root.windowId,1,1,viewport.width(),viewport.height(),
                    !tree.truncated&&nodes.size==elements.size,elements,nodes.size-elements.size)
                runner.sendStatus(0,Bundle().apply{
                    putString("stream","page=$page owner=$pkg complete=${screen.complete} nodes=${elements.size} radios=${elements.count{it.role=="RadioButton"}} target=${elements.count{it.label==name}} toolbar=${elements.count{it.resource?.endsWith("collapsing_toolbar")==true}}\n")
                })
                val call=checkNotNull(AssistantPicker.guide(task,screen,actual)){"System opened a different page"}
                assertEquals(GuideSource.ASSISTANT_PICKER,call.guideSource)
                val target=elements.single{it.id==call.nodeId}
                if(pkg=="com.android.settings"&&page==0&&target.resource=="android:id/title"&&
                    target.label in listOf("Default digital assistant app","기본 디지털 어시스턴트 앱")){
                    var n=root.findAccessibilityNodeInfosByViewId("android:id/title").single{it.text?.toString()==target.label}
                    while(!n.isClickable)n=checkNotNull(n.parent)
                    check(!n.isCheckable && n.className.toString().endsWith("Layout"))
                    check(n.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
                    runner.sendStatus(0,Bundle().apply{putString("stream","Verified intermediate settings preference\n")})
                    val pickerBy=SystemClock.uptimeMillis()+7000
                    while(SystemClock.uptimeMillis()<pickerBy){
                        val active=automation.rootInActiveWindow
                        if(active?.packageName?.toString() in AssistantPicker.controllers &&
                            active?.findAccessibilityNodeInfosByViewId("android:id/title")?.any{it.text?.toString()==name}==true)break
                        Thread.sleep(160)
                    }
                    automation.waitForIdle(600,6000)
                    continue
                }
                assertEquals(name,target.label)
                runner.sendStatus(0,Bundle().apply{putString("stream","Verified title and exact app row in Android's accessibility tree\n")})
                break
            }
            assertEquals(actual,SetupPermissions.read(app))
        }finally{
            automation.serviceInfo=automation.serviceInfo.apply{flags=original}
            app.startActivity(host)
        }
    }
}
