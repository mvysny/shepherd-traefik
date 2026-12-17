package com.github.mvysny.shepherd.web.backend

import com.github.mvysny.shepherd.web.backend.containers.InMemoryRuntimeContainerSystem
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.div
import kotlin.test.expect

/**
 * Drives [Projects] over [InMemoryRuntimeContainerSystem], its [BuildWorker] never started: a build
 * asked for stays queued.
 */
class ProjectsTest {
    private val containers = InMemoryRuntimeContainerSystem()
    private lateinit var fs: LocalFS
    private lateinit var worker: BuildWorker
    private lateinit var projects: Projects
    private val id = fakeProject.id
    /** [fakeProject2] without its Postgres, which no box takes yet. */
    private val privateProject = fakeProject2.copy(additionalServices = setOf())
    private val descriptors get() = fs.stateFolder.projects
    private val builds get() = fs.stateFolder.builds

    @BeforeEach fun createProjects(@TempDir root: Path) {
        fs = LocalFS(root / "config.json", StateFolder(root / "state"))
        config()
        worker = BuildWorker(fs, containers, null, "shepherd-test-no-build")
        projects = Projects(fs, containers, worker)
    }

    /** Rewrites the box's config, which [Projects] reads at every call. */
    private fun config(memoryQuotaMb: Int = 10240, maxRuntime: Resources = Resources(512, 1f), build: Resources = Resources(3072, 2f)) {
        JsonUtils.saveToFile(Config(memoryQuotaMb, maxRuntime, build, 15, "v-herd.app", "mavi@vaadin.com"), fs.configFile)
    }

    @Test fun createDelete() {
        projects.create(fakeProject)
        expect(listOf(id)) { descriptors.getAllProjects() }
        expect(fakeProject) { descriptors.getProjectInfo(id) }
        expect(setOf(id)) { containers.projects }
        expect(setOf(id)) { worker.getQueue() }
        expect(listOf(ProjectView(fakeProject, null))) { projects.list() }

        val build = BuildRecord(1, 1000, BuildResult.FAILURE, "abc", 2000)
        builds.write(id, build)
        expect(listOf(ProjectView(fakeProject, build.toBuild()))) { projects.list("mavi@vaadin.com") }
        expect(listOf()) { projects.list("foo@bar.baz") }

        containers.buildCaches += id
        projects.delete(id)
        expect(listOf()) { descriptors.getAllProjects() }
        expect(setOf()) { containers.projects }
        expect(setOf()) { containers.buildCaches }
        expect(setOf()) { worker.getQueue() }
        expect(listOf()) { builds.records(id) }
        projects.delete(id) // deleting a deleted project does nothing
    }

    @Test fun createProjectFailsIfItExists() {
        descriptors.writeProjectJson(fakeProject)
        assertThrows<IllegalArgumentException> { projects.create(fakeProject) }
    }

    @Test fun updateProject() {
        projects.create(fakeProject)
        worker.takeNext()

        // the app has never run: any update builds it
        projects.update(fakeProject.copy(description = "never ran"))
        expect(setOf(id)) { worker.getQueue() }
        worker.takeNext()

        projects.restart(id)
        val started = descriptors.getProjectInfo(id)
        expect(started) { containers.running[id] }

        // only the description changed: neither a restart nor a build
        projects.update(started.copy(description = "new description"))
        expect("new description") { descriptors.getProjectInfo(id).description }
        expect(started) { containers.running[id] }
        expect(setOf()) { worker.getQueue() }

        // a new owner: neither a restart nor a build
        val newOwner = ProjectOwner("Admin", "admin@vaadin.com")
        projects.update(descriptors.getProjectInfo(id).copy(owner = newOwner))
        expect(newOwner) { descriptors.getProjectInfo(id).owner }
        expect(started) { containers.running[id] }
        expect(setOf()) { worker.getQueue() }

        // a runtime change restarts the container, without a build
        val moreMemory = started.copy(runtime = ProjectRuntime(Resources(512, 1f)))
        projects.update(moreMemory)
        expect(moreMemory) { containers.running[id] }
        expect(setOf()) { worker.getQueue() }

        // a build change rebuilds
        projects.update(moreMemory.copy(build = BuildSpec(mapOf("VAADIN_OFFLINE_KEY" to "canary-5d1e"))))
        expect(setOf(id)) { worker.getQueue() }
    }

    @Test fun dataVolume() {
        projects.create(fakeProject)
        worker.takeNext()
        projects.restart(id)
        expect(setOf()) { containers.dataVolumes }

        // ticked: a restart, which creates it; no build
        val ticked = fakeProject.copy(runtime = fakeProject.runtime.copy(dataVolume = true))
        projects.update(ticked)
        expect(setOf(id)) { containers.dataVolumes }
        expect(setOf()) { worker.getQueue() }

        // cleared: the restart deletes it
        projects.update(fakeProject)
        expect(setOf()) { containers.dataVolumes }

        // the project's delete takes it along
        projects.update(ticked)
        projects.delete(id)
        expect(setOf()) { containers.dataVolumes }
    }

    @Test fun needsProjectRebuild() {
        expect(false) { Projects.needsProjectRebuild(fakeProject, fakeProject) }
        expect(false) { Projects.needsProjectRebuild(fakeProject.copy(description = "new"), fakeProject) }
        expect(false) { Projects.needsProjectRebuild(fakeProject.copy(runtime = ProjectRuntime(Resources(512, 1f))), fakeProject) }
        expect(true) { Projects.needsProjectRebuild(fakeProject.copy(build = fakeProject.build.copy(buildEnv = mapOf("A" to "b"))), fakeProject) }
        expect(true) { Projects.needsProjectRebuild(fakeProject.copy(gitRepo = fakeProject.gitRepo.copy(branch = "main")), fakeProject) }
        expect(false) { Projects.needsProjectRebuild(fakeProject.copy(owner = ProjectOwner("Foo", "foo@bar.baz")), fakeProject) }
    }

    @Test fun updateProjectCantChangeGitUrl() {
        projects.create(fakeProject)
        assertThrows<IllegalArgumentException> {
            projects.update(fakeProject.copy(gitRepo = GitRepo("https://github.com/mvysny/foo", "master")))
        }
    }

    @Test fun updateOrRestartOfNoProject() {
        assertThrows<NoSuchProjectException> { projects.update(fakeProject) }
        assertThrows<NoSuchProjectException> { projects.restart(id) }
    }

    @Test fun runLogsAndMetrics() {
        assertThrows<NoSuchProjectException> { projects.getRunLogs(id) }
        assertThrows<NoSuchProjectException> { projects.getRunMetrics(id) }

        descriptors.writeProjectJson(fakeProject)
        containers.createProject(fakeProject)
        expect("") { projects.getRunLogs(id) }
        expect(ResourcesUsage.zero) { projects.getRunMetrics(id) }

        projects.restart(id)
        expect(true) { projects.getRunLogs(id).contains("Starting App") }
        expect(ResourcesUsage(128, 0.5f)) { projects.getRunMetrics(id) }
    }

    @Test fun stats() {
        projects.create(fakeProject)
        val stats = projects.getStats()
        expect(Resources(3072, 2f)) { stats.buildResources }
        expect(15) { stats.buildTimeoutMinutes }
        expect(1) { stats.projectCount }
        expect(ProjectMemoryStats.calculateQuota(fs.loadConfig(), listOf(fakeProject))) { stats.projectMemoryStats }
        expect(true, "${stats.diskUsage}") { stats.diskUsage.limitMb > 0 }
        expect(setOf()) { stats.building }
        expect(setOf(id)) { stats.buildQueue }
        expect(false) { stats.shuttingDown }
    }

    @Nested inner class DeployKeys {
        private val id2 = privateProject.id

        @Test fun `a private project gets a new key`() {
            projects.create(fakeProject)
            projects.create(privateProject)
            val publicKey = projects.getDeployKey(id2)!!
            expect(true, publicKey) { publicKey.startsWith("ssh-ed25519 ") && publicKey.endsWith(" shepherd@v-herd.app") }
            expect(publicKey) { projects.getDeployKey(id2) }
            expect(null) { projects.getDeployKey(id) }
            assertThrows<NoSuchProjectException> { projects.getDeployKey(ProjectId("foo")) }
        }
        @Test fun `the form's key is the one kept`() {
            val key = projects.generateDeployKey()
            projects.create(privateProject, key)
            expect(key.publicKey) { projects.getDeployKey(id2) }
            expect(key.privateKey) { fs.stateFolder.deployKeys.readPrivateKey(id2) }
        }
        @Test fun `a public project takes no key`() {
            val ex = assertThrows<IllegalArgumentException> { projects.create(fakeProject, projects.generateDeployKey()) }
            expect(true, ex.message) { ex.message!!.contains("is public") }
            expect(false) { descriptors.existsProject(id) }
        }
        @Test fun `rotate, then delete takes the key along`() {
            projects.create(fakeProject)
            projects.create(privateProject)
            val old = projects.getDeployKey(id2)
            val new = projects.rotateDeployKey(id2)
            expect(false) { old == new }
            expect(new) { projects.getDeployKey(id2) }
            assertThrows<IllegalArgumentException> { projects.rotateDeployKey(id) }

            projects.delete(id2)
            expect(false) { fs.stateFolder.deployKeys.exists(id2) }
        }
    }

    @Nested inner class Validate {
        private fun expectRejected(project: Project, message: String) {
            val ex = assertThrows<IllegalArgumentException> { projects.create(project) }
            expect(true, ex.message) { ex.message!!.contains(message) }
            expect(listOf()) { descriptors.getAllProjects() }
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
            projects.validate(fakeProject.copy(publication = Publication(https = true, additionalDomains = setOf("foo.com"))))
        }
        @Test fun services() {
            expectRejected(fakeProject.copy(additionalServices = setOf(Service(ServiceType.Postgres))), "Additional services aren't supported")
        }
        @Test fun runtimeMemory() {
            config(maxRuntime = Resources(64, 1f))
            expectRejected(fakeProject, "max 64 Mb of runtime memory")
        }
        @Test fun runtimeCpu() {
            config(maxRuntime = Resources(512, 0.1f))
            expectRejected(fakeProject, "max 0.1 runtime CPUs")
        }
        @Test fun `the build cap counts against the quota`() {
            config(memoryQuotaMb = 3000)
            expectRejected(fakeProject, "no available memory")
        }
        @Test fun `a project that would overflow the quota`() {
            config(memoryQuotaMb = 3500)
            projects.create(fakeProject)
            val ex = assertThrows<IllegalArgumentException> { projects.create(privateProject) }
            expect(true, ex.message) { ex.message!!.contains("no available memory") }
            expect(listOf(id)) { descriptors.getAllProjects() }
        }
        @Test fun `an update replaces the old version in the quota`() {
            config(memoryQuotaMb = 3500)
            projects.create(fakeProject)
            projects.validate(fakeProject.copy(runtime = ProjectRuntime(Resources(420, 1f))))
        }
    }
}
