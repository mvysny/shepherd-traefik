package com.github.mvysny.shepherd.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse.BodyHandlers
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.util.Base64
import kotlin.io.path.readText

/**
 * Sends mail through the Gmail API, as the account whose token [tokenFile] holds:
 *
 * ```
 * GmailSender(LocalFS().gmailTokenFile).send(Mail(setOf("mavi@vaadin.com"), "Hello", "It works."))
 * ```
 *
 * [tokenFile] is what `gmail-consent` saves: Google's `authorized_user` JSON, an OAuth client and its
 * refresh token for the `gmail.send` scope alone, so the token sends mail but never reads the mailbox.
 * The file is read at each [refresh], so a replaced one counts without a restart.
 *
 * Thread-safe.
 *
 * @param tokenUri Google's token endpoint, and [sendUri] Gmail's `users.messages.send`; a test points
 * both at a fake.
 */
public class GmailSender(
    private val tokenFile: Path,
    private val httpClient: HttpClient = HttpClient.newHttpClient(),
    private val tokenUri: URI = URI("https://oauth2.googleapis.com/token"),
    private val sendUri: URI = URI("https://gmail.googleapis.com/gmail/v1/users/me/messages/send"),
) : MailSender {
    private var accessToken: String? = null
    private var expiresAt: Instant = Instant.MIN

    @Synchronized
    override fun send(mail: Mail) {
        val raw = Base64.getUrlEncoder().encodeToString(mail.toRfc822().toByteArray())
        val request = sendUri.buildRequest {
            header("Authorization", "Bearer ${currentAccessToken()}")
            header("Content-Type", "application/json")
            POST(BodyPublishers.ofString(buildJsonObject { put("raw", raw) }.toString()))
        }
        val response = httpClient.send(request, BodyHandlers.ofString())
        if (response.statusCode() == 401) {
            accessToken = null  // revoked before it expired: the next send asks for another
        }
        if (response.statusCode() == 400) {
            throw MailRejectedException("Gmail refused the mail to ${mail.to}: ${response.body()}")
        }
        response.checkOk()
    }

    /**
     * Trades the refresh token for a fresh access token, which [send] then uses until a minute before
     * it expires. Call it about weekly besides: Google drops a refresh token unused for six months, and
     * a box whose builds stay green sends nothing for that long.
     * @throws HttpResponseException if Google refuses the token, `invalid_grant` once it lapsed or was
     * revoked: `gmail-consent` makes a new one.
     */
    @Synchronized
    public fun refresh() {
        val user: AuthorizedUser = json.decodeFromString(tokenFile.readText())
        val form = mapOf(
            "grant_type" to "refresh_token",
            "client_id" to user.clientId,
            "client_secret" to user.clientSecret,
            "refresh_token" to user.refreshToken,
        ).entries.joinToString("&") { (name, value) -> "$name=${URLEncoder.encode(value, Charsets.UTF_8)}" }
        val request = tokenUri.buildRequest {
            header("Content-Type", "application/x-www-form-urlencoded")
            POST(BodyPublishers.ofString(form))
        }
        val token = httpClient.exec(request) { it.json<AccessToken>(json) }
        accessToken = token.accessToken
        expiresAt = Instant.now() + Duration.ofSeconds(token.expiresInSeconds) - Duration.ofMinutes(1)
    }

    private fun currentAccessToken(): String {
        if (accessToken == null || Instant.now() >= expiresAt) {
            refresh()
        }
        return accessToken!!
    }

    @Serializable
    private data class AuthorizedUser(
        @SerialName("client_id") val clientId: String,
        @SerialName("client_secret") val clientSecret: String,
        @SerialName("refresh_token") val refreshToken: String,
    )

    @Serializable
    private data class AccessToken(
        @SerialName("access_token") val accessToken: String,
        @SerialName("expires_in") val expiresInSeconds: Long,
    )

    private companion object {
        private val json = Json { ignoreUnknownKeys = true }
    }
}
