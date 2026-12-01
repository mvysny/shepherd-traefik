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
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName
import kotlin.random.Random
import kotlin.test.expect

/**
 * Runs a project through [TraefikDockerRuntimeContainerSystem] on the local Docker daemon, as on the
 * box: `int_traefik` is the installer's Traefik image, and the app is that same image re-tagged
 * `shepherd/<id>:latest`, since any image that keeps running will do. Skipped when the daemon
 * already runs an `int_traefik`, a real Shepherd's.
 */
class RealDockerTest {
    companion object {
        private const val TRAEFIK_IMAGE = "traefik:v3.8"
        private val project = fakeProject.copy(id = ProjectId("shepherd-test-${Random.nextInt(0, Int.MAX_VALUE).toString(16)}"))
        private val id = project.id
        private val system = TraefikDockerRuntimeContainerSystem("v-herd.app")
        private val traefik = GenericContainer(DockerImageName.parse(TRAEFIK_IMAGE))
            .withCreateContainerCmdModifier { it.withName("int_traefik") }

        @BeforeAll @JvmStatic fun startTraefik() {
            assumeFalse(DockerClient.containerExists("int_traefik"), "this Docker daemon runs a real int_traefik")
            traefik.start()
            exec("docker", "tag", TRAEFIK_IMAGE, "shepherd/${id.id}:latest")
        }

        @AfterAll @JvmStatic fun cleanup() {
            if (traefik.isRunning) {
                system.deleteProject(id)
                exec("docker", "rmi", "shepherd/${id.id}:latest")
                traefik.stop()
            }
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

    @Test fun dockerFailureThrows() {
        val ex = assertThrows<ExecException> { DockerClient.logs("shepherd_no-such-container") }
        expect(listOf("docker", "logs", "shepherd_no-such-container")) { ex.command }
        expect(true, ex.output) { ex.output.contains("No such container") }
    }
}
