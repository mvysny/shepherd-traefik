package com.github.mvysny.shepherd.api

import kotlinx.serialization.Serializable
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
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
 * Every project's builds and the box's build queue, as files: the web admin's [BuildWorker] and
 * `shepherd-cli`, two JVMs, share them.
 *
 * ```
 * builds/
 *     <id>/<n>.json    a build, a BuildRecord; each project keeps its last KEEP
 *     <id>/<n>.log     its log
 *     queue/<id>       a build asked for; the oldest is built next
 *     current          the id being built now
 *     shutdown         present: no further build starts
 * ```
 */
public class BuildFolder(public val folder: Path, private val projects: ProjectFolder) : BuilderClient {
    private val queue = folder / "queue"
    private val current = folder / "current"
    private val shutdown = folder / "shutdown"

    init {
        Files.createDirectories(queue)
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

    /** Deletes [id]'s builds and any build of it asked for. */
    @OptIn(ExperimentalPathApi::class)
    public fun deleteAll(id: ProjectId) {
        (queue / id.id).deleteIfExists()
        dir(id).deleteRecursively()
    }

    /**
     * Queues a build of [id]; a build already queued stays one.
     * @throws NoSuchProjectException if the project doesn't exist.
     */
    override fun build(id: ProjectId) {
        projects.requireProjectExists(id)
        try {
            (queue / id.id).createFile()
        } catch (_: FileAlreadyExistsException) {
            // queued already
        }
    }

    /** Takes the oldest queued build off the queue; null when none is queued. */
    public fun takeNext(): ProjectId? = queue.listDirectoryEntries()
        .sortedBy { it.getLastModifiedTime() }
        .firstOrNull { it.deleteIfExists() }
        ?.let { ProjectId(it.name) }

    override fun getBuildLog(id: ProjectId, buildNumber: Int): String {
        projects.requireProjectExists(id)
        return logFile(id, buildNumber).readText()
    }

    override fun getLastBuilds(id: ProjectId): List<Build> {
        projects.requireProjectExists(id)
        return records(id).map { it.toBuild() }
    }

    override fun getCurrentlyBeingBuilt(): Set<ProjectId> = try {
        setOf(ProjectId(current.readText().trim()))
    } catch (_: NoSuchFileException) {
        setOf()
    }

    public fun setCurrent(id: ProjectId?) {
        if (id == null) current.deleteIfExists() else current.writeText(id.id)
    }

    override fun getQueue(): Set<ProjectId> = queue.listDirectoryEntries().map { ProjectId(it.name) }.toSet()

    override fun isShuttingDown(): Boolean = shutdown.exists()

    override fun initiateShutdown() {
        try {
            shutdown.createFile()
        } catch (_: FileAlreadyExistsException) {
            // shutting down already
        }
    }

    /** Lets builds start again: the web admin's start calls it, so a shutdown lasts until a restart. */
    public fun cancelShutdown() {
        shutdown.deleteIfExists()
    }

    public companion object {
        /** How many builds each project keeps. */
        public const val KEEP: Int = 3
    }
}
