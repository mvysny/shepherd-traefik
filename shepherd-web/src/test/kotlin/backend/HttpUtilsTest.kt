package com.github.mvysny.shepherd.web.backend

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.FileNotFoundException
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpResponse.BodyHandlers
import kotlin.test.expect

/**
 * Runs [exec] and [checkOk] against an in-process HTTP server: `/ok` answers 200 with the request's
 * `Authorization` header, `/missing` 404, `/broken` 500.
 */
class HttpUtilsTest {
    private lateinit var server: HttpServer
    private val client = HttpClient.newHttpClient()
    private fun uri(path: String) = URI("http://localhost:${server.address.port}$path")

    @BeforeEach fun startServer() {
        server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/") { exchange ->
            val (status, body) = when (exchange.requestURI.path) {
                "/ok" -> 200 to (exchange.requestHeaders.getFirst("Authorization") ?: "no auth")
                "/missing" -> 404 to "not here"
                else -> 500 to "boom"
            }
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    @AfterEach fun stopServer() {
        server.stop(0)
    }

    @Test fun okWithBasicAuth() {
        val request = uri("/ok").buildRequest { basicAuth("admin", "secret") }
        expect("Basic YWRtaW46c2VjcmV0") { client.exec(request) { it.bodyAsString() } }
    }

    @Test fun notFound() {
        val ex = assertThrows<FileNotFoundException> { client.exec(uri("/missing").buildRequest()) {} }
        expect("404: not here (GET ${uri("/missing")})") { ex.message }
    }

    @Test fun serverError() {
        val ex = assertThrows<HttpResponseException> { client.exec(uri("/broken").buildRequest()) {} }
        expect(500) { ex.statusCode }
        expect("GET") { ex.method }
        expect(uri("/broken").toString()) { ex.requestUrl }
        expect("boom") { ex.response }
        expect("HttpResponseException: 500: boom (GET ${uri("/broken")})") { ex.toString() }
    }

    @Test fun bodyAsStringOfAnyBodyType() {
        val request = uri("/ok").buildRequest()
        expect("no auth") { client.send(request, BodyHandlers.ofString()).bodyAsString() }
        expect("no auth") { client.send(request, BodyHandlers.ofByteArray()).bodyAsString() }
        expect("no auth") { client.send(request, BodyHandlers.ofInputStream()).bodyAsString() }
        expect("kotlin.Unit") { client.send(request, BodyHandlers.replacing(Unit)).bodyAsString() }
    }

    @Test fun isSuccessful() {
        expect(true) { client.send(uri("/ok").buildRequest(), BodyHandlers.discarding()).isSuccessful }
        expect(false) { client.send(uri("/missing").buildRequest(), BodyHandlers.discarding()).isSuccessful }
    }
}
