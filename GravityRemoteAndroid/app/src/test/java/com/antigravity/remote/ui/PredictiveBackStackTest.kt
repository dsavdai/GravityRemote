package com.antigravity.remote.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PredictiveBackStackTest {
    @Test
    fun dragMirrorsEdgesAndRevealsUnderlayWithoutFadingChat() {
        val start = backFrame(0f, false)
        assertEquals(1f, start.scale, 0.0001f)
        assertEquals(0f, start.radiusDp, 0.0001f)
        assertEquals(0.94f, start.underScale, 0.0001f)
        assertEquals(0.28f, start.scrim, 0.0001f)
        for (p in listOf(0.5f, 1f)) {
            val left = backFrame(p, false)
            assertEquals(0.10f * p, left.xFraction, 0.0001f)
            assertEquals(-left.xFraction, backFrame(p, true).xFraction, 0.0001f)
            assertEquals(1f, left.alpha, 0.0001f)
        }
        val end = backFrame(1f, true)
        assertEquals(0.88f, end.scale, 0.0001f)
        assertEquals(28f, end.radiusDp, 0.0001f)
        assertEquals(16f, end.elevationDp, 0.0001f)
        assertEquals(1f, end.underScale, 0.0001f)
        assertEquals(0f, end.scrim, 0.0001f)
        val committed = backFrame(0.5f, true, 1f)
        assertEquals(0.82f, committed.scale, 0.0001f)
        assertEquals(-1f, committed.xFraction, 0.0001f)
        assertEquals(0f, committed.alpha, 0.0001f)
        assertEquals(1f, committed.underScale, 0.0001f)
    }

    @Test
    fun partialDragAndFinishRevealBothLayersTogether() {
        val drag = backFrame(0.5f, true)
        assertEquals(0.94f, drag.scale, 0.0001f)
        assertEquals(0.97f, drag.underScale, 0.0001f)
        assertEquals(0.14f, drag.scrim, 0.0001f)
        val finish = backFrame(0.5f, true, 0.5f)
        assertEquals(0.5f, finish.alpha, 0.0001f)
        assertEquals(0.985f, finish.underScale, 0.0001f)
        assertEquals(0.07f, finish.scrim, 0.0001f)
    }

    @Test
    fun createdChatReplacesFormAndMainCannotPop() {
        val stack = PageStack()
        val main = stack.top
        stack.push(AppRoute.NewChat(null))
        val form = stack.top
        stack.replaceTop(AppRoute.Chat("created"))
        assertNotEquals(form.entryId, stack.top.entryId)
        assertEquals(AppRoute.Chat("created"), stack.top.route)
        stack.pop()
        assertEquals(main, stack.top)
        stack.pop()
        assertEquals(listOf(main), stack.entries)
    }

    @Test
    fun notificationResetsNestedPagesAndAllocatesFreshIdentity() {
        val stack = PageStack()
        val main = stack.top
        stack.push(AppRoute.ProjectDetail("p"))
        stack.push(AppRoute.Chat("c"))
        val previous = stack.top
        stack.resetTo(previous.route)
        assertNotEquals(previous.entryId, stack.top.entryId)
        assertEquals(listOf(main, stack.top), stack.entries)
    }
}
