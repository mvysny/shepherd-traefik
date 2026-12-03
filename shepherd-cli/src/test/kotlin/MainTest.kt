import com.github.mvysny.shepherd.api.BuilderClient
import com.github.mvysny.shepherd.api.FakeShepherdClient
import com.github.mvysny.shepherd.api.GitRepo
import com.github.mvysny.shepherd.api.Project
import com.github.mvysny.shepherd.api.ProjectId
import com.github.mvysny.shepherd.api.ProjectOwner
import com.github.mvysny.shepherd.api.ProjectRuntime
import com.github.mvysny.shepherd.api.Resources
import com.github.mvysny.shepherd.api.ShepherdClient
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Path
import kotlin.io.path.div
import kotlin.test.expect

/**
 * Runs each command over a [FakeShepherdClient] holding one project, `vaadin-boot-example-gradle`.
 * Only valid command lines: kotlinx-cli exits the JVM on a parse error.
 */
class MainTest {
    private val client = FakeShepherdClient().withFakeProject()
    private val id = ProjectId("vaadin-boot-example-gradle")

    /** Parses [args] as `shepherd-cli` would and runs the command over [client]; returns its stdout. */
    private fun run(vararg args: String): String = captureStdout {
        val parsed = Args.parse(arrayOf(*args))
        parsed.command.run(parsed, client)
    }

    private fun captureStdout(block: () -> Unit): String {
        val original = System.out
        val buffer = ByteArrayOutputStream()
        System.setOut(PrintStream(buffer, true, Charsets.UTF_8))
        try {
            block()
        } finally {
            System.setOut(original)
        }
        return buffer.toString(Charsets.UTF_8)
    }

    private fun assertContains(output: String, vararg expected: String) {
        expected.forEach { expect(true, output) { output.contains(it) } }
    }

    @Test fun parse() {
        val args = Args.parse(arrayOf("restart", "-p", "foo"))
        expect(Command.Restart) { args.command }
        expect(ProjectId("foo")) { args.project }
        expect(false) { args.fake }
        expect(ProjectId("foo")) { Args.parse(arrayOf("--project", "foo", "show")).project }
        expect(true) { Args.parse(arrayOf("--fake", "list")).fake }
    }

    @Test fun parseWithoutCommandFails() {
        val ex = assertThrows<IllegalArgumentException> { Args.parse(arrayOf()) }
        expect(true, ex.message) { ex.message!!.contains("Invalid command") }
    }

    @Test fun mainWithFakeClient() {
        assertContains(captureStdout { main(arrayOf("--fake", "list")) }, "No projects registered.")
    }

    @Test fun list() {
        assertContains(run("list"),
            "vaadin-boot-example-gradle: Gradle example for Vaadin Boot (Martin Vysny <mavi@vaadin.com>)",
            "Home Page: https://github.com/mvysny/vaadin-boot-example-gradle",
            "Sources: https://github.com/mvysny/vaadin-boot-example-gradle , Branch: 'master'",
            "Published at: [https://vaadin-boot-example-gradle.v-herd.app]",
            "Last Build: #1 [BUILDING]")
    }

    @Test fun commandsNeedingProjectIdFailWithoutIt() {
        listOf("show", "logs", "metrics", "builds", "buildlog", "restart", "deploy-key").forEach { command ->
            val ex = assertThrows<IllegalArgumentException>(command) { run(command) }
            expect("This command requires the project ID") { ex.message }
        }
    }

    @Test fun show() {
        assertContains(run("show", "-p", id.id), "\"id\": \"vaadin-boot-example-gradle\"", "\"branch\": \"master\"")
    }

    @Test fun logs() {
        assertContains(run("logs", "-p", id.id), "Vaadin is running in production mode")
    }

    @Test fun metrics() {
        assertContains(run("metrics", "-p", id.id), "vaadin-boot-example-gradle usage: ", "% CPU, ", "Mi RAM")
    }

    @Test fun builds() {
        assertContains(run("builds", "-p", id.id), "Build #1 [BUILDING]: Started ")
    }

    @Test fun buildLog() {
        assertContains(run("buildlog", "-p", id.id), "Dummy build log")
        assertContains(run("buildlog", "-p", id.id, "-n", "1"), "Dummy build log")
    }

    @Test fun stats() {
        assertContains(run("stats"), "Registered projects: 1", "Backend system: Fake", "Every build's cap: Memory: 4096 MB; CPU: 4.0 cores; 15 minutes", "Is shutting down: false")
    }

    @Test fun restart() {
        assertContains(run("restart", "-p", id.id), "Restarting ProjectId(id=vaadin-boot-example-gradle)", "Restarted ")
    }

    @Test fun testMail() {
        assertContains(run("--fake", "test-mail"), "To: mavi@vaadin.com\r\n", "Subject: [v-herd.app] Shepherd: test mail\r\n",
            "the box's Gmail token sends mail", "Sent a test mail to mavi@vaadin.com")
        assertContains(run("--fake", "test-mail", "--to", "foo@vaadin.com"), "To: foo@vaadin.com\r\n", "Sent a test mail to foo@vaadin.com")
    }

    @Test fun shutdown() {
        assertContains(run("shutdown"), "Initiating shutdown", "Shepherd is shut down")
        expect(true) { client.builder.isShuttingDown() }
    }

    @Test fun shutdownWaitsForTheRunningBuild() {
        var polls = 0
        val busyBuilder = object : BuilderClient by client.builder {
            override fun getCurrentlyBeingBuilt(): Set<ProjectId> = if (polls++ == 0) setOf(id) else setOf()
        }
        val busyClient = object : ShepherdClient by client {
            override val builder: BuilderClient = busyBuilder
        }
        val output = captureStdout { Command.Shutdown.run(Args.parse(arrayOf("shutdown")), busyClient) }
        assertContains(output, "Waiting for the running build: vaadin-boot-example-gradle", "Shepherd is shut down")
        expect(2) { polls }
        expect(true) { client.builder.isShuttingDown() }
    }

    @Test fun createUpdateDelete(@TempDir dir: Path) {
        val project = Project(
            id = ProjectId("my-project"),
            description = "My project",
            gitRepo = GitRepo("https://github.com/mvysny/my-project", "main"),
            owner = ProjectOwner("Martin Vysny", "mavi@vaadin.com"),
            runtime = ProjectRuntime(Resources.defaultRuntimeResources),
        )
        val file = dir / "my-project.json"
        project.saveToFile(file)
        run("create", "-f", file.toString())
        expect(project) { client.getProjectInfo(project.id) }

        project.copy(description = "Updated").saveToFile(file)
        run("update", "-f", file.toString())
        expect("Updated") { client.getProjectInfo(project.id).description }

        run("delete", "-p", project.id.id, "-y")
        expect(false) { client.existsProject(project.id) }
    }

    @Test fun privateProjectsDeployKey() {
        val project = client.getProjectInfo(id).copy(id = ProjectId("my-project"),
            gitRepo = GitRepo("git@github.com:mvysny/my-project.git", "main", private = true))
        val created = withStdin(project.toJson()) { run("create", "-f", "-") }.lines()
        expect("my-project clones with this deploy key: its repo's owner adds it, read-only, at https://github.com/mvysny/my-project/settings/keys") { created[0] }
        val key = client.getDeployKey(project.id)!!
        expect(key) { created[1] }

        expect(listOf(created[0], key, "")) { run("deploy-key", "-p", "my-project").lines() }

        val rotated = run("deploy-key", "-p", "my-project", "--new").lines()
        expect(false) { rotated[1] == key }
        expect(client.getDeployKey(project.id)) { rotated[1] }
    }

    @Test fun publicProjectHasNoDeployKey() {
        val ex = assertThrows<IllegalArgumentException> { run("deploy-key", "-p", id.id) }
        expect("vaadin-boot-example-gradle is public: it has no deploy key") { ex.message }
    }

    @Test fun createAndUpdateFromStdin() {
        val project = client.getProjectInfo(id).copy(id = ProjectId("my-project"))
        withStdin(project.toJson()) { run("create", "-f", "-") }
        expect(project) { client.getProjectInfo(project.id) }

        withStdin(project.copy(description = "Updated").toJson()) { run("update", "-f", "-") }
        expect("Updated") { client.getProjectInfo(project.id).description }
    }

    private fun <T> withStdin(input: String, block: () -> T): T {
        val original = System.`in`
        System.setIn(ByteArrayInputStream(input.toByteArray(Charsets.UTF_8)))
        try {
            return block()
        } finally {
            System.setIn(original)
        }
    }
}
