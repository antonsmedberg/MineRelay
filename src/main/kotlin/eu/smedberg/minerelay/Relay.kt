package eu.smedberg.minerelay

enum class Delivery { ACKNOWLEDGED, REJECTED, RETRY_LATER, CHECK_CONFIGURATION }

fun interface Destination {
    fun send(frame: Frame): Delivery
}

data class Batch(val delivered: Int, val rejected: Int, val stoppedBy: Delivery?)

/** Stop on a temporary failure so the next pass starts with the same reading. */
fun Outbox.flush(destination: Destination, limit: Int = 100): Batch = singleConsumer {
    require(limit in 1..1_000)
    var delivered = 0
    var rejected = 0
    repeat(limit) {
        val pending = next() ?: return@singleConsumer Batch(delivered, rejected, null)
        when (val outcome = destination.send(pending.frame)) {
            Delivery.ACKNOWLEDGED -> {
                complete(pending.id, quarantine = false)
                delivered++
            }
            Delivery.REJECTED -> {
                complete(pending.id, quarantine = true)
                rejected++
            }
            Delivery.RETRY_LATER, Delivery.CHECK_CONFIGURATION -> return@singleConsumer Batch(delivered, rejected, outcome)
        }
    }
    Batch(delivered, rejected, null)
}
