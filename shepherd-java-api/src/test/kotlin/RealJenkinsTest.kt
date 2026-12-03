package com.github.mvysny.shepherd.api

import com.github.mvysny.shepherd.api.containers.InMemoryRuntimeContainerSystem
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import kotlin.io.path.div
import kotlin.io.path.writeText
import kotlin.test.expect

/**
 * Drives shepherd-jenkins, built from `installer/jenkins`, in a Testcontainers container. A job clones
 * its repo from GitHub, then its build fails in `shepherd-build`, which finds no deploy token. Every test leaves
 * Jenkins as it found it: no jobs, nothing queued, not quieting down.
 */
class RealJenkinsTest {
    companion object {
        private lateinit var jenkins: JenkinsContainer
        @BeforeAll @JvmStatic
        fun startJenkins() {
            jenkins = JenkinsContainer()
            jenkins.start()
        }
        @AfterAll @JvmStatic
        fun stopJenkins() {
            jenkins.stop()
        }
    }

    private val jenkinsUrl get() = "http://${jenkins.host}:${jenkins.firstMappedPort}"
    private val jenkinsClient get() = SimpleJenkinsClient(jenkinsUrl, "admin", JenkinsContainer.PASSWORD)

    @Test fun smoke() {
        expect(setOf()) { jenkinsClient.getQueue() }
        expect(setOf()) { jenkinsClient.getBuildExecutorStatus() }
        expect(listOf()) { jenkinsClient.getJobsOverview() }
        expect(false) { jenkinsClient.isQuietingDown() }
    }

    @Test fun wrongPasswordIsRefused() {
        val ex = assertThrows<HttpResponseException> { SimpleJenkinsClient(jenkinsUrl, "admin", "admin").getQueue() }
        expect(401) { ex.statusCode }
    }

    @Test fun quietDown() {
        try {
            jenkinsClient.quietDown()
            expect(true) { jenkinsClient.isQuietingDown() }
            expect(true) { jenkinsClient.isFullyStopped() }
        } finally {
            jenkinsClient.cancelQuietDown()
        }
        expect(false) { jenkinsClient.isQuietingDown() }
        expect(false) { jenkinsClient.isFullyStopped() }
    }

    @Test fun createJobTwiceUpdatesIt() {
        val client = jenkinsClient
        try {
            client.createJob(fakeProject)
            client.createJob(fakeProject.copy(description = "updated"))
            expect(listOf("vaadin-boot-example-gradle")) { client.getJobsOverview().map { it.name } }
        } finally {
            client.deleteJobIfExists(fakeProject.id)
        }
        expect(listOf()) { client.getJobsOverview() }
        client.deleteJobIfExists(fakeProject.id) // nothing to delete: logs and returns
    }

    @Test fun runScript() {
        expect("hello\n") { jenkinsClient.runScript("println 'hello'") }
        // the console answers a failing script with 200 and its stack trace
        val ex = assertThrows<IOException> { jenkinsClient.runScript("throw new IllegalStateException('boom')") }
        expect(false, ex.toString()) { ex is HttpResponseException }
        expect(true, ex.message) { ex.message!!.contains("IllegalStateException: boom") }
    }

    @Test fun credentialCreateUpdateDelete() {
        val client = jenkinsClient
        val id = fakeProject2.id
        try {
            expect(false) { client.hasCredential(id) }
            client.putCredential(id, DeployKey.generate("test").privateKey)
            expect(true) { client.hasCredential(id) }
            client.putCredential(id, DeployKey.generate("test").privateKey)
            expect(true) { client.hasCredential(id) }
        } finally {
            client.deleteCredentialIfExists(id)
        }
        expect(false) { client.hasCredential(id) }
        client.deleteCredentialIfExists(id) // nothing to delete
    }

    @Nested inner class JenkinsBasedShepherdClientTest {
        private val containers = InMemoryRuntimeContainerSystem()
        private lateinit var fs: LocalFS
        private lateinit var client: JenkinsBasedShepherdClient
        private val id = fakeProject.id

        @BeforeEach fun createClient(@TempDir root: Path) {
            fs = LocalFS(root / "config.json", StateFolder(root / "state"), root / "jenkins-password")
            val config = Config(10240, Resources(512, 1f), Resources(3072, 2f), 15, "v-herd.app", "mavi@vaadin.com", JenkinsConfig(jenkinsUrl))
            JsonUtils.saveToFile(config, fs.configFile)
            fs.jenkinsPasswordFile.writeText(JenkinsContainer.PASSWORD + "\n")
            client = JenkinsBasedShepherdClient(fs, containers)
        }

        @AfterEach fun deleteProjects() {
            client.getAllProjectIDs().forEach { client.deleteProject(it) }
        }

        /** Polls until [id]'s builds number [count], all of them complete. */
        private fun awaitBuilds(count: Int): List<Build> {
            val deadline = Instant.now() + Duration.ofMinutes(1)
            while (true) {
                val builds = client.builder.getLastBuilds(id)
                if (builds.size >= count && builds.all { it.isCompleted } && id !in client.builder.getQueue()) {
                    return builds
                }
                check(Instant.now() < deadline) { "Timed out waiting for $count builds of $id: $builds" }
                Thread.sleep(500)
            }
        }

        @Test fun createBuildDelete() {
            client.createProject(fakeProject)
            expect(listOf(id)) { client.getAllProjectIDs() }
            expect(true) { client.existsProject(id) }
            expect(fakeProject) { client.getProjectInfo(id) }
            expect(setOf(id)) { containers.projects }

            val build = awaitBuilds(1).single()
            expect(BuildResult.FAILURE) { build.outcome }
            expect(true) { build.buildEnded != null }
            val log = client.builder.getBuildLog(id, build.number)
            expect(true, log) { log.contains("shepherd-build vaadin-boot-example-gradle") }
            expect(true, log) { log.contains("shepherd-build: no /run/secrets/deploy-token") }
            expect(listOf(ProjectView(fakeProject, build))) { client.getAllProjects() }
            expect(listOf(ProjectView(fakeProject, build))) { client.getAllProjects("mavi@vaadin.com") }
            expect(listOf()) { client.getAllProjects("foo@bar.baz") }

            val workspace = "/var/jenkins_home/workspace/${id.id}"
            expect(0, "no $workspace") { jenkins.execInContainer("test", "-d", "$workspace/.git").exitCode }

            containers.buildCaches += id
            client.deleteProject(id)
            expect(listOf()) { client.getAllProjectIDs() }
            expect(false) { client.existsProject(id) }
            expect(setOf()) { containers.projects }
            expect(setOf()) { containers.buildCaches }
            expect(listOf()) { jenkinsClient.getJobsOverview() }
            // Jenkins' own delete keeps the workspace, the last checkout
            expect("") { jenkins.execInContainer("ls", "/var/jenkins_home/workspace").stdout.trim() }
            client.deleteProject(id) // deleting a deleted project does nothing
        }

        @Test fun createProjectFailsIfItExists() {
            fs.stateFolder.projects.writeProjectJson(fakeProject)
            assertThrows<IllegalArgumentException> { client.createProject(fakeProject) }
        }

        @Test fun updateProject() {
            client.createProject(fakeProject)
            awaitBuilds(1)

            // the app has never run: any update builds it
            client.updateProject(fakeProject.copy(description = "never ran"))
            expect(true) { id in client.builder.getQueue() }
            awaitBuilds(2)

            client.restartContainers(id)
            val started = client.getProjectInfo(id)
            expect(started) { containers.running[id] }

            // only the description changed: neither a restart nor a build
            client.updateProject(started.copy(description = "new description"))
            expect("new description") { client.getProjectInfo(id).description }
            expect(started) { containers.running[id] }
            expect(false) { id in client.builder.getQueue() }

            // a runtime change restarts the container, without a build
            val moreMemory = started.copy(runtime = ProjectRuntime(Resources(512, 1f)))
            client.updateProject(moreMemory)
            expect(moreMemory) { containers.running[id] }
            expect(false) { id in client.builder.getQueue() }

            // a build change rebuilds, and the build's log shows no build-time variable's value
            client.updateProject(moreMemory.copy(build = BuildSpec(mapOf("VAADIN_OFFLINE_KEY" to "canary-5d1e"))))
            expect(true) { id in client.builder.getQueue() }
            val log = client.builder.getBuildLog(id, awaitBuilds(3).maxOf { it.number })
            expect(true, log) { log.contains("+ shepherd-build vaadin-boot-example-gradle") }
            expect(false, log) { log.contains("canary-5d1e") }
        }

        @Test fun updateProjectCantChangeGitUrl() {
            client.createProject(fakeProject)
            assertThrows<IllegalArgumentException> {
                client.updateProject(fakeProject.copy(gitRepo = GitRepo("https://github.com/mvysny/foo", "master")))
            }
        }

        @Test fun getLastBuildsWithoutJenkinsJob() {
            assertThrows<NoSuchProjectException> { client.builder.getLastBuilds(id) }
            fs.stateFolder.projects.writeProjectJson(fakeProject)
            assertThrows<NoSuchProjectException> { client.builder.getLastBuilds(id) }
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

        @Test fun deploy() {
            assertThrows<NoSuchProjectException> { client.deploy(id, "slug".byteInputStream()) }

            fs.stateFolder.projects.writeProjectJson(fakeProject)
            containers.createProject(fakeProject)
            client.deploy(id, "slug".byteInputStream())
            expect("slug") { containers.slugs[id]!!.decodeToString() }
            expect(fakeProject) { containers.running[id] }
        }

        @Test fun startBuild() {
            assertThrows<NoSuchProjectException> { client.startBuild(id) }
            expect(null) { containers.builderCap }

            fs.stateFolder.projects.writeProjectJson(fakeProject)
            expect(BuildSettings(Resources(3072, 2f), 15, "docker.io/gliderlabs/herokuish:test")) { client.startBuild(id) }
            expect(Resources(3072, 2f)) { containers.builderCap }
        }

        @Test fun shutdown() {
            try {
                expect(false) { client.builder.isShuttingDown() }
                client.builder.initiateShutdown()
                expect(true) { client.builder.isShuttingDown() }
                expect(true) { client.builder.isFullyShutDown() }
            } finally {
                jenkinsClient.cancelQuietDown()
            }
        }

        @Test fun backend() {
            expect("InMemory + Jenkins") { client.description }
            expect(containers.features.copy(supportsPrivateRepos = true)) { client.features }
            expect("https://vaadin-boot-example-gradle.v-herd.app") { client.getMainDomainDeployURL(id) }
            expect(jenkinsUrl) { client.getConfig().jenkins.url }
            expect(setOf()) { client.builder.getCurrentlyBeingBuilt() }
            client.close()
        }

        /**
         * A private project's job clones over SSH with its deploy key. No forge has the key, so each
         * clone fails at sign-in, after ssh checked the forge's host key against `casc.yaml`'s pins.
         */
        @Nested inner class PrivateRepo {
            private fun privateProject(url: String) = fakeProject.copy(gitRepo = GitRepo(url, "master", private = true))

            /** Creates [project] and returns its first build's log. */
            private fun firstBuildLog(project: Project): String {
                client.createProject(project)
                val build = awaitBuilds(1).single()
                expect(BuildResult.FAILURE) { build.outcome }
                return client.builder.getBuildLog(id, build.number)
            }

            @Test fun createRotateDelete() {
                client.createProject(privateProject("git@github.com:mvysny/vaadin-boot-example-gradle.git"))
                expect(true) { fs.stateFolder.deployKeys.exists(id) }
                expect(true) { jenkinsClient.hasCredential(id) }
                val publicKey = client.getDeployKey(id)!!
                expect(true, publicKey) { publicKey.startsWith("ssh-ed25519 ") }

                val newKey = client.rotateDeployKey(id)
                expect(false) { newKey == publicKey }
                expect(newKey) { client.getDeployKey(id) }

                // a Jenkins that lost the credential gets it back with the next update
                jenkinsClient.deleteCredentialIfExists(id)
                client.updateProject(client.getProjectInfo(id).copy(description = "updated"))
                expect(true) { jenkinsClient.hasCredential(id) }

                client.deleteProject(id)
                expect(false) { fs.stateFolder.deployKeys.exists(id) }
                expect(false) { jenkinsClient.hasCredential(id) }
            }

            @Test fun githubHostKeyIsPinned() {
                val log = firstBuildLog(privateProject("git@github.com:mvysny/vaadin-boot-example-gradle.git"))
                expect(true, log) { log.contains("Permission denied (publickey)") }
                expect(false, log) { log.contains("Host key verification failed") }
            }

            @Test fun gitlabVaadinComHostKeyIsPinned() {
                val log = firstBuildLog(privateProject("git@gitlab.vaadin.com:vaadin/no-such-repo.git"))
                expect(true, log) { log.contains("Permission denied (publickey)") }
                expect(false, log) { log.contains("Host key verification failed") }
            }

            @Test fun deleteLeavesNoWorkspace() {
                firstBuildLog(privateProject("git@github.com:mvysny/vaadin-boot-example-gradle.git"))
                val workspaces = { jenkins.execInContainer("ls", "/var/jenkins_home/workspace").stdout.lines().filter { it.isNotBlank() } }
                expect(listOf("vaadin-boot-example-gradle", "vaadin-boot-example-gradle@tmp")) { workspaces() }
                client.deleteProject(id)
                expect(listOf()) { workspaces() }
            }

            @Test fun anyOtherHostIsRefused() {
                val log = firstBuildLog(privateProject("git@bitbucket.org:mvysny/no-such-repo.git"))
                expect(true, log) { log.contains("Host key verification failed") }
            }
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
}
