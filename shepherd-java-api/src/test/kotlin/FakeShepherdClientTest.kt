package com.github.mvysny.shepherd.api

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.expect

class FakeShepherdClientTest {
    @Nested inner class GetAllProjects {
        @Test fun smoke() {
            FakeShepherdClient().getAllProjects()
        }
        @Test fun `one fake project`() {
            expect(listOf(ProjectId("vaadin-boot-example-gradle"))) { FakeShepherdClient().withFakeProject().getAllProjects().map { it.project.id } }
        }
    }
    @Nested inner class GetAllProjectIDs {
        @Test fun smoke() {
            FakeShepherdClient().getAllProjectIDs()
        }
        @Test fun `one fake project`() {
            expect(listOf(ProjectId("vaadin-boot-example-gradle"))) { FakeShepherdClient().withFakeProject().getAllProjectIDs() }
        }
    }
    @Nested inner class getProjectInfo {
        @Test fun smoke() {
            FakeShepherdClient().withFakeProject().getProjectInfo(ProjectId("vaadin-boot-example-gradle"))
        }
    }
    @Nested inner class createProject {
        @Test fun smoke() {
            FakeShepherdClient().createProject(fakeProject2)
        }
        @Test fun `fails if new project would overflow memory`() {
            val cfg = Config(
                3500,
                maxProjectRuntimeResources = Resources(512, 1f),
                buildResources = Resources(3072, 2f),
                buildTimeoutMinutes = 15,
                hostDNS = "v-herd.app",
                adminEmail = "mavi@vaadin.com",
            )
            val client = FakeShepherdClient(cfg)
            client.createProject(fakeProject)
            assertThrows<IllegalArgumentException> {
                client.createProject(fakeProject2)
            }
        }
        @Test fun `runtime memory limits`() {
            val cfg = Config(
                5200,
                maxProjectRuntimeResources = Resources(64, 1f),
                buildResources = Resources(3072, 2f),
                buildTimeoutMinutes = 15,
                hostDNS = "v-herd.app",
                adminEmail = "mavi@vaadin.com",
            )
            assertThrows<IllegalArgumentException> {
                FakeShepherdClient(cfg).createProject(fakeProject)
            }
        }
        @Test fun `runtime cpu limits`() {
            val cfg = Config(
                5200,
                maxProjectRuntimeResources = Resources(512, 0.1f),
                buildResources = Resources(3072, 2f),
                buildTimeoutMinutes = 15,
                hostDNS = "v-herd.app",
                adminEmail = "mavi@vaadin.com",
            )
            assertThrows<IllegalArgumentException> {
                FakeShepherdClient(cfg).createProject(fakeProject)
            }
        }
        @Test fun `the build cap counts against the quota`() {
            val cfg = Config(
                3000,
                maxProjectRuntimeResources = Resources(512, 1f),
                buildResources = Resources(3072, 2f),
                buildTimeoutMinutes = 15,
                hostDNS = "v-herd.app",
                adminEmail = "mavi@vaadin.com",
            )
            assertThrows<IllegalArgumentException> {
                FakeShepherdClient(cfg).createProject(fakeProject)
            }
        }
    }
    @Nested inner class updateProject {
        @Test fun smoke() {
            val client = FakeShepherdClient().withFakeProject()
            client.updateProject(fakeProject.copy(description = "new"))
            expect("new") { client.getProjectInfo(fakeProject.id).description }
        }
        @Test fun `can't change git url`() {
            val client = FakeShepherdClient().withFakeProject()
            assertThrows<IllegalArgumentException> {
                client.updateProject(fakeProject.copy(gitRepo = GitRepo("https://github.com/mvysny/foo", "master")))
            }
        }
        @Test fun `fails on missing project`() {
            assertThrows<NoSuchProjectException> { FakeShepherdClient().updateProject(fakeProject) }
        }
    }
    @Test fun deleteProject() {
        val client = FakeShepherdClient().withFakeProject()
        client.deleteProject(fakeProject.id)
        expect(listOf()) { client.getAllProjectIDs() }
        expect(false) { client.existsProject(fakeProject.id) }
    }
    @Nested inner class DeployKeys {
        private val client = FakeShepherdClient().withFakeProject()
        private val id = fakeProject2.id

        @Test fun `a private project gets a new key`() {
            client.createProject(fakeProject2)
            val publicKey = client.getDeployKey(id)!!
            expect(true, publicKey) { publicKey.startsWith("ssh-ed25519 ") && publicKey.endsWith(" shepherd@v-herd.app") }
            expect(publicKey) { client.getDeployKey(id) }
            expect(null) { client.getDeployKey(fakeProject.id) }
            assertThrows<NoSuchProjectException> { client.getDeployKey(ProjectId("foo")) }
        }
        @Test fun `the form's key is the one kept`() {
            val key = client.generateDeployKey()
            client.createProject(fakeProject2, key)
            expect(key.publicKey) { client.getDeployKey(id) }
            expect(key.privateKey) { client.stateFolder.deployKeys.readPrivateKey(id) }
        }
        @Test fun `a public project takes no key`() {
            val ex = assertThrows<IllegalArgumentException> { client.createProject(fakeProject.copy(id = ProjectId("foo")), client.generateDeployKey()) }
            expect(true, ex.message) { ex.message!!.contains("is public") }
            expect(false) { client.existsProject(ProjectId("foo")) }
        }
        @Test fun rotate() {
            client.createProject(fakeProject2)
            val old = client.getDeployKey(id)
            val new = client.rotateDeployKey(id)
            expect(false) { old == new }
            expect(new) { client.getDeployKey(id) }
            assertThrows<IllegalArgumentException> { client.rotateDeployKey(fakeProject.id) }
        }
        @Test fun `delete takes the key along`() {
            client.createProject(fakeProject2)
            client.deleteProject(id)
            expect(false) { client.stateFolder.deployKeys.exists(id) }
        }
    }
    @Test fun getAllProjectsOfOwner() {
        val client = FakeShepherdClient().withFakeProject()
        expect(1) { client.getAllProjects("mavi@vaadin.com").size }
        expect(listOf()) { client.getAllProjects("foo@bar.baz") }
    }
    @Test fun logsAndMetrics() {
        val client = FakeShepherdClient().withFakeProject()
        expect(true) { client.getRunLogs(fakeProject.id).contains("Vaadin is running in production mode") }
        expect(true) { client.getRunMetrics(fakeProject.id).memoryMb in 64..256 }
        assertThrows<NoSuchProjectException> { client.getRunLogs(ProjectId("foo")) }
        assertThrows<NoSuchProjectException> { client.getRunMetrics(ProjectId("foo")) }
    }
    @Test fun builder() {
        val client = FakeShepherdClient().withFakeProject()
        val builder = client.builder
        builder.build(fakeProject.id)
        expect("Dummy build log") { builder.getBuildLog(fakeProject.id, 1) }
        expect(listOf(1)) { builder.getLastBuilds(fakeProject.id).map { it.number } }
        expect(setOf()) { builder.getCurrentlyBeingBuilt() }
        expect(setOf()) { builder.getQueue() }
        expect(false) { builder.isShuttingDown() }
        builder.initiateShutdown()
        expect(true) { builder.isFullyShutDown() }
        assertThrows<NoSuchProjectException> { builder.getBuildLog(ProjectId("foo"), 1) }
    }
    @Test fun backend() {
        FakeShepherdClient().use { client ->
            expect("Fake") { client.description }
            expect(true) { client.features.supportsPrivateRepos }
            expect("https://foo.v-herd.app") { client.getMainDomainDeployURL(ProjectId("foo")) }
            client.restartContainers(ProjectId("foo"))
        }
    }
    @Test fun deploy() {
        val client = FakeShepherdClient().withFakeProject()
        client.deploy(fakeProject.id, "slug".byteInputStream())
        expect("slug") { client.deployedSlugs[fakeProject.id]!!.decodeToString() }
        assertThrows<NoSuchProjectException> { client.deploy(ProjectId("foo"), "slug".byteInputStream()) }
    }
    @Test fun startBuild() {
        val client = FakeShepherdClient().withFakeProject()
        expect(BuildSettings(Resources(4096, 4f), 15, "docker.io/gliderlabs/herokuish:fake")) { client.startBuild(fakeProject.id) }
        assertThrows<NoSuchProjectException> { client.startBuild(ProjectId("foo")) }
    }
}
