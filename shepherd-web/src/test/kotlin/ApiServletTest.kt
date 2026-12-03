package com.github.mvysny.shepherd.web

import com.github.mvysny.shepherd.web.backend.GitRepo
import com.github.mvysny.shepherd.web.backend.Project
import com.github.mvysny.shepherd.web.backend.ProjectId
import com.github.mvysny.shepherd.web.backend.ResourcesUsage
import com.github.mvysny.shepherd.web.backend.Stats
import kotlinx.serialization.json.Json
import org.eclipse.jetty.ee10.servlet.ServletContextHandler
import org.eclipse.jetty.server.Server
import org.eclipse.jetty.server.ServerConnector
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse.BodyHandlers
import kotlin.io.path.deleteExisting
import kotlin.test.expect

/**
 * Drives [ApiServlet] over HTTP in a Jetty of its own, with no Vaadin servlet, on
 * [Services.newFake], as `shepherd-cli` calls it.
 */
class ApiServletTest {
    private lateinit var server: Server
    private val http = HttpClient.newHttpClient()
    private val id = ProjectId("vaadin-boot-example-gradle")
    private val project get() = Services.get().descriptors.getProjectInfo(id)

    @BeforeEach fun startJetty() {
        Services.newFake()
        server = Server(0)
        server.handler = ServletContextHandler().apply { addServlet(ApiServlet::class.java, "/api/*") }
        server.start()
    }

    @AfterEach fun stopJetty() {
        server.stop()
        Services.destroy()
    }

    private fun request(path: String, authorization: String? = "Bearer dev-token"): HttpRequest.Builder {
        val port = (server.connectors.single() as ServerConnector).localPort
        val request = HttpRequest.newBuilder(URI("http://localhost:$port/api$path"))
        if (authorization != null) {
            request.header("Authorization", authorization)
        }
        return request
    }

    /** The status and the body of [request], sent. */
    private fun send(request: HttpRequest.Builder): Pair<Int, String> =
        http.send(request.build(), BodyHandlers.ofString()).let { it.statusCode() to it.body() }

    private fun get(path: String): Pair<Int, String> = send(request(path))
    private fun post(path: String, body: String = ""): Pair<Int, String> = send(request(path).POST(BodyPublishers.ofString(body)))
    private fun put(path: String, body: String): Pair<Int, String> = send(request(path).PUT(BodyPublishers.ofString(body)))
    private fun delete(path: String): Pair<Int, String> = send(request(path).DELETE())

    @Test fun everyRequestNeedsTheToken() {
        expect(401) { send(request("/projects", authorization = null)).first }
        expect(401) { send(request("/projects", authorization = "Bearer nope")).first }
        expect(401) { send(request("/projects", authorization = "dev-token")).first }
        Services.get().fs.apiTokenFile.deleteExisting()
        expect(401) { get("/projects").first }
    }

    @Test fun listProjects() {
        val (status, body) = get("/projects")
        expect(200) { status }
        val projects = Json.decodeFromString<List<ApiProject>>(body)
        expect(listOf(id)) { projects.map { it.project.id } }
        expect("https://github.com/mvysny/vaadin-boot-example-gradle") { projects.single().homePage }
        expect(listOf("https://vaadin-boot-example-gradle.v-herd.app")) { projects.single().publishedURLs }
        expect(1) { projects.single().lastBuild!!.number }
    }

    @Test fun showCreateUpdateDelete() {
        expect(200 to project.toJson()) { get("/projects/${id.id}") }
        expect(404 to "No such project: foo\n") { get("/projects/foo") }
        expect(400) { get("/projects/Not_An_Id").first }

        val other = project.copy(id = ProjectId("other"))
        expect(201 to "") { post("/projects", other.toJson()) }
        expect(other) { Project.fromJson(get("/projects/other").second) }
        val again = post("/projects", other.toJson())
        expect(400) { again.first }
        expect(true, again.second) { again.second.contains("already exists") }
        expect(400) { post("/projects", "{\"id\": \"broken\"}").first }

        val described = other.copy(description = "updated")
        expect(204 to "") { put("/projects/other", described.toJson()) }
        expect("updated") { Project.fromJson(get("/projects/other").second).description }
        expect(400 to "The descriptor is other's, not ${id.id}'s\n") { put("/projects/${id.id}", described.toJson()) }

        expect(204 to "") { delete("/projects/other") }
        expect(404) { get("/projects/other").first }
        expect(204) { delete("/projects/other").first }  // deleting a deleted project does nothing
    }

    @Test fun runtime() {
        expect(200) { get("/projects/${id.id}/logs").first }
        expect(true) { get("/projects/${id.id}/logs").second.contains("Starting App") }
        Json.decodeFromString<ResourcesUsage>(get("/projects/${id.id}/metrics").second)
        expect(204 to "") { post("/projects/${id.id}/restart") }
        expect(404) { post("/projects/foo/restart").first }
    }

    @Test fun builds() {
        expect(202 to "") { post("/projects/${id.id}/build") }
        val builds = Json.decodeFromString<List<ApiBuild>>(get("/projects/${id.id}/builds").second)
        expect(listOf(1)) { builds.map { it.number } }
        val log = get("/projects/${id.id}/builds/1/log")
        expect(200) { log.first }
        expect(true, log.second) { log.second.contains("Deployed ${id.id}") }
        expect(400 to "Not a build number: last\n") { get("/projects/${id.id}/builds/last/log") }
        expect(404) { get("/projects/foo/builds").first }
    }

    @Test fun deployKey() {
        expect(400 to "${id.id} is public: it has no deploy key\n") { get("/projects/${id.id}/deploy-key") }
        expect(404) { get("/projects/foo/deploy-key").first }
        val private = project.copy(id = ProjectId("private"), gitRepo = GitRepo("git@github.com:mvysny/private.git", "master", private = true))
        expect(201) { post("/projects", private.toJson()).first }
        val key = Json.decodeFromString<ApiDeployKey>(get("/projects/private/deploy-key").second)
        expect(true, key.publicKey) { key.publicKey.startsWith("ssh-ed25519 ") }
        expect("https://github.com/mvysny/private/settings/keys") { key.deployKeysPage }
        val rotated = Json.decodeFromString<ApiDeployKey>(post("/projects/private/deploy-key").second)
        expect(false) { rotated.publicKey == key.publicKey }
        expect(rotated) { Json.decodeFromString<ApiDeployKey>(get("/projects/private/deploy-key").second) }
        expect(400) { post("/projects/${id.id}/deploy-key").first }
        expect(404) { post("/projects/foo/deploy-key").first }
    }

    @Test fun statsAndShutdown() {
        val stats = Json.decodeFromString<Stats>(get("/stats").second)
        expect(1) { stats.projectCount }
        expect(false) { stats.shuttingDown }
        expect(204 to "") { post("/shutdown") }
        expect(true) { Json.decodeFromString<Stats>(get("/stats").second).shuttingDown }
    }

    @Test fun mail() {
        expect(200 to """{"on":true,"refreshed":null,"error":null}""") { get("/mail") }  // the fake refreshes nothing
    }

    @Test fun testMail() {
        expect(200 to "Sent a test mail to mavi@vaadin.com\n") { post("/test-mail") }
        expect(200 to "Sent a test mail to foo@vaadin.com\n") { post("/test-mail?to=foo@vaadin.com") }
        expect(400) { post("/test-mail?to=a@b.c,d@e.f").first }  // two recipients
    }

    @Test fun unknownRoute() {
        expect(404) { get("/nope").first }
    }
}
