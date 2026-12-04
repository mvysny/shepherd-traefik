package com.github.mvysny.shepherd.web.backend

import com.github.mvysny.shepherd.web.backend.containers.RuntimeContainerSystem
import org.slf4j.LoggerFactory

/**
 * The box's projects, each one's descriptor, deploy key, containers and builds kept in step: a
 * project is created, changed and deleted here, never part by part.
 *
 * ```
 * val containers = TraefikDockerRuntimeContainerSystem(fs.loadConfig().hostDNS)
 * val projects = Projects(fs, containers, BuildWorker(fs, containers, mail))
 * projects.create(project)                             // its first build queued
 * projects.update(project.copy(description = "new"))   // neither a restart nor a build
 * projects.delete(project.id)
 * ```
 *
 * A read of one part goes to that part: the descriptors are [StateFolder.projects], the build
 * history [StateFolder.builds], the queue [BuildWorker].
 */
class Projects(
    private val fs: LocalFS,
    private val containers: RuntimeContainerSystem,
    private val builder: BuildWorker,
) {
    private val descriptors get() = fs.stateFolder.projects
    private val deployKeys get() = fs.stateFolder.deployKeys
    private val builds get() = fs.stateFolder.builds

    /**
     * Every project with its last build, sorted by id.
     * @param ownerEmail only the projects this address may edit ([Project.canEdit]); null for all.
     */
    fun list(ownerEmail: String? = null): List<ProjectView> {
        var projects = descriptors.getAllProjects().map { descriptors.getProjectInfo(it) }
        if (ownerEmail != null) {
            projects = projects.filter { it.canEdit(ownerEmail) }
        }
        return projects.map { project -> ProjectView(project, builds.records(project.id).lastOrNull()?.toBuild()) }
    }

    /**
     * Registers [project]: its descriptor, a private one's deploy key, its Docker network, and its
     * first build, queued.
     * @param deployKey the pair [generateDeployKey] made when the web form's *private* box was
     * ticked, already on the forge; null makes a new one, which [getDeployKey] then shows.
     * @throws IllegalArgumentException if the project exists already, [validate] refuses it, or
     * [deployKey] is given for a public project.
     */
    fun create(project: Project, deployKey: DeployKey? = null) {
        require(!project.id.isReserved) { "${project.id} is reserved" }
        descriptors.requireProjectDoesntExist(project.id)
        require(deployKey == null || project.gitRepo.private) { "${project.id.id} is public: a deploy key is for a private repo" }
        validate(project)

        descriptors.writeProjectJson(project)
        if (project.gitRepo.private) {
            deployKeys.write(project.id, deployKey ?: generateDeployKey())
        }
        containers.createProject(project)
        builder.build(project.id)
    }

    /**
     * Replaces [project]'s descriptor and applies it: a change to its build, repo or owner's email
     * queues a build, as does any change while the app has never run; a runtime change restarts
     * its container; anything else, such as the description or the owner's name, does neither.
     * @throws NoSuchProjectException if the project doesn't exist.
     * @throws IllegalArgumentException if [validate] refuses it, or it changes [GitRepo.url].
     */
    fun update(project: Project) {
        val oldProject = descriptors.getProjectInfo(project.id)
        require(oldProject.gitRepo.url == project.gitRepo.url) { "gitRepo is not allowed to be changed: new ${project.gitRepo.url} old ${oldProject.gitRepo.url}" }
        validate(project)

        descriptors.writeProjectJson(project)
        val needsRestart = containers.updateProjectConfig(project, oldProject)
        if (!containers.isProjectRunning(project.id)) {
            log.info("${project.id.id}: isn't running yet, there is probably no build which completed successfully yet")
            builder.build(project.id)
        } else if (needsProjectRebuild(project, oldProject)) {
            log.info("${project.id.id}: needs full rebuild")
            builder.build(project.id)
        } else if (needsRestart) {
            log.info("${project.id.id}: restarting the container with the new runtime settings")
            containers.restartProject(project)
        } else {
            log.info("${project.id.id}: no runtime-level/build-level changes detected, not reloading the project")
        }
    }

    /**
     * Deletes [id] and all it has on the box: its build under way, its build records and cache, its
     * containers, network and image, its descriptor and deploy key. Does nothing for a project that
     * doesn't exist, and still cleans up after one whose descriptor is gone already.
     */
    fun delete(id: ProjectId) {
        // First, so a build under way finds its project gone and records nothing.
        descriptors.deleteIfExists(id)
        builder.cancel(id)
        containers.deleteBuildCache(id)
        containers.deleteProject(id)
        deployKeys.deleteIfExists(id)
        builds.deleteAll(id)
    }

    /**
     * Kills [id]'s app container, if it runs, and starts it anew; also stops a service the
     * descriptor no longer names.
     * @throws NoSuchProjectException if the project doesn't exist.
     */
    fun restart(id: ProjectId) {
        containers.restartProject(descriptors.getProjectInfo(id))
    }

    /**
     * The run log of [id]'s app, not of a service such as PostgreSQL; empty while the app doesn't
     * run, say during its first build.
     * @throws NoSuchProjectException if the project doesn't exist.
     */
    fun getRunLogs(id: ProjectId): String {
        descriptors.requireProjectExists(id)
        return if (containers.isProjectRunning(id)) containers.getRunLogs(id) else ""
    }

    /**
     * The memory and CPU [id]'s app uses now; [ResourcesUsage.zero] while it doesn't run.
     * @throws NoSuchProjectException if the project doesn't exist.
     */
    fun getRunMetrics(id: ProjectId): ResourcesUsage {
        descriptors.requireProjectExists(id)
        return if (containers.isProjectRunning(id)) containers.getRunMetrics(id) else ResourcesUsage.zero
    }

    /** A new deploy key pair, stored nowhere: [create] stores the one it's handed. */
    fun generateDeployKey(): DeployKey = DeployKey.generate("shepherd@${fs.loadConfig().hostDNS}")

    /**
     * The public half of [id]'s deploy key, the line the repo's owner adds on the forge, at
     * [GitRepo.deployKeysPage]; null for a public project.
     * @throws NoSuchProjectException if the project doesn't exist.
     * @throws IllegalStateException if the private project has lost its key: [rotateDeployKey] makes one.
     */
    fun getDeployKey(id: ProjectId): String? {
        val project = descriptors.getProjectInfo(id)
        return if (project.gitRepo.private) deployKeys.publicKey(id) else null
    }

    /**
     * Replaces private project [id]'s deploy key with a new one, and returns its public half. The
     * repo clones again once its owner swaps the new key in on the forge.
     * @throws NoSuchProjectException if the project doesn't exist.
     * @throws IllegalArgumentException if the project is public.
     */
    fun rotateDeployKey(id: ProjectId): String {
        val project = descriptors.getProjectInfo(id)
        require(project.gitRepo.private) { "${id.id} is public: it has no deploy key" }
        deployKeys.write(id, generateDeployKey())
        return deployKeys.publicKey(id)
    }

    fun getStats(): Stats =
        Stats.calculate(fs.loadConfig(), descriptors.getAllProjects().map { descriptors.getProjectInfo(it) }, builder)

    /**
     * Refuses a descriptor the box can't take: a reserved id, the main domain or one under it as an
     * additional domain, a runtime past [Config.maxProjectRuntimeResources], an additional service,
     * or one whose memory would take [ProjectMemoryStats.totalQuota] past [Config.memoryQuotaMb],
     * since an overcommitted box OOMs or swaps every app on it.
     * @param project a new one, or a new version of one: it replaces the old in the quota.
     * @throws IllegalArgumentException naming what's refused.
     */
    fun validate(project: Project) {
        val config = fs.loadConfig()
        require(!project.id.isReserved) { "${project.id} is reserved" }
        require(!project.publication.additionalDomains.contains(config.hostDNS)) {
            "Additional domains must not contain the main domain ${config.hostDNS}"
        }
        require(project.publication.additionalDomains.all { !it.endsWith(".${config.hostDNS}") }) {
            "Additional domains must not contain *.${config.hostDNS}"
        }
        // The data classes validate the rest themselves: the id, non-negative resources, the git URL.

        require(project.runtime.resources.memoryMb <= config.maxProjectRuntimeResources.memoryMb) {
            "A project can ask for max ${config.maxProjectRuntimeResources.memoryMb} Mb of runtime memory but it asked for ${project.runtime.resources.memoryMb} Mb"
        }
        require(project.runtime.resources.cpu <= config.maxProjectRuntimeResources.cpu) {
            "A project can ask for max ${config.maxProjectRuntimeResources.cpu} runtime CPUs but it asked for ${project.runtime.resources.cpu} CPUs"
        }
        require(project.additionalServices.isEmpty()) {
            "Additional services aren't supported yet, and this project asks for ${project.additionalServices.map { it.type }}"
        }

        val projectMap: MutableMap<ProjectId, Project> = descriptors.getAllProjects().associateWith { descriptors.getProjectInfo(it) }.toMutableMap()
        projectMap[project.id] = project
        val stats = ProjectMemoryStats.calculateQuota(config, projectMap.values.toList())
        require(stats.totalQuota.usageMb <= stats.totalQuota.limitMb) {
            "Can not add project ${project.id.id}: there is no available memory to run it+build it"
        }
    }

    internal companion object {
        @JvmStatic
        private val log = LoggerFactory.getLogger(Projects::class.java)

        /** Whether a change of the project's descriptor needs a build, not only a restart. */
        fun needsProjectRebuild(newProject: Project, oldProject: Project): Boolean =
            newProject.build.buildEnv != oldProject.build.buildEnv ||
                    newProject.gitRepo != oldProject.gitRepo ||
                    // so a failing build mails the new owner
                    newProject.owner.email != oldProject.owner.email
    }
}

/**
 * A project and its last build, as [Projects.list] lists them.
 * @property lastBuild null before its first build.
 */
data class ProjectView(
    val project: Project,
    val lastBuild: Build?
) {
    val lastBuildOngoing: Boolean get() = lastBuild != null && !lastBuild.isCompleted
}

class NoSuchProjectException(val projectId: ProjectId, cause: Throwable? = null) : Exception("No such project: $projectId", cause)
