package eu.smedberg.minerelay

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

class LedgerTest {
    private val testToken = "a".repeat(64)

    @ParameterizedTest
    @ValueSource(strings = [
        "http://example.org", "http://127.0.0.1.example.org", "https://user@example.org",
        "https://example.org/other", "https://example.org?arg=test", "file:///tmp/file",
        "https://example.org:65536", "http://127.0.0.1:0",
    ])
    fun `rejects invalid destinations before sending credentials`(origin: String) {
        assertThrows<IllegalArgumentException> { Ledger(URI.create(origin), testToken) }
    }

    @ParameterizedTest
    @CsvSource(
        "201,ACKNOWLEDGED", "204,ACKNOWLEDGED",
        "400,REJECTED", "409,REJECTED", "422,REJECTED",
        "408,RETRY_LATER", "429,RETRY_LATER", "503,RETRY_LATER",
        "200,CHECK_CONFIGURATION", "307,CHECK_CONFIGURATION", "401,CHECK_CONFIGURATION",
        "403,CHECK_CONFIGURATION", "415,CHECK_CONFIGURATION",
    )
    fun `sends one complete PUT and handles the reply without following redirects`(status: Int, expected: Delivery) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val requests = AtomicInteger()
        val validRequest = AtomicBoolean()
        server.createContext("/") { exchange ->
            exchange.use {
                requests.incrementAndGet()
                validRequest.set(
                    it.requestMethod == "PUT" &&
                        it.requestURI.path == "/v1/readings/42/7" &&
                        it.requestHeaders.getFirst("Authorization") == "Bearer $testToken" &&
                        it.requestHeaders.getFirst("Content-Type") == "application/octet-stream" &&
                        it.requestBody.readAllBytes().contentEquals(sample.encode()),
                )
                if (status == 307) it.responseHeaders.add("Location", "/elsewhere")
                it.sendResponseHeaders(status, -1)
            }
        }
        server.start()
        try {
            val origin = URI.create("http://127.0.0.1:${server.address.port}")
            val result = Ledger(origin, testToken).use { it.send(sample) }
            assertEquals(1, requests.get())
            assertTrue(validRequest.get(), "Expected an authenticated binary PUT for asset 42, sample 7")
            assertEquals(expected, result)
        } finally {
            server.stop(0)
        }
    }
}
