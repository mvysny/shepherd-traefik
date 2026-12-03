package com.github.mvysny.shepherd.web.backend

import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.expect

class BuildFolderTest {
    private lateinit var state: StateFolder
    private val builds get() = state.builds
    private val id = fakeProject.id

    @BeforeEach fun createFolder(@TempDir root: Path) {
        state = StateFolder(root)
        state.projects.writeProjectJson(fakeProject)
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
        builds.deleteAll(id)
        expect(listOf()) { builds.records(id) }
        builds.deleteAll(id) // nothing left
    }
}
