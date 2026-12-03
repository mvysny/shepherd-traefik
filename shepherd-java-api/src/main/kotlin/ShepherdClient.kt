package com.github.mvysny.shepherd.api

import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.time.Duration
import java.time.Instant
import java.util.EnumSet

/**
 * Accesses the Shepherd backend. Allows you to create/modify/delete/list apps, get the build/runtime logs, statistics.
 */
public interface ShepherdClient : Closeable {
    /**
     * Lists all registered projects.
     */
    public fun getAllProjectIDs(): List<ProjectId>

    /**
     * Gets all projects, including metadata.
     * @param ownerEmail if not null, return only projects owned/administrated by given owner (e-mail address, refers to [ProjectOwner.email].
     */
    public fun getAllProjects(ownerEmail: String? = null): List<ProjectView>

    /**
     * Retrieves info about given project. Fails with an exception if there is no such project.
     * @throws NoSuchProjectException if the project doesn't exist.
     */
    public fun getProjectInfo(id: ProjectId): Project

    public fun existsProject(id: ProjectId): Boolean

    /**
     * Creates new [project]:
     *
     * * writes its descriptor, `/var/opt/shepherd/admin/projects/<id>.json` ([StateFolder]);
     * * a private one's ([GitRepo.private]): stores its deploy key, [deployKey] or a new one, in
     *   [StateFolder.deployKeys], and hands Jenkins a copy to clone with;
     * * creates the project's runtime setup, e.g. its Docker network
     * * registers the project to Jenkins and starts first Jenkins build. The build is configured to call the `shepherd-build` script.
     *
     * Fails if the project json config file already exists. Blocks until the project is created.
     * @param deployKey the pair [generateDeployKey] made when the web form's *private* box was
     * ticked, already on the forge; null makes a new one, which [getDeployKey] then shows.
     * @throws IllegalArgumentException if the updated project memory or CPU requirements would overflow the
     * available memory or configured max values (see [getConfig] and [Config.maxProjectRuntimeResources]),
     * or [deployKey] is given for a public project.
     */
    public fun createProject(project: Project, deployKey: DeployKey? = null)

    /**
     * Makes a new deploy key pair and stores it nowhere: [createProject] stores the one it's handed.
     */
    public fun generateDeployKey(): DeployKey = DeployKey.generate("shepherd@${getConfig().hostDNS}")

    /**
     * The public half of [id]'s deploy key, the line the repo's owner adds on the forge, at
     * [GitRepo.deployKeysPage]; null for a public project.
     * @throws NoSuchProjectException if the project doesn't exist.
     * @throws IllegalStateException if the private project has lost its key: [rotateDeployKey] makes one.
     */
    public fun getDeployKey(id: ProjectId): String?

    /**
     * Replaces private project [id]'s deploy key with a new one, Jenkins' copy included, and returns
     * its public half. The repo clones again once its owner swaps the new key in on the forge.
     * @throws NoSuchProjectException if the project doesn't exist.
     * @throws IllegalArgumentException if the project is public.
     */
    public fun rotateDeployKey(id: ProjectId): String

    /**
     * Updates the project:
     * * rewrites its descriptor;
     * * updates the project's runtime setup.
     * * updates the project registration in Jenkins.
     * Fails if the project json config file doesn't exist yet.
     *
     * Restarts the project automatically:
     * * either starts a new build in Jenkins if there were any changes in [BuildSpec.buildEnv].
     * * otherwise only restarts the project's container (if its runtime settings changed).
     *
     * Note that some properties can not be changed (an exception is thrown by this function if such a change is detected):
     * * [Project.id]
     * * [Project.gitRepo]
     *
     * Blocks until the update is fully completed.
     * @param project the new project information.
     * @throws IllegalArgumentException if the updated project memory or CPU requirements would overflow the
     * available memory or configured max values (see [getConfig] and [Config.maxProjectRuntimeResources]).
     * @throws NoSuchProjectException if the project doesn't exist.
     */
    public fun updateProject(project: Project)

    /**
     * Deletes given project: stops and removes all builds, stops and removes its containers and network,
     * and removes its descriptor, and a private one's deploy key with Jenkins' copy.
     * Kills all running project containers.
     *
     * This function will still try to unregister the project from Jenkins and Docker
     * even if the project json config is already nonexistent.
     *
     * Blocks until the project is fully deleted.
     *
     * Does nothing if the project doesn't exist.
     * @throws Exception if the deletion fails.
     */
    public fun deleteProject(id: ProjectId)

    /**
     * Retrieves the run logs of the project's main container (the app itself); a service container's
     * (e.g. PostgreSQL) logs are not included.
     * @return main container runtime logs. May return an empty string if the container is not running or has not been created yet (e.g. first build is ongoing).
     * @throws NoSuchProjectException if the project doesn't exist.
     */
    public fun getRunLogs(id: ProjectId): String

    /**
     * Returns the current CPU/memory usage of the project's main container.
     * @return main container runtime metrics. May return [ResourcesUsage.zero] if the container is not running or has not been created yet (e.g. first build is ongoing).
     * @throws NoSuchProjectException if the project doesn't exist.
     */
    public fun getRunMetrics(id: ProjectId): ResourcesUsage

    /**
     * A project builder, builds projects in the background.
     */
    public val builder: BuilderClient

    /**
     * INTERNAL, DON'T EXPOSE, may contain sensitive settings, private keys etc. Not
     * supposed to be shown/leaked to users.
     */
    public fun getConfig(): Config

    /**
     * Returns Shepherd runtime statistics.
     */
    public fun getStats(): Stats {
        val config = getConfig()
        val projects = getAllProjectIDs().map { getProjectInfo(it) }
        return Stats.calculate(config, projects, builder)
    }

    /**
     * Restarts the project containers, killing the project main container (if it's running)
     * and starting it anew. Kills old services (databases) that are no longer in use.
     *
     * Fails if the project doesn't exist.
     */
    public fun restartContainers(id: ProjectId)

    /**
     * Deploys a finished build: [slug], a tar of the built `app/` folder, becomes the image
     * `shepherd/<id>` on `shepherd-runtime`, then the project restarts on it. Blocks until the new
     * container is started.
     * @throws NoSuchProjectException if the project doesn't exist.
     * @throws ExecException if the slug isn't a tar holding `app/`, or Docker fails.
     */
    public fun deploy(id: ProjectId, slug: InputStream)

    /**
     * Readies the box for a build of [id], which Jenkins' build step asks for before it builds: caps
     * the builder's container, Jenkins and its one build together, at [Config.buildResources], since
     * the build's podman can't cap the build alone (`D_quota`).
     * @throws NoSuchProjectException if the project doesn't exist.
     * @throws ExecException if Docker fails, or the runtime image names no herokuish image.
     */
    public fun startBuild(id: ProjectId): BuildSettings

    /**
     * Returns the URL on the main domain where the project is deployed, e.g. `https://pid.v-herd.app`.
     */
    public fun getMainDomainDeployURL(id: ProjectId): String

    /**
     * Returns the supported client features.
     */
    public val features: ClientFeatures

    /**
     * The description of the backend, e.g. "Traefik + Jenkins".
     */
    public val description: String
}

/**
 * What a build runs with, as [ShepherdClient.startBuild] gives it to the build step.
 * @property resources the cap on Jenkins and its build together: [Config.buildResources], its CPUs
 * held to the host's, as Docker refuses more.
 * @property timeoutMinutes [Config.buildTimeoutMinutes].
 * @property image the herokuish image the build runs on, the one whose `/start` the runtime image
 * carries, e.g. `docker.io/gliderlabs/herokuish:latest-24@sha256:…`.
 */
public data class BuildSettings(
    val resources: Resources,
    val timeoutMinutes: Int,
    val image: String,
)

/**
 * A project builder, builds projects in the background (via the `shepherd-build` script).
 */
public interface BuilderClient {
    /**
     * Starts a build manually.
     */
    public fun build(id: ProjectId)

    /**
     * Retrieves the full build log (stdout).
     * @param buildNumber pass in [Build.number].
     * @throws NoSuchProjectException if the project doesn't exist.
     */
    public fun getBuildLog(id: ProjectId, buildNumber: Int): String

    /**
     * Retrieve the last 30 builds for given project [id].
     * @return the list of builds, sorted by [Build.number] ascending.
     * @throws NoSuchProjectException if the project doesn't exist.
     */
    public fun getLastBuilds(id: ProjectId): List<Build>

    /**
     * Gets projects currently being built. Doesn't include projects from [getQueue].
     */
    public fun getCurrentlyBeingBuilt(): Set<ProjectId>

    /**
     * Returns the current build queue. This does not include projects that are currently being built
     * (doesn't include [getCurrentlyBeingBuilt]).
     */
    public fun getQueue(): Set<ProjectId>

    /**
     * Check whether [initiateShutdown] was called.
     */
    public fun isShuttingDown(): Boolean

    /**
     * Start the shutdown procedure. The builder won't accept further builds,
     * but will finish currently ongoing builds. No queued builds will be built.
     */
    public fun initiateShutdown()

    public fun isFullyShutDown(): Boolean = isShuttingDown() && getCurrentlyBeingBuilt().isEmpty()
}

/**
 * @property lastBuild project last build. May be null if there is no build for the project yet.
 */
public data class ProjectView(
    val project: Project,
    val lastBuild: Build?
) {
    val lastBuildOngoing: Boolean get() = lastBuild != null && !lastBuild.isCompleted
    /**
     * Returns URLs on which this project runs (can be browsed to). E.g. for `vaadin-boot-example-gradle`
     * on the `v-herd.app` host, this returns `https://vaadin-boot-example-gradle.v-herd.app`.
     */
    public fun getPublishedURLs(client: ShepherdClient): List<String> = project.getPublishedURLs(client)
}

/**
 * A build status, coming from Jenkins.
 */
public enum class BuildResult {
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
 * Resources the app uses.
 * @property memoryMb current memory usage, in megabytes.
 * @property cpu CPU usage, relative to one core. 1 means 1 CPU core is fully used; 0.5 means that
 * half of one CPU core is used; 2 means that two CPU cores are fully utilized.
 */
public data class ResourcesUsage(
    val memoryMb: Int,
    val cpu: Float
) {
    init {
        require(memoryMb >= 0) { "memoryMb: must be 0 or higher but got $memoryMb" }
        require(cpu >= 0) { "cpu: must be 0 or higher but was $cpu" }
    }
    public companion object {
        @JvmStatic
        public val zero: ResourcesUsage = ResourcesUsage(0, 0f)
    }

    public override fun toString(): String = "Memory: $memoryMb MB; CPU: $cpu cores"
}

/**
 * Contains information about a particular build of an app.
 * @property number the build number, starts with 1, second build has the number of 2 etc.
 * @property duration how long the build took. 0 if the build is not yet complete.
 * @property estimatedDuration estimated duration based on previous builds
 * @property buildStarted when the build started
 * @property outcome the outcome or [BuildResult.BUILDING] if not yet completed.
 */
public data class Build(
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
 * Runtime statistics, both of Shepherd and of the host machine.
 * @property buildResources [Config.buildResources]
 * @property buildTimeoutMinutes [Config.buildTimeoutMinutes]
 * @property projectCount number of projects registered to Shepherd
 * @property projectMemoryStats the project quota
 * @property hostMemoryStats the memory stats of the host machine
 * @property diskUsage the hard disk usage stats
 * @property building projects currently being built.
 * @property buildQueue the current build queue. This does not include projects that are currently being built.
 */
public data class Stats(
    val buildResources: Resources,
    val buildTimeoutMinutes: Int,
    val projectCount: Int,
    val projectMemoryStats: ProjectMemoryStats,
    val hostMemoryStats: HostMemoryUsageStats,
    val diskUsage: MemoryUsageStats,
    val building: Set<ProjectId>,
    val buildQueue: Set<ProjectId>
) {
    public companion object {
        public fun calculate(config: Config, projects: List<Project>, builder: BuilderClient): Stats {
            val projectQuota: ProjectMemoryStats = ProjectMemoryStats.calculateQuota(config, projects)
            val diskFreeSpaceMb = (File("/").freeSpace / 1000 / 1000).toInt()
            val diskTotalSpaceMb = (File("/").totalSpace / 1000 / 1000).toInt()
            val diskUsage = MemoryUsageStats(diskTotalSpaceMb - diskFreeSpaceMb, diskTotalSpaceMb)
            val building = builder.getCurrentlyBeingBuilt()
            val buildQueue = builder.getQueue()
            return Stats(
                config.buildResources,
                config.buildTimeoutMinutes,
                projects.size,
                projectQuota,
                HostMemoryUsageStats.getHostStats(),
                diskUsage,
                building,
                buildQueue
            )
        }
    }
}

/**
 * The project quotas. Every project specifies how much memory it needs at runtime, and every build
 * gets [Config.buildResources]; Shepherd must make sure that this doesn't exceed the memory available
 * on the host machine.
 * @property projectRuntimeQuota project runtime memory: sum of project runtime [Resources.memoryMb] vs how much memory is available for the project runtime.
 * @property totalQuota memory available both for project runtime and for project builds: the sum of
 * every project's runtime memory, plus [Config.buildResources] once, since Jenkins runs one build at
 * a time (`numExecutors` in `installer/jenkins/casc.yaml`), and none while there is no project.
 * [MemoryUsageStats.limitMb] equals to [Config.memoryQuotaMb]
 */
public data class ProjectMemoryStats(
    val projectRuntimeQuota: MemoryUsageStats,
    val totalQuota: MemoryUsageStats
) {
    public companion object {
        public fun calculateQuota(config: Config, projects: List<Project>): ProjectMemoryStats {
            val projectRuntimeMemoryMb = projects.sumOf { it.runtime.resources.memoryMb }
            val projectBuildMemoryUsageMb = if (projects.isEmpty()) 0 else config.buildResources.memoryMb
            val totalUsageMb = projectRuntimeMemoryMb + projectBuildMemoryUsageMb
            val totalQuota = config.memoryQuotaMb
            val totalRuntimeQuota = totalQuota - projectBuildMemoryUsageMb
            return ProjectMemoryStats(MemoryUsageStats(projectRuntimeMemoryMb, totalRuntimeQuota), MemoryUsageStats(totalUsageMb, totalQuota))
        }
    }
}

/**
 * Host machine memory stats.
 * @property memory the physical memory stats
 * @property swap the swap file stats
 */
public data class HostMemoryUsageStats(
    val memory: MemoryUsageStats,
    val swap: MemoryUsageStats
) {
    public companion object {
        internal fun getHostStats(): HostMemoryUsageStats {
            //               total        used        free      shared  buff/cache   available
            //Mem:     32287645696  9973731328  7534346240   204955648 15446163456 22313914368
            //Swap:     2147479552   107233280  2040246272
            val result = exec("free", "-b").lines()
            val memline = result[1].splitByWhitespaces()
            val memory = MemoryUsageStats((memline[2].toLong() / 1000 / 1000).toInt(), (memline[1].toLong() / 1000 / 1000).toInt())
            val swapline = result[2].splitByWhitespaces()
            val swap = MemoryUsageStats((swapline[2].toLong() / 1000 / 1000).toInt(), (swapline[1].toLong() / 1000 / 1000).toInt())
            return HostMemoryUsageStats(memory, swap)
        }
    }
}

/**
 * Represents a memory usage.
 * @property usageMb the current memory usage.
 * @property limitMb max memory. May be 0, e.g. if the machine has no swap space.
 */
public data class MemoryUsageStats(
    val usageMb: Int,
    val limitMb: Int
) {
    override fun toString(): String = "$usageMb Mb of $limitMb Mb (${if (limitMb == 0) "0" else usageMb * 100 / limitMb}%)"
}

public class NoSuchProjectException(public val projectId: ProjectId, cause: Throwable? = null) : Exception("No such project: $projectId", cause)

/**
 * Features supported by a Shepherd backend.
 * @property supportsPrivateRepos if false, [GitRepo.private] is not supported and must be false.
 * @property supportsCustomDomains If false, [Publication.additionalDomains] is unsupported and must be empty.
 * @property supportsHttpsOnCustomDomains If false, [Publication.https] is unsupported and must be false.
 * @property supportedServices set of supported service types, may be empty.
 */
public data class ClientFeatures(
    val supportsPrivateRepos: Boolean,
    val supportsCustomDomains: Boolean,
    val supportsHttpsOnCustomDomains: Boolean,
    val supportedServices: EnumSet<ServiceType>,
)
