package com.github.mvysny.shepherd.api

import kotlinx.serialization.Serializable
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import kotlin.io.path.*

/**
 * One build of a project, `<n>.json` in its [BuildFolder].
 * @property started millis since the epoch.
 * @property sha the commit built: the branch's head when the build began, then what the clone
 * checked out. Null when the build failed before it could ask the forge.
 * @property durationMs 0 while [result] is [BuildResult.BUILDING].
 */
@Serializable
public data class BuildRecord(
    val number: Int,
    val started: Long,
    val result: BuildResult,
    val sha: String? = null,
    val durationMs: Long = 0,
) {
    /** Passed or failed: ran to its end, so the poll measures the branch against its [sha]. */
    val isFinished: Boolean get() = result == BuildResult.SUCCESS || result == BuildResult.FAILURE

    public fun toBuild(): Build = Build(number, Duration.ofMillis(durationMs), Duration.ZERO, Instant.ofEpochMilli(started), result)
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
public class BuildFolder(public val folder: Path, private val projects: ProjectFolder) {
    init {
        Files.createDirectories(folder)
    }

    private fun dir(id: ProjectId): Path = folder / id.id

    /** [id]'s kept builds, oldest first. */
    public fun records(id: ProjectId): List<BuildRecord> {
        val dir = dir(id)
        if (!dir.exists()) return listOf()
        return dir.listDirectoryEntries("*.json").map { JsonUtils.fromFile<BuildRecord>(it) }.sortedBy { it.number }
    }

    /** Numbers count on past pruned builds, so a number never names two builds. */
    public fun nextNumber(id: ProjectId): Int = (records(id).maxOfOrNull { it.number } ?: 0) + 1

    public fun logFile(id: ProjectId, number: Int): Path = dir(id) / "$number.log"

    public fun write(id: ProjectId, record: BuildRecord) {
        dir(id).createDirectories()
        JsonUtils.saveToFile(record, dir(id) / "${record.number}.json")
    }

    /** Deletes all but [id]'s last [KEEP] builds. */
    public fun prune(id: ProjectId) {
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
    public fun deleteAll(id: ProjectId) {
        dir(id).deleteRecursively()
    }

    /**
     * @throws NoSuchProjectException if the project doesn't exist.
     * @throws java.nio.file.NoSuchFileException if it kept no build [number].
     */
    public fun getBuildLog(id: ProjectId, number: Int): String {
        projects.requireProjectExists(id)
        return logFile(id, number).readText()
    }

    /**
     * [id]'s kept builds, oldest first.
     * @throws NoSuchProjectException if the project doesn't exist.
     */
    public fun getLastBuilds(id: ProjectId): List<Build> {
        projects.requireProjectExists(id)
        return records(id).map { it.toBuild() }
    }

    public companion object {
        /** How many builds each project keeps. */
        public const val KEEP: Int = 3
    }
}
