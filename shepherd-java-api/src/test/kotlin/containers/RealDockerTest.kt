package com.github.mvysny.shepherd.api.containers

import com.github.mvysny.shepherd.api.ExecException
import com.github.mvysny.shepherd.api.ResourcesUsage
import com.github.mvysny.shepherd.api.exec
import com.github.mvysny.shepherd.api.fakeProject
import com.github.mvysny.shepherd.api.ProjectId
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName
import java.nio.file.Path
import kotlin.io.path.createParentDirectories
import kotlin.io.path.div
import kotlin.io.path.inputStream
import kotlin.io.path.writeText
import kotlin.random.Random
import kotlin.test.expect

/**
 * Runs a project through [TraefikDockerRuntimeContainerSystem] on the local Docker daemon, as on the
 * box: `int_traefik` is the installer's Traefik image, and the app is that same image re-tagged
 * `shepherd/<id>:latest`, since any image that keeps running will do. A slug deploys onto a
 * stand-in for `shepherd-runtime`: Traefik's Alpine image with a `/start` that runs `/app/run`.
 * Skipped when the daemon already runs an `int_traefik`, a real Shepherd's.
 */
class RealDockerTest {
    companion object {
        private const val TRAEFIK_IMAGE = "traefik:v3.8"
        private val suffix = Random.nextInt(0, Int.MAX_VALUE).toString(16)
        private val project = fakeProject.copy(id = ProjectId("shepherd-test-$suffix"))
        private val id = project.id
        private val slugProject = fakeProject.copy(id = ProjectId("shepherd-test-$suffix-slug"))
        private val runtimeImage = "shepherd-test-runtime-$suffix"
        private val system = TraefikDockerRuntimeContainerSystem("v-herd.app", runtimeImage)
        private val traefik = GenericContainer(DockerImageName.parse(TRAEFIK_IMAGE))
            .withCreateContainerCmdModifier { it.withName("int_traefik") }

        @BeforeAll @JvmStatic fun startTraefik() {
            assumeFalse(DockerClient.containerExists("int_traefik"), "this Docker daemon runs a real int_traefik")
            traefik.start()
            exec("docker", "tag", TRAEFIK_IMAGE, "shepherd/${id.id}:latest")
            val dockerfile = """
                FROM $TRAEFIK_IMAGE
                RUN printf '#!/bin/sh\nexec /app/run\n' > /start && chmod +x /start
                ENTRYPOINT []
            """.trimIndent()
            exec(listOf("docker", "build", "-t", runtimeImage, "-"), dockerfile.byteInputStream())
        }

        @AfterAll @JvmStatic fun cleanup() {
            if (traefik.isRunning) {
                system.deleteProject(id)
                system.deleteProject(slugProject.id)
                exec("docker", "rmi", "-f", "shepherd/${id.id}:latest", "shepherd/${slugProject.id.id}:latest", runtimeImage)
                traefik.stop()
            }
        }

        /**
         * A tar of [files], each a path relative to the archive's root and its content, executable.
         * Folders are entries too, as in `docker cp`'s tar.
         */
        private fun tar(dir: Path, files: Map<String, String>): Path {
            val root = (dir / "root")
            files.forEach { (name, content) ->
                val file = (root / name).createParentDirectories()
                file.writeText(content)
                file.toFile().setExecutable(true)
            }
            val tar = dir / "slug.tar"
            val topLevel = files.keys.map { it.substringBefore('/') }.distinct()
            exec("tar", "-cf", tar.toString(), "-C", root.toString(), *topLevel.toTypedArray())
            return tar
        }
    }

    @Test fun lifecycle() {
        system.createProject(project)
        expect(true) { DockerClient.doesNetworkExist("${id.id}.shepherd") }
        expect(false) { system.isProjectRunning(id) }
        expect(ResourcesUsage.zero) { system.getRunMetrics(id) }

        system.restartProject(project)
        expect(true) { system.isProjectRunning(id) }
        system.getRunLogs(id)
        val usage = system.getRunMetrics(id)
        expect(true, "$usage") { usage.memoryMb in 1..256 }

        // a running app's container is replaced
        system.restartProject(project)
        expect(true) { system.isProjectRunning(id) }

        system.deleteProject(id)
        expect(false) { DockerClient.containerExists("shepherd_${id.id}") }
        expect(false) { DockerClient.doesNetworkExist("${id.id}.shepherd") }
        system.deleteProject(id) // nothing left to delete
    }

    @Test fun deploySlug(@TempDir dir: Path) {
        val sid = slugProject.id
        system.createProject(slugProject)
        // A slug carrying a /start of its own must not replace the runtime image's.
        val slug = tar(dir, mapOf("app/run" to "#!/bin/sh\nexec sleep 600\n", "start" to "#!/bin/sh\nexit 1\n"))
        slug.inputStream().use { system.importSlug(sid, it) }
        expect(false) { DockerClient.containerExists("slug-${sid.id}") }
        expect("""["/start","web"]""") { exec("docker", "image", "inspect", "-f", "{{json .Config.Cmd}}", "shepherd/${sid.id}:latest").trim() }

        system.restartProject(slugProject)
        expect(true) { system.isProjectRunning(sid) }
        val container = "shepherd_${sid.id}"
        expect("#!/bin/sh\nexec /app/run\n") { exec("docker", "exec", container, "cat", "/start") }
        // the slug's owner is kept, as herokuishuser's is on the box
        expect(exec("id", "-u").trim()) { exec("docker", "exec", container, "stat", "-c", "%u", "/app/run").trim() }
    }

    @Test fun importSlugRefusesWhatIsNotATar() {
        val ex = assertThrows<ExecException> { system.importSlug(id, "not a tar".byteInputStream()) }
        expect(true, ex.output) { ex.command.contains("tar") }
        expect(false) { DockerClient.containerExists("slug-${id.id}") }
    }

    @Test fun dockerFailureThrows() {
        val ex = assertThrows<ExecException> { DockerClient.logs("shepherd_no-such-container") }
        expect(listOf("docker", "logs", "shepherd_no-such-container")) { ex.command }
        expect(true, ex.output) { ex.output.contains("No such container") }
    }
}
