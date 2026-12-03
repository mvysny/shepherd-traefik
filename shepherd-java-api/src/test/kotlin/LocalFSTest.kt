package com.github.mvysny.shepherd.api

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.div
import kotlin.io.path.getPosixFilePermissions
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.writeText
import kotlin.test.expect

class LocalFSTest {
    @TempDir lateinit var root: Path

    @Nested inner class ProjectFolderTest {
        private val projects get() = StateFolder(root).projects

        @Test fun empty() {
            expect(root / "projects") { projects.folder }
            expect(listOf()) { projects.getAllProjects() }
            expect(false) { projects.existsProject(fakeProject.id) }
            assertThrows<NoSuchProjectException> { projects.requireProjectExists(fakeProject.id) }
            assertThrows<NoSuchProjectException> { projects.getProjectInfo(fakeProject.id) }
            assertThrows<NoSuchProjectException> { projects.delete(fakeProject.id) }
            projects.deleteIfExists(fakeProject.id)
        }

        @Test fun writeReadDelete() {
            projects.writeProjectJson(fakeProject)
            projects.writeProjectJson(fakeProject2)
            expect(listOf(fakeProject2.id, fakeProject.id)) { projects.getAllProjects() }
            expect(fakeProject) { projects.getProjectInfo(fakeProject.id) }
            assertThrows<IllegalArgumentException> { projects.requireProjectDoesntExist(fakeProject.id) }

            projects.delete(fakeProject.id)
            projects.deleteIfExists(fakeProject2.id)
            expect(listOf()) { projects.getAllProjects() }
        }

        @Test fun listingSkipsFilesThatAreNotDescriptors() {
            projects.writeProjectJson(fakeProject)
            (projects.folder / ".vaadin-boot-example-gradle.json.123.tmp").writeText("{")
            (projects.folder / ".vaadin-boot-example-gradle.json.swp").writeText("")
            (projects.folder / "vaadin-boot-example-gradle.json~").writeText("")
            expect(listOf(fakeProject.id)) { projects.getAllProjects() }
        }
    }

    @Nested inner class DeployKeyFolderTest {
        private val keys get() = StateFolder(root).deployKeys
        private val id = fakeProject2.id

        @Test fun empty() {
            expect("rwx------") { PosixFilePermissions.toString(keys.folder.getPosixFilePermissions()) }
            expect(false) { keys.exists(id) }
            val ex = assertThrows<IllegalStateException> { keys.publicKey(id) }
            expect(true, ex.message) { ex.message!!.contains("shepherd-cli deploy-key -p jdbi-orm-vaadin-crud-demo --new") }
            assertThrows<IllegalStateException> { keys.readPrivateKey(id) }
            keys.deleteIfExists(id)
        }

        @Test fun writeReadDelete() {
            val key = DeployKey.generate("shepherd@shepherd2.test")
            keys.write(id, key)
            expect(true) { keys.exists(id) }
            expect("rw-------") { PosixFilePermissions.toString((keys.folder / id.id).getPosixFilePermissions()) }
            expect(key.privateKey) { keys.readPrivateKey(id) }
            expect(key.publicKey) { keys.publicKey(id) }

            val newKey = DeployKey.generate("shepherd@shepherd2.test")
            keys.write(id, newKey)
            expect(newKey.publicKey) { keys.publicKey(id) }

            keys.deleteIfExists(id)
            expect(false) { keys.exists(id) }
            expect(listOf()) { keys.folder.listDirectoryEntries() }
        }
    }

    @Test fun stateFolderLayout() {
        val state = StateFolder(root / "admin")
        expect(true) { (root / "admin" / "projects").isDirectory() }
        expect(root / "admin" / "deploy-keys") { state.deployKeys.folder }
        expect(true) { state.deployKeys.folder.isDirectory() }
        expect(root / "admin" / "users.json") { state.users }
        expect(root / "admin" / "admin-password") { state.adminPassword }
    }

    @Test fun loadConfig() {
        val fs = LocalFS(root / "config.json", StateFolder(root / "state"))
        JsonUtils.saveToFile(Config(4000, Resources(512, 1f), Resources(2048, 2f), 15, hostDNS = "shepherd2.test", adminEmail = "mavi@vaadin.com"), fs.configFile)
        expect("shepherd2.test") { fs.loadConfig().hostDNS }
    }

    @Test fun mailIsOnExactlyWithAGmailToken() {
        val fs = LocalFS(root / "config.json", StateFolder(root / "state"), gmailTokenFile = root / "gmail-token.json")
        expect(null) { fs.createMailSender() }
        fs.gmailTokenFile.writeText("{}")
        expect(true) { fs.createMailSender() != null }
    }

    @Test fun createClient() {
        val fs = LocalFS(root / "config.json", StateFolder(root / "state"), root / "jenkins-password")
        JsonUtils.saveToFile(Config(4000, Resources(512, 1f), Resources(2048, 2f), 15, hostDNS = "shepherd2.test", adminEmail = "mavi@vaadin.com"), fs.configFile)
        fs.jenkinsPasswordFile.writeText("secret")
        fs.createClient().use { client ->
            expect("Traefik + Jenkins") { client.description }
            expect("https://foo.shepherd2.test") { client.getMainDomainDeployURL(ProjectId("foo")) }
        }
    }
}
