package com.github.mvysny.shepherd.web

import com.github.mvysny.shepherd.web.backend.Build
import com.github.mvysny.shepherd.web.backend.BuildResult
import com.github.mvysny.shepherd.web.backend.GmailSender
import com.github.mvysny.shepherd.web.backend.Mail
import com.github.mvysny.shepherd.web.backend.MailSender
import com.github.mvysny.shepherd.web.backend.NoSuchProjectException
import com.github.mvysny.shepherd.web.backend.Project
import com.github.mvysny.shepherd.web.backend.ProjectId
import com.github.mvysny.shepherd.web.backend.Stats
import io.javalin.Javalin
import io.javalin.http.ContentType
import io.javalin.http.Context
import io.javalin.http.HttpStatus
import io.javalin.http.UnauthorizedResponse
import jakarta.servlet.annotation.WebServlet
import jakarta.servlet.http.HttpServlet
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.nio.file.NoSuchFileException
import java.security.MessageDigest
import kotlin.io.path.readText

/**
 * The admin's control API, which `prod-box/shepherd-cli` and `shepherd-doctor` call on the box,
 * each request with the token of [com.github.mvysny.shepherd.web.backend.LocalFS.apiTokenFile]:
 *
 * ```
 * $ curl -H "Authorization: Bearer $token" http://127.0.0.1:8080/api/projects/my-app
 * {"id":"my-app","description":"My app","gitRepo":{…},…}
 * ```
 *
 * | Route                                  | Answers / does                                        |
 * |----------------------------------------|-------------------------------------------------------|
 * | `GET /api/projects`                    | every project, an [ApiProject] each                   |
 * | `POST /api/projects`                   | registers the descriptor in the body: 201             |
 * | `GET /api/projects/<id>`               | the descriptor, as `<id>.json` holds it               |
 * | `PUT /api/projects/<id>`               | replaces the descriptor with the body's: 204          |
 * | `DELETE /api/projects/<id>`            | deletes the project, if there is one: 204             |
 * | `GET /api/projects/<id>/logs`          | the app's run log, plain text                         |
 * | `GET /api/projects/<id>/metrics`       | its container's memory and CPU                        |
 * | `POST /api/projects/<id>/restart`      | restarts its containers: 204                          |
 * | `POST /api/projects/<id>/build`        | queues a build: 202                                   |
 * | `GET /api/projects/<id>/builds`        | its kept builds, an [ApiBuild] each, oldest first     |
 * | `GET /api/projects/<id>/builds/<n>/log`| build n's log, plain text                             |
 * | `GET /api/projects/<id>/deploy-key`    | a private project's [ApiDeployKey]                    |
 * | `POST /api/projects/<id>/deploy-key`   | replaces the key with a new one, then as `GET`        |
 * | `GET /api/stats`                       | the box's [Stats]                                     |
 * | `POST /api/shutdown`                   | lets no further build start, until a restart: 204     |
 * | `GET /api/mail`                        | mail on or off, its token's last refresh: [ApiMail]   |
 * | `POST /api/test-mail[?to=<address>]`   | mails the admin, or `to`, through the box's mail      |
 *
 * A refusal answers with a plain-text reason: 400 for a bad request or descriptor, 401 without the
 * token, 404 for no such project or build, 409 for what the box's state forbids, such as a private
 * project's lost key or mail that is off.
 *
 * ## Implementation notes
 *
 * Traefik's router for the admin leaves `/api` out (the route `prod-box/install` writes), so the API
 * answers on the host's loopback alone, where no container reaches it.
 */
@WebServlet(name = "ApiServlet", urlPatterns = ["/api/*"])
class ApiServlet : HttpServlet() {
    private val services: Services get() = Services.get()

    private val javalin = Javalin.create { config ->
        config.startup.startupWatcherEnabled = false  // a servlet in Vaadin Boot's Jetty: never started on its own
        config.routes.before(::requireToken)
        config.routes.get("/api/projects") { ctx ->
            val hostDNS = services.config.hostDNS
            ctx.respondJson(services.projects.list().map { ApiProject(it.project, it.project.resolveWebpage(), it.project.getPublishedURLs(hostDNS), it.lastBuild?.let(::ApiBuild)) })
        }
        config.routes.post("/api/projects") { ctx ->
            val project = Project.fromJson(ctx.body())
            log.info("Creating ${project.id.id}")
            services.projects.create(project)
            ctx.status(HttpStatus.CREATED)
        }
        config.routes.get("/api/projects/{id}") { ctx ->
            ctx.contentType(ContentType.APPLICATION_JSON).result(services.descriptors.getProjectInfo(ctx.projectId).toJson())
        }
        config.routes.put("/api/projects/{id}") { ctx ->
            val project = Project.fromJson(ctx.body())
            require(project.id == ctx.projectId) { "The descriptor is ${project.id.id}'s, not ${ctx.projectId.id}'s" }
            log.info("Updating ${project.id.id}")
            services.projects.update(project)
            ctx.status(HttpStatus.NO_CONTENT)
        }
        config.routes.delete("/api/projects/{id}") { ctx ->
            log.info("Deleting ${ctx.projectId.id}")
            services.projects.delete(ctx.projectId)
            ctx.status(HttpStatus.NO_CONTENT)
        }
        config.routes.get("/api/projects/{id}/logs") { ctx ->
            ctx.result(services.projects.getRunLogs(ctx.projectId))
        }
        config.routes.get("/api/projects/{id}/metrics") { ctx ->
            ctx.respondJson(services.projects.getRunMetrics(ctx.projectId))
        }
        config.routes.post("/api/projects/{id}/restart") { ctx ->
            log.info("Restarting ${ctx.projectId.id}")
            services.projects.restart(ctx.projectId)
            ctx.status(HttpStatus.NO_CONTENT)
        }
        config.routes.post("/api/projects/{id}/build") { ctx ->
            services.builder.build(ctx.projectId)
            ctx.status(HttpStatus.ACCEPTED)
        }
        config.routes.get("/api/projects/{id}/builds") { ctx ->
            ctx.respondJson(services.builds.getLastBuilds(ctx.projectId).map(::ApiBuild))
        }
        config.routes.get("/api/projects/{id}/builds/{number}/log") { ctx ->
            val number = requireNotNull(ctx.pathParam("number").toIntOrNull()) { "Not a build number: ${ctx.pathParam("number")}" }
            try {
                ctx.result(services.builds.getBuildLog(ctx.projectId, number))
            } catch (_: NoSuchFileException) {
                ctx.status(HttpStatus.NOT_FOUND).result("${ctx.projectId.id} keeps no build #$number\n")
            }
        }
        config.routes.get("/api/projects/{id}/deploy-key") { ctx ->
            ctx.respondJson(deployKey(ctx.projectId, services.projects.getDeployKey(ctx.projectId)))
        }
        config.routes.post("/api/projects/{id}/deploy-key") { ctx ->
            services.descriptors.getProjectInfo(ctx.projectId)  // 404 before the 400 of a public project
            log.info("Replacing ${ctx.projectId.id}'s deploy key")
            ctx.respondJson(deployKey(ctx.projectId, services.projects.rotateDeployKey(ctx.projectId)))
        }
        config.routes.get("/api/stats") { ctx ->
            ctx.respondJson(services.projects.getStats())
        }
        config.routes.post("/api/shutdown") { ctx ->
            log.info("Shutting the builds down")
            services.builder.initiateShutdown()
            ctx.status(HttpStatus.NO_CONTENT)
        }
        config.routes.get("/api/mail") { ctx ->
            ctx.respondJson(ApiMail.of(services.mail))
        }
        config.routes.post("/api/test-mail") { ctx ->
            val config = services.config
            val to = ctx.queryParam("to") ?: config.adminEmail
            val mail = checkNotNull(services.mail) {
                "Mail is off: the box has no Gmail token. gmail-consent makes it on the dev box, and install-box ships it"
            }
            mail.send(Mail(setOf(to), "[${config.hostDNS}] Shepherd: test mail",
                "A test from `shepherd-cli test-mail` on ${config.hostDNS}: the box's Gmail token sends mail. Safe to delete."))
            ctx.result("Sent a test mail to $to\n")
        }
        config.routes.exception(NoSuchProjectException::class.java) { e, ctx ->
            ctx.status(HttpStatus.NOT_FOUND).result("No such project: ${e.projectId.id}\n")
        }
        // kotlinx.serialization's SerializationException, a descriptor that doesn't parse, is one too.
        config.routes.exception(IllegalArgumentException::class.java) { e, ctx ->
            ctx.status(HttpStatus.BAD_REQUEST).result("${e.message}\n")
        }
        config.routes.exception(IllegalStateException::class.java) { e, ctx ->
            ctx.status(HttpStatus.CONFLICT).result("${e.message}\n")
        }
        config.routes.exception(Exception::class.java) { e, ctx ->
            log.error("${ctx.method()} ${ctx.path()} failed", e)
            ctx.status(HttpStatus.INTERNAL_SERVER_ERROR).result("$e\n")
        }
    }.javalinServlet()

    override fun service(req: HttpServletRequest, resp: HttpServletResponse) {
        javalin.service(req, resp)
    }

    /**
     * Read at every request, so a token `install` writes anew counts without a restart. A missing
     * file refuses everyone.
     */
    private fun requireToken(ctx: Context) {
        val file = services.fs.apiTokenFile
        val expected = try {
            file.readText().trim()
        } catch (e: NoSuchFileException) {
            log.warn("$file is missing: refusing ${ctx.method()} ${ctx.path()}", e)
            throw UnauthorizedResponse()
        }
        val presented = ctx.header("Authorization")?.takeIf { it.startsWith("Bearer ") }?.removePrefix("Bearer ") ?: ""
        if (expected.isEmpty() || !MessageDigest.isEqual(presented.toByteArray(), expected.toByteArray())) {
            throw UnauthorizedResponse()
        }
    }

    /** @throws IllegalArgumentException if [id] is public: [publicKey] is null. */
    private fun deployKey(id: ProjectId, publicKey: String?): ApiDeployKey {
        requireNotNull(publicKey) { "${id.id} is public: it has no deploy key" }
        return ApiDeployKey(publicKey, services.descriptors.getProjectInfo(id).gitRepo.deployKeysPage)
    }

    private companion object {
        @JvmStatic
        private val log = LoggerFactory.getLogger(ApiServlet::class.java)

        val Context.projectId: ProjectId get() = ProjectId(pathParam("id"))

        /** Answers [value] as JSON; Javalin's own `json()` would need Jackson. */
        inline fun <reified T> Context.respondJson(value: T) {
            contentType(ContentType.APPLICATION_JSON).result(Json.encodeToString(value))
        }
    }
}

/**
 * One project of `GET /api/projects`.
 * @property homePage [Project.resolveWebpage]
 * @property publishedURLs [Project.getPublishedURLs]
 */
@Serializable
data class ApiProject(val project: Project, val homePage: String, val publishedURLs: List<String>, val lastBuild: ApiBuild?)

/**
 * A [Build].
 * @property started ISO-8601, UTC: `2026-12-03T10:15:30.123Z`.
 * @property durationMs 0 while [outcome] is [BuildResult.BUILDING].
 */
@Serializable
data class ApiBuild(val number: Int, val started: String, val durationMs: Long, val outcome: BuildResult) {
    constructor(build: Build) : this(build.number, build.buildStarted.toString(), build.duration.toMillis(), build.outcome)
}

/**
 * The box's mail, as `shepherd-doctor` checks it:
 *
 * ```
 * {"on":true,"refreshed":"2026-12-03T17:42:27.212Z","error":null}
 * ```
 *
 * @property on false while the admin has no Gmail token, which it looks for only as it starts.
 * @property refreshed ISO-8601, UTC: when the token was last refreshed ([GmailSender.lastRefresh]);
 * null before the first, and always on the dev mode's fake, which refreshes nothing.
 * @property error [GmailSender.Refresh.error]
 */
@Serializable
data class ApiMail(val on: Boolean, val refreshed: String?, val error: String?) {
    companion object {
        fun of(mail: MailSender?): ApiMail {
            val last = (mail as? GmailSender)?.lastRefresh
            return ApiMail(mail != null, last?.at?.toString(), last?.error)
        }
    }
}

/**
 * A private project's deploy key.
 * @property publicKey the line its repo's owner adds on the forge, read-only.
 * @property deployKeysPage where they add it; null for a forge whose page isn't known.
 */
@Serializable
data class ApiDeployKey(val publicKey: String, val deployKeysPage: String?)
