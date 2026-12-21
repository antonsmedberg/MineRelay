package eu.smedberg.minerelay

import java.net.URI
import java.sql.SQLException
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    val result = try {
        Outbox.open().use { runCommand(args, it) }
    } catch (_: IllegalArgumentException) {
        System.err.println("Check the frame, server origin and token. Usage: minerelay <enqueue|status|quarantine|flush>")
        2
    } catch (_: SQLException) {
        System.err.println("Outbox unavailable. Check storage and run one gateway process at a time.")
        3
    }
    exitProcess(result)
}

private fun runCommand(args: Array<String>, outbox: Outbox): Int = when (args.singleOrNull()) {
    "enqueue" -> {
        val frame = Frame.decode(System.`in`.readNBytes(Frame.SIZE + 1))
        val result = outbox.enqueue(frame)
        println(result)
        if (result == Enqueued.SAVED || result == Enqueued.DUPLICATE) 0 else 1
    }
    "quarantine" -> {
        outbox.quarantined().forEach(::println)
        0
    }
    "status" -> {
        println(outbox.depth())
        0
    }
    "flush" -> {
        val origin = URI.create(System.getenv("LEDGER_ORIGIN") ?: "http://127.0.0.1:8080")
        val key = requireNotNull(System.getenv("LEDGER_INGEST_TOKEN"))
        val result = Ledger(origin, key).use { outbox.flush(it) }
        println(result)
        val depth = outbox.depth()
        println(depth)
        if (depth.pending == 0 && depth.quarantined == 0) 0 else 1
    }
    else -> throw IllegalArgumentException()
}
