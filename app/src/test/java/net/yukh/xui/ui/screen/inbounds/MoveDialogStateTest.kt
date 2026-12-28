package net.yukh.xui.ui.screen.inbounds

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.yukh.xui.data.api.dto.Node
import net.yukh.xui.data.json.int
import net.yukh.xui.data.json.string
import org.junit.Assert.*
import org.junit.Test

class MoveDialogStateTest {
    private val nodes = listOf(
        Node(id = 1, name = "a"), Node(id = 2, name = "b"),
        Node(id = 3, enable = false), Node(id = 4, transitive = true),
    )

    private fun response(source: Int, target: Int, phase: String = "") = buildJsonObject {
        put("sourceNodeId", source)
        put("targetNodeId", target)
        if (phase.isEmpty()) put("snapshotDigest", "snapshot") else put("phase", phase)
    }

    @Test
    fun completedMoveDropsThePreviewAndOffersMasterInsteadOfTheOldDestination() {
        val preview = MoveDialogState(0, preview = response(0, 1))
        assertEquals(1, preview.reservation()?.int("destinationId"))
        assertEquals("snapshot", preview.reservation()?.string("snapshotDigest"))
        val reserved = preview.withStatus(response(0, 1, "reserved"))
        assertNull(reserved.preview)
        assertFalse(reserved.canPlan)
        val running = reserved.withStatus(response(0, 1, "executing"))
        val completed = running.withStatus(response(0, 1, "completed"))
        assertNull(completed.preview)
        assertNull(completed.reservation())
        assertEquals(setOf(0, 2), completed.destinations(nodes).keys)
        val back = completed.copy(preview = response(1, 0))
        assertEquals(0, back.reservation()?.int("destinationId"))
        assertEquals(setOf(1, 2), back.withStatus(response(1, 0, "completed")).destinations(nodes).keys)
    }

    @Test
    fun refreshHandlesRemoteCompletionAndNeverReusesAStalePlan() {
        val plan = response(1, 2)
        val completed = MoveDialogState(1, preview = plan).withStatus(response(1, 2, "completed"))
        assertEquals(setOf(0, 1), completed.destinations(nodes).keys)
        assertNull(completed.preview)
        assertNull(completed.copy(preview = plan).reservation())
        assertNull(completed.copy(preview = response(2, 2)).reservation())
        assertNull(completed.withStatus(null).reservation())
    }

    @Test
    fun cancellationKeepsTheSourceButRequiresAnotherPreview() {
        val start = MoveDialogState(1, preview = response(1, 2))
        for (phase in listOf("reserved", "executing", "recovery_required", "aborting", "cleanup_pending")) {
            val active = start.withStatus(response(1, 2, phase))
            assertFalse(active.canPlan)
            assertNull(active.reservation())
        }
        val cancelled = start.withStatus(response(1, 2, "cancelled"))
        assertTrue(cancelled.canPlan)
        assertEquals(setOf(0, 2), cancelled.destinations(nodes).keys)
        assertNull(cancelled.reservation())
        assertNull(cancelled.preview)
        assertNotNull(cancelled.copy(preview = response(1, 2)).reservation())
    }
}
