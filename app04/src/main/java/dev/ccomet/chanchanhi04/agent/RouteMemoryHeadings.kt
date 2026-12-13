package dev.ccomet.chanchanhi04.agent

/** Evidence for a real click whose OS event omitted its source. No screen coordinates serve as a tap target. */
internal object RouteMemoryHeadings {
    private val titleIds = setOf("action_bar_title", "toolbar_title", "collapsing_toolbar_title", "collapsing_app_bar_title",
        "collapsing_app_bar_extended_title", "app_bar_title")
    private val toolbarIds = setOf("toolbar", "action_bar", "collapsing_toolbar", "app_bar", "appbar")
    private val listRoles = setOf("RecyclerView", "ListView", "GridView", "AbsListView", "WebView")
    private val listIds = setOf("recycler_view", "recyclerview", "list", "preference_list", "preferences_list")
    private fun part(n: Element) = n.resource?.substringAfterLast('/')
    private fun parent(path: String) = path.substringBeforeLast('/', "")
    private fun visible(n: Element) = n.visible && !n.bounds.isEmpty
    private fun title(s: String) = RouteMemoryPolicy.normal(s)

    private class Page(private val s: Observation, private val samsung: Boolean) {
        val nodes = s.elements.filter(::visible)
        private val byPath = nodes.associateBy { it.path }
        private fun ancestors(n: Element): List<Element> =
            generateSequence(parent(n.path).takeIf(String::isNotEmpty)) { parent(it).takeIf(String::isNotEmpty) }
                .mapNotNull(byPath::get).toList()
        private fun coordinator(n: Element) = samsung && s.packageName == "com.android.settings" &&
            n.resource == "com.android.settings:id/coordinator"
        private fun listContainer(n: Element) = n.role in listRoles || part(n) in listIds

        private fun headerRank(n: Element): Int {
            if (n.clickable || n.editable || !n.enabled || n.role != "TextView" || n.label.isBlank()) return 0
            val chain = ancestors(n)
            if (chain.any { it.clickable || it.editable || it.role.endsWith("CardView") || listContainer(it) ||
                    it.scrollable && !coordinator(it) }) return 0
            if (part(n) in titleIds || n.display?.heading == true || chain.any { part(it) in toolbarIds }) return 2
            // One UI also exposes an unlabelled (no resource ID) standalone TextView directly on its coordinator.
            // Require corroboration from a different list branch beneath it and exact, independently exposed text.
            val enclosing = byPath[parent(n.path)] ?: return 0
            if (!coordinator(enclosing) || n.resource != null || n.display?.text?.let(::title) != title(n.label)) return 0
            val contentBelow = nodes.any { list ->
                list.path.startsWith(enclosing.path + "/") && !list.path.startsWith(n.path + "/") &&
                    (listContainer(list) || list.scrollable) && list.role != "WebView" &&
                    nodes.asSequence().filter { it.clickable && it.enabled && it.path.startsWith(list.path + "/") }
                        .minOfOrNull { it.bounds.top }?.let { n.bounds.bottom <= it } == true
            }
            return if (contentBelow) 1 else 0
        }

        fun headers() = nodes.mapNotNull { n -> headerRank(n).takeIf { it > 0 }?.let { rank -> n to rank } }
        fun insideWebContent(n: Element) = n.role == "WebView" || ancestors(n).any { it.role == "WebView" }
    }

    fun find(before: Observation, target: Element, after: Observation, samsung: Boolean): Element? {
        if (before.packageName != after.packageName || before.epoch != after.epoch || after.id <= before.id ||
            before.windowId < 0 || after.windowId < 0 || before.windowId == after.windowId) return null
        val original = before.elements.singleOrNull { it.id == target.id } ?: return null
        if (original != target || !RouteMemoryPolicy.safeTarget(before, original) ||
            RouteMemoryPolicy.screenBody(before,samsung) == null || RouteMemoryPolicy.screenBody(after,samsung) == null) return null
        val source = Page(before, samsung)
        if (source.insideWebContent(original)) return null
        val full = title(original.label)
        val name = full.substringBefore(" · ")
        if (name != full && source.nodes.none { it.path.startsWith(original.path + "/") && !it.clickable &&
                it.role == "TextView" && part(it) == "title" && title(it.label) == name }) return null
        if (source.headers().any { title(it.first.label) == name }) return null
        val destination = Page(after, samsung)
        if (destination.nodes.any { it.clickable && title(it.label).substringBefore(" · ") == name }) return null
        val headers = destination.headers()
        // Collapsing toolbars may repeat one title twice. A competing page title makes arrival ambiguous.
        if (headers.isEmpty() || headers.any { title(it.first.label) != name }) return null
        return headers.maxByOrNull { it.second }?.first
    }
}
