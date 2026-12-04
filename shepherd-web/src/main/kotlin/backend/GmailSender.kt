package com.github.mvysny.shepherd.web.backend

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse.BodyHandlers
import java.net.http.HttpTimeoutException
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.io.path.readText

/**
 * Sends mail through the Gmail API, as the account whose token [tokenFile] holds:
 *
 * ```
 * val gmail = GmailSender(LocalFS().gmailTokenFile).start()   // refreshes the token daily until close()
 * gmail.send(Mail(setOf("mavi@vaadin.com"), "Hello", "It works."))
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
 * @param timeout how long one call to Google may take, from connecting until the response arrives;
 * past it, [send] and [refresh] fail with [HttpTimeoutException]. Keep it short: the box's one build
 * thread sends the mail, and a call left hanging would stop every build for good.
 */
class GmailSender(
    private val tokenFile: Path,
    private val httpClient: HttpClient = HttpClient.newHttpClient(),
    private val tokenUri: URI = URI("https://oauth2.googleapis.com/token"),
    private val sendUri: URI = URI("https://gmail.googleapis.com/gmail/v1/users/me/messages/send"),
    private val timeout: Duration = Duration.ofSeconds(30),
    private val refreshEvery: Duration = Duration.ofDays(1),
) : MailSender, AutoCloseable {
    private var accessToken: String? = null
    private var expiresAt: Instant = Instant.MIN
    private val refresher = Executors.newSingleThreadScheduledExecutor { Thread(it, "gmail-refresh").apply { isDaemon = true } }

    /** The last [refresh], [start]'s or a [send]'s; null before the first. */
    @Volatile var lastRefresh: Refresh? = null
        private set

    /**
     * Calls [refresh] now and then every [refreshEvery], on a thread of its own until [close], and logs
     * the outcome. Google drops a refresh token unused for six months, and a box whose builds stay green
     * sends nothing for that long; a token is checked only by using it, so a daily refresh also keeps
     * [lastRefresh], which `shepherd-doctor` reads, at most a day old. The call at the start puts a dead
     * token in the log as the admin boots.
     */
    fun start(): GmailSender = apply {
        refresher.scheduleWithFixedDelay(::refreshAndLog, 0, refreshEvery.toMillis(), TimeUnit.MILLISECONDS)
    }

    private fun refreshAndLog() {
        try {
            refresh()
            log.info("The Gmail token refreshed: mail is on")
        } catch (e: Exception) {
            log.error("The Gmail token didn't refresh, so no mail leaves the box: gmail-consent makes a new one", e)
        }
    }

    /** Stops [start]'s refreshes. */
    override fun close() {
        refresher.shutdownNow()
    }

    @Synchronized
    override fun send(mail: Mail) {
        val raw = Base64.getUrlEncoder().encodeToString(mail.toRfc822().toByteArray())
        val request = sendUri.buildRequest {
            timeout(timeout)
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
     * it expires.
     * @throws HttpResponseException if Google refuses the token, `invalid_grant` once it lapsed, was
     * revoked or the account's password changed: `gmail-consent` makes a new one.
     */
    @Synchronized
    fun refresh() {
        try {
            val user: AuthorizedUser = json.decodeFromString(tokenFile.readText())
            val form = mapOf(
                "grant_type" to "refresh_token",
                "client_id" to user.clientId,
                "client_secret" to user.clientSecret,
                "refresh_token" to user.refreshToken,
            ).entries.joinToString("&") { (name, value) -> "$name=${URLEncoder.encode(value, Charsets.UTF_8)}" }
            val request = tokenUri.buildRequest {
                timeout(timeout)
                header("Content-Type", "application/x-www-form-urlencoded")
                POST(BodyPublishers.ofString(form))
            }
            val token = httpClient.exec(request) { it.json<AccessToken>(json) }
            accessToken = token.accessToken
            expiresAt = Instant.now() + Duration.ofSeconds(token.expiresInSeconds) - Duration.ofMinutes(1)
            lastRefresh = Refresh(Instant.now(), null)
        } catch (e: Exception) {
            lastRefresh = Refresh(Instant.now(), e.toString().replace(Regex("\\s+"), " "))
            throw e
        }
    }

    /**
     * One [refresh]'s outcome.
     * @property error why it failed, on one line: Google's answer, `invalid_grant` for a dead token, or
     * the I/O error; null when it worked.
     */
    data class Refresh(val at: Instant, val error: String?)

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
        private val log = LoggerFactory.getLogger(GmailSender::class.java)
    }
}
