package dev.ccomet.chanchanhi04.qa

import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.app.UiAutomation
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.ccomet.chanchanhi04.BuildConfig
import dev.ccomet.chanchanhi04.MainActivity
import dev.ccomet.chanchanhi04.ScreenSetupHelp
import dev.ccomet.chanchanhi04.ScreenSetupHelpActivity
import dev.ccomet.chanchanhi04.agent.Phase
import dev.ccomet.chanchanhi04.platform.AppRuntime
import dev.ccomet.chanchanhi04.setup.PermissionLesson
import dev.ccomet.chanchanhi04.setup.SetupPermissions
import dev.ccomet.chanchanhi04.setup.SetupPhase
import dev.ccomet.chanchanhi04.ui.ChanchanhiTheme
import dev.ccomet.chanchanhi04.ui.ExperimentHelpPage
import dev.ccomet.chanchanhi04.ui.ExperimentTheme
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Exercise the handoff without changing any permission or choosing a system option. */
@RunWith(AndroidJUnit4::class)
class ExperimentPipDeviceTest {
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val app=instrumentation.targetContext
    private val motion get()=ValueAnimator.areAnimatorsEnabled()&&!app.getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled
    private fun ui(block:()->Unit)=instrumentation.runOnMainSync(block)
    private fun await(label:String,ready:()->Boolean){
        val end=SystemClock.elapsedRealtime()+10000
        while(SystemClock.elapsedRealtime()<end){
            if(ready())return
            Thread.sleep(100)
        }
        error(label)
    }

    // Capture only the helper. Other installed apps and the notification bar stay private.
    private fun frame(activity:ScreenSetupHelpActivity,name:String):ByteArray{
        val decor=activity.window.decorView
        val bitmap=Bitmap.createBitmap(decor.width,decor.height,Bitmap.Config.ARGB_8888)
        val done=CountDownLatch(1)
        var result=-1
        try{
            PixelCopy.request(activity.window,bitmap,{ result=it;done.countDown() },Handler(Looper.getMainLooper()))
            assertTrue(done.await(4,TimeUnit.SECONDS))
            assertEquals(PixelCopy.SUCCESS,result)
            val file=File(app.getExternalFilesDir(null),"experiment-pip/$name.png")
            file.parentFile?.mkdirs()
            file.outputStream().use{check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
            return file.readBytes()
        }finally{bitmap.recycle()}
    }

    @Test fun permissionDeclinedKeepsPlainSettingsAvailable(){
        assumeTrue(InstrumentationRegistry.getArguments().getString("checkDeniedPip")=="true"&&BuildConfig.DEBUG)
        check(ScreenSetupHelp.supported(app)&&!ScreenSetupHelp.allowed(app))
        check(!app.getSystemService(KeyguardManager::class.java).isKeyguardLocked)
        val auto=instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val hostMonitor=instrumentation.addMonitor(MainActivity::class.java.name,null,false)
        val main=Intent(app,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val settings=SetupPermissions.settingsPackages(app)
        fun click(label:String){
            fun find(n:AccessibilityNodeInfo):AccessibilityNodeInfo?{
                if(n.isVisibleToUser && (n.text?.toString()==label || n.contentDescription?.toString()==label))return n
                for(i in 0 until n.childCount){
                    val result=find(n.getChild(i)?:continue)
                    if(result!=null)return result
                }
                return null
            }
            await(label){
                val root=auto.rootInActiveWindow?:return@await false
                if(root.packageName?.toString()!=app.packageName)return@await false
                var n=find(root)?:return@await false
                while(!n.isClickable)n=n.parent?:return@await false
                n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
        }
        var host:MainActivity?=null
        try{
            app.startActivity(main)
            host=hostMonitor.waitForActivityWithTimeout(10000)as? MainActivity?:error("No host")
            await("Initial activity not ready"){host.hasWindowFocus()}
            ui{
                check(AppRuntime.experiment.state.value==null&&AppRuntime.loop.state.value.phase==Phase.IDLE)
                host.setContent{ChanchanhiTheme{ExperimentTheme(true){
                    ExperimentHelpPage(true,{}){_,pip->check(!pip);check(ScreenSetupHelp.openSilentSettings(host))}
                }}}
            }
            if(motion)click("일시정지")
            click("3단계. ${PermissionLesson.accessibilityOnly(android.os.Build.MANUFACTURER).steps[2].caption}")
            click("재생")
            click("설정으로 이동하기")
            click("작은 창 허용하러 가기")
            await("No Android permission screen"){auto.rootInActiveWindow?.packageName?.toString() in settings}
            auto.waitForIdle(350,5000)
            check(auto.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK))
            click("설정만 열기")
            await("No settings fallback"){auto.rootInActiveWindow?.packageName?.toString() in settings}
            assertFalse(ScreenSetupHelp.active.value)
            assertFalse(ScreenSetupHelp.allowed(app))
        }finally{
            ui{host?.finish()}
            instrumentation.removeMonitor(hostMonitor)
        }
    }

    @Test fun silentLessonContinuesInPipOverAccessibilityAndClosesOnReturn(){
        assumeTrue(InstrumentationRegistry.getArguments().getString("runTaskExperimentPip")=="true")
        assumeTrue(BuildConfig.BUILD_TYPE=="practice" || (BuildConfig.DEBUG &&
            InstrumentationRegistry.getArguments().getString("checkDebugPip")=="true"))
        check(!SetupPermissions.read(app).screen&&ScreenSetupHelp.allowed(app)){"Requires an unconfigured screen service and available PiP"}
        check(!app.getSystemService(KeyguardManager::class.java).isKeyguardLocked)
        val automation=instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        ui{AppRuntime.initialize(app)}
        check(AppRuntime.loop.state.value.phase in setOf(Phase.IDLE,Phase.STOPPED,Phase.COMPLETE))
        check(AppRuntime.setup.state.value.phase!=SetupPhase.RUNNING&&!ScreenSetupHelp.active.value)
        val settings=SetupPermissions.settingsPackages(app)
        val monitor=instrumentation.addMonitor(MainActivity::class.java.name,null,false)
        val helper=instrumentation.addMonitor(ScreenSetupHelpActivity::class.java.name,null,false)
        val main=Intent(app,MainActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try{
            app.startActivity(main)
            val host=monitor.waitForActivityWithTimeout(10000)as? MainActivity?:error("No host")
            await("Main did not gain focus"){host.hasWindowFocus()}
            val lesson=PermissionLesson.accessibilityOnly(android.os.Build.MANUFACTURER)
            ui{check(ScreenSetupHelp.openExperimentSettings(host,lesson.startAt(1)))}
            val activity=helper.waitForActivityWithTimeout(10000)as? ScreenSetupHelpActivity?:error("No PiP helper")
            await("Window was not pinned"){activity.isInPictureInPictureMode &&
                (ScreenSetupHelp.positioningLesson.value || activity.settingsStarted())}
            if(InstrumentationRegistry.getArguments().getString("checkSamsungPermission")=="true"){
                check(BuildConfig.BUILD_TYPE=="practice")
                // Leave time to inspect the move cue and move the real window by hand.
                val until=SystemClock.elapsedRealtime()+45000
                while(ScreenSetupHelp.positioningLesson.value && SystemClock.elapsedRealtime()<until)Thread.sleep(150)
            }
            if(android.os.Build.VERSION.SDK_INT>=30){
                Thread.sleep(950)
                if(ScreenSetupHelp.positioningLesson.value){
                    val bounds=activity.windowManager.currentWindowMetrics.bounds
                    val display=activity.windowManager.maximumWindowMetrics.bounds
                    check(host.hasWindowFocus() && !activity.settingsStarted())
                    check(bounds.height() < display.height() && bounds.centerY()>display.centerY()){"Unexpected PiP $bounds on $display"}
                    val x=bounds.centerX()
                    val y=bounds.centerY()
                    val dest=display.top+bounds.height()/2+display.height()/10
                    android.os.ParcelFileDescriptor.AutoCloseInputStream(
                        automation.executeShellCommand("input swipe $x $y $x $dest 830")
                    ).use{it.readBytes()}
                }
            }
            await("Settings did not open alongside the small window"){
                activity.isInPictureInPictureMode&&activity.settingsStarted()&&
                    automation.rootInActiveWindow?.packageName?.toString() in settings
            }
            Thread.sleep(1150)
            assertTrue(ScreenSetupHelp.active.value)
            if(android.os.Build.VERSION.SDK_INT>=30){
                val frame=activity.windowManager.currentWindowMetrics.bounds
                val full=activity.windowManager.maximumWindowMetrics.bounds
                assertTrue("Permission buttons might be covered: $frame",frame.bottom <= full.height()*2/3)
                instrumentation.sendStatus(0,Bundle().apply{putString("stream","PiP $frame on $full\n")})
            }
            val decor=activity.window.decorView
            assertTrue("PiP must frame the portrait phone",decor.width.toFloat()/decor.height in .48f.. .60f)
            val first=frame(activity,"entry")
            val duration=lesson.durationAt(1)
            Thread.sleep(duration/3)
            if(motion)assertFalse("Hand did not appear",first.contentEquals(frame(activity,"tap")))
            Thread.sleep(duration-duration/3)
            assertTrue(activity.isInPictureInPictureMode&&ScreenSetupHelp.active.value)
            assertFalse("Lesson stalled",first.contentEquals(frame(activity,"next")))
            if(InstrumentationRegistry.getArguments().getString("checkSamsungPermission")=="true"){
                // Inspect the actual permission sheet without making the choice for the participant.
                val end=SystemClock.elapsedRealtime()+80000
                while(SystemClock.elapsedRealtime()<end && activity.isInPictureInPictureMode){
                    val root=automation.rootInActiveWindow
                    val allow=root?.takeIf{it.packageName?.toString() in settings}
                        ?.findAccessibilityNodeInfosByText("허용")
                        ?.singleOrNull{it.text?.toString()=="허용"&&it.isVisibleToUser}
                    if(allow!=null){
                        val button=android.graphics.Rect().also(allow::getBoundsInScreen)
                        val pip=activity.windowManager.currentWindowMetrics.bounds
                        check(!button.isEmpty && !android.graphics.Rect.intersects(pip,button))
                        instrumentation.sendStatus(0,Bundle().apply{putString("stream","Allow $button clear of PiP $pip\n")})
                        Thread.sleep(2500)
                        break
                    }
                    Thread.sleep(300)
                }
                check(SystemClock.elapsedRealtime()<end&&activity.isInPictureInPictureMode){"Permission sheet was not inspected"}
            }
            assertFalse(SetupPermissions.read(app).screen)
            app.startActivity(main)
            await("PiP stayed up over Main"){!ScreenSetupHelp.active.value}
        }finally{
            ui{ScreenSetupHelp.close()}
            instrumentation.removeMonitor(helper)
            instrumentation.removeMonitor(monitor)
        }
    }
}
