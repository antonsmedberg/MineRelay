package eu.smedberg.minerelay

import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir

class OutboxTest {
    private fun queue(capacity: Int = 3) = Outbox.connect("jdbc:h2:mem:", capacity)

    @Test
    fun `outage followed by a process restart preserves the oldest pending reading`(@TempDir dir: Path) {
        val url = "jdbc:h2:file:${dir.resolve("queue")};WRITE_DELAY=0"
        Outbox.connect(url, 3).use { queue ->
            queue.enqueue(sample)
            val batch = queue.flush({ Delivery.RETRY_LATER })
            assertEquals(Delivery.RETRY_LATER, batch.stoppedBy)
        }
        Outbox.connect(url, 3).use { queue ->
            val result = queue.flush({
                assertEquals(sample, it)
                Delivery.ACKNOWLEDGED
            })
            assertEquals(Batch(1, 0, null), result)
            assertEquals(Depth(0, 0), queue.depth())
        }
    }

    @Test
    fun `a failed delivery releases the consumer lock without losing the reading`() = queue().use { q ->
        q.enqueue(sample)
        assertThrows<IllegalStateException> {
            q.flush({
                q.flush({ Delivery.ACKNOWLEDGED })
                Delivery.ACKNOWLEDGED
            })
        }
        assertEquals(Depth(1, 0), q.depth())
        assertEquals(Batch(1, 0, null), q.flush({ Delivery.ACKNOWLEDGED }))
    }

    @Test
    fun `a local duplicate does not consume capacity or replace data`() = queue(1).use { q ->
        assertEquals(Enqueued.SAVED, q.enqueue(sample))
        assertEquals(Enqueued.DUPLICATE, q.enqueue(sample))
        assertEquals(Enqueued.CONFLICT, q.enqueue(sample.copy(temperatureCentiC = 0)))
        assertEquals(Enqueued.FULL, q.enqueue(sample.copy(sequence = 8)))
        assertEquals(sample, q.next()?.frame)
    }

    @Test
    fun `a rejected frame is retained and cannot block the next asset`() = queue(2).use { q ->
        q.enqueue(sample)
        q.enqueue(sample.copy(asset = 3))
        val batch = q.flush({ if (it.asset == 42L) Delivery.REJECTED else Delivery.ACKNOWLEDGED })
        assertEquals(Batch(1, 1, null), batch)
        assertEquals(Depth(0, 1), q.depth())
        assertEquals(listOf(sample), q.quarantined())
        assertEquals(Enqueued.SAVED, q.enqueue(sample.copy(sequence = 8)))
        assertEquals(Enqueued.FULL, q.enqueue(sample.copy(sequence = 9)))
    }

    @Test
    fun `stops immediately on a permission error without dropping data`() = queue().use { q ->
        q.enqueue(sample)
        q.enqueue(sample.copy(sequence = 9))
        val result = q.flush({ Delivery.CHECK_CONFIGURATION })
        assertEquals(Batch(0, 0, Delivery.CHECK_CONFIGURATION), result)
        assertEquals(Depth(2, 0), q.depth())
    }

    @Test
    fun `resubmitting a quarantined frame must not report a queued duplicate`() = queue().use { outbox ->
        outbox.enqueue(sample)
        outbox.flush({ Delivery.REJECTED })

        assertEquals(Enqueued.QUARANTINED, outbox.enqueue(sample))
        assertEquals(Enqueued.CONFLICT, outbox.enqueue(sample.copy(vibrationUmPerS = 3000)))
        assertEquals(listOf(sample), outbox.quarantined())
        assertEquals(Depth(0, 1), outbox.depth())
    }

    @Test
    fun `a connection loss halfway through a batch leaves only unconfirmed samples`() = queue().use { outbox ->
        for (sequence in 7L..9L) outbox.enqueue(sample.copy(sequence = sequence))
        val batch = outbox.flush({
            if (it.sequence == 7L) Delivery.ACKNOWLEDGED else Delivery.RETRY_LATER
        })
        assertEquals(Batch(1, 0, Delivery.RETRY_LATER), batch)

        val retried = mutableListOf<Long>()
        outbox.flush({
            retried.add(it.sequence)
            Delivery.ACKNOWLEDGED
        })
        assertEquals(listOf(8L, 9L), retried)
        assertEquals(Depth(0, 0), outbox.depth())
    }

    @Test
    fun `bounded batches preserve arrival order even if readings are late`() = queue().use { q ->
        listOf(9L, 7L, 8L).forEach { q.enqueue(sample.copy(sequence = it)) }
        val received = mutableListOf<Long>()
        q.flush({
            received.add(it.sequence)
            Delivery.ACKNOWLEDGED
        }, limit = 2)
        assertEquals(listOf(9L, 7L), received)
        assertEquals(8L, q.next()?.frame?.sequence)
    }
}
