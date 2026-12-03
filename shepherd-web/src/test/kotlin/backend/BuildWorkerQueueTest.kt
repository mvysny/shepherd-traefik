package com.github.mvysny.shepherd.web.backend

import com.github.mvysny.shepherd.web.backend.containers.InMemoryRuntimeContainerSystem
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.div
import kotlin.test.expect

/** [BuildWorker]'s queue, never started: nothing builds, and no Docker is needed. */
class BuildWorkerQueueTest {
    private lateinit var worker: BuildWorker
    private val id = fakeProject.id
    private val id2 = fakeProject2.id

    @BeforeEach fun createWorker(@TempDir root: Path) {
        val fs = LocalFS(root / "config.json", StateFolder(root / "state"))
        fs.stateFolder.projects.writeProjectJson(fakeProject)
        fs.stateFolder.projects.writeProjectJson(fakeProject2)
        worker = BuildWorker(fs, InMemoryRuntimeContainerSystem(), null, "shepherd-test-no-build")
    }

    @Test fun oldestFirstOnce() {
        expect(null) { worker.takeNext() }
        worker.build(id2)
        worker.build(id)
        worker.build(id) // queued already
        expect(setOf(id2, id)) { worker.getQueue() }
        expect(id2) { worker.takeNext() }
        expect(setOf(id2)) { worker.getCurrentlyBeingBuilt() }
        expect(setOf(id)) { worker.getQueue() }
        expect(id) { worker.takeNext() }
        expect(null) { worker.takeNext() }
        assertThrows<NoSuchProjectException> { worker.build(ProjectId("foo")) }
    }

    @Test fun cancelTakesItOffTheQueue() {
        worker.build(id)
        worker.build(id2)
        worker.cancel(id)
        expect(setOf(id2)) { worker.getQueue() }
    }

    @Test fun shutdownStartsNothingQueued() {
        worker.build(id)
        expect(false) { worker.isShuttingDown() }
        worker.initiateShutdown()
        expect(true) { worker.isShuttingDown() }
        expect(setOf()) { worker.getCurrentlyBeingBuilt() }
        expect(null) { worker.takeNext() }
        expect(setOf(id)) { worker.getQueue() }
    }

    @Test fun shutdownWaitsOnTheBuildUnderWay() {
        worker.build(id)
        worker.takeNext()
        worker.initiateShutdown()
        expect(setOf(id)) { worker.getCurrentlyBeingBuilt() }
    }
}
