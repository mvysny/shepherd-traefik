package com.github.mvysny.shepherd.api.containers

import com.github.mvysny.shepherd.api.ClientFeatures
import com.github.mvysny.shepherd.api.Config
import com.github.mvysny.shepherd.api.Project
import com.github.mvysny.shepherd.api.ProjectId
import com.github.mvysny.shepherd.api.Resources
import com.github.mvysny.shepherd.api.ResourcesUsage
import java.io.InputStream

/**
 * Runtime container system which is capable of running project docker containers.
 * Implemented by [TraefikDockerRuntimeContainerSystem]: plain Docker, routed by Traefik.
 */
public interface RuntimeContainerSystem {
    /**
     * Creates the project in the underlying runtime env: prepares all necessary files
     * and resources. Note that the project will be compiled by Jenkins first, and started
     * later on.
     */
    public fun createProject(project: Project)

    /**
     * Kills all project's running containers and deletes all files & resources
     * used by the project. Does nothing if the project containers aren't running and
     * there are no resources to clean up.
     *
     * The project exists, but the main container may not be running or not even created yet (e.g. if no Jenkins build passed yet).
     */
    public fun deleteProject(id: ProjectId)

    /**
     * Deletes the project's build cache, `cache-<id>` in the builder's store, so that a project
     * registered later under the same id starts cold. Does nothing if there is none.
     * @throws com.github.mvysny.shepherd.api.ExecException if the builder's container isn't running.
     */
    public fun deleteBuildCache(id: ProjectId)

    /**
     * Updates runtime system files and objects to the new project configuration.
     *
     * The project exists, but the main container may not be running. However,
     * the main container has been created (was running at least once previously).
     * @param newProject the updated information about the project.
     * @param oldProject the previous project data. The [Project.id] can not change.
     * @return true if the project needs to be restarted (via [restartProject]).
     */
    public fun updateProjectConfig(newProject: Project, oldProject: Project): Boolean

    /**
     * Checks whether the main project container is running or not.
     *
     * The project exists, but the main container may not be running or not even created yet (e.g. if no Jenkins build passed yet).
     * @return true if the main project container is running, false if it's stopped or hasn't been created yet.
     */
    public fun isProjectRunning(id: ProjectId): Boolean

    /**
     * Restarts the main container of given project [project]. If the service set changed, stops obsolete containers and
     * starts new ones. If the main container is already running, kills the old one and starts a new main container.
     *
     * May be called when the main container is not running yet or does not even exist yet - in such case the container
     * should simply be started.
     */
    public fun restartProject(project: Project)

    /**
     * Makes [slug] the project's app, which the next [restartProject] runs. The slug is a tar of
     * the built `app/` folder, as `docker cp <build-container>:/app -` writes it; anything outside
     * `app/` is ignored. Blocks until [slug] is read to its end.
     *
     * The project exists, but the main container may not be running or not even created yet.
     * @throws com.github.mvysny.shepherd.api.ExecException if the slug isn't a tar holding `app/`.
     */
    public fun importSlug(id: ProjectId, slug: InputStream)

    /**
     * Caps the builder's container, Jenkins with the build it runs, at [resources]; a running
     * container takes the cap at once.
     * @return the cap as applied: its CPUs held to the host's.
     * @throws com.github.mvysny.shepherd.api.ExecException if there is no builder container.
     */
    public fun capBuilder(resources: Resources): Resources

    /**
     * The herokuish image a build must run on: the one the apps' runtime image took `/start` from,
     * since `/start` must be the build's own herokuish.
     * @throws com.github.mvysny.shepherd.api.ExecException if there is no runtime image, or it names
     * no herokuish image.
     */
    public fun getBuildImage(): String

    /**
     * Retrieves the run logs of the project's main container (the app itself); a service container's
     * (e.g. PostgreSQL) logs are not included.
     *
     * The project exists, but the main container may not be running or not even created yet (e.g. if no Jenkins build passed yet).
     * If it's not running, you may return an empty string. If the container doesn't exist yet, you may return an empty string, or you may fail with an exception.
     */
    public fun getRunLogs(id: ProjectId): String

    /**
     * Returns the current CPU/memory usage of the project's main container.
     *
     * The project exists, but it may not be running (e.g. if no Jenkins build passed yet).
     * If it's not running, return [ResourcesUsage.zero]. If the container doesn't exist yet, you may return [ResourcesUsage.zero], or you may fail with an exception.
     */
    public fun getRunMetrics(id: ProjectId): ResourcesUsage

    /**
     * Returns the URL on the main domain where the project is deployed, e.g. `https://pid.v-herd.app`.
     */
    public fun getMainDomainDeployURL(id: ProjectId): String

    /**
     * Returns the supported client features.
     */
    public val features: ClientFeatures

    /**
     * The name of this system, e.g. "Traefik".
     */
    public val name: String
}