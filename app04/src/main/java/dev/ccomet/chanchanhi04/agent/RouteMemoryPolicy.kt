package dev.ccomet.chanchanhi04.agent

import com.example.aplassistmvp0.accessibility.AccessibilityNodePrivacy
import com.example.aplassistmvp0.accessibility.SamsungFontSymbols
import dev.ccomet.chanchanhi04.privacy.PiiKind
import dev.ccomet.chanchanhi04.privacy.PiiRules
import dev.ccomet.chanchanhi04.privacy.ScreenPrivacyPolicy
import java.text.Normalizer

/** Only used locally to decide whether a confirmed observation can support replay. */
internal object RouteMemoryPolicy {
    private val spaces = Regex("\\s+")
    private val sensitiveValue = Regex("""(?:주문|예약|승인|인증|카드|계좌|전화|운송장|송장|회원|신분증)\s*(?:번호|코드)\s*[:#：-]?\s*(?:\d|[a-zA-Z*•]{3})|(?:배송지|수령인|받는\s*분|주소|보내는\s*분)\s*[:：]\s*\S|[\w.+-]+@[\w.-]+|https?://|(?:[A-Z]{2,}[-_]?\d{3,}|\d{3,}[-_][A-Z0-9]{2,})""", RegexOption.IGNORE_CASE)
    private val ambiguousNumber = Regex("""\d{4,}|\d{1,3}(?:,\d{3})+""")
    // Exactly 1–7 digits, a word boundary, and explicit currency. Never alter the actual fingerprinted label.
    private val menuPrice = Regex("""(?<![\p{L}\p{N}_,+./-])(?:[1-9]\d{0,6}|[1-9]\d{0,2},\d{3}|[1-9],\d{3},\d{3})\s*원(?![\p{L}\p{N}])""")
    private val hidden = Regex("""숨김\]|내용 숨김|메시지 본문 숨김|\[(?:이름|이메일|연락처|전화번호|계좌번호|인증코드|주소|카드번호)\d+\]""")
    private val privateResource = Regex("""(?:^|[/_:])(?:order_(?:id|number|no|code|history_item)|customer_(?:id|name)|tracking_(?:id|number)|payment_(?:details|method|amount)|recipient_(?:name|address|number)|(?:shipping|delivery|home)_address|account_(?:number|balance)|card_(?:number|last_four)|phone_number|password|message_body|contact_name|auth_code)(?:$|[_:/])""", RegexOption.IGNORE_CASE)
    private val privatePage = Regex("""^(?:결제(?:하기| 수단| 정보| 상세)?|주문 (?:상세|결제)|배송지(?: 관리)?|카드 번호|비밀번호|송금|본인 인증|checkout|payment details|order details)$""", RegexOption.IGNORE_CASE)
    private val consequential = Regex("""결제|주문|장바구니|구매|담기|가입|공유|로그인|로그아웃|비밀번호|권한|계정|동의|인증|개인정보|배송지|주소록|통화|취소|삭제|제거|수정|완료|변경하기|사용 중지|허용|거부|초기화|차단|확인|승인|적용|수락|동기화|송금|이체|계좌|출금|입금|카드등록|승인|적립금 사용|저장|예약|전송|업로드|게시|초대|설치|켜기|끄기|구독|교환|반품|환불|보내기|바로\s*주문|checkout|purchase|payment|order|address|cart|password|delete|remove|submit|approve|consent|sign.?in|log.?out|confirm|toggle|enable|disable|share|subscribe|install|permission|transfer|refund|invite|apply|accept|upload|send""", RegexOption.IGNORE_CASE)
    private val popupId = Regex("""(?:^|[/_:])(?:alert_?title|parent_?panel|button_?panel|button_?[123]|dialog(?:_title|_message)?|alert_dialog|popup(?:_menu)?)(?:$|[_:/])""", RegexOption.IGNORE_CASE)
    private val dialogText = Regex("""하시겠(?:습니까|어요)|허용할까요|동의하시|are you sure""", RegexOption.IGNORE_CASE)
    private val syntheticLabel = Regex("""^[\w.$]+ #\d+$""")
    private val genericConfirmation = setOf("다음", "계속", "예", "네", "아니요", "yes", "no", "ok", "next", "continue", "done")
    private val resourceWords = Regex("([a-z0-9])([A-Z])")
    private val statefulRoles = setOf("Switch", "SwitchCompat", "CompoundButton", "CheckBox", "RadioButton", "ToggleButton", "Spinner", "SeekBar", "EditText")

    fun normal(text: String): String = Normalizer.normalize(text.trim(), Normalizer.Form.NFC).replace(spaces, " ")
    private val desireEnding = Regex("""고\s*싶(?:어(?:요)?|습니다)[.!]*$""")
    fun canonicalGoal(goal: String): String = normal(goal).replace(desireEnding, "고 싶어")
    private fun hasPrivateData(value: String, allowMenuPrice: Boolean = false): Boolean {
        if (hidden.containsMatchIn(value) || sensitiveValue.containsMatchIn(value)) return true
        val remaining = if (allowMenuPrice) menuPrice.replace(value, " ") else value
        return ambiguousNumber.containsMatchIn(remaining) || PiiRules.spans(value).any { it.kind != PiiKind.MONEY }
    }
    fun validGoal(goal: String): Boolean = goal.length in 1..220 && !hasPrivateData(goal)
    private fun publicSearch(n: Element) = n.editable && n.hasInput == false &&
        (n.label.trim() in setOf("검색", "검색어", "검색어 입력", "검색 입력란", "Search") || n.resource?.endsWith("/search_src_text") == true)

    /** Size/position, traversal index and window instance change between visits and aren't identity. */
    fun fields(vararg values: String?): String = buildString {
        for (value in values) if (value == null) append("-;") else append(value.length).append(':').append(value)
    }
    fun identity(n: Element) = fields(n.resource, n.role, normal(n.label), n.enabled.toString(), n.clickable.toString(),
        n.editable.toString(), n.scrollable.toString(), n.checked?.toString(), n.selected?.toString(),
        n.hasInput?.toString(), n.state?.let(::normal), n.value?.let(::normal))

    private fun factoryFontSample(s: Observation, n: Element): Boolean {
        val meta = n.display ?: return false
        if (!meta.localFactoryGlyphSample || s.packageName != SamsungFontSymbols.PACKAGE || n.resource != SamsungFontSymbols.RESOURCE ||
            n.role != "TextView" || n.clickable || n.editable || n.scrollable || n.checked != null || n.selected == true ||
            n.hasInput != null || n.value != null || n.state != null || meta.description != null ||
            n.label != SamsungFontSymbols.redacted || meta.text != SamsungFontSymbols.redacted) return false
        val b = n.bounds
        return s.privateRegions.none { r -> r.left < b.right && b.left < r.right && r.top < b.bottom && b.top < r.bottom }
    }

    /** Some native accessibility trees repeat a row's accessible name as separate title/summary leaves. */
    private fun representedTextOwner(n: Element, label: String, byPath: Map<String, Element>): Element? {
        if (n.role != "TextView" || n.resource !in setOf("android:id/title","android:id/summary") ||
            n.clickable || n.editable || n.scrollable || n.checked != null || n.selected == true ||
            n.state != null || n.value != null || n.hasInput != null) return null
        val meta = n.display ?: return null
        if (meta.heading || meta.description != null || meta.text?.let(::normal) != label || label.isBlank()) return null
        var path = n.path
        while ('/' in path) {
            path = path.substringBeforeLast('/')
            val owner = byPath[path] ?: return null
            if (owner.editable || owner.scrollable || owner.role in statefulRoles) return null
            if (owner.clickable) {
                return owner.takeIf { it.enabled == n.enabled && normal(it.label).split(" · ").count { part -> part == label } == 1 }
            }
        }
        return null
    }

    fun screenBody(s: Observation, samsungSettings: Boolean = false): String? {
        if (!s.complete || s.omitted != 0 || s.packageName.isBlank() || s.elements.size !in 1..400 ||
            ScreenPrivacyPolicy.isSensitiveApp(s.packageName) || ScreenPrivacyPolicy.isContactApp(s.packageName) ||
            ScreenPrivacyPolicy.isMessagingApp(s.packageName) || s.packageName.contains("permissioncontroller") ||
            s.packageName in setOf("com.android.systemui", "com.google.android.documentsui", "com.android.documentsui")) return null
        val visible = s.elements.filter { it.visible && !it.bounds.isEmpty }
        val searches = visible.filter(::publicSearch)
        if (s.privateRegions.any { r -> searches.none { it.bounds == r } }) return null
        val clickablePaths = visible.filter { it.clickable }.map { it.path }.toSet()
        val byPath = visible.associateBy { it.path }
        val represented = mutableMapOf<Pair<String,String>, MutableList<Element>>()
        val rows = ArrayList<String>()
        for (node in visible) {
            val resource = node.resource.orEmpty().replace(resourceWords, "$1_$2")
            if (node.editable && !publicSearch(node) || node.role.contains("dialog", true) || node.role.contains("popup", true) ||
                popupId.containsMatchIn(resource) || privateResource.containsMatchIn(resource) || sensitiveValue.containsMatchIn(resource) || ambiguousNumber.containsMatchIn(resource)) return null
            // Omit only the independently attested static factory sample. All other hidden labels reject the screen.
            if (samsungSettings && factoryFontSample(s, node)) continue
            val label = normal(node.label)
            if (label.length > 180 || hidden.containsMatchIn(label) || dialogText.containsMatchIn(label) ||
                AccessibilityNodePrivacy.isPublicPopupNotice(label)) return null
            // A plain toolbar tab named 결제 may sit next to a harmless category. A checkout heading is a different context.
            if (privatePage.matches(label) && !node.clickable &&
                generateSequence(node.path.substringBeforeLast('/', "")) { it.substringBeforeLast('/', "").takeIf(String::isNotEmpty) }
                    .none { it in clickablePaths }) return null
            // Pure hierarchy wrappers may aggregate child labels in traversal order. Use their actual children instead.
            val layout = node.role.endsWith("Layout") || node.role.endsWith("ViewGroup") ||
                node.role in setOf("RecyclerView", "ScrollView", "ListView", "ViewPager")
            if (!node.clickable && !node.editable && (syntheticLabel.matches(label) ||
                    layout && node.display?.text == null && node.display?.description == null)) continue
            if (hasPrivateData(label, allowMenuPrice = true) ||
                node.state?.let { hasPrivateData(it) } == true || node.value?.let { hasPrivateData(it) } == true) return null
            val owner = representedTextOwner(node,label,byPath)
            if (owner == null) rows += identity(node)
            else represented.getOrPut(owner.path to label) { mutableListOf() }.add(node)
        }
        // A single exact copy is redundant. Multiple same-named children are ambiguous; retain their multiplicity.
        for (copies in represented.values) if (copies.size > 1) copies.mapTo(rows,::identity)
        if (rows.isEmpty()) return null
        rows.sort()
        return fields(s.packageName, *rows.toTypedArray())
    }

    fun safeTarget(screen: Observation, target: Element): Boolean {
        if (!DecisionTapGuide.isSafeTapCandidate(target) || target.role in statefulRoles ||
            !target.state.isNullOrBlank() || target.selected == true) return false
        val title = normal(target.label).substringBefore(" · ")
        if (title.length !in 1..60 || title.lowercase() in genericConfirmation || syntheticLabel.matches(title) || consequential.containsMatchIn(target.label) ||
            consequential.containsMatchIn(target.resource?.substringAfterLast('/').orEmpty()) || hasPrivateData(title)) return false
        val visible = screen.elements.filter { it.visible && !it.bounds.isEmpty }
        if (visible.count { it.clickable && normal(it.label).substringBefore(" · ") == title } != 1) return false
        if (visible.any { it.path.startsWith(target.path + "/") &&
                (it.clickable || it.editable || it.checked != null || it.value != null || it.role in statefulRoles) }) return false
        return Grounding.resolve(screen, screen, target.id) != null
    }
}
