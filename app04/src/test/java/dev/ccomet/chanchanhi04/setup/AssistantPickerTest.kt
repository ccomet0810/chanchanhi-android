package dev.ccomet.chanchanhi04.setup

import com.example.aplassistmvp0.accessibility.NodeBounds
import dev.ccomet.chanchanhi04.agent.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class AssistantPickerTest {
    private val task = CapabilityGuideContext("도우미 설정", "찬찬히", "dev.ccomet.chanchanhi", false,
        AssistantPicker.controllers + "com.android.settings")
    private val actual = SetupSnapshot(true, false, false)
    private fun item(id: Int, path: String, role: String, label: String, resource: String? = null, choice: Boolean = false) =
        Element(id, path, resource, role, label, NodeBounds(20, id*100, 850, id*100+90),
            true, true, choice, false, false, null, if(choice) 0 else null, false, null)
    private val heading = item(1, "0/0", "FrameLayout", "기본 디지털 어시스턴트 앱",
        "com.android.permissioncontroller:id/collapsing_toolbar")
    private val row = item(2, "0/1", "RadioButton", "찬찬히", choice = true)
    private val title = item(3, "0/1/0/1", "TextView", "찬찬히", "android:id/title")
    private val other = item(4, "0/2", "RadioButton", "찬찬히 체험판", choice = true)
    private val otherTitle = item(5, "0/2/0/1", "TextView", "찬찬히 체험판", "android:id/title")
    private val screen = Observation(10, "com.google.android.permissioncontroller", 2, 3, 4, 1080, 2200,
        true, listOf(heading, row, title, other, otherTitle))

    private fun fallback(observed: Observation): String {
        try { AssistantPicker.guide(task, observed, actual) }
        catch (failure: ObservationUnavailable) { return failure.reason }
        error("Expected a coordinate-free fallback")
    }

    @Test fun pickerUsesOnlyTheActualInstalledLabelWithoutRemoteInference() = runTest {
        val delegate = object : AgentModel {
            override suspend fun next(request: AgentRequest): ToolCall = error("No transmission for the OS picker")
        }
        val model = CapabilityGuideModel(delegate, { task }, { actual })
        val call = model.next(AgentRequest(task.goal, emptyList(), screen, emptyList(), 0, null))
        assertEquals(Tool.GUIDE, call.tool)
        assertEquals(Action.TAP, call.action)
        assertEquals(row.id, call.nodeId)
        assertEquals(screen.id, call.snapshotId)
        assertEquals(GuideSource.ASSISTANT_PICKER, call.guideSource)
        assertNull(call.region)
        assertTrue(call.instruction!!.contains("직접 결정"))
        assertEquals(other.id, AssistantPicker.guide(task.copy(appLabel = "찬찬히 체험판"), screen, actual)?.nodeId)
    }

    @Test fun alternateControllerAndOlderSettingsRowsRequireTheSameExactTitle() {
        for(pkg in listOf("com.android.settings", "com.android.permissioncontroller")) {
            val old = screen.copy(packageName = pkg, elements = listOf(
                heading.copy(label = "기기 도우미 앱"), row.copy(role = "CheckedTextView"), other))
            assertEquals(row.id, AssistantPicker.guide(task, old, actual)?.nodeId)
        }
        val unmerged = screen.copy(elements = listOf(heading, row.copy(label = "RadioButton #2"), title))
        assertEquals(title.id, AssistantPicker.guide(task, unmerged, actual)?.nodeId)
        assertNull(AssistantPicker.guide(task, screen.copy(packageName = "other.app"), actual))
        assertNull(AssistantPicker.guide(task, screen.copy(packageName = "com.android.settings",
            elements = listOf(heading, title)), actual))
    }

    @Test fun intermediateSettingsPageUsesThePreferenceTitleAndNeverTheSwitch() {
        val bar=heading.copy(label="Digital assistant app",resource="com.android.settings:id/collapsing_toolbar")
        val preference=item(2,"0/1","LinearLayout","Default digital assistant app").copy(clickable=true)
        val label=title.copy(label="Default digital assistant app")
        val control=item(4,"0/2","Switch","Use screenshot",choice=true)
        val page=screen.copy(packageName="com.android.settings",elements=listOf(bar,preference,label,control))
        assertEquals(label.id,AssistantPicker.guide(task,page,actual)?.nodeId)
        assertEquals(AssistantPicker.UNAVAILABLE,fallback(page.copy(elements=page.elements+control.copy(path="0/1/2"))))
        assertEquals(AssistantPicker.UNAVAILABLE,fallback(page.copy(complete=false)))
        assertEquals(AssistantPicker.CHECKED,try {
            AssistantPicker.guide(task,page,actual.copy(assistant=true));error("Already selected")
        }catch(failure:ObservationUnavailable){failure.reason})
    }

    @Test fun loadingPickerCanSettleWithoutDelayingARealChoiceOrConfirmation() {
        assertTrue(AssistantPicker.waitingForRows(screen.copy(elements=listOf(heading))))
        assertFalse(AssistantPicker.waitingForRows(screen))
        assertFalse(AssistantPicker.waitingForRows(screen.copy(packageName="other.app",elements=emptyList())))
        assertFalse(AssistantPicker.waitingForRows(screen.copy(elements=listOf(item(8,"0/3","Button","확인","android:id/button1")))))
    }

    @Test fun controllerOverviewPointsToAssistantCategoryWithoutWaitingForRadioButtons() = runTest {
        val bar = heading.copy(label="기본 앱")
        val parent = item(2,"0/1","LinearLayout","디지털 어시스턴트 앱 Google").copy(clickable=true)
        val entry = title.copy(label="디지털 어시스턴트 앱")
        val current = item(4,"0/1/0/2","TextView","Google","android:id/summary")
        val adjacent = item(5,"0/2/0/1","TextView","브라우저 앱","android:id/title")
        val page = screen.copy(elements=listOf(bar,parent,entry,current,adjacent))
        assertTrue(AssistantPicker.waitingForRows(page.copy(elements=listOf(bar))))
        assertFalse(AssistantPicker.waitingForRows(page))
        val delegate = object : AgentModel {
            override suspend fun next(request: AgentRequest): ToolCall = error("Controller overview must stay local")
        }
        val guide = CapabilityGuideModel(delegate,{task},{actual})
        val call = guide.next(AgentRequest(task.goal,emptyList(),page,emptyList(),0,null))
        assertEquals(GuideSource.ASSISTANT_PICKER,call.guideSource)
        assertEquals(Action.TAP,call.action)
        assertEquals(entry.id,call.nodeId)
        assertTrue(call.instruction!!.contains("디지털 어시스턴트 앱"))
        assertFalse(call.instruction!!.contains(task.appLabel))
        val alternate = page.copy(packageName="com.android.permissioncontroller",elements=listOf(
            bar.copy(label="Default apps"),parent,entry.copy(label="Digital assistant app",
                resource="com.android.permissioncontroller:id/title")))
        assertEquals(entry.id,AssistantPicker.guide(task,alternate,actual)?.nodeId)
    }

    @Test fun overviewCannotTurnAnAppRadioSwitchOrDialogIntoACategory() {
        val bar = heading.copy(label="기본 앱")
        val parent = item(2,"0/1","LinearLayout","디지털 어시스턴트 앱").copy(clickable=true)
        val entry = title.copy(label="디지털 어시스턴트 앱")
        val page = screen.copy(elements=listOf(bar,parent,entry))
        assertEquals(AssistantPicker.OVERVIEW,fallback(page.copy(elements=listOf(bar))))
        assertEquals(AssistantPicker.UNAVAILABLE,fallback(page.copy(elements=listOf(heading,parent,entry))))
        assertEquals(AssistantPicker.UNAVAILABLE,fallback(page.copy(elements=page.elements+other)))
        assertEquals(AssistantPicker.UNAVAILABLE,fallback(page.copy(elements=listOf(bar,parent.copy(checked=0),entry))))
        val toggle = item(4,"0/1/2","Switch","스크린샷 사용",choice=true)
        assertEquals(AssistantPicker.UNAVAILABLE,fallback(page.copy(elements=page.elements+toggle)))
        assertEquals(AssistantPicker.UNAVAILABLE,fallback(page.copy(complete=false)))
        assertEquals(AssistantPicker.UNAVAILABLE,fallback(page.copy(elements=listOf(bar,parent.copy(enabled=false),entry))))
        assertEquals(AssistantPicker.AMBIGUOUS,fallback(page.copy(elements=page.elements+entry.copy(id=6,path="0/3/1"))))
        val dialog = item(7,"0/4","Button","변경","android:id/button1")
        assertEquals(AssistantPicker.CONFIRM,fallback(page.copy(elements=page.elements+dialog)))
        val message = CapabilityTaskContext.unavailableMessage(task,actual,AssistantPicker.OVERVIEW)
        assertTrue(message.contains("디지털 어시스턴트 앱"))
        assertFalse(message.contains(task.appLabel))
        assertFalse(AssistantPicker.isOverviewTitle("기본 디지털 어시스턴트 앱"))
        assertFalse(AssistantPicker.isTitle("기본 앱"))
    }

    @Test fun aospPairsTheRadioAndLabelOnlyUnderTheirOwnClickableRow() {
        val pref=item(6,"0/1","LinearLayout","찬찬히").copy(clickable=true)
        val radio=row.copy(clickable=false,path="0/1/0/0",label="",resource="android:id/checkbox")
        val text=title.copy(path="0/1/1/0")
        val page=screen.copy(elements=listOf(heading,pref,radio,text,other,otherTitle))
        assertEquals(text.id,AssistantPicker.guide(task,page,actual)?.nodeId)
        assertEquals(AssistantPicker.CHECKED,fallback(page.copy(elements=listOf(heading,pref,radio.copy(checked=1),text))))
        assertEquals(AssistantPicker.MISSING,fallback(page.copy(elements=listOf(heading,pref,radio,text.copy(path="0/4/1/0")))))
        assertEquals(AssistantPicker.MISSING,fallback(page.copy(elements=listOf(heading,pref,radio,text,radio.copy(id=8,path="0/1/2/0")))))
    }

    @Test fun missingDuplicateDisabledOrUnreadableRowsDoNotBecomeTapTargets() {
        assertEquals(AssistantPicker.MISSING, fallback(screen.copy(elements = listOf(heading, other, otherTitle))))
        assertEquals(AssistantPicker.AMBIGUOUS, fallback(screen.copy(elements = listOf(heading, row, other.copy(label = "찬찬히")))))
        assertEquals(AssistantPicker.UNAVAILABLE, fallback(screen.copy(elements = emptyList())))
        assertEquals(AssistantPicker.UNAVAILABLE, fallback(screen.copy(elements = listOf(row, title))))
        assertEquals(AssistantPicker.UNAVAILABLE, fallback(screen.copy(elements = listOf(heading, row.copy(enabled = false)))))
        assertEquals(AssistantPicker.UNAVAILABLE, fallback(screen.copy(complete = false)))
        assertEquals(AssistantPicker.UNAVAILABLE, fallback(screen.copy(omitted = 1)))
        assertEquals(AssistantPicker.CHECKED, fallback(screen.copy(elements = listOf(heading, row.copy(checked = 1)))))
    }

    @Test fun dialogLeavesApprovalToTheUserAndWaitsForTheActualOsSetting() {
        val dialog = item(6, "0/4", "Button", "확인", "android:id/button1")
        val reason = fallback(screen.copy(elements = screen.elements + dialog))
        assertEquals(AssistantPicker.CONFIRM, reason)
        assertEquals(CapabilityTaskContext.CONFIRMATION, CapabilityTaskContext.unavailableMessage(task, actual, reason))
        assertFalse(CapabilityTaskContext.unavailableMessage(task, actual.copy(assistant = true), reason).contains("선택"))
    }
}
