package com.github.mvysny.shepherd.web.backend

import kotlinx.serialization.Serializable
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import kotlin.io.path.*

/**
 * A build status.
 */
enum class BuildResult {
    FAILURE,
    UNSTABLE,
    REBUILDING,
    BUILDING,

    /**
     * This means a job was already running and has been aborted.
     */
    ABORTED,

    /**
     *
     */
    SUCCESS,

    /**
     * ?
     */
    UNKNOWN,

    /**
     * This is returned if a job has never been built.
     */
    NOT_BUILT,

    /**
     * This will be the result of a job in cases where it has been cancelled
     * during the time in the queue.
     */
    CANCELLED
}

/**
 * Contains information about a particular build of an app.
 * @property number the build number, starts with 1, second build has the number of 2 etc.
 * @property duration how long the build took. 0 if the build is not yet complete.
 * @property estimatedDuration estimated duration based on previous builds
 * @property buildStarted when the build started
 * @property outcome the outcome or [BuildResult.BUILDING] if not yet completed.
 */
data class Build(
    val number: Int,
    val duration: Duration,
    val estimatedDuration: Duration,
    val buildStarted: Instant,
    val outcome: BuildResult
) {
    val isCompleted: Boolean get() = outcome != BuildResult.BUILDING

    /**
     * When the build ended; null if the build is not yet completed.
     */
    val buildEnded: Instant? get() = if (!isCompleted) {
        null
    } else {
        buildStarted + duration
    }
}

/**
 * One build of a project, `<n>.json` in its [BuildFolder].
 * @property started millis since the epoch.
 * @property sha the commit built: the branch's head when the build began, then what the clone
 * checked out. Null when the build failed before it could ask the forge.
 * @property durationMs 0 while [result] is [BuildResult.BUILDING].
 */
@Serializable
data class BuildRecord(
    val number: Int,
    val started: Long,
    val result: BuildResult,
    val sha: String? = null,
    val durationMs: Long = 0,
) {
    /** Passed or failed: ran to its end, so the poll measures the branch against its [sha]. */
    val isFinished: Boolean get() = result == BuildResult.SUCCESS || result == BuildResult.FAILURE

    fun toBuild(): Build = Build(number, Duration.ofMillis(durationMs), Duration.ZERO, Instant.ofEpochMilli(started), result)
}

/**
 * Every project's builds, the history [BuildWorker] keeps; the queue and the build under way are the
 * worker's, in memory.
 *
 * ```
 * builds/
 *     <id>/<n>.json    a build, a BuildRecord; each project keeps its last KEEP
 *     <id>/<n>.log     its log
 * ```
 */
class BuildFolder(val folder: Path, private val projects: ProjectFolder) {
    init {
        Files.createDirectories(folder)
    }

    private fun dir(id: ProjectId): Path = folder / id.id

    /** [id]'s kept builds, oldest first. */
    fun records(id: ProjectId): List<BuildRecord> {
        val dir = dir(id)
        if (!dir.exists()) return listOf()
        return dir.listDirectoryEntries("*.json").map { JsonUtils.fromFile<BuildRecord>(it) }.sortedBy { it.number }
    }

    /** Numbers count on past pruned builds, so a number never names two builds. */
    fun nextNumber(id: ProjectId): Int = (records(id).maxOfOrNull { it.number } ?: 0) + 1

    fun logFile(id: ProjectId, number: Int): Path = dir(id) / "$number.log"

    fun write(id: ProjectId, record: BuildRecord) {
        dir(id).createDirectories()
        JsonUtils.saveToFile(record, dir(id) / "${record.number}.json")
    }

    /** Deletes all but [id]'s last [KEEP] builds. */
    fun prune(id: ProjectId) {
        records(id).dropLast(KEEP).forEach { record ->
            (dir(id) / "${record.number}.json").deleteIfExists()
            logFile(id, record.number).deleteIfExists()
        }
    }

    /**
     * Deletes [id]'s builds. One call at a time: a project deleted while it builds is deleted from
     * two threads, the request's and [BuildWorker]'s, and a walk fails on a file the other one took.
     */
    @OptIn(ExperimentalPathApi::class)
    @Synchronized
    fun deleteAll(id: ProjectId) {
        dir(id).deleteRecursively()
    }

    /**
     * @throws NoSuchProjectException if the project doesn't exist.
     * @throws java.nio.file.NoSuchFileException if it kept no build [number].
     */
    fun getBuildLog(id: ProjectId, number: Int): String {
        projects.requireProjectExists(id)
        return logFile(id, number).readText()
    }

    /**
     * [id]'s kept builds, oldest first.
     * @throws NoSuchProjectException if the project doesn't exist.
     */
    fun getLastBuilds(id: ProjectId): List<Build> {
        projects.requireProjectExists(id)
        return records(id).map { it.toBuild() }
    }

    companion object {
        /** How many builds each project keeps. */
        const val KEEP: Int = 3
    }
}
