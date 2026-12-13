package dev.ccomet.chanchanhi04.research

import org.junit.Assert.*
import org.junit.Test

class TaskExperimentTest {
    private val participant = "test-user"
    private val saved = mutableMapOf<String, Any>()
    private var now = ExperimentTime(wallMs = 1_800_000_000_000, uptimeMs = 100_000, boot = 5)
    private fun newApp() = TaskExperiment(
        load = { saved[it] as? String },
        save = { key, value -> saved[key] = value },
        clock = { now },
    )
    private val app = newApp()
    private val TaskExperiment.run get() = state.value!!

    private fun advance(ms: Long) {
        now = now.copy(wallMs = now.wallMs + ms, uptimeMs = now.uptimeMs + ms)
    }

    @Test fun onlyGuidesFromTheActiveTaskAndMatchingRequestCountAsSeen() {
        app.enroll(participant,true)
        app.finish("already_enabled")
        app.rate(null,"")
        app.begin()
        app.bindGuidance("assistant",2,"도우미 설정")
        assertEquals(0L,app.run.current.guidedAtMs)
        assertFalse(app.guideShownFor("unrelated"))
        assertTrue(app.guideShownFor("assistant"))
        app.finish("completed")
        app.rate(3,"")
        app.begin("solo")
        for (goal in listOf("글자 크게 보기","카메라 자동회전","갤러리 열기","사진 가로로 자르기")) {
            app.bindGuidance("other",3,goal)
            assertFalse(app.guideShownFor("other"))
        }
        assertNull(app.run.current.guidedAtMs)
        advance(1200)
        app.bindGuidance("first",3,"갤러리에서 사진을 볼 때만 화면이 자동 회전하도록 설정하고 싶어요.")
        app.bindGuidance("new",3,"카메라 설정 알려줘")
        assertFalse(app.guideShownFor("first"))
        assertFalse(app.guideShownFor("new"))
        assertNull(app.run.current.guideShownAtMs)
        advance(900)
        app.bindGuidance("retry",3,"사진 볼 때 화면회전 해줘")
        advance(300)
        assertTrue(app.guideShownFor("retry"))
        assertEquals(1200L,app.run.current.guidedAtMs)
        assertEquals(2400L,app.run.current.guideShownAtMs)
    }

    @Test fun ratesEveryTaskAndSeparatesIntentFromActualUse() {
        assertTrue(app.enroll(participant, compact = true))
        assertEquals("compact", app.run.mode)
        assertEquals("ready", app.run.phase)
        advance(9_000)
        assertTrue(app.begin())
        advance(18_000)
        assertTrue(app.helpOpened())
        advance(5_000)
        assertTrue(app.helpOpened())
        advance(7_000)
        assertTrue(app.finish("completed"))
        assertFalse(app.helpOpened())
        advance(5_000)
        assertTrue(app.rate(4, "  메뉴를 찾기 어려웠어요.  "))
        assertEquals(2, app.run.currentTask)
        with(app.run.tasks.first()) {
            assertEquals(18_000L, helpAtMs)
            assertEquals(2, helpCount)
            assertEquals(30_000L, elapsedMs)
            assertEquals("메뉴를 찾기 어려웠어요.", comment)
        }
        assertTrue(app.begin())
        assertFalse(app.helpOpened())
        assertFalse(app.invoked())
        assertFalse(app.guideShown())
        assertTrue(app.guidanceStarted())
        advance(600)
        assertTrue(app.guideShown())
        assertFalse(app.guidanceStarted())
        advance(20_000)
        assertFalse(app.guideShown())
        assertTrue(app.finish("completed"))
        assertTrue(app.rate(2, ""))
        with(app.run.tasks[1]) {
            assertEquals(0L, guidedAtMs)
            assertEquals(600L, guideShownAtMs)
            assertEquals(20_600L, elapsedMs)
            assertNull(comment)
        }
        assertFalse(app.begin())
        assertTrue(app.begin("solo"))
        assertFalse(app.begin("guided"))
        advance(45_000)
        assertTrue(app.invoked())
        advance(1_000)
        assertFalse(app.invoked())
        assertTrue(app.guidanceStarted())
        advance(3_000)
        assertTrue(app.guideShown())
        advance(11_000)
        assertFalse(app.finish("completed"))
        assertTrue(app.finish("self_reported"))
        assertFalse(app.rate(null, ""))
        assertTrue(app.rate(5, "끝"))
        assertEquals("complete", app.run.phase)
        assertEquals(listOf(4, 2, 5), app.run.tasks.map { it.difficulty })
        with(app.run.current) {
            assertEquals("solo", initialChoice)
            assertEquals(45_000L, invokedAtMs)
            assertEquals(46_000L, guidedAtMs)
            assertEquals(49_000L, guideShownAtMs)
            assertEquals(60_000L, elapsedMs)
            assertEquals("self_reported", outcome)
        }
        assertFalse(app.rate(2, ""))
        assertFalse(app.begin())
        assertFalse(app.withdraw())
        assertEquals(app.run, newApp().apply { bind(participant) }.run)
    }

    @Test fun doesNotInventTaskDurationsOrGuidanceFromIntent() {
        assertTrue(app.enroll(participant, compact = false))
        assertEquals("large", app.run.mode)
        assertTrue(app.finish("already_enabled"))
        assertTrue(app.rate(null, ""))
        assertTrue(app.finish("unavailable"))
        assertTrue(app.rate(null, "기기에서 지원하지 않아요"))
        assertTrue(app.begin("guided"))
        advance(500)
        assertTrue(app.finish("skipped"))
        assertTrue(app.rate(null, ""))
        assertEquals("complete", app.run.phase)
        for (task in app.run.tasks.take(2)) {
            assertNull(task.startedAt)
            assertNull(task.endedAt)
            assertNull(task.elapsedMs)
        }
        with(app.run.current) {
            assertEquals("guided", initialChoice)
            assertNull(invokedAtMs)
            assertNull(guidedAtMs)
            assertNull(guideShownAtMs)
            assertEquals(500L, elapsedMs)
        }
    }

    @Test fun illegalTransitionsAndDuplicateCallbacksDoNotChangeRevision() {
        assertFalse(app.begin())
        assertFalse(app.enroll("", compact = true))
        assertTrue(app.enroll(participant, compact = true))
        val initial = app.run
        assertFalse(app.enroll(participant, compact = false))
        assertFalse(app.begin("solo"))
        assertFalse(app.finish("completed"))
        assertFalse(app.helpOpened())
        assertEquals(initial, app.run)
        assertTrue(app.begin())
        advance(100)
        assertFalse(app.begin())
        assertFalse(app.finish("invalid"))
        assertFalse(app.finish("already_enabled"))
        assertFalse(app.finish("self_reported"))
        assertFalse(app.guidanceStarted())
        assertTrue(app.finish("completed"))
        assertFalse(app.finish("completed"))
        assertFalse(app.rate(0, ""))
        assertFalse(app.rate(6, ""))
        assertFalse(app.rate(null, ""))
        assertTrue(app.rate(1, "가".repeat(499) + "👍"))
        assertEquals("가".repeat(499), app.run.tasks.first().comment)
        assertEquals(4L, app.run.revision)
    }

    @Test fun restartUsesMonotonicTimeEvenIfWallClockChanges() {
        app.enroll(participant, compact = true)
        app.begin()
        advance(7_000)
        app.helpOpened()
        val restarted = newApp()
        restarted.bind(participant)
        assertEquals(app.run, restarted.run)
        now = now.copy(wallMs = now.wallMs + 3_600_000)
        advance(2_000)
        restarted.helpOpened()
        now = now.copy(wallMs = now.wallMs - 7_200_000)
        advance(1_000)
        assertTrue(restarted.finish("completed"))
        with(restarted.run.current) {
            assertEquals(7_000L, helpAtMs)
            assertEquals(2, helpCount)
            assertEquals(10_000L, elapsedMs)
            assertEquals(10_000L, endedAt!! - startedAt!!)
        }
    }

    @Test fun rebootChecksBootCountAndNeverRegressesBelowRecordedEvents() {
        app.enroll(participant, compact = true)
        app.begin()
        advance(20_000)
        // Uptime after reboot can exceed uptime before reboot.
        now = now.copy(boot = 6, uptimeMs = 400_000, wallMs = now.wallMs + 500_000)
        val restarted = newApp().apply { bind(participant) }
        assertTrue(restarted.helpOpened())
        assertEquals(520_000L, restarted.run.current.helpAtMs)
        now = now.copy(boot = 7, uptimeMs = 500, wallMs = now.wallMs - 3_600_000)
        assertTrue(restarted.withdraw())
        assertEquals(520_000L, restarted.run.current.elapsedMs)
        assertEquals("abandoned", restarted.run.current.outcome)
        assertEquals("withdrawn", restarted.run.phase)
        assertFalse(restarted.begin())
        assertFalse(restarted.finish("completed"))
        assertFalse(restarted.withdraw())
    }

    @Test fun pendingOmitsAbsentValuesAndLocalAnchorsAndSurvivesStaleAck() {
        app.enroll(participant, compact = true)
        val first = TaskExperiment.pending(saved).single()
        assertEquals(
            setOf("runId", "participantId", "mode", "phase", "currentTask", "revision",
                "startedAt", "updatedAt", "tasks", "protocol"),
            first.keys().asSequence().toSet(),
        )
        assertEquals("tasks-1", first.getString("protocol"))
        val tasks = first.getJSONArray("tasks")
        assertEquals(3, tasks.length())
        for (index in 0..2) assertEquals(setOf("task"), tasks.getJSONObject(index).keys().asSequence().toSet())
        app.begin()
        saved["ack-${app.run.runId}"] = first.getLong("revision")
        assertEquals("active", TaskExperiment.pending(saved).single().getString("phase"))
        saved["ack-${app.run.runId}"] = app.run.revision
        assertTrue(TaskExperiment.pending(saved).isEmpty())
        val active = app.run
        app.bind(null)
        assertNull(app.state.value)
        app.bind("legacy-user")
        assertNull(app.state.value)
        assertTrue(app.enroll("other-user", compact = false))
        assertEquals("other-user", TaskExperiment.pending(saved).single().getString("participantId"))
        app.bind(participant)
        assertEquals(active, app.run)
        app.finish("abandoned")
        assertEquals(2, TaskExperiment.pending(saved).size)
    }
}
