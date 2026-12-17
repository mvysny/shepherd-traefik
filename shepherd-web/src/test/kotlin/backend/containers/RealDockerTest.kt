package com.github.mvysny.shepherd.web.backend.containers

import com.github.mvysny.shepherd.web.backend.ExecException
import com.github.mvysny.shepherd.web.backend.ResourcesUsage
import com.github.mvysny.shepherd.web.backend.exec
import com.github.mvysny.shepherd.web.backend.fakeProject
import com.github.mvysny.shepherd.web.backend.ProjectId
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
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
 * image with a `/start` that runs `/app/run`, and a herokuish label.
 */
class RealDockerTest {
    companion object {
        private const val TRAEFIK_IMAGE = "traefik:v3.8"
        private val suffix = Random.nextInt(0, Int.MAX_VALUE).toString(16)
        private val project = fakeProject.copy(id = ProjectId("shepherd-test-$suffix"))
        private val id = project.id
        private val slugProject = fakeProject.copy(id = ProjectId("shepherd-test-$suffix-slug"))
        private val dataProject = fakeProject.copy(id = ProjectId("shepherd-test-$suffix-data"),
            runtime = fakeProject.runtime.copy(dataVolume = true))
        private val capsProject = fakeProject.copy(id = ProjectId("shepherd-test-$suffix-caps"),
            runtime = fakeProject.runtime.copy(dataVolume = true))
        private val runtimeImage = "shepherd-test-runtime-$suffix"
        private val system = TraefikDockerRuntimeContainerSystem("v-herd.app", runtimeImage)

        @BeforeAll @JvmStatic fun buildImages() {
            exec("docker", "pull", "-q", TRAEFIK_IMAGE)
            exec("docker", "tag", TRAEFIK_IMAGE, "shepherd/${id.id}:latest")
            exec("docker", "tag", TRAEFIK_IMAGE, "shepherd/${dataProject.id.id}:latest")
            exec("docker", "tag", TRAEFIK_IMAGE, "shepherd/${capsProject.id.id}:latest")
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
            system.deleteProject(dataProject.id)
            system.deleteProject(capsProject.id)
            system.deleteBuildCache(capsProject.id)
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

    @Test fun deleteBuildCache() {
        val volume = "cache-${id.id}"
        exec("docker", "volume", "create", volume)
        system.deleteBuildCache(id)
        expect("") { exec("docker", "volume", "ls", "--quiet", "--filter", "name=^$volume$").trim() }
        system.deleteBuildCache(id) // no volume: nothing to delete
    }

    @Test fun dataVolume() {
        val did = dataProject.id
        val volume = "data-${did.id}"
        val container = "shepherd_${did.id}"
        val volumeExists = { exec("docker", "volume", "ls", "--quiet", "--filter", "name=^$volume$").trim() == volume }
        system.createProject(dataProject)
        system.restartProject(dataProject)
        expect(true) { volumeExists() }
        // a new volume's root is herokuishuser's, not root's
        expect("32767:32767") { exec("docker", "exec", container, "stat", "-c", "%u:%g", "/data").trim() }
        exec("docker", "exec", container, "sh", "-c", "echo kept > /data/file")

        // a restart keeps the files, and the owner of the root
        exec("docker", "exec", container, "chown", "0:0", "/data")
        system.restartProject(dataProject)
        expect("kept\n") { exec("docker", "exec", container, "cat", "/data/file") }
        expect("32767:32767") { exec("docker", "exec", container, "stat", "-c", "%u:%g", "/data").trim() }

        // cleared: the restart deletes it
        system.restartProject(dataProject.copy(runtime = dataProject.runtime.copy(dataVolume = false)))
        expect(false) { volumeExists() }
        expect(true) { system.isProjectRunning(did) }

        // ticked again, the volume starts empty; the project's delete takes it along
        system.restartProject(dataProject)
        expect("") { exec("docker", "exec", container, "ls", "-A", "/data") }
        system.deleteProject(did)
        expect(false) { volumeExists() }
    }

    /**
     * Records what it is asked to cap, each target with whether something wrote to its folder then: a
     * running container, or a volume a running container mounts.
     */
    private class FakeQuota : DiskQuota {
        val capped = mutableListOf<Pair<QuotaTarget, Boolean>>()
        val limited = mutableListOf<QuotaTarget>()
        /** The names [limit] answers as never capped. */
        var uncapped: Set<String> = setOf()
        var failure: IOException? = null

        private fun inUse(target: QuotaTarget): Boolean = if (target.kind == "container") DockerClient.isRunning(target.name)
            else exec("docker", "ps", "--quiet", "--filter", "volume=${target.name}").isNotBlank()

        override fun cap(targets: List<QuotaTarget>) {
            failure?.let { throw it }
            targets.forEach { capped += it to inUse(it) }
        }

        override fun limit(targets: List<QuotaTarget>): List<QuotaTarget> {
            failure?.let { throw it }
            limited += targets
            return targets.filter { it.name in uncapped }
        }
    }

    @Test fun diskCaps() {
        val quota = FakeQuota()
        val capping = TraefikDockerRuntimeContainerSystem("v-herd.app", runtimeImage, { DiskCaps(100, 300, 200) }, quota)
        val cid = capsProject.id
        val layer = QuotaTarget.container("shepherd_${cid.id}", 200)
        val data = QuotaTarget.volume("data-${cid.id}", 100)
        val containerId = { exec("docker", "inspect", "-f", "{{.Id}}", "shepherd_${cid.id}").trim() }
        capping.createProject(capsProject)

        // capped between the container's create and its start, nothing writing to either folder
        capping.restartProject(capsProject)
        expect(listOf(layer to false, data to false)) { quota.capped }
        expect(true) { capping.isProjectRunning(cid) }

        // as the admin starts: a running app capped before has its caps set anew, with no restart;
        // an app not running has nothing to cap
        quota.capped.clear()
        val first = containerId()
        capping.capRunningApps(listOf(capsProject, project))
        expect(listOf(layer, data)) { quota.limited }
        expect(listOf()) { quota.capped }
        expect(first) { containerId() }

        // one never capped is restarted, capped
        quota.uncapped = setOf(layer.name)
        capping.capRunningApps(listOf(capsProject))
        expect(listOf(layer to false, data to false)) { quota.capped }
        expect(false) { containerId() == first }
        expect(true) { capping.isProjectRunning(cid) }

        // a build's cache, made and capped
        quota.capped.clear()
        capping.prepareBuildCache(cid)
        expect("cache-${cid.id}") { exec("docker", "volume", "ls", "--quiet", "--filter", "name=^cache-${cid.id}$").trim() }
        expect(listOf(QuotaTarget.volume("cache-${cid.id}", 300) to false)) { quota.capped }

        // a box that caps nothing starts the app all the same
        quota.failure = NoQuotaException("the root has no project quota enforced")
        capping.restartProject(capsProject)
        expect(true) { capping.isProjectRunning(cid) }
        capping.capRunningApps(listOf(capsProject))
        capping.prepareBuildCache(cid)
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
