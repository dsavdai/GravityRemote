package com.antigravity.remote.state

import com.antigravity.remote.model.ChatMessage
import com.antigravity.remote.model.PlanChecklistItem
import com.antigravity.remote.model.StreamEventPayload
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AppStateStreamTest {
    private val plan = Json.decodeFromString<StreamEventPayload>(
        """{"type":"plan_update","stepIndex":12,"planSteps":[{"title":"Build","status":"in_progress"}]}"""
    )
    private val done = listOf(PlanChecklistItem("Build", "done"))

    @Test
    fun planDecodesStepIndexAndRejectsOlderUpdatesAfterReplacement() {
        val first = AppState.applyStreamSnapshot(ChatMessage(), plan, 100)
        assertEquals(12, first.timelineSegments.single().stepIndex)
        val next = AppState.applyStreamSnapshot(first, plan.copy(stepIndex = 15, planSteps = done), 200)
        assertEquals(15, next.timelineSegments.single().stepIndex)
        assertEquals(done, next.planSteps)
        assertEquals(done, next.timelineSegments.single().planSteps)
        assertSame(next, AppState.applyStreamSnapshot(next, plan, 300))
    }

    @Test
    fun duplicatePlanPreservesIdentityButSameStepCanChange() {
        val first = AppState.applyStreamSnapshot(ChatMessage(), plan, 100)
        assertSame(first, AppState.applyStreamSnapshot(first, plan, 200))
        val updated = AppState.applyStreamSnapshot(first, plan.copy(planSteps = done), 300)
        assertEquals(done, updated.timelineSegments.single().planSteps)
        assertEquals(300L, updated.timelineSegments.single().completedAt)
        val legacy = AppState.applyStreamSnapshot(updated, plan.copy(stepIndex = null), 400)
        assertEquals(12, legacy.timelineSegments.single().stepIndex)
        assertEquals(plan.planSteps, legacy.planSteps)
    }

    @Test
    fun identicalPlanStillClearsPlaceholderAndRepairsMissingSegment() {
        val first = AppState.applyStreamSnapshot(ChatMessage(), plan, 100)
        val working = first.copy(isWorkingPlaceholder = true)
        assertFalse(AppState.applyStreamSnapshot(working, plan, 200).isWorkingPlaceholder)
        val missing = first.copy(timelineSegments = emptyList())
        val repaired = AppState.applyStreamSnapshot(missing, plan, 300)
        assertEquals(plan.planSteps, repaired.timelineSegments.single().planSteps)
    }

    @Test
    fun repeatedFocusOnlyRestoresPlaceholderWhenNeeded() {
        val event = StreamEventPayload(type = "focus_update", text = "  Testing ")
        val first = AppState.applyStreamSnapshot(ChatMessage(), event, 100)
        assertEquals("Testing", first.focusText)
        assertSame(first, AppState.applyStreamSnapshot(first, event, 200))
        val paused = first.copy(isWorkingPlaceholder = false)
        assertTrue(AppState.applyStreamSnapshot(paused, event, 300).isWorkingPlaceholder)
    }

    @Test
    fun artifactReplayIgnoresArrivalTimeAndPreservesPlaceholder() {
        val event = StreamEventPayload(
            type = "artifact_update", artifactId = "doc", artifactTitle = "Notes",
            artifactContent = "one", artifactSummary = "summary", requestFeedback = false
        )
        val first = AppState.applyStreamSnapshot(ChatMessage(), event, 100)
        val working = first.copy(isWorkingPlaceholder = true)
        assertSame(working, AppState.applyStreamSnapshot(working, event, 200))
        val revised = AppState.applyStreamSnapshot(working, event.copy(artifactContent = "two"), 300)
        assertEquals("two", revised.artifacts.single().content)
        assertEquals(300L, revised.artifacts.single().updatedAt)
        val feedback = AppState.applyStreamSnapshot(first, event.copy(requestFeedback = true), 400)
        assertEquals(true, feedback.artifacts.single().requestFeedback)
    }
}
