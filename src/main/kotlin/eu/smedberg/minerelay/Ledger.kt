package eu.smedberg.minerelay

import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

class Ledger(private val origin: URI, private val token: String) : Destination, AutoCloseable {
    init {
        require(token.matches(Regex("[0-9a-f]{64}"))) { "Invalid ingest token" }
        require(origin.host != null && (origin.port == -1 || origin.port in 1..65535))
        require(origin.rawUserInfo == null && origin.rawQuery == null && origin.rawFragment == null)
        require(origin.rawPath == "" || origin.rawPath == "/")
        val local = origin.scheme == "http" && origin.host == "127.0.0.1"
        require(local || origin.scheme == "https") { "Use HTTPS outside loopback" }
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
