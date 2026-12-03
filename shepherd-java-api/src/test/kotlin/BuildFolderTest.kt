package com.github.mvysny.shepherd.api

import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import kotlin.io.path.div
import kotlin.io.path.setLastModifiedTime
import kotlin.io.path.writeText
import kotlin.test.expect

class BuildFolderTest {
    private lateinit var state: StateFolder
    private val builds get() = state.builds
    private val id = fakeProject.id

    @BeforeEach fun createFolder(@TempDir root: Path) {
        state = StateFolder(root)
        state.projects.writeProjectJson(fakeProject)
        state.projects.writeProjectJson(fakeProject2)
    }

    @Test fun queueOldestFirstOnce() {
        expect(null) { builds.takeNext() }
        builds.build(fakeProject2.id)
        builds.build(id)
        builds.build(id) // queued already
        (builds.folder / "queue" / id.id).setLastModifiedTime(FileTime.fromMillis(0))
        expect(setOf(id, fakeProject2.id)) { builds.getQueue() }
        expect(id) { builds.takeNext() }
        expect(fakeProject2.id) { builds.takeNext() }
        expect(null) { builds.takeNext() }
        assertThrows<NoSuchProjectException> { builds.build(ProjectId("foo")) }
    }

    @Test fun recordsAndLogs() {
        assertThrows<NoSuchProjectException> { builds.getLastBuilds(ProjectId("foo")) }
        expect(listOf()) { builds.getLastBuilds(id) }
        expect(1) { builds.nextNumber(id) }
        builds.write(id, BuildRecord(1, 1000, BuildResult.BUILDING))
        builds.logFile(id, 1).writeText("Building")
        builds.write(id, BuildRecord(1, 1000, BuildResult.FAILURE, "abc", 2000))
        expect(listOf(BuildRecord(1, 1000, BuildResult.FAILURE, "abc", 2000).toBuild())) { builds.getLastBuilds(id) }
        expect("Building") { builds.getBuildLog(id, 1) }
        expect(2) { builds.nextNumber(id) }
    }

    @Test fun pruneKeepsTheLastThreeAndNumbersCountOn() {
        (1..5).forEach {
            builds.write(id, BuildRecord(it, 1000L * it, BuildResult.SUCCESS, "sha$it"))
            builds.logFile(id, it).writeText("log $it")
        }
        builds.prune(id)
        expect(listOf(3, 4, 5)) { builds.records(id).map { it.number } }
        expect(6) { builds.nextNumber(id) }
        assertThrows<java.nio.file.NoSuchFileException> { builds.getBuildLog(id, 2) }
    }

    @Test fun deleteAll() {
        builds.write(id, BuildRecord(1, 1000, BuildResult.SUCCESS))
        builds.build(id)
        builds.deleteAll(id)
        expect(listOf()) { builds.records(id) }
        expect(setOf()) { builds.getQueue() }
        builds.deleteAll(id) // nothing left
    }

    @Test fun currentAndShutdown() {
        expect(setOf()) { builds.getCurrentlyBeingBuilt() }
        builds.setCurrent(id)
        expect(setOf(id)) { builds.getCurrentlyBeingBuilt() }
        expect(false) { builds.isShuttingDown() }
        builds.initiateShutdown()
        builds.initiateShutdown()
        expect(true) { builds.isShuttingDown() }
        expect(false) { builds.isFullyShutDown() }
        builds.setCurrent(null)
        expect(true) { builds.isFullyShutDown() }
        builds.cancelShutdown()
        expect(false) { builds.isShuttingDown() }
    }

    /** The CLI and the web admin, two JVMs, see one queue. */
    @Test fun twoFoldersShareTheFiles() {
        val other = StateFolder(state.rootFolder).builds
        other.build(id)
        expect(setOf(id)) { builds.getQueue() }
        builds.initiateShutdown()
        expect(true) { other.isShuttingDown() }
    }
}
