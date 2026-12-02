package com.github.mvysny.shepherd.web

import com.github.mvysny.shepherd.api.NoSuchProjectException
import com.github.mvysny.shepherd.api.ProjectId
import io.javalin.Javalin
import io.javalin.http.Context
import io.javalin.http.HttpStatus
import io.javalin.http.UnauthorizedResponse
import jakarta.servlet.annotation.WebServlet
import jakarta.servlet.http.HttpServlet
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import java.nio.file.NoSuchFileException
import java.security.MessageDigest
import kotlin.io.path.readText
import kotlin.time.measureTime

/**
 * The endpoints Jenkins' build step, `installer/jenkins/shepherd-build`, calls on `admin.int`, each with the
 * token of [Services.deployTokenFile]:
 *
 * ```
 * $ curl --data '' -H "Authorization: Bearer $token" http://int_shepherd:8080/jenkins/projects/<id>/build
 * 4096 4.0 15 docker.io/gliderlabs/herokuish:…  # int_jenkins capped at that memory in MB and CPUs;
 *                                               # the build's minutes and its image
 * $ curl -T slug.tar -H "Authorization: Bearer $token" http://int_shepherd:8080/jenkins/projects/<id>/slug
 * Deployed <id>                                 # answered once the app restarted on the slug
 * ```
 *
 * A failure answers with an HTTP error and a plain-text reason, which `curl --fail-with-body` puts in
 * the build log. Traefik's router for the admin leaves `/jenkins/` out (`installer/docker-compose.yaml`).
 */
@WebServlet(name = "JenkinsServlet", urlPatterns = ["/jenkins/*"])
class JenkinsServlet : HttpServlet() {
    private val javalin = Javalin.create { config ->
        config.routes.before(::requireToken)
        config.routes.post("/jenkins/projects/{id}/build") { ctx ->
            val id = ProjectId(ctx.pathParam("id"))
            val build = Services.get().client.startBuild(id)
            log.info("Building ${id.id}: $build")
            ctx.result("${build.resources.memoryMb} ${build.resources.cpu} ${build.timeoutMinutes} ${build.image}\n")
        }
        config.routes.put("/jenkins/projects/{id}/slug") { ctx ->
            val id = ProjectId(ctx.pathParam("id"))
            log.info("Deploying ${id.id}")
            val took = measureTime { Services.get().client.deploy(id, ctx.bodyInputStream()) }
            log.info("Deployed ${id.id} in $took")
            ctx.result("Deployed ${id.id}\n")
        }
        config.routes.exception(NoSuchProjectException::class.java) { e, ctx ->
            ctx.status(HttpStatus.NOT_FOUND).result("No such project: ${e.projectId.id}\n")
        }
        config.routes.exception(IllegalArgumentException::class.java) { e, ctx ->
            ctx.status(HttpStatus.BAD_REQUEST).result("${e.message}\n")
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
        val file = Services.get().deployTokenFile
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

    private companion object {
        @JvmStatic
        private val log = LoggerFactory.getLogger(JenkinsServlet::class.java)
    }
}
