package dev.ccomet.chanchanhi04.agent

import com.example.aplassistmvp0.accessibility.NodeBounds
import dev.ccomet.chanchanhi04.privacy.ScreenPrivacyPolicy
import dev.ccomet.chanchanhi04.setup.AssistantPicker

/** Local, one-frame matching. Never forward recognized strings, the picture, or suggested coordinates. */
internal class LocalTextPlan private constructor(
    private val labels: Set<String>, private val kind: Kind
) {
    private enum class Kind { PICKER, ROUTINE, GENERAL }
    val picker get() = kind == Kind.PICKER
    val needsObservedWindow get() = kind == Kind.GENERAL
    internal data class Line(val text: String, val bounds: NodeBounds)
    companion object {
        fun assistant(label: String) = LocalTextPlan(setOf(label), Kind.PICKER)
        fun gallery(options: Set<String>) = options.takeIf { it.isNotEmpty() }?.let {
            LocalTextPlan(if ("모드 및 루틴" in it) it + "모드와 루틴" else it, Kind.ROUTINE)
        }
        private val navigation = listOf("글자 크기와 스타일", "글자 크기", "글꼴 크기", "디스플레이",
            "화면 밝기", "다크 모드 예약", "소리 및 진동", "벨소리", "화면 자동 꺼짐 시간", "언어", "접근성", "기본 앱 선택",
            "타이머", "앨범", "사진", "카메라", "갤러리", "설정", "검색", "내 정보", "메뉴", "더보기")
        private fun normalized(value: String) = value.filterNot(Char::isWhitespace).lowercase()
        fun general(goal: String): LocalTextPlan? {
            val text = normalized(goal)
            val possible = navigation.filter { normalized(it) in text }.toMutableSet()
            if (listOf("글씨크기","글씨키","글자키").any { it in text }) possible += "글자 크기"
            if (possible.isEmpty()) return null
            return LocalTextPlan(possible, Kind.GENERAL)
        }
        private val sensitive = Regex("비밀번호|인증번호|계좌|카드번호|결제|송금|인증서|본인인증|password|passcode|payment|verificationcode")
        private val decisions = setOf("확인","동의","허용","거부","취소","수락","변경","삭제","저장","전송","승인",
            "ok","confirm","allow","deny","cancel","delete","agree","save","send")
    }

    fun permits(pkg: String): Boolean {
        if (pkg.isBlank() || ScreenPrivacyPolicy.isSensitiveApp(pkg)) return false
        return when (kind) {
            Kind.PICKER -> pkg in AssistantPicker.controllers || pkg == "com.android.settings"
            Kind.ROUTINE -> if ("모드 및 루틴" in labels) pkg == "com.android.settings"
                else pkg == GalleryRoutineGuide.PACKAGE
            Kind.GENERAL -> !ScreenPrivacyPolicy.isMessagingApp(pkg) && !ScreenPrivacyPolicy.isContactApp(pkg) &&
                pkg !in AssistantPicker.controllers &&
                pkg !in setOf("android","com.android.systemui","com.android.packageinstaller",GalleryRoutineGuide.PACKAGE)
        }
    }

    // Some role pickers expose the system window title but no package or accessible root.
    // This exception is limited to the active assistant task. Never override a conflicting owner.
    fun permitsWindow(pkg: String?, title: String): Boolean =
        if (pkg.isNullOrBlank()) kind == Kind.PICKER && AssistantPicker.isTitle(title) else permits(pkg)

    fun locate(lines: List<Line>, width: Int, height: Int, pickerTitle: String? = null): NodeBounds? {
        if (width <= 0 || height <= 0) return null
        val words = lines.map { normalized(it.text) }
        if (words.any { it in decisions || sensitive.containsMatchIn(it) ||
                it.contains("허용하시겠") || it.contains("변경하시겠") || it.contains("동의하시겠") }) return null
        val targets = labels.map(::normalized).filter { it.length >= 2 }.toSet()
        val hit = lines.singleOrNull { normalized(it.text) in targets } ?: return null
        val b = hit.bounds
        if (b.isEmpty || b.top <= 0 || b.left < 0 || b.bottom > height || b.right > width ||
            b.bottom - b.top > height/6 || b.right - b.left > width*0.94) return null
        if (kind == Kind.PICKER) {
            // A toolbar icon is sometimes included in the OCR line. Trust the exact Android
            // window title in that case, never a fuzzy reading of the app's own name.
            val knownTitle = pickerTitle != null && AssistantPicker.isTitle(pickerTitle)
            val heading = lines.firstOrNull {
                it.bounds.bottom < b.top && it.bounds.top < height/3 && (AssistantPicker.isTitle(it.text) ||
                    knownTitle && it.bounds.top < height/6 && ("디지털" in it.text || "어시스" in it.text))
            } ?: return null
            val others = lines.filter { it !== hit && it.bounds.top >= heading.bounds.bottom }
            val knownPeer = others.any { normalized(it.text) in setOf("없음","none","google","bixby","빅스비","gemini") }
            val aligned = others.filter { kotlin.math.abs(it.bounds.left-b.left) < width/16 &&
                kotlin.math.abs(it.bounds.top-b.top) > b.bottom-b.top && it.text.length <= 40 }
            if (!knownPeer && (!knownTitle || aligned.size < 2)) return null
        }
        if (kind != Kind.PICKER && b.top < height / 10) return null
        return b
    }
}
