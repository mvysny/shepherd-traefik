package com.github.mvysny.shepherd.api.containers

import com.github.mvysny.shepherd.api.ClientFeatures
import com.github.mvysny.shepherd.api.Project
import com.github.mvysny.shepherd.api.ProjectId
import com.github.mvysny.shepherd.api.ResourcesUsage
import com.github.mvysny.shepherd.api.ServiceType
import java.io.InputStream
import java.util.EnumSet

/**
 * A [RuntimeContainerSystem] that runs nothing: it remembers which projects exist and which run, so
 * a test drives [com.github.mvysny.shepherd.api.DockerShepherdClient] without Docker.
 * Supports what [TraefikDockerRuntimeContainerSystem] supports.
 */
class InMemoryRuntimeContainerSystem : RuntimeContainerSystem {
    /** The projects [createProject] created and [deleteProject] hasn't deleted yet. */
    val projects: MutableSet<ProjectId> = mutableSetOf()
    /** The projects [restartProject] started, with the config each was started with. */
    val running: MutableMap<ProjectId, Project> = mutableMapOf()

    override fun createProject(project: Project) {
        check(projects.add(project.id)) { "${project.id} already exists" }
    }

    override fun deleteProject(id: ProjectId) {
        projects.remove(id)
        running.remove(id)
    }

    /** The projects with a build cache, which a test adds by hand and [deleteBuildCache] removes. */
    val buildCaches: MutableSet<ProjectId> = mutableSetOf()

    override fun deleteBuildCache(id: ProjectId) {
        buildCaches.remove(id)
    }

    override fun updateProjectConfig(newProject: Project, oldProject: Project): Boolean =
        newProject.runtime != oldProject.runtime || newProject.publication != oldProject.publication

    override fun isProjectRunning(id: ProjectId): Boolean = id in running

    override fun restartProject(project: Project) {
        check(project.id in projects) { "${project.id} doesn't exist" }
        running[project.id] = project
    }

    /** Each project's last slug [importSlug] took, read whole. */
    val slugs: MutableMap<ProjectId, ByteArray> = mutableMapOf()

    /** Runs as [importSlug] begins: a test's way into a build's last step. */
    var beforeImport: (ProjectId) -> Unit = {}

    override fun importSlug(id: ProjectId, slug: InputStream) {
        beforeImport(id)
        check(id in projects) { "$id doesn't exist" }
        slugs[id] = slug.readBytes()
    }

    /** What [getBuildImage] answers: a real image for a test that builds. */
    var herokuishImage: String = "docker.io/gliderlabs/herokuish:test"

    override fun getBuildImage(): String = herokuishImage

    override fun getRunLogs(id: ProjectId): String = "Started ${id.id}"

    override fun getRunMetrics(id: ProjectId): ResourcesUsage = ResourcesUsage(128, 0.5f)

    override fun getMainDomainDeployURL(id: ProjectId): String = "https://${id.id}.v-herd.app"

    override val features: ClientFeatures = ClientFeatures(
        supportsPrivateRepos = false,
        supportsCustomDomains = true,
        supportsHttpsOnCustomDomains = false,
        supportedServices = EnumSet.noneOf(ServiceType::class.java)
    )

    override val name: String get() = "InMemory"
}
