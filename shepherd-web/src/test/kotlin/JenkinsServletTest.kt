package com.github.mvysny.shepherd.web

import com.github.mvysny.shepherd.api.FakeShepherdClient
import com.github.mvysny.shepherd.api.ProjectId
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
 * Drives [JenkinsServlet] over HTTP in a Jetty of its own, with no Vaadin servlet, on
 * [FakeShepherdClient], as Jenkins' build step calls it.
 */
class JenkinsServletTest {
    private lateinit var server: Server
    private val http = HttpClient.newHttpClient()
    private val id = ProjectId("vaadin-boot-example-gradle")

    @BeforeEach fun startJetty() {
        Services.newFake()
        server = Server(0)
        server.handler = ServletContextHandler().apply { addServlet(JenkinsServlet::class.java, "/jenkins/*") }
        server.start()
    }

    @AfterEach fun stopJetty() {
        server.stop()
        Services.destroy()
    }

    private fun request(path: String, token: String? = "dev-token", authorization: String? = token?.let { "Bearer $it" }): HttpRequest.Builder {
        val port = (server.connectors.single() as ServerConnector).localPort
        val request = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
        if (authorization != null) {
            request.header("Authorization", authorization)
        }
        return request
    }

    /** The status and the body of [request], sent. */
    private fun send(request: HttpRequest.Builder): Pair<Int, String> =
        http.send(request.build(), BodyHandlers.ofString()).let { it.statusCode() to it.body() }

    @Test fun startBuild() {
        expect(200 to "4096 4.0 15 docker.io/gliderlabs/herokuish:fake\n") { send(request("/jenkins/projects/${id.id}/build").POST(BodyPublishers.noBody())) }
    }

    @Test fun startBuildOfAnUnknownProjectIs404() {
        expect(404 to "No such project: foo\n") { send(request("/jenkins/projects/foo/build").POST(BodyPublishers.noBody())) }
    }

    @Test fun startBuildIsAPost() {
        expect(404) { send(request("/jenkins/projects/${id.id}/build")).first }
    }

    @Test fun deploy() {
        val slug = ByteArray(3_000_000) { it.toByte() }
        expect(200 to "Deployed ${id.id}\n") { send(request("/jenkins/projects/${id.id}/slug").PUT(BodyPublishers.ofByteArray(slug))) }
        val client = Services.get().client as FakeShepherdClient
        expect(true) { slug.contentEquals(client.deployedSlugs[id]) }
    }

    @Test fun deployOfAnUnknownProjectIs404() {
        val (status, body) = send(request("/jenkins/projects/foo/slug").PUT(BodyPublishers.ofString("slug")))
        expect(404) { status }
        expect("No such project: foo\n") { body }
    }

    @Test fun deployOfAnInvalidIdIs400() {
        expect(400) { send(request("/jenkins/projects/Foo_Bar/slug").PUT(BodyPublishers.ofString("slug"))).first }
    }

    @Test fun anUnknownPathIs404() {
        expect(404) { send(request("/jenkins/foo")).first }
    }

    @Test fun everyRequestNeedsTheToken() {
        val deploy = { r: HttpRequest.Builder -> r.PUT(BodyPublishers.ofString("slug")) }
        for (path in listOf("/jenkins/projects/${id.id}/build", "/jenkins/foo")) {
            expect(401, "no token") { send(request(path, token = null)).first }
            expect(401, "wrong token") { send(request(path, token = "dev-token2")).first }
            expect(401, "not a bearer token") { send(request(path, authorization = "dev-token")).first }
        }
        expect(401) { send(deploy(request("/jenkins/projects/${id.id}/slug", token = "wrong"))).first }
        expect(null) { (Services.get().client as FakeShepherdClient).deployedSlugs[id] }
    }

    @Test fun aMissingTokenFileRefusesEveryone() {
        Services.get().deployTokenFile.deleteExisting()
        expect(401) { send(request("/jenkins/projects/${id.id}/build").POST(BodyPublishers.noBody())).first }
        expect(401) { send(request("/jenkins/projects/${id.id}/build", authorization = "Bearer ").POST(BodyPublishers.noBody())).first }
    }
}
