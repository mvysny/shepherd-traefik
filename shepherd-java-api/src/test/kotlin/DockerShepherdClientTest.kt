package com.github.mvysny.shepherd.api

import com.github.mvysny.shepherd.api.containers.InMemoryRuntimeContainerSystem
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.div
import kotlin.test.expect

/**
 * Drives [DockerShepherdClient] over [InMemoryRuntimeContainerSystem], its [BuildWorker] never
 * started: a build asked for stays queued.
 */
class DockerShepherdClientTest {
    private val containers = InMemoryRuntimeContainerSystem()
    private lateinit var fs: LocalFS
    private lateinit var client: DockerShepherdClient
    private val id = fakeProject.id
    private val builds get() = fs.stateFolder.builds

    @BeforeEach fun createClient(@TempDir root: Path) {
        fs = LocalFS(root / "config.json", StateFolder(root / "state"))
        JsonUtils.saveToFile(Config(10240, Resources(512, 1f), Resources(3072, 2f), 15, "v-herd.app", "mavi@vaadin.com"), fs.configFile)
        client = DockerShepherdClient(fs, containers, BuildWorker(fs, containers, null, "shepherd-test-no-build"))
    }

    @Test fun createDelete() {
        client.createProject(fakeProject)
        expect(listOf(id)) { client.getAllProjectIDs() }
        expect(true) { client.existsProject(id) }
        expect(fakeProject) { client.getProjectInfo(id) }
        expect(setOf(id)) { containers.projects }
        expect(setOf(id)) { client.builder.getQueue() }
        expect(listOf(ProjectView(fakeProject, null))) { client.getAllProjects() }

        val build = BuildRecord(1, 1000, BuildResult.FAILURE, "abc", 2000)
        builds.write(id, build)
        expect(listOf(ProjectView(fakeProject, build.toBuild()))) { client.getAllProjects("mavi@vaadin.com") }
        expect(listOf()) { client.getAllProjects("foo@bar.baz") }

        containers.buildCaches += id
        client.deleteProject(id)
        expect(listOf()) { client.getAllProjectIDs() }
        expect(setOf()) { containers.projects }
        expect(setOf()) { containers.buildCaches }
        expect(setOf()) { client.builder.getQueue() }
        expect(listOf()) { builds.records(id) }
        client.deleteProject(id) // deleting a deleted project does nothing
    }

    @Test fun createProjectFailsIfItExists() {
        fs.stateFolder.projects.writeProjectJson(fakeProject)
        assertThrows<IllegalArgumentException> { client.createProject(fakeProject) }
    }

    @Test fun updateProject() {
        client.createProject(fakeProject)
        client.builder.takeNext()

        // the app has never run: any update builds it
        client.updateProject(fakeProject.copy(description = "never ran"))
        expect(setOf(id)) { client.builder.getQueue() }
        client.builder.takeNext()

        client.restartContainers(id)
        val started = client.getProjectInfo(id)
        expect(started) { containers.running[id] }

        // only the description changed: neither a restart nor a build
        client.updateProject(started.copy(description = "new description"))
        expect("new description") { client.getProjectInfo(id).description }
        expect(started) { containers.running[id] }
        expect(setOf()) { client.builder.getQueue() }

        // a runtime change restarts the container, without a build
        val moreMemory = started.copy(runtime = ProjectRuntime(Resources(512, 1f)))
        client.updateProject(moreMemory)
        expect(moreMemory) { containers.running[id] }
        expect(setOf()) { client.builder.getQueue() }

        // a build change rebuilds
        client.updateProject(moreMemory.copy(build = BuildSpec(mapOf("VAADIN_OFFLINE_KEY" to "canary-5d1e"))))
        expect(setOf(id)) { client.builder.getQueue() }
    }

    @Test fun needsProjectRebuild() {
        expect(false) { DockerShepherdClient.needsProjectRebuild(fakeProject, fakeProject) }
        expect(false) { DockerShepherdClient.needsProjectRebuild(fakeProject.copy(description = "new"), fakeProject) }
        expect(false) { DockerShepherdClient.needsProjectRebuild(fakeProject.copy(runtime = ProjectRuntime(Resources(512, 1f))), fakeProject) }
        expect(true) { DockerShepherdClient.needsProjectRebuild(fakeProject.copy(build = fakeProject.build.copy(buildEnv = mapOf("A" to "b"))), fakeProject) }
        expect(true) { DockerShepherdClient.needsProjectRebuild(fakeProject.copy(gitRepo = fakeProject.gitRepo.copy(branch = "main")), fakeProject) }
        expect(true) { DockerShepherdClient.needsProjectRebuild(fakeProject.copy(owner = ProjectOwner("Foo", "foo@bar.baz")), fakeProject) }
    }

    @Test fun updateProjectCantChangeGitUrl() {
        client.createProject(fakeProject)
        assertThrows<IllegalArgumentException> {
            client.updateProject(fakeProject.copy(gitRepo = GitRepo("https://github.com/mvysny/foo", "master")))
        }
    }

    @Test fun getLastBuildsOfNoProject() {
        assertThrows<NoSuchProjectException> { client.builder.getLastBuilds(id) }
        fs.stateFolder.projects.writeProjectJson(fakeProject)
        expect(listOf()) { client.builder.getLastBuilds(id) }
    }

    @Test fun runLogsAndMetrics() {
        assertThrows<NoSuchProjectException> { client.getRunLogs(id) }
        assertThrows<NoSuchProjectException> { client.getRunMetrics(id) }

        fs.stateFolder.projects.writeProjectJson(fakeProject)
        containers.createProject(fakeProject)
        expect("") { client.getRunLogs(id) }
        expect(ResourcesUsage.zero) { client.getRunMetrics(id) }

        client.restartContainers(id)
        expect("Started vaadin-boot-example-gradle") { client.getRunLogs(id) }
        expect(ResourcesUsage(128, 0.5f)) { client.getRunMetrics(id) }
    }

    @Test fun shutdown() {
        expect(false) { client.builder.isShuttingDown() }
        client.builder.initiateShutdown()
        expect(true) { client.builder.isShuttingDown() }
        expect(true) { client.builder.isFullyShutDown() }
    }

    @Test fun backend() {
        expect("InMemory + Docker builds") { client.description }
        expect(containers.features.copy(supportsPrivateRepos = true)) { client.features }
        expect("https://vaadin-boot-example-gradle.v-herd.app") { client.getMainDomainDeployURL(id) }
        expect(setOf()) { client.builder.getCurrentlyBeingBuilt() }
        client.close()
    }

    @Test fun privateRepoKeyCreateRotateDelete() {
        client.createProject(fakeProject.copy(gitRepo = GitRepo("git@github.com:mvysny/vaadin-boot-example-gradle.git", "master", private = true)))
        expect(true) { fs.stateFolder.deployKeys.exists(id) }
        val publicKey = client.getDeployKey(id)!!
        expect(true, publicKey) { publicKey.startsWith("ssh-ed25519 ") }

        val newKey = client.rotateDeployKey(id)
        expect(false) { newKey == publicKey }
        expect(newKey) { client.getDeployKey(id) }

        client.deleteProject(id)
        expect(false) { fs.stateFolder.deployKeys.exists(id) }
    }

    @Nested inner class Validate {
        private fun expectRejected(project: Project, message: String) {
            val ex = assertThrows<IllegalArgumentException> { client.createProject(project) }
            expect(true, ex.message) { ex.message!!.contains(message) }
            expect(listOf()) { client.getAllProjectIDs() }
        }

        @Test fun reservedId() {
            expectRejected(fakeProject.copy(id = ProjectId("foo-admin")), "reserved")
        }
        @Test fun mainDomainAsAdditionalDomain() {
            expectRejected(fakeProject.copy(publication = Publication(additionalDomains = setOf("v-herd.app"))), "must not contain the main domain")
        }
        @Test fun subdomainOfMainDomain() {
            expectRejected(fakeProject.copy(publication = Publication(additionalDomains = setOf("foo.v-herd.app"))), "must not contain *.v-herd.app")
        }
        @Test fun httpsOnCustomDomain() {
            expectRejected(fakeProject.copy(publication = Publication(https = true, additionalDomains = setOf("foo.com"))), "doesn't support HTTPS on custom domains")
        }
        @Test fun httpsWithoutCustomDomainsIsIgnored() {
            client.validate(fakeProject.copy(publication = Publication(https = true)))
        }
        @Test fun services() {
            expectRejected(fakeProject.copy(additionalServices = setOf(Service(ServiceType.Postgres))), "only supports these service types")
        }
    }
}
