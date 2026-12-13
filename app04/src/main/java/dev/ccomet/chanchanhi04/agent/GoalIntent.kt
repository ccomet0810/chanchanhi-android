package dev.ccomet.chanchanhi04.agent

import java.text.Normalizer

/** Bounded Korean utterance grammar. Only reviewed app/outcome constants become reusable intent keys. */
internal object GoalIntent {
    sealed interface Result
    data class Known(val key: String, val guideGoal: String, val appPackage: String) : Result
    data class Choice(val label: String, val intent: Known)
    data class Clarify(val question: String, val choices: List<Choice>) : Result
    object Unknown : Result
    // Repeating the very same words is still ambiguous here (for example, phone or in-app text).
    object NeedsContext : Result
    enum class Rule { FONT_MENU, FONT_CHANGE, FONT_HOW, FONT_COMPLAINT, READABILITY, BRIGHTNESS, FOOD_CATEGORY, FOOD_ORDER, FOOD_CHOICE, CAMERA_MODE }
    data class Match(val result: Result, val rule: Rule? = null)

    private const val SETTINGS = "com.android.settings"
    private const val KAKAO = "com.kakao.talk"
    private const val BAEMIN = "com.sampleapp"
    private const val CAMERA = "com.sec.android.app.camera"

    private val systemOpen = Known("settings.font_size.open","휴대폰의 글자 크기 설정 화면을 열고 싶어요.",SETTINGS)
    private val systemLarger = Known("settings.font_size.increase","휴대폰 전체의 글씨를 지금보다 크게 하고 싶어요.",SETTINGS)
    private val systemSmaller = Known("settings.font_size.decrease","휴대폰 전체의 글씨를 지금보다 작게 하고 싶어요.",SETTINGS)
    private val brighter = Known("settings.brightness.increase","휴대폰 화면을 지금보다 밝게 하고 싶어요.",SETTINGS)
    private val kakaoOpen = Known("kakaotalk.font_size.open","카카오톡의 글자 크기 설정 화면을 열고 싶어요.",KAKAO)
    private val kakaoLarger = Known("kakaotalk.font_size.increase","카카오톡에서 글씨를 지금보다 크게 하고 싶어요.",KAKAO)
    private val kakaoSmaller = Known("kakaotalk.font_size.decrease","카카오톡에서 글씨를 지금보다 작게 하고 싶어요.",KAKAO)
    private val photo = Known("samsung_camera.mode.photo","삼성 카메라에서 사진 모드 화면을 열고 싶어요.",CAMERA)
    private val video = Known("samsung_camera.mode.video","삼성 카메라에서 동영상 모드 화면을 열고 싶어요.",CAMERA)
    private val chickenMenu = Known("baemin.chicken_category.open","배달의민족에서 치킨 카테고리의 메뉴를 보고 싶어요.",BAEMIN)
    private val orderChicken = Known("baemin.chicken.order","배달의민족에서 치킨을 주문하고 싶어요.",BAEMIN)

    private val fills = Regex("""^(?:(?:혹시|저기요|있잖아요|음|이번엔|이번에는)[,\s]+)+""")
    private val whitespace = Regex("""\s+""")
    // Only a bounded recollection AFTER a complete "…더라?" request. Other clauses may change the task.
    private val recollection = Regex("""(?<=더라)[.?!…,]+(?:아들이|딸이|손자가|손녀가)알려(?:줬|주었)(?:었)?는데(?:까먹었네(?:요)?|잊어버렸네(?:요)?)?$""")
    private fun form(text: String): String {
        val value = Normalizer.normalize(text.trim(),Normalizer.Form.NFC).trimEnd('.', '!', '?', '…').trimEnd()
        // Space folding is used only for whole-string grammar matches; never encode the result as an intent key.
        return recollection.replace(fills.replaceFirst(value,"").replace(whitespace,""),"")
    }

    private const val ASK = "(?:요|줘요?|주세요|줄래(?:요)?|주실래요|주시면좋겠어요)?"
    private const val WISH = "고싶(?:어(?:요)?|다|네(?:요)?|습니다|은데(?:요)?)"
    private const val WANT = "(?:$WISH|는(?:법(?:을)?|방법(?:을)?|걸)(?:좀)?알려$ASK)"
    private const val FONT = "(?:글자|글씨|글꼴)(?:의)?(?:크기|사이즈)?"
    private const val SIZE = "(?:글자|글씨|글꼴)(?:크기(?:와스타일)?|사이즈)"
    private const val SYSTEM = "(?:(?:내|제)?(?:휴대폰|핸드폰|스마트폰|휴대전화|폰)(?:전체|설정)?|시스템|기본설정|설정)"
    private const val SCOPE_PARTICLE = "(?:앱)?(?:에서는|에서|으로|의|은|는)?"
    private val systemPrefix = Regex("^$SYSTEM$SCOPE_PARTICLE")
    private val kakaoPrefix = Regex("^(?:카카오톡|카톡)$SCOPE_PARTICLE")
    private val cameraPrefix = Regex("^(삼성카메라|카메라)(?:앱)?(?:에서는|에서|를|로|의|는)?")
    private val baeminPrefix = Regex("^(?:배달의민족|배민)$SCOPE_PARTICLE")
    private const val OPEN = "(?:(?:열어|보여|찾아)$ASK|열기|열$WANT|(?:들어가|가)$WANT|(?:여는|들어가는)법(?:을)?(?:좀)?알려$ASK|(?:어디(?:에)?(?:있나요|있어요|있어|있지|있을까요)))"
    private val openFont = Regex("$SIZE(?:(?:을|를)정하는)?(?:설정)?(?:메뉴|화면)?(?:으로|로|에|을|를|이|가|은|는|만)?(?:좀)?$OPEN")
    private val whereFont = Regex("$SIZE(?:설정)?(?:메뉴|화면)?(?:을|를|은|는)?(?:어디서|어디에서)(?:바꾸|조절하|설정하)(?:더라|나요|죠|지)(?:요)?")
    private val howLarger = Regex("$FONT(?:을|를)?어떻게(?:키우|늘리)(?:더라|나요|죠|지)(?:요)?")
    private val howSmaller = Regex("$FONT(?:을|를)?어떻게줄이(?:더라|나요|죠|지)(?:요)?")
    private fun change(verb: String, adverb: String, base: String) =
        Regex("$FONT(?:을|를|이|가)?(?:좀)?(?:지금보다|더)?(?:$verb$ASK|$base$WANT|$adverb(?:해$ASK|하$WANT|보$WISH)|$adverb)")
    private val larger = change("(?:키워|늘려)","크게","(?:키우|늘리)")
    private val smaller = change("(?:줄여|작게줄여)","작게","줄이")
    private const val HELP = "(?:[,.?!…]*(?:어떻게(?:해|하죠|해야해|해야하죠|하면돼)(?:요)?))?"
    private val readability = Regex("(?:화면|글씨|글자)(?:이|가)?(?:좀)?(?:(?:잘)?안보(?:여(?:요)?|입니다|이는데(?:요)?)|보기(?:가)?(?:힘들어|어려워)(?:요)?)$HELP")
    // A directional complaint can name a wanted change without an imperative.
    private val tooSmall = Regex("(?:글자|글씨)(?:이|가)?(?:(?:너무|아주)?작아(?:요)?|(?:너무|아주)?작아서(?:[,.…]*(?:잘)?(?:안보여(?:요)?|못읽겠어(?:요)?|읽기(?:가)?(?:힘들어|어려워)(?:요)?)|[,.…]*(?:좀)?(?:더)?크게(?:보고싶(?:어(?:요)?|습니다)|해$ASK)))$HELP")
    private val tooBig = Regex("(?:글자|글씨)(?:이|가)?(?:너무)?커서(?:좀)?작게(?:해$ASK|하$WANT)")
    private val brightness = Regex("(?:화면(?:밝기)?|밝기)(?:을|를)?(?:좀)?(?:더|지금보다)?(?:밝게(?:해$ASK|하$WANT)?|밝혀$ASK)")
    private val browse = Regex("치킨(?:카테고리(?:의)?(?:메뉴)?|메뉴|목록)(?:을|를)?(?:좀)?(?:$OPEN|보$WISH|볼래(?:요)?|보기)")
    private val order = Regex("치킨(?:을)?(?:좀)?(?:시키$WANT|주문하$WANT|시켜$ASK|주문해$ASK|주문하는방법(?:을)?(?:좀)?알려$ASK)")
    private val cameraMode = Regex("(사진|동영상|비디오)모드(?:화면)?(?:로|를|을)?(?:좀)?(?:$OPEN|해$ASK|바꿔$ASK|바꾸$WANT|전환해$ASK|전환하$WANT|보고싶(?:어(?:요)?|습니다))")
    private val generalScreens = setOf(SETTINGS,"dev.ccomet.chanchanhi.practice","dev.ccomet.chanchanhi",
        "com.sec.android.app.launcher","com.google.android.apps.nexuslauncher","com.android.launcher3")

    private enum class Font { OPEN, LARGER, SMALLER }
    private fun fontIntent(mode: Font, kakao: Boolean): Known = when (mode) {
        Font.OPEN -> if (kakao) kakaoOpen else systemOpen
        Font.LARGER -> if (kakao) kakaoLarger else systemLarger
        Font.SMALLER -> if (kakao) kakaoSmaller else systemSmaller
    }

    private fun fontScope(mode: Font) = Clarify("휴대폰 전체 글씨인가요, 카톡 글씨인가요?",listOf(
        Choice("휴대폰 전체",fontIntent(mode,false)),Choice("카카오톡",fontIntent(mode,true))))
    private fun readabilityChoice() = Clarify("글씨를 키울까요, 화면을 밝게 할까요?",listOf(
        Choice("글씨 키우기",systemLarger),Choice("화면 밝게 하기",brighter)))

    /** [foregroundPackage] only disambiguates explicit supported tasks. An unknown app never becomes an inferred target. */
    fun resolve(goal: String, foregroundPackage: String? = null, defaultCameraPackage: () -> String? = { null }): Result =
        match(goal, foregroundPackage, defaultCameraPackage).result

    fun match(goal: String, foregroundPackage: String?, defaultCameraPackage: () -> String? = { null }): Match {
        if (goal.isBlank() || goal.length > 180) return Match(Unknown)
        val text = form(goal)
        val food = baeminPrefix.find(text)
        if (food != null || foregroundPackage == BAEMIN) {
            val request = if (food == null) text else text.substring(food.range.last + 1)
            when {
                browse.matches(request) -> return Match(chickenMenu, Rule.FOOD_CATEGORY)
                order.matches(request) -> return Match(orderChicken, Rule.FOOD_ORDER)
                request == "치킨" -> return Match(Clarify("치킨 메뉴를 볼까요, 주문 방법을 알아볼까요?",
                    listOf(Choice("메뉴 보기",chickenMenu),Choice("주문 방법",orderChicken))), Rule.FOOD_CHOICE)
                food != null -> return Match(Unknown)
            }
        }
        val camera = cameraPrefix.find(text)
        if (camera != null || foregroundPackage == CAMERA) {
            val mode = cameraMode.matchEntire(if (camera == null) text else text.substring(camera.range.last + 1))
            if (mode != null && (camera?.groupValues?.get(1) == "삼성카메라" ||
                    foregroundPackage == CAMERA || (foregroundPackage in generalScreens && defaultCameraPackage() == CAMERA)))
                return Match(if (mode.groupValues[1] == "사진") photo else video, Rule.CAMERA_MODE)
            if (camera != null) return Match(Unknown)
        }

        val kakao = kakaoPrefix.find(text)
        val system = if (kakao == null) systemPrefix.find(text) else null
        val scope = kakao ?: system
        val request = when {
            scope != null -> text.substring(scope.range.last + 1)
            foregroundPackage == KAKAO -> text.removePrefix("여기")
            else -> text
        }
        val font = when {
            openFont.matches(request) || whereFont.matches(request) -> Font.OPEN to Rule.FONT_MENU
            larger.matches(request) -> Font.LARGER to Rule.FONT_CHANGE
            howLarger.matches(request) -> Font.LARGER to Rule.FONT_HOW
            tooSmall.matches(request) -> Font.LARGER to Rule.FONT_COMPLAINT
            smaller.matches(request) -> Font.SMALLER to Rule.FONT_CHANGE
            howSmaller.matches(request) -> Font.SMALLER to Rule.FONT_HOW
            tooBig.matches(request) -> Font.SMALLER to Rule.FONT_COMPLAINT
            else -> null
        }
        val general = foregroundPackage in generalScreens
        if (font != null) {
            val (mode, rule) = font
            val result = when {
                kakao != null -> fontIntent(mode,true)
                system != null -> fontIntent(mode,false)
                foregroundPackage == KAKAO -> fontScope(mode)
                general -> fontIntent(mode,false)
                else -> NeedsContext
            }
            return Match(result, rule)
        }
        val phoneScope = kakao == null && (system != null || general)
        if (readability.matches(request)) return Match(if (phoneScope) readabilityChoice() else NeedsContext, Rule.READABILITY)
        if (brightness.matches(request)) return Match(if (phoneScope) brighter else NeedsContext, Rule.BRIGHTNESS)
        return Match(Unknown)
    }

    /** Android's system font scale can verify only whole-device size changes. */
    fun fontDirection(intent: Known?): Int = when (intent) {
        systemLarger -> 1
        systemSmaller -> -1
        else -> 0
    }

    /** Only replies identifying one offered outcome resolve a choice. Free-form elaboration is handed back intact. */
    fun answer(clarify: Clarify, reply: String): Known? {
        if (reply.isBlank() || reply.length > 180) return null
        val value = form(reply).removeSuffix("요")
        val index = when (value) {
            "첫번째","첫째","1번" -> 0
            "두번째","둘째","2번" -> 1
            else -> -1
        }
        if (index >= 0) return clarify.choices.getOrNull(index)?.intent
        val match = clarify.choices.filter { choice ->
            value == form(choice.label) || when (choice.label) {
                "휴대폰 전체" -> value in setOf("휴대폰","핸드폰","폰전체","전체")
                "카카오톡" -> value == "카톡"
                "글씨 키우기" -> value in setOf("글씨","글자","글자크기","글자를크게","글씨를크게")
                "화면 밝게 하기" -> value in setOf("화면밝기","밝기","화면을밝게","밝게")
                "메뉴 보기" -> value in setOf("메뉴","카테고리")
                "주문 방법" -> value in setOf("주문","주문하기")
                else -> false
            }
        }.singleOrNull()
        if (match != null) return match.intent
        // "글씨를 크게" still leaves scope unanswered when both offered apps could do that.
        val distinguishesApps = clarify.choices.map { it.intent.appPackage }.distinct().size > 1
        val spoken = form(reply)
        if (distinguishesApps && !systemPrefix.containsMatchIn(spoken) && !kakaoPrefix.containsMatchIn(spoken)) return null
        val singleScope = clarify.choices.map { it.intent.appPackage }.distinct().singleOrNull()
        val specific = resolve(reply,singleScope) as? Known ?: return null
        return clarify.choices.singleOrNull { it.intent.key == specific.key }?.intent
    }
}
