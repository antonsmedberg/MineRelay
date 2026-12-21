package eu.smedberg.minerelay

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URI
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

class LedgerTest {
    private val key = "${UUID.randomUUID()}${UUID.randomUUID()}".replace("-", "")

    @ParameterizedTest
    @ValueSource(strings = [
        "http://example.org", "http://127.0.0.1.example.org", "https://user@example.org",
        "https://example.org/other", "https://example.org?arg=test", "file:///tmp/file",
    ])
    fun `restricts the destination before sending credentials`(origin: String) {
        assertThrows<IllegalArgumentException> { Ledger(URI.create(origin), key) }
    }

    @ParameterizedTest
    @CsvSource(
        "201,ACKNOWLEDGED", "204,ACKNOWLEDGED", "200,CHECK_CONFIGURATION",
        "401,CHECK_CONFIGURATION", "403,CHECK_CONFIGURATION", "409,REJECTED",
        "422,REJECTED", "429,RETRY_LATER", "503,RETRY_LATER",
    )
    fun `classifies server responses`(status: Int, expected: Delivery) {
        respond(status) { ledger, _ -> assertEquals(expected, ledger.send(sample)) }
    }

    @Test
    fun `never follows redirects with the gateway token`() {
        respond(307) { ledger, requests ->
            assertEquals(Delivery.CHECK_CONFIGURATION, ledger.send(sample))
            assertEquals(1, requests.get())
        }
    }

    private fun respond(status: Int, test: (Ledger, AtomicInteger) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val requests = AtomicInteger()
        server.createContext("/") { exchange ->
            exchange.use {
                requests.incrementAndGet()
                val valid = it.requestMethod == "PUT" &&
                    it.requestURI.path == "/v1/readings/42/7" &&
                    it.requestHeaders.getFirst("Authorization") == "Bearer $key" &&
                    it.requestHeaders.getFirst("Content-Type") == "application/octet-stream" &&
                    it.requestBody.readAllBytes().contentEquals(sample.encode())
                if (status == 307) it.responseHeaders.add("Location", "/elsewhere")
                it.sendResponseHeaders(if (valid) status else 418, -1)
            }
        }
        server.start()
        try {
            Ledger(URI.create("http://127.0.0.1:${server.address.port}"), key).use { test(it, requests) }
            assertEquals(1, requests.get())
        } finally {
            server.stop(0)
        }
    }
}
