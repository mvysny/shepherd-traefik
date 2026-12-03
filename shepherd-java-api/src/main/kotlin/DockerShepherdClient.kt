package com.github.mvysny.shepherd.api

import com.github.mvysny.shepherd.api.containers.RuntimeContainerSystem
import org.slf4j.LoggerFactory

/**
 * The [ShepherdClient] of the box: [containerSystem] runs the apps, and the builds are files in
 * [StateFolder.builds], which the web admin's [BuildWorker] builds.
 */
public class DockerShepherdClient(
    private val fs: LocalFS,
    private val containerSystem: RuntimeContainerSystem
) : ShepherdClient {
    private val descriptors get() = fs.stateFolder.projects
    private val deployKeys get() = fs.stateFolder.deployKeys
    private val builds get() = fs.stateFolder.builds

    private fun checkProjectExists(id: ProjectId) {
        descriptors.requireProjectExists(id)
    }

    override fun getAllProjectIDs(): List<ProjectId> = descriptors.getAllProjects()

    override fun getAllProjects(ownerEmail: String?): List<ProjectView> {
        var projects = getAllProjectIDs()
            .map { getProjectInfo(it) }
        if (ownerEmail != null) {
            projects = projects.filter { it.canEdit(ownerEmail) }
        }
        return projects.map { project -> ProjectView(project, builds.records(project.id).lastOrNull()?.toBuild()) }
    }

    override fun getProjectInfo(id: ProjectId): Project = descriptors.getProjectInfo(id)
    override fun existsProject(id: ProjectId): Boolean = descriptors.existsProject(id)

    override fun getConfig(): Config = fs.loadConfig()
    override fun restartContainers(id: ProjectId) {
        containerSystem.restartProject(descriptors.getProjectInfo(id))
    }

    override fun getMainDomainDeployURL(id: ProjectId): String = containerSystem.getMainDomainDeployURL(id)

    override val builder: BuilderClient get() = builds

    override fun createProject(project: Project, deployKey: DeployKey?) {
        // check prerequisites
        require(!project.id.isReserved) { "${project.id} is reserved" }
        descriptors.requireProjectDoesntExist(project.id)
        require(deployKey == null || project.gitRepo.private) { "${project.id.id} is public: a deploy key is for a private repo" }
        validate(project)

        // 1. Create project JSON file, and a private one's deploy key
        descriptors.writeProjectJson(project)
        if (project.gitRepo.private) {
            deployKeys.write(project.id, deployKey ?: generateDeployKey())
        }

        // 2. Create the project's runtime setup in Docker
        containerSystem.createProject(project)

        // 3. Build it
        builds.build(project.id)
    }

    override fun getDeployKey(id: ProjectId): String? {
        val project = descriptors.getProjectInfo(id)
        return if (project.gitRepo.private) deployKeys.publicKey(id) else null
    }

    override fun rotateDeployKey(id: ProjectId): String {
        val project = descriptors.getProjectInfo(id)
        require(project.gitRepo.private) { "${id.id} is public: it has no deploy key" }
        deployKeys.write(id, generateDeployKey())
        return deployKeys.publicKey(id)
    }

    override fun deleteProject(id: ProjectId) {
        // First, so a build under way finds its project gone and records nothing.
        descriptors.deleteIfExists(id)
        if (id in builds.getCurrentlyBeingBuilt()) {
            exec("docker", "rm", "-f", BuildWorker.CONTAINER)
        }
        builds.deleteAll(id)
        containerSystem.deleteBuildCache(id)
        containerSystem.deleteProject(id)
        deployKeys.deleteIfExists(id)
    }

    override fun getRunLogs(id: ProjectId): String {
        checkProjectExists(id)
        if (containerSystem.isProjectRunning(id)) {
            return containerSystem.getRunLogs(id)
        } else {
            return ""
        }
    }

    override fun getRunMetrics(id: ProjectId): ResourcesUsage {
        checkProjectExists(id)
        if (containerSystem.isProjectRunning(id)) {
            return containerSystem.getRunMetrics(id)
        } else {
            return ResourcesUsage.zero
        }
    }

    override fun updateProject(project: Project) {
        val oldProject = descriptors.getProjectInfo(project.id)
        require(oldProject.gitRepo.url == project.gitRepo.url) { "gitRepo is not allowed to be changed: new ${project.gitRepo.url} old ${project.gitRepo.url}" }

        validate(project)

        // 1. Overwrite the project JSON file
        descriptors.writeProjectJson(project)

        // 2. Update the project's runtime setup
        val needsRestart = containerSystem.updateProjectConfig(project, oldProject)

        // 3. Detect what kind of update is needed.
        val isMainContainerRunning = containerSystem.isProjectRunning(project.id)
        if (!isMainContainerRunning) {
            log.info("${project.id.id}: isn't running yet, there is probably no build which completed successfully yet")
            builds.build(project.id)
        } else if (needsProjectRebuild(project, oldProject)) {
            log.info("${project.id.id}: needs full rebuild")
            builds.build(project.id)
        } else if (needsRestart) {
            log.info("${project.id.id}: restarting the container with the new runtime settings")
            containerSystem.restartProject(project)
        } else {
            // probably just a project description or project owner changed, do nothing
            log.info("${project.id.id}: no runtime-level/build-level changes detected, not reloading the project")
        }
    }

    override fun close() {
    }

    // The builder clones with the project's deploy key, so a private repo is its feature, whatever runs the containers.
    override val features: ClientFeatures
        get() = containerSystem.features.copy(supportsPrivateRepos = true)

    override val description: String
        get() = containerSystem.name + " + Docker builds"

    internal companion object {
        @JvmStatic
        private val log = LoggerFactory.getLogger(DockerShepherdClient::class.java)

        /** Whether a change of the project's descriptor needs a build, not only a restart. */
        fun needsProjectRebuild(newProject: Project, oldProject: Project): Boolean =
            newProject.build.buildEnv != oldProject.build.buildEnv ||
                    newProject.gitRepo != oldProject.gitRepo ||
                    // if the project fails to build, new owner needs to know.
                    newProject.owner != oldProject.owner
    }
}

/**
 * We must take care not to bring the Shepherd VM down by OOMs or excessive swapping.
 *
 * If a project creation/update would create a situation where [ProjectMemoryStats.totalQuota]
 * would overlap memory available to shepherd, then such a change will be rejected with an informative exception.
 */
public fun ShepherdClient.validate(updatedOrCreatedProject: Project) {
    val config = getConfig()
    require(!updatedOrCreatedProject.id.isReserved) { "${updatedOrCreatedProject.id} is reserved" }
    require(!updatedOrCreatedProject.publication.additionalDomains.contains(config.hostDNS)) {
        "Additional domains must not contain the main domain ${config.hostDNS}"
    }
    require(updatedOrCreatedProject.publication.additionalDomains.all { !it.endsWith(".${config.hostDNS}") }) {
        "Additional domains must not contain *.${config.hostDNS}"
    }
    // other values like ProjectID, resource values being 0 or greater, git URL being a valid git URL are
    // validated in their respective data classes.

    // 1. check the max runtime memory+cpu usage; every build gets Config.buildResources
    require(updatedOrCreatedProject.runtime.resources.memoryMb <= config.maxProjectRuntimeResources.memoryMb) {
        "A project can ask for max ${config.maxProjectRuntimeResources.memoryMb} Mb of runtime memory but it asked for ${updatedOrCreatedProject.runtime.resources.memoryMb} Mb"
    }
    require(updatedOrCreatedProject.runtime.resources.cpu <= config.maxProjectRuntimeResources.cpu) {
        "A project can ask for max ${config.maxProjectRuntimeResources.cpu} runtime CPUs but it asked for ${updatedOrCreatedProject.runtime.resources.cpu} CPUs"
    }

    // 2. Check memory quota
    val projectMap: MutableMap<ProjectId, Project> = getAllProjectIDs().associateWith { getProjectInfo(it) } .toMutableMap()
    projectMap[updatedOrCreatedProject.id] = updatedOrCreatedProject
    val stats = ProjectMemoryStats.calculateQuota(config, projectMap.values.toList())
    require(stats.totalQuota.usageMb <= stats.totalQuota.limitMb) {
        "Can not add project ${updatedOrCreatedProject.id.id}: there is no available memory to run it+build it"
    }

    // 3. Check features
    val features = this.features
    require(features.supportsPrivateRepos || !updatedOrCreatedProject.gitRepo.private) {
        "Current backend doesn't support private repositories"
    }
    require(features.supportsCustomDomains || updatedOrCreatedProject.publication.additionalDomains.isEmpty()) {
        "Current backend doesn't support custom domains"
    }
    require(features.supportsHttpsOnCustomDomains || !updatedOrCreatedProject.publication.https || updatedOrCreatedProject.publication.additionalDomains.isEmpty()) {
        "Current backend doesn't support HTTPS on custom domains"
    }
    require(features.supportedServices.containsAll(updatedOrCreatedProject.additionalServices.map { it.type })) {
        "Current backend only supports these service types: ${features.supportedServices}; these services were attempted to be activated: ${updatedOrCreatedProject.additionalServices.map { it.type }}"
    }
}
