package com.github.mvysny.shepherd.web.backend

import kotlinx.serialization.Serializable
import java.io.File

/**
 * Resources the app uses.
 * @property memoryMb current memory usage, in MiB as Docker counts it.
 * @property cpu CPU usage, relative to one core. 1 means 1 CPU core is fully used; 0.5 means that
 * half of one CPU core is used; 2 means that two CPU cores are fully utilized.
 */
@Serializable
data class ResourcesUsage(
    val memoryMb: Int,
    val cpu: Float
) {
    init {
        require(memoryMb >= 0) { "memoryMb: must be 0 or higher but got $memoryMb" }
        require(cpu >= 0) { "cpu: must be 0 or higher but was $cpu" }
    }
    companion object {
        @JvmStatic
        val zero: ResourcesUsage = ResourcesUsage(0, 0f)
    }

    override fun toString(): String = "${formatMb(memoryMb)} of memory and ${formatCores(cpu)}"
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
 * @property shuttingDown [BuildWorker.isShuttingDown]
 */
@Serializable
data class Stats(
    val buildResources: Resources,
    val buildTimeoutMinutes: Int,
    val projectCount: Int,
    val projectMemoryStats: ProjectMemoryStats,
    val hostMemoryStats: HostMemoryUsageStats,
    val diskUsage: MemoryUsageStats,
    val building: Set<ProjectId>,
    val buildQueue: Set<ProjectId>,
    val shuttingDown: Boolean,
) {
    companion object {
        fun calculate(config: Config, projects: List<Project>, builder: BuildWorker): Stats {
            val projectQuota: ProjectMemoryStats = ProjectMemoryStats.calculateQuota(config, projects)
            val diskFreeSpaceMb = (File("/").freeSpace / MIB).toInt()
            val diskTotalSpaceMb = (File("/").totalSpace / MIB).toInt()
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
                buildQueue,
                builder.isShuttingDown(),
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
 * every project's runtime memory, plus [Config.buildResources] once, since [BuildWorker] runs one build at
 * a time, and none while there is no project.
 * [MemoryUsageStats.limitMb] equals to [Config.memoryQuotaMb]
 */
@Serializable
data class ProjectMemoryStats(
    val projectRuntimeQuota: MemoryUsageStats,
    val totalQuota: MemoryUsageStats
) {
    companion object {
        fun calculateQuota(config: Config, projects: List<Project>): ProjectMemoryStats {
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
@Serializable
data class HostMemoryUsageStats(
    val memory: MemoryUsageStats,
    val swap: MemoryUsageStats
) {
    companion object {
        internal fun getHostStats(): HostMemoryUsageStats {
            //               total        used        free      shared  buff/cache   available
            //Mem:     32287645696  9973731328  7534346240   204955648 15446163456 22313914368
            //Swap:     2147479552   107233280  2040246272
            val result = exec("free", "-b").lines()
            val memline = result[1].splitByWhitespaces()
            val memory = MemoryUsageStats((memline[2].toLong() / MIB).toInt(), (memline[1].toLong() / MIB).toInt())
            val swapline = result[2].splitByWhitespaces()
            val swap = MemoryUsageStats((swapline[2].toLong() / MIB).toInt(), (swapline[1].toLong() / MIB).toInt())
            return HostMemoryUsageStats(memory, swap)
        }
    }
}

/**
 * Memory or disk in use against a limit, in MiB: the quota and `docker run -m` count binary, so the
 * host's memory and disk do too.
 * @property usageMb the current memory usage.
 * @property limitMb max memory. May be 0, e.g. if the machine has no swap space.
 */
@Serializable
data class MemoryUsageStats(
    val usageMb: Int,
    val limitMb: Int
) {
    override fun toString(): String = "${formatMbOf(usageMb, limitMb)} (${if (limitMb == 0) "0" else usageMb * 100 / limitMb}%)"
}

private const val MIB = 1024L * 1024
