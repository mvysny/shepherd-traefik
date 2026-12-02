package com.github.mvysny.shepherd.api.containers

import com.github.mvysny.shepherd.api.ExecException
import com.github.mvysny.shepherd.api.Resources
import com.github.mvysny.shepherd.api.ResourcesUsage
import com.github.mvysny.shepherd.api.exec
import com.github.mvysny.shepherd.api.fakeProject
import com.github.mvysny.shepherd.api.ProjectId
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createParentDirectories
import kotlin.io.path.div
import kotlin.io.path.inputStream
import kotlin.io.path.writeText
import kotlin.random.Random
import kotlin.test.expect

/**
 * Runs a project through [TraefikDockerRuntimeContainerSystem] on the local Docker daemon, as on the
 * box. The app is the installer's Traefik image re-tagged `shepherd/<id>:latest`, since any image
 * that keeps running will do. A slug deploys onto a stand-in for `shepherd-runtime`: Traefik's Alpine
 * image with a `/start` that runs `/app/run`, and a herokuish label. A plain Traefik container stands
 * in for Jenkins' when the builder is capped.
 */
class RealDockerTest {
    companion object {
        private const val TRAEFIK_IMAGE = "traefik:v3.8"
        private val suffix = Random.nextInt(0, Int.MAX_VALUE).toString(16)
        private val project = fakeProject.copy(id = ProjectId("shepherd-test-$suffix"))
        private val id = project.id
        private val slugProject = fakeProject.copy(id = ProjectId("shepherd-test-$suffix-slug"))
        private val runtimeImage = "shepherd-test-runtime-$suffix"
        private val builder = "shepherd-test-$suffix-jenkins"
        private val system = TraefikDockerRuntimeContainerSystem("v-herd.app", runtimeImage, builder)

        @BeforeAll @JvmStatic fun buildImages() {
            exec("docker", "pull", "-q", TRAEFIK_IMAGE)
            exec("docker", "tag", TRAEFIK_IMAGE, "shepherd/${id.id}:latest")
            val dockerfile = """
                FROM $TRAEFIK_IMAGE
                RUN printf '#!/bin/sh\nexec /app/run\n' > /start && chmod +x /start
                LABEL shepherd.herokuish=docker.io/gliderlabs/herokuish:test
                ENTRYPOINT []
            """.trimIndent()
            exec(listOf("docker", "build", "-t", runtimeImage, "-"), dockerfile.byteInputStream())
        }

        @AfterAll @JvmStatic fun cleanup() {
            system.deleteProject(id)
            system.deleteProject(slugProject.id)
            exec("docker", "rmi", "-f", runtimeImage)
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

        // a network the weekly prune deleted is created again
        DockerClient.rmForce("shepherd_${id.id}")
        DockerClient.networkRm("${id.id}.shepherd")
        system.restartProject(project)
        expect(true) { system.isProjectRunning(id) }

        system.deleteProject(id)
        expect(false) { DockerClient.containerExists("shepherd_${id.id}") }
        expect(false) { DockerClient.doesNetworkExist("${id.id}.shepherd") }
        expect("") { exec("docker", "image", "ls", "--quiet", "shepherd/${id.id}:latest").trim() }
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
        // the slug container's traefik.enable=false would hide the app from Traefik
        expect("true") { exec("docker", "image", "inspect", "-f", """{{index .Config.Labels "traefik.enable"}}""", "shepherd/${sid.id}:latest").trim() }

        system.restartProject(slugProject)
        expect(true) { system.isProjectRunning(sid) }
        val container = "shepherd_${sid.id}"
        expect("#!/bin/sh\nexec /app/run\n") { exec("docker", "exec", container, "cat", "/start") }
        // the slug's owner is kept, as herokuishuser's is on the box
        expect(exec("id", "-u").trim()) { exec("docker", "exec", container, "stat", "-c", "%u", "/app/run").trim() }
        val running = { exec("docker", "exec", container, "cat", "/app/run") }
        val latest = { exec("docker", "image", "inspect", "-f", "{{.Id}}", "shepherd/${sid.id}:latest").trim() }
        // A label filter alone lists no untagged image on the containerd store; with dangling=true it does.
        val images = {
            listOf(listOf(), listOf("--filter", "dangling=true")).flatMap { dangling ->
                exec("docker", "image", "ls", "--no-trunc", "--quiet", "--filter", "label=shepherd.project=${sid.id}", *dangling.toTypedArray())
                    .lines()
            }.filter { it.isNotBlank() }.distinct()
        }
        expect(listOf(latest())) { images() }

        // a failed deploy leaves the running app and its image as they were
        val first = latest()
        assertThrows<ExecException> { system.importSlug(sid, "not a tar".byteInputStream()) }
        expect("#!/bin/sh\nexec sleep 600\n") { running() }
        expect(listOf(first)) { images() }

        // a redeploy leaves one image, the new one: the previous goes once nothing runs it
        tar(dir, mapOf("app/run" to "#!/bin/sh\nexec sleep 601\n")).inputStream().use { system.importSlug(sid, it) }
        expect(2) { images().size }
        system.restartProject(slugProject)
        expect("#!/bin/sh\nexec sleep 601\n") { running() }
        expect(false) { latest() == first }
        expect(listOf(latest())) { images() }

        // a slug imported but never run, then the delete: no image is left, the running one's included
        tar(dir, mapOf("app/run" to "#!/bin/sh\nexec sleep 602\n")).inputStream().use { system.importSlug(sid, it) }
        expect(2) { images().size }
        system.deleteProject(sid)
        expect(listOf()) { images() }
    }

    @Test fun importSlugRefusesWhatIsNotATar() {
        val ex = assertThrows<ExecException> { system.importSlug(id, "not a tar".byteInputStream()) }
        expect(true, ex.output) { ex.command.contains("tar") }
        expect(false) { DockerClient.containerExists("slug-${id.id}") }
    }

    @Test fun capBuilder() {
        exec("docker", "run", "-d", "--name", builder, TRAEFIK_IMAGE)
        try {
            val hostCpus = exec("docker", "info", "--format", "{{.NCPU}}").trim().toFloat()
            val hostConfig = { exec("docker", "inspect", "-f", "{{.HostConfig.Memory}} {{.HostConfig.MemorySwap}} {{.HostConfig.NanoCpus}}", builder).trim() }
            expect(Resources(512, hostCpus)) { system.capBuilder(Resources(512, 1024f)) }
            expect("536870912 536870912 ${hostCpus.toLong() * 1_000_000_000}") { hostConfig() }
            // a running builder takes a new cap
            expect(Resources(1024, 1f)) { system.capBuilder(Resources(1024, 1f)) }
            expect("1073741824 1073741824 1000000000") { hostConfig() }
        } finally {
            DockerClient.rmForce(builder)
        }
        assertThrows<ExecException> { system.capBuilder(Resources(512, 1f)) }
        // with no builder, the cache can't be deleted, and that is no silent success
        assertThrows<ExecException> { system.deleteBuildCache(id) }
    }

    @Test fun getBuildImage() {
        expect("docker.io/gliderlabs/herokuish:test") { system.getBuildImage() }
        assertThrows<ExecException> { TraefikDockerRuntimeContainerSystem("v-herd.app", "shepherd-test-no-such-image-$suffix").getBuildImage() }
        // an image without the label
        val ex = assertThrows<ExecException> { TraefikDockerRuntimeContainerSystem("v-herd.app", TRAEFIK_IMAGE).getBuildImage() }
        expect(true, ex.output) { ex.output.contains("no label shepherd.herokuish") }
    }

    @Test fun dockerFailureThrows() {
        val ex = assertThrows<ExecException> { DockerClient.logs("shepherd_no-such-container") }
        expect(listOf("docker", "logs", "shepherd_no-such-container")) { ex.command }
        expect(true, ex.output) { ex.output.contains("No such container") }
    }
}
