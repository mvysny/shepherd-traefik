package com.github.mvysny.shepherd.web

import com.github.mvysny.shepherd.web.backend.GitRepo
import com.github.mvysny.shepherd.web.backend.Project
import com.github.mvysny.shepherd.web.backend.ProjectId
import org.eclipse.jetty.ee10.servlet.ServletContextHandler
import org.eclipse.jetty.server.Server
import org.eclipse.jetty.server.ServerConnector
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.Path
import kotlin.io.path.div
import kotlin.io.path.writeText
import kotlin.test.expect

/**
 * Runs the box's `prod-box/shepherd-cli`, Bash over curl and jq, against [ApiServlet] in a Jetty of its
 * own, on [Services.newFake].
 */
class ShepherdCliTest {
    private lateinit var server: Server
    private lateinit var root: Path
    private val id = ProjectId("vaadin-boot-example-gradle")
    private val services get() = Services.get()

    @BeforeEach fun startJetty(@TempDir root: Path) {
        this.root = root
        Services.newFake()
        server = Server(0)
        server.handler = ServletContextHandler().apply { addServlet(ApiServlet::class.java, "/api/*") }
        server.start()
    }

    @AfterEach fun stopJetty() {
        server.stop()
        Services.destroy()
    }

    private data class Run(val exitCode: Int, val stdout: String, val stderr: String)

    /** Runs `shepherd-cli` with [args], [stdin] on its stdin. */
    private fun cli(vararg args: String, stdin: String = ""): Run {
        val port = (server.connectors.single() as ServerConnector).localPort
        val process = ProcessBuilder(listOf(script.toString()) + args).apply {
            environment()["SHEPHERD_API"] = "http://localhost:$port/api"
            environment()["SHEPHERD_API_TOKEN_FILE"] = Services.get().fs.apiTokenFile.toString()
        }.start()
        process.outputStream.use { it.write(stdin.toByteArray()) }
        val stdout = process.inputStream.bufferedReader().readText()
        val stderr = process.errorStream.bufferedReader().readText()
        check(process.waitFor(30, TimeUnit.SECONDS)) { "shepherd-cli ${args.joinToString(" ")} hangs" }
        return Run(process.exitValue(), stdout, stderr)
    }

    @Test fun usage() {
        val run = cli("-h")
        expect(0) { run.exitCode }
        expect(true, run.stdout) { run.stdout.lines().first().startsWith("shepherd-cli list ") }
        expect(true, run.stdout) { run.stdout.contains("shepherd-cli test-mail [--to ADDRESS]") }
        expect(2) { cli().exitCode }
        expect(Run(2, "", "shepherd-cli: no verb frobnicate: shepherd-cli -h lists them\n")) { cli("frobnicate") }
        expect(Run(2, "", "shepherd-cli: show needs -p PROJECT_ID\n")) { cli("show") }
        expect(Run(2, "", "shepherd-cli: no option -x: shepherd-cli -h lists them\n")) { cli("show", "-x") }
    }

    @Test fun aWrongTokenIsRefused() {
        (root / "token").writeText("nope")
        val port = (server.connectors.single() as ServerConnector).localPort
        val process = ProcessBuilder(script.toString(), "list").apply {
            environment()["SHEPHERD_API"] = "http://localhost:$port/api"
            environment()["SHEPHERD_API_TOKEN_FILE"] = (root / "token").toString()
        }.redirectErrorStream(true).start()
        expect("shepherd-cli: 401 Unauthorized\n") { process.inputStream.bufferedReader().readText() }
        expect(1) { process.waitFor() }
    }

    @Test fun list() {
        val run = cli("list")
        expect(0, run.stderr) { run.exitCode }
        expect("""
            vaadin-boot-example-gradle: Gradle example for Vaadin Boot (Martin Vysny <mavi@vaadin.com>)
               Home Page: https://github.com/mvysny/vaadin-boot-example-gradle
               Sources: https://github.com/mvysny/vaadin-boot-example-gradle, branch master
               Published at: https://vaadin-boot-example-gradle.v-herd.app
        """.trimIndent()) { run.stdout.lines().take(4).joinToString("\n") }
        expect(true, run.stdout) { run.stdout.lines()[4].startsWith("   Last Build: #1 SUCCESS, started ") }

        services.projects.delete(id)
        expect(Run(0, "No projects registered.\n", "")) { cli("list") }
    }

    /** The recipe of `docs/operate/shepherd-cli.md`: `show` to a file, edited, `update` from it. */
    @Test fun showCreateUpdateDelete() {
        val show = cli("show", "-p", id.id)
        expect(0, show.stderr) { show.exitCode }
        expect(services.descriptors.getProjectInfo(id)) { Project.fromJson(show.stdout) }

        val other = services.descriptors.getProjectInfo(id).copy(id = ProjectId("other"))
        expect(Run(0, "", "")) { cli("create", "-f", "-", stdin = other.toJson(true)) }
        expect(other) { services.descriptors.getProjectInfo(other.id) }
        val again = cli("create", "-f", "-", stdin = other.toJson())
        expect(1) { again.exitCode }
        expect(true, again.stderr) { again.stderr.startsWith("shepherd-cli: 400 Project ProjectId(id=other) already exists") }

        val file = root / "other.json"
        file.writeText(other.copy(description = "updated").toJson(true))
        expect(Run(0, "", "")) { cli("update", "-f", file.toString()) }
        expect("updated") { services.descriptors.getProjectInfo(other.id).description }

        expect(2) { cli("delete", "-p", "other").exitCode }  // no -y
        expect(true) { services.descriptors.existsProject(other.id) }
        expect(Run(0, "", "")) { cli("delete", "-p", "other", "-y") }
        expect(false) { services.descriptors.existsProject(other.id) }
        expect(Run(1, "", "shepherd-cli: 404 No such project: other\n")) { cli("show", "-p", "other") }
        expect(Run(1, "", "shepherd-cli: 400 The ID must contain at most 54 characters, it must contain only lowercase alphanumeric characters or '-', it must start and end with an alphanumeric character\n")) { cli("show", "-p", "Not_An_Id") }
        // the id goes as one path segment, its slash encoded, which Jetty refuses before the API sees it
        expect(true) { cli("show", "-p", "../stats").stderr.startsWith("shepherd-cli: 400 <html>") }
    }

    @Test fun privateProjectPrintsItsKey() {
        val private = services.descriptors.getProjectInfo(id).copy(id = ProjectId("private"), gitRepo = GitRepo("git@github.com:mvysny/private.git", "master", private = true))
        val run = cli("create", "-f", "-", stdin = private.toJson())
        expect(0, run.stderr) { run.exitCode }
        val lines = run.stdout.lines()
        expect("private clones with this deploy key: its repo's owner adds it, read-only, at https://github.com/mvysny/private/settings/keys") { lines[0] }
        expect(services.projects.getDeployKey(private.id)) { lines[1] }

        expect(run.stdout) { cli("deploy-key", "-p", "private").stdout }
        val rotated = cli("deploy-key", "-p", "private", "--new").stdout.lines()[1]
        expect(false) { rotated == lines[1] }
        expect(services.projects.getDeployKey(private.id)) { rotated }
        expect(Run(1, "", "shepherd-cli: 400 ${id.id} is public: it has no deploy key\n")) { cli("deploy-key", "-p", id.id) }
    }

    @Test fun runtimeAndBuilds() {
        expect(true) { cli("logs", "-p", id.id).stdout.contains("Starting App") }
        expect(true) { cli("metrics", "-p", id.id).stdout.startsWith("${id.id} uses ") }
        expect(Run(0, "Restarting ${id.id}\nRestarted ${id.id}\n", "")) { cli("restart", "-p", id.id) }
        expect(Run(0, "Queued a build of ${id.id}\n", "")) { cli("build", "-p", id.id) }
        expect(true) { cli("builds", "-p", id.id).stdout.startsWith("Build #1 [SUCCESS]: started ") }
        val log = cli("buildlog", "-p", id.id)
        expect(0, log.stderr) { log.exitCode }
        expect(true, log.stdout) { log.stdout.contains("Deployed ${id.id}") }
        expect(log) { cli("buildlog", "-p", id.id, "-n", "1") }
    }

    @Test fun statsAndShutdown() {
        val stats = cli("stats")
        expect(0, stats.stderr) { stats.exitCode }
        expect(true, stats.stdout) { stats.stdout.startsWith("Registered projects: 1\n") }
        expect(true, stats.stdout) { stats.stdout.contains("   Building: none; queued: none\n") }
        expect(true, stats.stdout) { stats.stdout.endsWith("   Shut down: no\n") }

        expect(Run(0, "Initiating shutdown\nShepherd is shut down, it is now safe to reboot the machine\n", "")) { cli("shutdown") }
        expect(true) { services.builder.isShuttingDown() }
        expect(true) { cli("stats").stdout.endsWith("   Shut down: yes, until the admin restarts\n") }
    }

    @Test fun testMail() {
        expect(Run(0, "Sent a test mail to mavi@vaadin.com\n", "")) { cli("test-mail") }
        expect(Run(0, "Sent a test mail to foo+bar@vaadin.com\n", "")) { cli("test-mail", "--to", "foo+bar@vaadin.com") }
    }

    private companion object {
        /** Gradle runs the tests in the module's folder. */
        val script: Path = Path("../prod-box/shepherd-cli").toAbsolutePath().normalize()
    }
}
