package com.github.mvysny.shepherd.web.backend

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLDecoder
import java.nio.file.Path
import java.util.Base64
import kotlin.io.path.div
import kotlin.io.path.writeText
import kotlin.test.expect

/**
 * Runs [GmailSender] against an in-process fake of Google: `/token` hands out access tokens
 * `access-1`, `access-2`… or answers [tokenStatus]; `/send` records each mail or answers [sendStatus].
 */
class GmailSenderTest {
    @TempDir lateinit var root: Path
    private lateinit var server: HttpServer
    private lateinit var sender: GmailSender

    private val tokenForms = mutableListOf<Map<String, String>>()
    private var tokenStatus = 200
    private var expiresIn = 3599
    private val sent = mutableListOf<Pair<String, String>>()  // the Authorization header, the decoded mail
    private var sendStatus = 200

    @BeforeEach fun start() {
        server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/token") { exchange ->
            val form = exchange.requestBody.readAllBytes().decodeToString().split("&").associate {
                val (name, value) = it.split("=", limit = 2)
                name to URLDecoder.decode(value, Charsets.UTF_8)
            }
            tokenForms += form
            val body = if (tokenStatus == 200) """{"access_token": "access-${tokenForms.size}", "expires_in": $expiresIn, "scope": "https://www.googleapis.com/auth/gmail.send", "token_type": "Bearer"}"""
                else """{"error": "invalid_grant", "error_description": "Token has been expired or revoked."}"""
            exchange.respond(tokenStatus, body)
        }
        server.createContext("/send") { exchange ->
            val raw = exchange.requestBody.readAllBytes().decodeToString().substringAfter("\"raw\":\"").substringBefore('"')
            if (sendStatus == 200) {
                sent += exchange.requestHeaders.getFirst("Authorization") to Base64.getUrlDecoder().decode(raw).decodeToString()
            }
            exchange.respond(sendStatus, if (sendStatus == 200) """{"id": "1a23", "labelIds": ["SENT"]}""" else """{"error": {"code": $sendStatus}}""")
        }
        server.start()
        val tokenFile = root / "gmail-token.json"
        tokenFile.writeText("""{"type": "authorized_user", "client_id": "the-client", "client_secret": "the-secret", "refresh_token": "1//the+refresh"}""")
        val base = "http://localhost:${server.address.port}"
        sender = GmailSender(tokenFile, tokenUri = URI("$base/token"), sendUri = URI("$base/send"))
    }

    @AfterEach fun stop() {
        server.stop(0)
    }

    private fun com.sun.net.httpserver.HttpExchange.respond(status: Int, body: String) {
        val bytes = body.toByteArray()
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    private val mail = Mail(setOf("mavi@vaadin.com"), "Hello", "It works.")

    @Test fun sendsWithARefreshedAccessToken() {
        sender.send(mail)
        expect(listOf(mapOf("grant_type" to "refresh_token", "client_id" to "the-client", "client_secret" to "the-secret", "refresh_token" to "1//the+refresh"))) { tokenForms }
        expect(listOf("Bearer access-1" to mail.toRfc822())) { sent }
    }

    @Test fun theAccessTokenIsReusedUntilItExpires() {
        sender.send(mail)
        sender.send(mail)
        expect(1) { tokenForms.size }
        expect(listOf("Bearer access-1", "Bearer access-1")) { sent.map { it.first } }
    }

    @Test fun aTokenExpiringWithinAMinuteIsRefreshedAtOnce() {
        expiresIn = 30
        sender.send(mail)
        sender.send(mail)
        expect(listOf("Bearer access-1", "Bearer access-2")) { sent.map { it.first } }
    }

    @Test fun refreshAsksForANewToken() {
        sender.refresh()
        sender.send(mail)
        sender.refresh()
        sender.send(mail)
        expect(listOf("Bearer access-1", "Bearer access-2")) { sent.map { it.first } }
    }

    @Test fun aRejectedMailIsNotRetryable() {
        sendStatus = 400
        assertThrows<MailRejectedException> { sender.send(mail) }
    }

    @Test fun aRevokedAccessTokenIsDropped() {
        sendStatus = 401
        assertThrows<HttpResponseException> { sender.send(mail) }
        sendStatus = 200
        sender.send(mail)
        expect(listOf("Bearer access-2")) { sent.map { it.first } }
    }

    @Test fun aLapsedRefreshTokenFailsRetryably() {
        tokenStatus = 400
        val ex = assertThrows<HttpResponseException> { sender.send(mail) }
        expect(true, ex.message) { "invalid_grant" in ex.message!! }
        expect(listOf()) { sent }
    }
}
