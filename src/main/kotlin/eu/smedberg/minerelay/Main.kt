package eu.smedberg.minerelay

import java.io.IOException
import java.net.URI
import java.sql.SQLException
import kotlin.system.exitProcess

private const val USAGE = "Usage: minerelay <enqueue|status|quarantine|flush>"

fun main(args: Array<String>) {
    val result = try {
        when (args.singleOrNull()) {
            "enqueue" -> enqueue()
            "flush" -> flush()
            "status" -> Outbox.open().use { outbox ->
                printDepth(outbox.depth())
                0
            }
            "quarantine" -> Outbox.open().use { outbox ->
                for (frame in outbox.quarantined()) {
                    println("asset=${frame.asset} sequence=${frame.sequence} time=${frame.observedAtMs} " +
                        "temperatureCentiC=${frame.temperatureCentiC} vibrationUmPerS=${frame.vibrationUmPerS}")
                }
                0
            }
            "--help", "-h" -> {
                println(USAGE)
                0
            }
            else -> fail(USAGE, 2)
        }
    } catch (_: SQLException) {
        fail("Could not access the queue. Check disk space and close any other gateway process.", 3)
    } catch (_: IOException) {
        fail("Could not read the sensor frame.", 2)
    }
    exitProcess(result)
}

private fun enqueue(): Int {
    val frame = try {
        Frame.decode(System.`in`.readNBytes(Frame.SIZE + 1))
    } catch (_: IllegalArgumentException) {
        return fail("Expected one valid ${Frame.SIZE}-byte sensor frame on standard input.", 2)
    }
    val result = Outbox.open().use { it.enqueue(frame) }
    println(result)
    return when (result) {
        Enqueued.SAVED, Enqueued.DUPLICATE -> 0
        Enqueued.QUARANTINED, Enqueued.CONFLICT, Enqueued.FULL -> 1
    }
}

private fun flush(): Int {
    val token = System.getenv("LEDGER_INGEST_TOKEN") ?: return fail("Set LEDGER_INGEST_TOKEN before sending.", 2)
    val ledger = try {
        val origin = URI.create(System.getenv("LEDGER_ORIGIN") ?: "http://127.0.0.1:8080")
        Ledger(origin, token)
    } catch (_: IllegalArgumentException) {
        return fail("Check LEDGER_ORIGIN and LEDGER_INGEST_TOKEN.", 2)
    }

    val (batch, depth) = ledger.use {
        Outbox.open().use { outbox -> outbox.flush(ledger) to outbox.depth() }
    }
    println("${batch.delivered} delivered, ${batch.rejected} rejected")
    printDepth(depth)
    return when (batch.stoppedBy) {
        Delivery.RETRY_LATER -> fail("Delivery paused. Retry later.", 1)
        Delivery.CHECK_CONFIGURATION -> fail("Delivery paused. Check the server and credentials.", 1)
        else -> if (depth.pending == 0 && depth.quarantined == 0) 0 else 1
    }
}

private fun printDepth(depth: Depth) {
    println("${depth.pending} pending, ${depth.quarantined} quarantined")
}

private fun fail(message: String, code: Int): Int {
    System.err.println(message)
    return code
}
