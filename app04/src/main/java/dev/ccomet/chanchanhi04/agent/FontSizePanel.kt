package dev.ccomet.chanchanhi04.agent

/** Local, live evidence for a system font-size adjustment. No coordinates or scale values are persisted. */
internal class FontSizePanel private constructor(private val slider: Element, private val container: String?,
    private val evidence: Set<Int>) {
    fun citedBy(nodes: List<Int>) = nodes.any { it in evidence }

    fun adjusts(action: Action?, target: Element?, direction: Int): Boolean {
        if (target == null || target.editable || !target.enabled) return false
        if (target.id == slider.id) return action in setOf(Action.TAP, Action.ADJUST, Action.DRAG, Action.SWIPE_LEFT, Action.SWIPE_RIGHT)
        if (action != Action.TAP || !target.clickable) return false
        val id = target.resource?.substringAfterLast('/').orEmpty()
        val names = if (direction > 0) increase else decrease
        val inContainer = container != null && target.path.startsWith(container + "/")
        return (inContainer || id.startsWith("font_size_")) &&
            (target.label.trim().lowercase() in names || id.removePrefix("font_size_") in names)
    }

    fun atLimit(direction: Int): Boolean {
        val match = range.matchEntire(slider.value.orEmpty()) ?: return false
        val (value, min, max) = match.groupValues.drop(1).map { it.toFloatOrNull() ?: return false }
        return value.isFinite() && min.isFinite() && max.isFinite() && max > min &&
            value == (if (direction > 0) max else min)
    }

    companion object {
        private val titles = setOf("글자 크기", "글씨 크기", "글꼴 크기", "글자 크기와 스타일", "글꼴 크기 및 스타일",
            "디스플레이 크기 및 텍스트", "font size", "font size and style", "display size and text")
        private val fontRows = setOf("글자 크기", "글씨 크기", "글꼴 크기", "font size")
        private val headers = setOf("action_bar_title", "toolbar_title", "collapsing_toolbar_title", "collapsing_app_bar_extended_title")
        private val containers = setOf("font_size_seek_bar_container", "font_size_seekbar_container", "font_size_slider")
        private val sliderIds = setOf("font_size_seek_bar", "font_size_seekbar", "font_size_slider", "font_size")
        private val increase = setOf("+", "크게", "글자 크기 키우기", "글자 크기 늘리기", "increase", "plus", "larger", "button_plus")
        private val decrease = setOf("-", "−", "작게", "글자 크기 줄이기", "글자 크기 작게", "decrease", "minus", "smaller", "button_minus")
        private val range = Regex("""([-+.\dEe]+) \(([-+.\dEe]+)\.\.([-+.\dEe]+)\)""")

        fun read(screen: Observation): FontSizePanel? {
            if (screen.packageName != "com.android.settings" || !screen.complete || screen.omitted != 0) return null
            val nodes = screen.elements.filter { it.visible && !it.bounds.isEmpty }
            val texts = nodes.filter { it.role == "TextView" && !it.clickable && !it.editable && it.label.trim().lowercase() in titles }
            if (texts.isEmpty()) return null
            val ranges = nodes.filter { it.role in setOf("SeekBar", "Slider") }
            val sliders = ranges.mapNotNull { slider ->
                val container = nodes.firstOrNull { it.resource?.substringAfterLast('/') in containers && slider.path.startsWith(it.path + "/") }
                val named = container != null || slider.resource?.substringAfterLast('/') in sliderIds ||
                    slider.label.trim().lowercase() in fontRows
                // For a slider without its own name require a single range on an explicitly titled font-size page.
                val standalone = ranges.size == 1 && texts.any { heading ->
                    heading.label.trim().lowercase() !in setOf("디스플레이 크기 및 텍스트", "display size and text") &&
                        (heading.display?.heading == true || heading.resource?.substringAfterLast('/') in headers)
                }
                if (named || standalone) FontSizePanel(slider, container?.path, texts.map { it.id }.toSet() + slider.id) else null
            }
            return sliders.singleOrNull()
        }
    }
}
