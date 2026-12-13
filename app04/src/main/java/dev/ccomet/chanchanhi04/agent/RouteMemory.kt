package dev.ccomet.chanchanhi04.agent

import android.content.Context
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** Only the active session may stage an observed tap; durable memory is updated after verified goal completion. */
class RouteMemory internal constructor(key: () -> ByteArray, private val load: () -> String?,
    private val save: (String) -> Unit, private val now: () -> Long = System::currentTimeMillis,
    private val samsungSettings: Boolean = false) {
    class Step internal constructor(internal val goal: String, internal val from: String, internal val target: String,
        internal val to: String)
    class Hit internal constructor(val call: ToolCall, internal val step: Step, internal val app: String,
        internal val epoch: Long, internal val sourceId: Long, internal val goalKeys: List<String>)
    /** Counts describe observed index rows and actionable nodes. Digests and screen text stay in memory. */
    internal data class Lookup(val reason: String, val modes: List<String> = emptyList(),
        val candidateSteps: Int? = null, val matchMode: String? = null,
        val targetMatches: Int? = null, val hit: Hit? = null)
    private data class Entry(val step: Step, val time: Long)
    private val mac by lazy { Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key(), "HmacSHA256")) } }
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private var entries: Map<String, Entry>? = null
    private fun digest(type: String, value: String): String =
        encoder.encodeToString(mac.doFinal(RouteMemoryPolicy.fields(type, value).toByteArray(Charsets.UTF_8)))
    private fun key(s: Step) = s.goal + s.from
    // Keep the old text namespace readable. A typed intent can never collide with a user typing its name.
    private fun textKey(goal: String) = digest("goal", RouteMemoryPolicy.canonicalGoal(goal))
    private fun intentKey(intent: GoalIntent.Known) = digest("semantic-goal-v1", intent.key)
    private fun screenKey(s: Observation) = RouteMemoryPolicy.screenBody(s,samsungSettings)?.let { digest("screen", it) }
    internal fun eligibleScreen(screen: Observation): Boolean = RouteMemoryPolicy.screenBody(screen,samsungSettings) != null

    private fun records(): Map<String, Entry> {
        entries?.let { return it }
        val stored = load()
        val parsed = runCatching<Map<String, Entry>> {
            if (stored.isNullOrBlank() || stored.length > 48_000) return@runCatching emptyMap()
            val doc = JSONObject(stored)
            require(doc.getInt("v") == 1)
            val rows = doc.getJSONArray("routes")
            require(rows.length() <= LIMIT)
            val loaded = mutableMapOf<String, Entry>()
            for (index in 0 until rows.length()) {
                val row = rows.getJSONArray(index)
                require(row.length() == 5)
                val parts = (0..3).map { row.getString(it).also { part -> require(TAG.matches(part)) } }
                val step = Step(parts[0], parts[1], parts[2], parts[3])
                require(step.from != step.to && !loaded.containsKey(key(step)))
                val saved = row.getLong(4)
                if (fresh(saved)) loaded[key(step)] = Entry(step, saved)
            }
            loaded
        }.getOrElse { emptyMap() }
        entries = parsed
        return parsed
    }

    private fun fresh(timestamp: Long) = timestamp in (now() - MAX_AGE_MS)..now()
    private fun replace(next: Map<String, Entry>) {
        val bounded = next.values.filter { fresh(it.time) }.sortedByDescending { it.time }.take(LIMIT)
        val rows = JSONArray()
        for ((s, saved) in bounded) rows.put(JSONArray().put(s.goal).put(s.from).put(s.target).put(s.to).put(saved))
        save(JSONObject().put("v", 1).put("routes", rows).toString())
        entries = bounded.associateBy { key(it.step) }
    }

    fun lookup(goal: String, screen: Observation): Hit? = lookup(goal, screen, intent = null, allowLegacy = true)

    internal fun lookup(goal: String, screen: Observation, intent: GoalIntent.Known?, allowLegacy: Boolean): Hit? =
        search(goal, screen, intent, allowLegacy).hit

    @Synchronized internal fun search(goal: String, screen: Observation, intent: GoalIntent.Known?,
        allowLegacy: Boolean): Lookup {
        return try {
            val current = records()
            if (current.isEmpty()) return Lookup("empty", candidateSteps = 0)
            if (!RouteMemoryPolicy.validGoal(goal)) return Lookup("goal_ineligible")
            val byMode = buildMap {
                if (intent != null && intent.appPackage == screen.packageName) put("intent", intentKey(intent))
                if (allowLegacy) put("text", textKey(goal))
            }
            if (byMode.isEmpty()) return Lookup("app_scope")
            val modes = byMode.keys.toList()
            val candidates = current.values.count { it.step.goal in byMode.values && fresh(it.time) }
            if (candidates == 0) return Lookup("goal_missing", modes, candidates)
            val source = screenKey(screen) ?: return Lookup("screen_ineligible", modes, candidates)
            for ((mode, key) in byMode) {
                val entry = current[key + source]?.takeIf { fresh(it.time) } ?: continue
                val targets = screen.elements.filter { it.visible && it.enabled && it.clickable &&
                    digest("target", RouteMemoryPolicy.identity(it)) == entry.step.target }
                val target = targets.singleOrNull()
                val reason = when {
                    targets.isEmpty() -> "target_missing"
                    target == null -> "target_ambiguous"
                    !RouteMemoryPolicy.safeTarget(screen, target) -> "target_ineligible"
                    else -> "matched"
                }
                val hit = if (reason == "matched" && target != null)
                    bind(entry, screen, byMode.values.toList(), target) else null
                return Lookup(reason, modes, candidates, mode, targets.size, hit)
            }
            Lookup("screen_changed", modes, candidates)
        } catch (_: Exception) { Lookup("unavailable") }
    }

    private fun bind(entry: Entry, screen: Observation, goalKeys: List<String>, target: Element): Hit {
        val title = RouteMemoryPolicy.normal(target.label).substringBefore(" · ")
        val call = ToolCall("memory-" + UUID.randomUUID(), Tool.GUIDE, "이전에 확인한 메뉴를 찾았어요.",
            screen.id, target.id, action = Action.TAP, instruction = "‘$title’ 항목을 눌러주세요.",
            expectedChange = "메뉴를 연 뒤 화면을 다시 확인합니다.")
        return Hit(call, entry.step, screen.packageName, screen.epoch, screen.id, goalKeys)
    }

    /** The caller must have observed the matching tap on this actual grounded source. */
    fun stage(goal: String, before: Observation, call: ToolCall, after: Observation): Step? =
        stage(goal, before, call, after, intent = null, allowLegacy = true)

    @Synchronized internal fun stage(goal: String, before: Observation, call: ToolCall, after: Observation,
        intent: GoalIntent.Known?, allowLegacy: Boolean): Step? {
        if (call.tool != Tool.GUIDE || call.action != Action.TAP || call.nodeId == null || call.snapshotId != before.id ||
            call.region != null || call.gesturePath != null || before.packageName != after.packageName ||
            before.epoch != after.epoch || after.id <= before.id) return null
        return try {
            if (!RouteMemoryPolicy.validGoal(goal)) return null
            val goalId = when {
                intent != null && intent.appPackage == before.packageName -> intentKey(intent)
                allowLegacy -> textKey(goal)
                else -> return null
            }
            val target = before.elements.singleOrNull { it.id == call.nodeId } ?: return null
            if (!RouteMemoryPolicy.safeTarget(before, target)) return null
            val from = screenKey(before) ?: return null
            val to = screenKey(after) ?: return null
            if (from == to) null else Step(goalId, from, digest("target", RouteMemoryPolicy.identity(target)), to)
        } catch (_: Exception) { null }
    }

    /** Independent destination evidence; the caller must first observe a correlated real click. */
    fun namedMenuHeading(before: Observation, target: Element, after: Observation): Element? =
        RouteMemoryHeadings.find(before, target, after, samsungSettings)

    fun arrivedAtNamedMenu(before: Observation, target: Element, after: Observation): Boolean =
        namedMenuHeading(before, target, after) != null

    @Synchronized fun matches(hit: Hit, after: Observation): Boolean =
        after.packageName == hit.app && after.epoch == hit.epoch && after.id > hit.sourceId && matches(hit.step, after)

    @Synchronized fun matches(step: Step, screen: Observation): Boolean = try {
        step.to == screenKey(screen)
    } catch (_: Exception) { false }

    @Synchronized fun invalidate(hit: Hit) {
        try {
            val current = records()
            // A pre-upgrade text row can describe the very same disproved step as the typed intent.
            val stale = hit.goalKeys.map { it + hit.step.from }.filter { id ->
                val step = current[id]?.step
                step != null && step.target == hit.step.target && step.to == hit.step.to
            }
            if (stale.isEmpty()) return
            val removed = current - stale.toSet()
            entries = removed // Stop using a disproved edge immediately, including when disk storage is unavailable.
            replace(removed)
        } catch (_: Exception) {}
    }

    @Synchronized fun commit(steps: List<Step>): Boolean {
        if (steps.isEmpty() || steps.size > MAX_STEPS || steps.any { it.goal != steps.first().goal } ||
            steps.zipWithNext().any { (a,b) -> a.to != b.from } ||
            steps.map { it.from }.distinct().size != steps.size || steps.any { it.from == steps.last().to }) return false
        return try {
            val updated = LinkedHashMap(records())
            val timestamp = now()
            for (s in steps) updated[key(s)] = Entry(s, timestamp)
            replace(updated)
            true
        } catch (_: Exception) { false }
    }

    companion object {
        private const val LIMIT = 128
        private const val MAX_STEPS = 24
        private const val MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
        private val TAG = Regex("[A-Za-z0-9_-]{43}")
        @Volatile private var appMemory: RouteMemory? = null

        fun inApp(context: Context): RouteMemory = appMemory ?: synchronized(this) {
            appMemory ?: RouteMemoryStorage.open(context.applicationContext).also { appMemory = it }
        }
        fun inMemory(samsungSettings: Boolean = false): RouteMemory {
            val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
            return RouteMemory({key}, {null}, {}, samsungSettings = samsungSettings)
        }
    }
}
