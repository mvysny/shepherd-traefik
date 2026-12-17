package com.github.mvysny.shepherd.web.backend.containers

import com.github.mvysny.shepherd.web.backend.Project
import com.github.mvysny.shepherd.web.backend.ProjectId
import com.github.mvysny.shepherd.web.backend.ProjectRuntime
import com.github.mvysny.shepherd.web.backend.ResourcesUsage
import java.io.InputStream

/**
 * Runs the projects' containers: the admin's one seam with Docker. [TraefikDockerRuntimeContainerSystem]
 * runs them on the box, plain Docker routed by Traefik; [InMemoryRuntimeContainerSystem] runs nothing,
 * for the web admin's dev mode and the tests, on a machine with no box.
 */
interface RuntimeContainerSystem {
    /**
     * Creates the project in the underlying runtime env: prepares all necessary files
     * and resources. Note that the project will be built first, and started
     * later on.
     */
    fun createProject(project: Project)

    /**
     * Kills all project's running containers and deletes all files & resources
     * used by the project, its data volume included. Does nothing if the project containers aren't running and
     * there are no resources to clean up.
     *
     * The project exists, but the main container may not be running or not even created yet (e.g. if no build passed yet).
     */
    fun deleteProject(id: ProjectId)

    /**
     * Deletes the project's build cache, the volume `cache-<id>`, so that a project registered later
     * under the same id starts cold. Does nothing if there is none.
     * @throws com.github.mvysny.shepherd.web.backend.ExecException if a container still uses it.
     */
    fun deleteBuildCache(id: ProjectId)

    /**
     * Creates the project's build cache if it is missing, and caps it, before a build mounts it. A cap
     * that can't be set is logged, and the build goes on uncapped.
     */
    fun prepareBuildCache(id: ProjectId)

    /**
     * Gives every running app among [projects] the box's current caps, as the admin starts: the size of a
     * writable layer or a `/data` capped before is set anew, so a raised cap reaches every running app,
     * and an app never capped is restarted, capped, since a running app's folders can't be capped safely
     * (`D_disk_quota`). Logs what fails and throws nothing.
     */
    fun capRunningApps(projects: List<Project>)

    /**
     * Updates runtime system files and objects to the new project configuration.
     *
     * The project exists, but the main container may not be running. However,
     * the main container has been created (was running at least once previously).
     * @param newProject the updated information about the project.
     * @param oldProject the previous project data. The [Project.id] can not change.
     * @return true if the project needs to be restarted (via [restartProject]).
     */
    fun updateProjectConfig(newProject: Project, oldProject: Project): Boolean

    /**
     * Checks whether the main project container is running or not.
     *
     * The project exists, but the main container may not be running or not even created yet (e.g. if no build passed yet).
     * @return true if the main project container is running, false if it's stopped or hasn't been created yet.
     */
    fun isProjectRunning(id: ProjectId): Boolean

    /**
     * Restarts the main container of given project [project]. If the service set changed, stops obsolete containers and
     * starts new ones. If the main container is already running, kills the old one and starts a new main container.
     *
     * May be called when the main container is not running yet or does not even exist yet - in such case the container
     * should simply be started.
     *
     * The app gets its data volume, created when missing, while [ProjectRuntime.dataVolume] is set; a restart
     * without it deletes the volume. Its writable layer and its data volume are capped before it starts.
     */
    fun restartProject(project: Project)

    /**
     * Makes [slug] the project's app, which the next [restartProject] runs. The slug is a tar of
     * the built `app/` folder, as `docker cp <build-container>:/app -` writes it; anything outside
     * `app/` is ignored. Blocks until [slug] is read to its end.
     *
     * The project exists, but the main container may not be running or not even created yet.
     * @throws com.github.mvysny.shepherd.web.backend.ExecException if the slug isn't a tar holding `app/`.
     */
    fun importSlug(id: ProjectId, slug: InputStream)

    /**
     * The herokuish image a build must run on: the one the apps' runtime image took `/start` from,
     * since `/start` must be the build's own herokuish.
     * @throws com.github.mvysny.shepherd.web.backend.ExecException if there is no runtime image, or it names
     * no herokuish image.
     */
    fun getBuildImage(): String

    /**
     * Retrieves the run logs of the project's main container (the app itself); a service container's
     * (e.g. PostgreSQL) logs are not included.
     *
     * The project exists, but the main container may not be running or not even created yet (e.g. if no build passed yet).
     * If it's not running, you may return an empty string. If the container doesn't exist yet, you may return an empty string, or you may fail with an exception.
     */
    fun getRunLogs(id: ProjectId): String

    /**
     * Returns the current CPU/memory usage of the project's main container.
     *
     * The project exists, but it may not be running (e.g. if no build passed yet).
     * If it's not running, return [ResourcesUsage.zero]. If the container doesn't exist yet, you may return [ResourcesUsage.zero], or you may fail with an exception.
     */
    fun getRunMetrics(id: ProjectId): ResourcesUsage
}