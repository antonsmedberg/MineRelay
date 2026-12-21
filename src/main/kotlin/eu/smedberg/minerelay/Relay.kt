package eu.smedberg.minerelay

import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

enum class Delivery { ACKNOWLEDGED, REJECTED, RETRY_LATER, CHECK_CONFIGURATION }

fun interface Destination {
    fun send(frame: Frame): Delivery
}

data class Batch(val delivered: Int, val rejected: Int, val stoppedBy: Delivery?)

/** Run one bounded pass. A supervisor decides when to retry a failed connection. */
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
            else -> return@singleConsumer Batch(delivered, rejected, outcome)
        }
    }
    Batch(delivered, rejected, null)
}

class Ledger(private val origin: URI, private val token: String) : Destination, AutoCloseable {
    init {
        require(token.matches(Regex("[0-9a-f]{64}")))
        require(origin.host != null && origin.rawUserInfo == null && origin.rawQuery == null && origin.rawFragment == null)
        require(origin.rawPath in listOf("", "/"))
        require(origin.scheme == "https" || (origin.scheme == "http" && origin.host == "127.0.0.1"))
    }

    private val http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(3))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()

    override fun send(frame: Frame): Delivery {
        val uri = origin.resolve("/v1/readings/${frame.asset}/${frame.sequence}")
        val request = HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(8))
            .header("Content-Type", "application/octet-stream")
            .header("Authorization", "Bearer $token")
            .PUT(HttpRequest.BodyPublishers.ofByteArray(frame.encode()))
            .build()
        return try {
            when (http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()) {
                201, 204 -> Delivery.ACKNOWLEDGED
                400, 409, 422 -> Delivery.REJECTED
                408, 429, in 500..599 -> Delivery.RETRY_LATER
                else -> Delivery.CHECK_CONFIGURATION
            }
        } catch (_: IOException) {
            Delivery.RETRY_LATER
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            Delivery.RETRY_LATER
        }
    }

    override fun close() = http.close()
}
