package dev.ccomet.chanchanhi04.agent

import com.example.aplassistmvp0.accessibility.NodeBounds
import com.example.aplassistmvp0.accessibility.SamsungFontSymbols
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RouteMemoryTest {
    private val goal = "배민에서 치킨을 주문하고 싶어"
    private fun node(id: Int, label: String, clickable: Boolean = true, resource: String = "fixture:id/menu") =
        Element(id, "0/$id", resource, if (clickable) "Button" else "TextView", label,
            NodeBounds(0, id * 20, 200, id * 20 + 18), true, true, clickable, false, false,
            null, null, false, null)
    private fun screen(id: Long, vararg nodes: Element, pkg: String = "public.food") =
        Observation(id, pkg, 7, 12, id, 360, 720, true, nodes.toList())
    private val home = screen(1, node(1,"치킨"),node(2,"피자"),node(3,"장바구니"),node(4,"배달",false))
    private val category = screen(2, node(10,"메뉴 보기"),node(11,"치킨",false))
    private val menu = screen(3, node(20,"원산지 보기"),node(21,"메뉴",false))
    private fun tap(s: Observation, id: Int) = ToolCall("public-test", Tool.GUIDE, "메뉴 안내",
        snapshotId=s.id,nodeId=id,action=Action.TAP,instruction="메뉴를 눌러주세요.",expectedChange="메뉴 열림")
    private fun stage(memory: RouteMemory, before: Observation=home, id: Int=1, after: Observation=category, intent: String=goal) =
        memory.stage(intent,before,tap(before,id),after)

    @Test fun replayFindsUniqueMovedControlsAndKeepsVerifiedDestination() {
        val memory = RouteMemory.inMemory()
        val a=checkNotNull(stage(memory))
        val b=checkNotNull(stage(memory,category,10,menu))
        assertNull(memory.lookup(goal,home))
        assertTrue(memory.commit(listOf(a,b)))
        val moved=home.copy(id=41,windowId=9,epoch=88,elements=home.elements.reversed().mapIndexed { index, el ->
            el.copy(id=50+index,path="0/5/$index",bounds=NodeBounds(0,200+index*30,240,230+index*30)) })
        val matching=checkNotNull(memory.lookup("  배민에서  치킨을 주문하고 싶어요! ",moved))
        assertEquals(moved.elements.single { it.label=="치킨" }.id,matching.call.nodeId)
        assertEquals(moved.id, matching.call.snapshotId)
        assertTrue(memory.matches(matching, category.copy(id=42,epoch=88,windowId=10)))
        assertFalse(memory.matches(matching, category.copy(id=41,epoch=88)))
        assertFalse(memory.matches(matching, category.copy(id=42,epoch=90)))
        assertTrue(memory.matches(b, menu.copy(id=333,windowId=16,epoch=999)))
        assertNotNull(memory.lookup("배민에서 치킨을 주문하고 싶습니다.",category))
        for (other in listOf("배민에서 피자를 주문하고 싶어", "배민에서 치킨을 주문하고 싶지 않아",
            "배민에서 치킨을 2개 주문하고 싶어", "배민에서 치킨을 주문하고 싶어?")) {
            assertNull(other,memory.lookup(other,moved))
        }
        val settingsGoal="글자를 크게 하고 싶어"
        assertTrue(memory.commit(listOf(checkNotNull(stage(memory,intent=settingsGoal)))))
        assertNull(memory.lookup("글자를 작게 하고 싶어",home))
        assertNull(memory.lookup(goal, home.copy(packageName="other.food")))
        assertNull(memory.lookup(goal, home.copy(elements=home.elements + node(7,"치킨",resource="fixture:id/other"))))
        assertNull(memory.lookup(goal, home.copy(elements=home.elements + node(8,"다른 메뉴"))))
        assertNull(memory.lookup(goal, home.copy(elements=home.elements.map { if(it.label=="치킨") it.copy(enabled=false) else it })))
    }

    @Test fun sourceLessMenuClickNeedsUniqueExplicitTitleOnDifferentPublicWindow() {
        val memory = RouteMemory.inMemory()
        val target = home.elements.first()
        val title = node(10,"치킨",false,"fixture:id/toolbar_title")
        val other = node(11,"메뉴 보기")
        fun after(vararg nodes: Element) = screen(2,*nodes).copy(windowId=8)
        val valid = after(title,other)
        assertEquals(title, memory.namedMenuHeading(home,target,valid))
        assertTrue(memory.arrivedAtNamedMenu(home,target,after(title,title.copy(id=12,path="0/12"),other)))
        assertTrue(memory.arrivedAtNamedMenu(home,target,after(title.copy(resource=null,
            display=ElementDisplay("치킨",null,"0",heading=true)),other)))
        assertFalse(memory.arrivedAtNamedMenu(home,target,valid.copy(windowId=home.windowId)))
        assertFalse(memory.arrivedAtNamedMenu(home,target,valid.copy(epoch=home.epoch+1)))
        assertFalse(memory.arrivedAtNamedMenu(home,target,valid.copy(packageName="other.food")))
        assertFalse(memory.arrivedAtNamedMenu(home,target,valid.copy(complete=false)))
        assertFalse(memory.arrivedAtNamedMenu(home,target,after(title,other.copy(label="치킨"))))
        assertFalse(memory.arrivedAtNamedMenu(home,target,after(title,title.copy(id=13,path="0/13",label="다른 카테고리"),other)))
        assertFalse(memory.arrivedAtNamedMenu(home,target,after(title.copy(resource=null),other)))
        for (role in listOf("RecyclerView","MaterialCardView","WebView")) {
            val ancestor = node(12,"메뉴",false).copy(path="0/20",role=role)
            assertFalse(role,memory.arrivedAtNamedMenu(home,target,after(ancestor,title.copy(path="0/20/1"),other)))
        }
        val duplicate = home.copy(elements=home.elements + target.copy(id=42,path="0/42"))
        assertFalse(memory.arrivedAtNamedMenu(duplicate,target,valid))
        val order=target.copy(label="주문하기")
        assertFalse(memory.arrivedAtNamedMenu(screen(1,order),order,after(title.copy(label=order.label),other)))
        assertFalse(memory.arrivedAtNamedMenu(home,target,after(title,other.copy(editable=true))))
    }

    @Test fun oneUiUnlabelledNativeHeadingRequiresAnIndependentPreferencesBranchBelowIt() {
        val samsung = RouteMemory.inMemory(samsungSettings=true)
        val pkg = "com.android.settings"
        val name = "글자 크기와 스타일"
        val row = node(1,name+" · 기본",resource="android:id/widget_frame").copy(role="LinearLayout")
        val ownTitle = node(2,name,false,"android:id/title").copy(path=row.path+"/0")
        val source = screen(1,row,ownTitle,pkg=pkg)
        val coordinator = node(10,"목록",false,pkg+":id/coordinator").copy(role="ScrollView",path="0/0",scrollable=true,
            bounds=NodeBounds(0,98,1080,2340))
        val heading = node(11,name,false).copy(path="0/0/2",resource=null,bounds=NodeBounds(158,151,546,224),
            display=ElementDisplay(name,null,"0/0"))
        val list = node(12,"목록",false,pkg+":id/sec_font_size_layout_container").copy(role="ScrollView",path="0/0/3",
            scrollable=true,bounds=NodeBounds(0,266,1080,2340))
        val item = node(13,"미리 보기").copy(path="0/0/3/0",bounds=NodeBounds(20,300,800,420))
        fun after(vararg nodes: Element) = screen(2,*nodes,pkg=pkg).copy(windowId=8,width=1080,height=2340)
        val valid = after(coordinator,heading,list,item)
        assertEquals(heading,samsung.namedMenuHeading(source,row,valid))
        assertFalse(RouteMemory.inMemory().arrivedAtNamedMenu(source,row,valid))
        assertFalse(samsung.arrivedAtNamedMenu(source.copy(elements=listOf(row)),row,valid))
        assertFalse(samsung.arrivedAtNamedMenu(source,row,after(coordinator,heading,list)))
        assertFalse(samsung.arrivedAtNamedMenu(source,row,after(coordinator,heading,list,
            item.copy(bounds=NodeBounds(0,100,100,115)))))
        assertFalse(samsung.arrivedAtNamedMenu(source,row,after(coordinator,heading.copy(path="0/0/3/2"),list,item)))
        assertFalse(samsung.arrivedAtNamedMenu(source,row,after(coordinator,heading.copy(display=null),list,item)))
        assertFalse(samsung.arrivedAtNamedMenu(source,row,after(coordinator.copy(resource=null),heading,list,item)))
    }

    @Test fun onlyVerifiedStaticOneUiFontGlyphsMayBeOmittedFromAScreen() {
        val pkg = "com.android.settings"
        val id = "com.android.settings:id/text_preview_symbol_text_view"
        val glyphs = "1234567890!@#%&*()_+-="
        val masked = "[연락처 숨김]!@#%&*()_+-="
        assertEquals(masked,SamsungFontSymbols.redacted)
        assertTrue(SamsungFontSymbols.nativeMatch(pkg,id,"android.widget.TextView",glyphs))
        for (other in listOf(masked,"01012345678!@#%&*()_+-=",glyphs+" ",glyphs.dropLast(1)))
            assertFalse(SamsungFontSymbols.nativeMatch(pkg,id,"android.widget.TextView",other))
        assertFalse(SamsungFontSymbols.nativeMatch("other.app",id,"android.widget.TextView",glyphs))
        assertFalse(SamsungFontSymbols.nativeMatch(pkg,"other:id/sample","android.widget.TextView",glyphs))
        assertFalse(SamsungFontSymbols.nativeMatch(pkg,id,"android.widget.EditText",glyphs))
        val meta = ElementDisplay(masked,null,"0",localFactoryGlyphSample=true)
        val sample = node(20,masked,false,id).copy(display=meta)
        val header = node(11,"글자 크기와 스타일",false)
        val clean = screen(2,header,pkg=pkg)
        val withSample = clean.copy(elements=listOf(header,sample))
        val fingerprint = checkNotNull(RouteMemoryPolicy.screenBody(clean,true))
        assertEquals(fingerprint, RouteMemoryPolicy.screenBody(withSample,true))
        assertNull(RouteMemoryPolicy.screenBody(withSample,false))
        assertNull(RouteMemoryPolicy.screenBody(withSample.copy(packageName="other.app"),true))
        assertNull(RouteMemoryPolicy.screenBody(withSample.copy(privateRegions=listOf(sample.bounds)),true))
        for (other in listOf(sample.copy(editable=true),sample.copy(clickable=true),sample.copy(value="0"),
            sample.copy(display=meta.copy(localFactoryGlyphSample=false)),sample.copy(display=meta.copy(description="추가 정보")),
            sample.copy(resource="other:id/text_preview_symbol_text_view"),sample.copy(role="EditText"),
            sample.copy(label=glyphs),sample.copy(display=meta.copy(text=glyphs)))) {
            assertNull(RouteMemoryPolicy.screenBody(clean.copy(elements=listOf(header,other)),true))
        }
        assertNull(RouteMemoryPolicy.screenBody(withSample.copy(elements=withSample.elements+node(21,"[연락처 숨김]",false)),true))
    }

    @Test fun passiveNativeRowLabelsCanAppearWithoutChangingAReplayWhileNewActionsStillMiss() {
        val row = node(1,"화면 모드 · 선명한 화면",resource="android:id/widget_frame").copy(role="LinearLayout")
        val compact = screen(1,row,node(2,"화면 밝기"))
        val memory = RouteMemory.inMemory()
        assertTrue(memory.commit(listOf(checkNotNull(stage(memory,compact,1,category)))))
        fun leaf(id: Int, label: String, resource: String) = node(id,label,false,"android:id/"+resource)
            .copy(path=row.path+"/"+id,display=ElementDisplay(label,null,row.path))
        val title = leaf(3,"화면 모드","title")
        val summary = leaf(4,"선명한 화면","summary")
        val full = compact.copy(id=9,elements=compact.elements + listOf(title,summary))
        assertNotNull(memory.lookup(goal,full))
        val otherMemory = RouteMemory.inMemory()
        assertTrue(otherMemory.commit(listOf(checkNotNull(stage(otherMemory,full,1,category.copy(id=10))))))
        assertNotNull(otherMemory.lookup(goal,compact))
        val newButton = node(5,"이동").copy(role="ImageButton",resource=null)
        assertNull(memory.lookup(goal,full.copy(elements=full.elements + newButton)))
        val sameTextSibling = title.copy(id=8,path=row.path+"/8")
        assertNull(memory.lookup(goal,full.copy(elements=full.elements+sameTextSibling)))
        for (different in listOf(title.copy(label="새 옵션"),title.copy(checked=1),title.copy(state="사용 중"),
            title.copy(selected=true),title.copy(enabled=false),title.copy(value="2"),title.copy(role="Button"),
            title.copy(resource="fixture:id/title"),title.copy(path="0/99/3"),title.copy(clickable=true),
            title.copy(display=title.display!!.copy(heading=true)),title.copy(display=title.display.copy(description="새 설명")))) {
            assertNull(memory.lookup(goal,full.copy(elements=compact.elements+listOf(different,summary))))
        }
        val hidden = leaf(9,"[연락처 숨김]","summary")
        val hiddenRow = row.copy(label="화면 모드 · "+hidden.label)
        assertNull(RouteMemoryPolicy.screenBody(screen(1,hiddenRow,hidden)))
        assertNull(RouteMemoryPolicy.screenBody(full.copy(elements=full.elements+title.copy(resource="android:id/alertTitle"))))
    }

    @Test fun unexpectedDestinationInvalidatesOnlyTheRelevantEdge() {
        val memory=RouteMemory.inMemory()
        val a=checkNotNull(stage(memory))
        val b=checkNotNull(stage(memory,category,10,menu))
        assertTrue(memory.commit(listOf(a,b)))
        val hit=checkNotNull(memory.lookup(goal,home))
        assertFalse(memory.matches(hit,screen(4,node(33,"영업 종료",false))))
        memory.invalidate(hit)
        assertNull(memory.lookup(goal,home))
        assertNotNull(memory.lookup(goal,category))
        assertFalse(memory.commit(listOf(b,a)))
        assertFalse(memory.commit(listOf(a,a)))
    }

    @Test fun irreversibleTargetsAndPrivateOrPopupTransitionsNeverEnterMemory() {
        val memory=RouteMemory.inMemory()
        assertNotNull(stage(memory)) // The shopping goal and an unrelated shopping-cart tab are harmless.
        for(label in listOf("주문하기","결제하기","장바구니에 담기","삭제","계좌 이체","권한 허용")) {
            val unsafe=screen(1,node(1,label),node(2,"홈"))
            assertNull(label,stage(memory,unsafe,1,category))
        }
        assertNull(stage(memory,screen(1,node(1,"다음 단계",resource="fixture:id/checkout")),1,category))
        for (unsafe in listOf(
            category.copy(packageName="other.food"), category.copy(complete=false), category.copy(omitted=1),
            category.copy(id=1), category.copy(epoch=13),
            screen(2,node(1,"ABC1234",false,"fixture:id/order_number")),
            screen(2,node(1,"주문번호: A1324",false)),screen(2,node(1,"010-1234-5678",false)),
            screen(2,node(1,"결제",false)),screen(2,node(1,"알림",false,"android:id/alertTitle"),node(2,"확인")),
            screen(2,node(1,"추가",false).copy(role="Dialog"),node(2,"계속")),
            screen(2,node(1,"배송 요청 입력").copy(editable=true,hasInput=true)),
            category.copy(privateRegions=listOf(NodeBounds(0,0,100,50))),
            category.copy(packageName="com.example.banking"))) assertNull(stage(memory,after=unsafe))
        assertNull(stage(memory,intent="주문번호 A12345를 찾아줘"))
        assertNull(memory.stage(goal,home,tap(home,1).copy(action=Action.INPUT),category))
        assertNull(stage(memory,after=home.copy(id=2)))
    }

    @Test fun publicFoodPricesAndAnEmptySearchDoNotExposeOrderDataOrMaskedScreens() {
        val memory = RouteMemory.inMemory()
        val search = node(12, "검색 입력란").copy(editable = true, hasInput = false, role = "EditText")
        fun priced(label: String) = screen(2, node(9, label, false), search).copy(privateRegions = listOf(search.bounds))
        for (price in listOf("후라이드 9900원", "치킨 19,900원")) assertNotNull(price, stage(memory, after = priced(price)))
        val original = checkNotNull(stage(memory, after = priced("치킨 9900원")))
        assertFalse(memory.matches(original, priced("치킨 8900원"))) // Prices remain part of the screen identity.
        for (bad in listOf("[이메일 숨김]", "주문자 [연락처 숨김]", "주문번호: 9900원", "인증코드 9,900원",
            "치킨 1234567890원", "치킨 1,234,567,890원", "치킨 9900", "오늘 하루 보지 않기")) {
            assertNull(bad, stage(memory, after = priced(bad)))
        }
        assertNull(stage(memory, after = priced("치킨 9900원").copy(elements = listOf(search.copy(hasInput = true)))))
    }

    @Test fun persistenceContainsOnlyBoundedKeyedDigestsAndRecoversFromMalformedOrOldData() {
        var stored:String?=null
        var now=1_800_000_000_000L
        var keyReads=0
        val key=ByteArray(32){ it.toByte() }
        fun open(secret:ByteArray=key) = RouteMemory({ keyReads++;secret },{stored},{stored=it},{now})
        val a=open()
        assertNull(a.lookup(goal,home))
        assertEquals(0,keyReads)
        assertTrue(a.commit(listOf(checkNotNull(stage(a)))))
        val serialized=checkNotNull(stored)
        assertFalse(serialized.contains("치킨")); assertFalse(serialized.contains("fixture")); assertFalse(serialized.contains("public.food"))
        assertNotNull(open().lookup(goal,home))
        assertNull(open(ByteArray(32){ 7 }).lookup(goal,home))
        for(index in 0..135) {
            val other="음식 메뉴 $index 열기"
            assertTrue(a.commit(listOf(checkNotNull(stage(a,intent=other)))))
            now+=100
        }
        assertEquals(128,JSONObject(checkNotNull(stored)).getJSONArray("routes").length())
        now+=31L*24*60*60*1000
        assertNull(open().lookup("음식 메뉴 135 열기",home))
        stored = """{"v":1,"routes":[["raw data","nonsense",1,2,3]]}"""
        assertNull(open().lookup(goal,home))
        stored = "broken"
        val recovered=open()
        assertNull(recovered.lookup(goal,home))
        assertTrue(recovered.commit(listOf(checkNotNull(stage(recovered)))))
        assertNotNull(recovered.lookup(goal,home))
    }
}
