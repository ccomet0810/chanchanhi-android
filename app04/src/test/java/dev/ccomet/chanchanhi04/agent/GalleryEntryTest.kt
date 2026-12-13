package dev.ccomet.chanchanhi04.agent

import com.example.aplassistmvp0.accessibility.NodeBounds
import org.junit.Assert.*
import org.junit.Test

class GalleryEntryTest {
    private fun node(id: Int, label: String, resource: String? = null) =
        Element(id, "0/$id", resource, "View", label, NodeBounds(24, 120, 240, 200),
            true, true, true, false, false, null, null, null, null)
    private fun page(pkg: String, vararg nodes: Element) =
        Observation(42, pkg, 7, 1, 2, 1080, 2340, true, nodes.toList())
    private val launcher = "com.sec.android.app.launcher"
    private val panel = "com.android.systemui"
    private val settings = "com.android.settings"
    private val icon = node(1, "설정")
    private val rotation = node(2, "자동 회전")
    private val gear = node(3, "설정", "com.android.systemui:id/settings_button")
        .copy(path = "0/1/0", clickable = false, role = "Button")
    private val list = node(4, "", "com.android.settings:id/recycler_view")
        .copy(role = "RecyclerView", scrollable = true, clickable = false)
    private fun row(id: Int, label: String) = node(id, label, "android:id/title")
        .copy(role = "TextView", clickable = false, path = "0/4/$id/0")
    private val target = row(5, "모드 및 루틴")

    @Test fun launcherOrAnotherApp() {
        val gallery = node(9, "갤러리")
        val direct = requireNotNull(GalleryEntry.guide(page(launcher, gallery, icon)))
        assertEquals(Tool.GUIDE, direct.tool)
        assertEquals(GuideSource.GALLERY_ROUTINE, direct.guideSource)
        assertEquals(42L, direct.snapshotId)
        assertEquals(Action.TAP, direct.action)
        assertEquals(icon.id, direct.nodeId)
        for (screen in listOf(page(launcher, gallery), page("other.app", icon))) {
            val call = requireNotNull(GalleryEntry.guide(screen))
            assertEquals(Action.QUICK_SETTINGS, call.action)
            assertNull(call.nodeId)
        }
        assertNull(GalleryEntry.guide(page(launcher, icon, icon.copy(id = 8))))
    }

    @Test fun preferExplicitGearAndNeverSelectRotationTile() {
        assertEquals(gear.id, GalleryEntry.guide(page(panel, rotation, icon, gear))?.nodeId)
        assertEquals(icon.id, GalleryEntry.guide(page(panel, rotation, icon))?.nodeId)
        assertNull(GalleryEntry.guide(page(panel, rotation)))
        assertNull(GalleryEntry.guide(page(panel, icon, gear.copy(enabled = false))))
        assertNull(GalleryEntry.guide(page(panel, icon, gear, gear.copy(id = 9))))
    }

    @Test fun onlyUniqueEnabledSettingsTitle() {
        val call = requireNotNull(GalleryEntry.guide(page(settings, list, target, rotation)))
        assertEquals(Action.TAP, call.action)
        assertEquals(target.id, call.nodeId)
        for (bad in listOf(target.copy(enabled = false), target.copy(visible = false),
                target.copy(resource = "android:id/summary"), target.copy(label = "모드 및 루틴 설정"))) {
            assertNull(GalleryEntry.guide(page(settings, list, bad)))
        }
        assertNull(GalleryEntry.guide(page(settings, list, target, target.copy(id = 8))))
    }

    @Test fun scrollTowardKnownEntryOnlyOnMainSettingsList() {
        fun from(first: String, second: String) =
            GalleryEntry.guide(page(settings, list, row(6, first), row(7, second)))
        assertEquals(Action.SWIPE_UP, from("연결", "기기 간 연결")?.action)
        assertEquals(Action.SWIPE_DOWN, from("소리 및 진동", "디스플레이")?.action)
        assertEquals(list.id, from("일반", "접근성")?.nodeId)
        assertNull(from("연결", "디스플레이"))
        assertNull(from("알림", "앱 알림"))
    }

    @Test fun leaveSystemDialogsAndIncompleteScreensToCaller() {
        val home = page(launcher, icon)
        assertNull(GalleryEntry.guide(home.copy(complete = false)))
        assertNull(GalleryEntry.guide(home.copy(omitted = 1)))
        assertNull(GalleryEntry.guide(page("com.samsung.android.app.routines", icon)))
        assertNull(GalleryEntry.guide(page("com.android.permissioncontroller", icon)))
        assertNull(GalleryEntry.guide(page("other.app", node(11, "확인", "android:id/button1"))))
    }

    @Test fun alternatePreferenceTreeRequiresARealVisibleRow() {
        val legacy = list.copy(resource = "android:id/list", role = "ListView")
        val row = node(7, "").copy(path = "0/4/5")
        val title = target.copy(resource = null, label = "모드 및\n 루틴")
        assertEquals(title.id, GalleryEntry.guide(page(settings, legacy, row, title))?.nodeId)
        assertEquals(title.id, GalleryEntry.guide(page(settings,
            title.copy(resource = "com.android.settings:id/preference_title", label = "모드와 루틴")))?.nodeId)
        assertNull(GalleryEntry.guide(page(settings, legacy, title)))
        assertNull(GalleryEntry.guide(page(settings, legacy, row.copy(enabled = false), title)))
        assertNull(GalleryEntry.guide(page(settings, legacy, row, title.copy(bounds = NodeBounds(0, -12, 140, 50)))))
        assertNull(GalleryEntry.guide(page(settings, legacy, row, title.copy(
            display = ElementDisplay(null, null, "0/4/5")))))
    }

    @Test fun changedQuickPanelIdDoesNotAllowRotationOrAnAmbiguousGear() {
        val variant = gear.copy(resource = "com.android.systemui:id/qs_settings_button",
            display = ElementDisplay("", "설정", "0/1"))
        assertEquals(variant.id, GalleryEntry.guide(page(panel, variant, rotation))?.nodeId)
        assertNull(GalleryEntry.guide(page(panel, variant, gear.copy(id = 7))))
        assertNull(GalleryEntry.guide(page(panel, variant.copy(display = null, label = "자동 회전"))))
        assertNull(GalleryEntry.guide(page(panel, rotation, icon.copy(checked = 0))))
    }
}
