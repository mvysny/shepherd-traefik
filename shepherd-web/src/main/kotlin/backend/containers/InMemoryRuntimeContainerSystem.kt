package com.github.mvysny.shepherd.web.backend.containers

import com.github.mvysny.shepherd.web.backend.Project
import com.github.mvysny.shepherd.web.backend.ProjectId
import com.github.mvysny.shepherd.web.backend.ResourcesUsage
import java.io.InputStream

/**
 * A [RuntimeContainerSystem] that runs nothing: it remembers which projects exist and which run, so
 * the web admin's dev mode and the tests drive [com.github.mvysny.shepherd.web.backend.Projects]
 * without Docker.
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
        dataVolumes.remove(id)
    }

    /** The projects with a data volume: [restartProject] adds and removes them, [deleteProject] removes them. */
    val dataVolumes: MutableSet<ProjectId> = mutableSetOf()

    /** The projects with a build cache, which a test adds by hand and [deleteBuildCache] removes. */
    val buildCaches: MutableSet<ProjectId> = mutableSetOf()

    override fun deleteBuildCache(id: ProjectId) {
        buildCaches.remove(id)
    }

    /** Remembers the cache, as if made and capped. */
    override fun prepareBuildCache(id: ProjectId) {
        buildCaches.add(id)
    }

    /** Nothing here has a disk to cap. */
    override fun capRunningApps(projects: List<Project>) {}

    override fun updateProjectConfig(newProject: Project, oldProject: Project): Boolean =
        newProject.runtime != oldProject.runtime || newProject.publication != oldProject.publication

    override fun isProjectRunning(id: ProjectId): Boolean = id in running

    override fun restartProject(project: Project) {
        check(project.id in projects) { "${project.id} doesn't exist" }
        running[project.id] = project
        if (project.runtime.dataVolume) dataVolumes.add(project.id) else dataVolumes.remove(project.id)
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

    /** A Vaadin Boot app's start, the same for every project. */
    override fun getRunLogs(id: ProjectId): String = """
        2026-12-03 11:49:40.109 [main] INFO com.github.mvysny.vaadinboot.VaadinBoot - Starting App
        2026-12-03 11:49:40.195 [main] INFO com.github.mvysny.vaadinboot.Env - Vaadin production mode is on: jar:file:/app/lib/app.jar!/META-INF/VAADIN/config/flow-build-info.json contains '"productionMode": true'
        2026-12-03 11:49:40.622 [main] INFO com.github.mvysny.vaadinboot.Env - WebRoot is served from jar:file:/app/lib/app.jar!/webapp

        =================================================
        Started in PT6.718S. Running on Java Eclipse Adoptium 21.0.6, OS amd64 Linux 6.8.0-71-generic
        Please open http://localhost:8080/ in your browser.
        =================================================

        2026-12-03 11:50:15.328 [qtp473581465-15] INFO com.vaadin.flow.server.DefaultDeploymentConfiguration - Vaadin is running in production mode.
    """.trimIndent() + "\n"

    override fun getRunMetrics(id: ProjectId): ResourcesUsage = ResourcesUsage(128, 0.5f)
}
