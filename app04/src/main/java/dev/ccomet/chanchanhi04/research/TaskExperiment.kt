package dev.ccomet.chanchanhi04.research

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.Executors

internal data class ExperimentTask(
    val task: String,
    val startedAt: Long? = null,
    val endedAt: Long? = null,
    val elapsedMs: Long? = null,
    val outcome: String? = null,
    val helpAtMs: Long? = null,
    val helpCount: Int? = null,
    val initialChoice: String? = null,
    val invokedAtMs: Long? = null,
    val guidedAtMs: Long? = null,
    val guideShownAtMs: Long? = null,
    val difficulty: Int? = null,
    val comment: String? = null,
) {
    fun json(): JSONObject = JSONObject()
        .put("task", task)
        .putOpt("startedAt", startedAt).putOpt("endedAt", endedAt)
        .putOpt("elapsedMs", elapsedMs).putOpt("outcome", outcome)
        .putOpt("helpAtMs", helpAtMs).putOpt("helpCount", helpCount)
        .putOpt("initialChoice", initialChoice).putOpt("invokedAtMs", invokedAtMs)
        .putOpt("guidedAtMs", guidedAtMs).putOpt("guideShownAtMs", guideShownAtMs)
        .putOpt("difficulty", difficulty).putOpt("comment", comment)

    fun finish(outcome: String, now: Long) = copy(
        outcome = outcome,
        endedAt = startedAt?.let { now },
        elapsedMs = startedAt?.let { now - it },
    )
}

internal data class ExperimentState(
    val runId: String,
    val participantId: String,
    val mode: String,
    val phase: String,
    val currentTask: Int,
    val revision: Long,
    val startedAt: Long,
    val updatedAt: Long,
    val tasks: List<ExperimentTask>,
) {
    val current get() = tasks[currentTask - 1]

    fun replace(task: ExperimentTask): ExperimentState =
        copy(tasks = tasks.toMutableList().apply { set(currentTask - 1, task) })

    fun json(): JSONObject = JSONObject()
        .put("protocol", "tasks-1").put("runId", runId).put("participantId", participantId)
        .put("mode", mode).put("phase", phase).put("currentTask", currentTask)
        .put("revision", revision).put("startedAt", startedAt).put("updatedAt", updatedAt)
        .put("tasks", JSONArray(tasks.map { it.json() }))
}

private val taskIds = listOf("accessibility", "assistant", "gallery")

private fun JSONObject.longOrNull(key: String) = if (isNull(key)) null else getLong(key)
private fun JSONObject.textOrNull(key: String) = if (isNull(key)) null else getString(key)

private fun JSONObject.readState(): ExperimentState {
    require(getString("protocol") == "tasks-1")
    val records = getJSONArray("tasks")
    val tasks = taskIds.mapIndexed { index, task ->
        with(records.getJSONObject(index)) {
            require(getString("task") == task)
            ExperimentTask(
                task, longOrNull("startedAt"), longOrNull("endedAt"), longOrNull("elapsedMs"),
                textOrNull("outcome"), longOrNull("helpAtMs"), longOrNull("helpCount")?.toInt(),
                textOrNull("initialChoice"), longOrNull("invokedAtMs"), longOrNull("guidedAtMs"),
                longOrNull("guideShownAtMs"), longOrNull("difficulty")?.toInt(), textOrNull("comment"),
            )
        }
    }
    return ExperimentState(
        getString("runId"), getString("participantId"), getString("mode"), getString("phase"),
        getInt("currentTask").also { require(it in 1..tasks.size) }, getLong("revision"),
        getLong("startedAt"), getLong("updatedAt"), tasks,
    )
}

internal data class ExperimentTime(val wallMs: Long, val uptimeMs: Long, val boot: Int)

// Attribution only. A free-form request must mention both the context and the action.
// This decision never changes the guide the user receives.
internal fun isGalleryRotationRequest(goal:String):Boolean {
    val value = goal.lowercase().filterNot(Char::isWhitespace)
    return ("갤러리" in value || "사진" in value || "gallery" in value || "photos" in value) &&
        listOf("자동회전","화면회전","화면방향","가로모드","가로화면","autorotat","screenrotation")
            .any { it in value }
}

// Keep the boot identity and monotonic time on this device only.
private data class Checkpoint(val state: ExperimentState, val uptimeMs: Long, val boot: Int) {
    fun timestamp(now: ExperimentTime): Long {
        // elapsedRealtime includes screen-off time and survives process recreation.
        // Across reboots only the wall clock survives. Never roll back a recorded event.
        return if (boot == now.boot && now.uptimeMs >= uptimeMs) {
            state.updatedAt + (now.uptimeMs - uptimeMs)
        } else {
            maxOf(state.updatedAt, now.wallMs)
        }
    }

    fun encode(): String = JSONObject().put("snapshot", state.json())
        .put("uptime", uptimeMs).put("boot", boot).toString()
}

private fun decode(raw: String): Checkpoint? = runCatching {
    val json = JSONObject(raw)
    Checkpoint(json.getJSONObject("snapshot").readState(), json.getLong("uptime"), json.getInt("boot"))
}.getOrNull()

/** One consented run per participant. Each update includes all three tasks for offline retries. */
internal class TaskExperiment(
    private val load: (String) -> String?,
    private val save: (String, String) -> Unit,
    private val clock: () -> ExperimentTime,
) {
    constructor(context: Context) : this(
        load = reader(context.applicationContext),
        save = writer(context.applicationContext),
        clock = deviceClock(context.applicationContext),
    )

    private val mutableState = MutableStateFlow<ExperimentState?>(null)
    val state: StateFlow<ExperimentState?> = mutableState
    private var checkpoint: Checkpoint? = null
    private var guidanceSession: Pair<String,String>? = null

    @Synchronized
    fun bind(participantId: String?) {
        guidanceSession = null
        checkpoint = participantId?.let { id ->
            load("run-$id")?.let(::decode)?.takeIf { it.state.participantId == id }
        }
        mutableState.value = checkpoint?.state
    }

    @Synchronized
    fun enroll(participantId: String, compact: Boolean): Boolean {
        if (participantId.isBlank()) return false
        if (load("run-$participantId") != null) {
            bind(participantId)
            return false
        }
        val now = clock()
        val start = ExperimentState(
            UUID.randomUUID().toString(), participantId, if (compact) "compact" else "large",
            "ready", 1, 1, now.wallMs, now.wallMs, taskIds.map { ExperimentTask(it) },
        )
        return persist(start, now)
    }

    private fun persist(next: ExperimentState, now: ExperimentTime): Boolean {
        val record = Checkpoint(next, now.uptimeMs, now.boot)
        save("run-${next.participantId}", record.encode())
        checkpoint = record
        mutableState.value = next
        return true
    }

    @Synchronized
    private fun change(transition: ExperimentState.(Long) -> ExperimentState?): Boolean {
        val prior = checkpoint ?: return false
        val now = clock()
        val at = prior.timestamp(now)
        val next = prior.state.transition(at) ?: return false
        return persist(next.copy(revision = prior.state.revision + 1, updatedAt = at), now)
    }

    fun begin(initialChoice: String? = null) = change { at ->
        if (phase != "ready") return@change null
        if (currentTask == 3) {
            if (initialChoice != "solo" && initialChoice != "guided") return@change null
        } else if (initialChoice != null) return@change null
        replace(current.copy(startedAt = at, initialChoice = initialChoice)).copy(phase = "active")
    }

    // Display exactly the same interval that finish() records, even after the process was killed.
    @Synchronized
    fun elapsedMs(): Long {
        val saved = checkpoint ?: return 0
        val task = saved.state.current
        task.elapsedMs?.let { return it }
        val start = task.startedAt ?: return 0
        return (saved.timestamp(clock()) - start).coerceAtLeast(0)
    }

    private fun event(record: ExperimentTask.(Long) -> ExperimentTask?) = change { at ->
        val start = current.startedAt ?: return@change null
        if (phase != "active") return@change null
        current.record(at - start)?.let { replace(it) }
    }

    fun helpOpened() = event { ms ->
        if (task == "accessibility") copy(helpAtMs = helpAtMs ?: ms, helpCount = (helpCount ?: 0) + 1)
        else null
    }

    fun invoked() = event { ms ->
        if (task == "gallery" && invokedAtMs == null) copy(invokedAtMs = ms) else null
    }

    fun guidanceStarted() = event { ms ->
        if (task != "accessibility" && guidedAtMs == null) copy(guidedAtMs = ms) else null
    }

    // A later unrelated request must not fill in a previous unsuccessful request's display time.
    @Synchronized
    fun bindGuidance(sessionId:String, task:Int, goal:String) {
        guidanceSession = null
        val run = state.value ?: return
        if (sessionId.isBlank() || run.phase != "active" || run.currentTask != task ||
            (task != 2 && (task != 3 || !isGalleryRotationRequest(goal)))) return
        guidanceSession = run.runId to sessionId
        guidanceStarted()
    }

    @Synchronized
    fun guideShownFor(sessionId:String):Boolean {
        val run = state.value ?: return false
        return guidanceSession == (run.runId to sessionId) && guideShown()
    }

    fun guideShown() = event { ms ->
        if (guidedAtMs != null && guideShownAtMs == null) copy(guideShownAtMs = ms) else null
    }

    fun finish(outcome: String) = change { at ->
        val allowed = when (outcome) {
            "already_enabled" -> phase == "ready" && currentTask != 3
            "completed" -> phase == "active" && currentTask != 3
            "self_reported" -> phase == "active" && currentTask == 3
            "unavailable", "skipped", "abandoned" -> phase == "ready" || phase == "active"
            else -> false
        }
        if (allowed) replace(current.finish(outcome, at)).copy(phase = "rating") else null
    }

    fun rate(difficulty: Int?, comment: String) = change {
        if (phase != "rating") return@change null
        if (difficulty == null) {
            if (current.outcome == "completed" || current.outcome == "self_reported") return@change null
        } else if (difficulty !in 1..5) return@change null
        val text = comment.trim().take(500).dropLastWhile { it.isHighSurrogate() }.ifBlank { null }
        val rated = replace(current.copy(difficulty = difficulty, comment = text))
        if (currentTask == tasks.size) rated.copy(phase = "complete")
        else rated.copy(phase = "ready", currentTask = currentTask + 1)
    }

    fun withdraw() = change { at ->
        when (phase) {
            "active" -> replace(current.finish("abandoned", at)).copy(phase = "withdrawn")
            "ready", "rating" -> copy(phase = "withdrawn")
            else -> null
        }
    }

    companion object {
        private val flush = Executors.newSingleThreadExecutor()

        private fun preferences(context: Context) =
            context.getSharedPreferences("task-experiments-1", Context.MODE_PRIVATE)

        private fun reader(app: Context): (String) -> String? {
            val prefs = preferences(app)
            return { key -> prefs.getString(key, null) }
        }

        private fun deviceClock(app: Context): () -> ExperimentTime {
            val boot by lazy {
                runCatching { Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, -1) }
                    .getOrDefault(-1)
            }
            return { ExperimentTime(System.currentTimeMillis(), SystemClock.elapsedRealtime(), boot) }
        }

        private fun writer(app: Context): (String, String) -> Unit {
            val prefs = preferences(app)
            return { key, raw ->
                // apply() makes an immediate rebind see the new state without blocking UI on fsync.
                prefs.edit().putString(key, raw).apply()
                flush.execute {
                    // commit waits for earlier asynchronous writes to reach disk.
                    if (prefs.edit().commit()) ResearchConnection(app).stored()
                }
            }
        }

        fun pending(context: Context): List<JSONObject> = pending(preferences(context).all)

        /** A previous step's receipt cannot confirm the final survey. */
        fun received(context: Context, run: ExperimentState) = callbackFlow {
            val prefs = preferences(context.applicationContext)
            val key = "ack-${run.runId}"
            fun publish() { trySend(prefs.getLong(key, 0) >= run.revision) }
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
                if (changed == key) publish()
            }
            prefs.registerOnSharedPreferenceChangeListener(listener)
            publish()
            awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
        }.distinctUntilChanged()

        internal fun pending(values: Map<String, *>): List<JSONObject> =
            values.mapNotNull { (key, raw) ->
                if (!key.startsWith("run-") || raw !is String) return@mapNotNull null
                val state = decode(raw)?.state ?: return@mapNotNull null
                val ack = values["ack-${state.runId}"] as? Long ?: 0
                if (key == "run-${state.participantId}" && state.revision > ack) state.json() else null
            }

        @Synchronized
        fun acknowledge(context: Context, runId: String, revision: Long) {
            val prefs = preferences(context)
            val key = "ack-$runId"
            if (revision > prefs.getLong(key, 0)) prefs.edit().putLong(key, revision).commit()
        }
    }
}
