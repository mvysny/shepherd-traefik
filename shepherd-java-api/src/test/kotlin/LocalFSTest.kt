package com.github.mvysny.shepherd.api

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.writeText
import kotlin.test.expect

class LocalFSTest {
    @TempDir lateinit var root: Path

    @Nested inner class ProjectConfigFolderTest {
        private val projects get() = ConfigFolder(root).projects

        @Test fun empty() {
            expect(root / "java" / "projects") { projects.folder }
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
    }

    @Test fun loadConfig() {
        val folder = ConfigFolder(root)
        JsonUtils.saveToFile(Config(4000, 1, Resources(512, 1f), Resources(2048, 2f), hostDNS = "shepherd2.test"), root / "java" / "config.json")
        expect("shepherd2.test") { folder.loadConfig().hostDNS }
    }

    @Test fun deleteCache() {
        val cache = CacheFolder(root)
        val projectCache = cache.getDockerCachePath(fakeProject.id)
        expect(root / "docker" / "vaadin-boot-example-gradle") { projectCache }
        (projectCache / "m2").createDirectories()
        (projectCache / "m2" / "foo.jar").writeText("jar")
        cache.deleteCacheIfExists(fakeProject.id)
        expect(false) { projectCache.exists() }
        cache.deleteCacheIfExists(fakeProject.id)
    }

    @Test fun createClient() {
        val fs = LocalFS(ConfigFolder(root / "etc"), CacheFolder(root / "cache"))
        JsonUtils.saveToFile(Config(4000, 1, Resources(512, 1f), Resources(2048, 2f), hostDNS = "shepherd2.test"), root / "etc" / "java" / "config.json")
        fs.createClient().use { client ->
            expect("Traefik + Jenkins") { client.description }
            expect("https://foo.shepherd2.test") { client.getMainDomainDeployURL(ProjectId("foo")) }
        }
    }
}
