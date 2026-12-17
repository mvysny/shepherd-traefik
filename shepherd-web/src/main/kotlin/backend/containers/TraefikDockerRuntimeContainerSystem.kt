package com.github.mvysny.shepherd.web.backend.containers

import com.github.mvysny.shepherd.web.backend.ExecException
import com.github.mvysny.shepherd.web.backend.Project
import com.github.mvysny.shepherd.web.backend.ProjectId
import com.github.mvysny.shepherd.web.backend.ProjectRuntime
import com.github.mvysny.shepherd.web.backend.ResourcesUsage
import com.github.mvysny.shepherd.web.backend.ServiceType
import com.github.mvysny.shepherd.web.backend.exec
import com.github.mvysny.shepherd.web.backend.execSecret
import org.slf4j.LoggerFactory
import java.io.InputStream

/**
 * Interacts with the [Shepherd-Traefik](https://github.com/mvysny/shepherd-traefik) system running via Docker+Traefik.
 * @property hostDNS the main/default DNS domain where Shepherd is running, e.g. `v-herd.app`.
 * @property runtimeImage the image every app runs on, with herokuish's `/start` (`prod-box/runtime`).
 */
class TraefikDockerRuntimeContainerSystem(
    val hostDNS: String,
    val runtimeImage: String = "shepherd-runtime",
) : RuntimeContainerSystem {
    private val ProjectId.dockerNetworkName: String get() = "${id}.shepherd"
    private val ProjectId.dockerContainerName: String get() = "shepherd_${id}"
    private val ProjectId.dockerPostgresContainerName: String get() = "shepherd_${id}_psql"
    private val ProjectId.dockerImageName: String get() = "shepherd/${id}"
    private val ProjectId.dockerDataVolumeName: String get() = "data-${id}"

    override fun createProject(project: Project) {
        require(project.additionalServices.isEmpty()) { "Additional services not yet supported" }
        ensureNetwork(project.id)
    }

    /**
     * Creates the project's own network if it is missing. Traefik, on the host's network, joins none
     * (`D_network_per_project`), and nothing keeps a network without a container alive: the weekly
     * `docker system prune` deletes it.
     */
    private fun ensureNetwork(id: ProjectId) {
        if (!DockerClient.doesNetworkExist(id.dockerNetworkName)) {
            DockerClient.networkCreate(id.dockerNetworkName)
        }
    }

    override fun deleteProject(id: ProjectId) {
        DockerClient.killIfExists(id.dockerContainerName)
        DockerClient.killIfExists(id.dockerPostgresContainerName)
        // At once, never at a weekly prune (D_data_volume).
        deleteDataVolume(id)
        // The weekly prune removes only dangling images, and a project registered later under the
        // same id would run this one's image until its first build passed.
        DockerClient.rmiIfExists("${id.dockerImageName}:latest")
        pruneOldImages(id)
        if (DockerClient.doesNetworkExist(id.dockerNetworkName)) {
            DockerClient.networkRm(id.dockerNetworkName)
        }
    }

    override fun deleteBuildCache(id: ProjectId) {
        // --force: a missing volume is no error.
        exec("docker", "volume", "rm", "--force", "cache-${id.id}")
    }

    /**
     * Creates the project's `data-<id>` if it is missing, and hands its root to herokuishuser, whom
     * the app runs as: a new volume's root is root's, since no app image holds [ProjectRuntime.DATA_DIR]
     * (`D_data_volume`). The chown runs at every restart, so one that failed is redone by the next.
     */
    private fun ensureDataVolume(id: ProjectId) {
        // docker run creates a missing named volume.
        exec("docker", "run", "--rm", "--user", "root", "--network", "none", "--label", "traefik.enable=false",
            "-v", "${id.dockerDataVolumeName}:${ProjectRuntime.DATA_DIR}", "--entrypoint", "chown",
            runtimeImage, "$HEROKUISH_UID:$HEROKUISH_UID", ProjectRuntime.DATA_DIR)
    }

    /**
     * Deletes the project's `data-<id>`; does nothing if there is none.
     * @throws ExecException if a container still uses it.
     */
    private fun deleteDataVolume(id: ProjectId) {
        exec("docker", "volume", "rm", "--force", id.dockerDataVolumeName)
    }

    override fun updateProjectConfig(newProject: Project, oldProject: Project): Boolean {
        // all project configuration is passed in via the docker command line, so there's no
        // file to update.
        // however, return true if the command line is changed => that means that we need to restart the
        // main project container with new settings.
        return calculateDockerRunCommand(oldProject) != calculateDockerRunCommand(newProject)
    }

    override fun isProjectRunning(id: ProjectId): Boolean =
        DockerClient.isRunning(id.dockerContainerName)

    /**
     * The `docker run` command that starts the project's container, with its env vars, limits and
     * Traefik labels.
     * @param redactEnv replaces each runtime env var's value with `***`, for a command line shown
     * rather than run.
     */
    internal fun calculateDockerRunCommand(project: Project, redactEnv: Boolean = false): List<String> {
        // run the container in the background, with stdout (terminal) attached, with given name, and having the docker daemon keeping the container up.
        val cmdline = mutableListOf("docker", "run", "-d", "-t", "--name", project.id.dockerContainerName, "--restart", "always")
        cmdline.addAll(listOf("--network", project.id.dockerNetworkName)) // every project has its own network.
        // configure runtime resources
        cmdline.addAll(listOf("-m", "${project.runtime.resources.memoryMb}m", "--cpus", project.runtime.resources.cpu.toString()))
        if (project.runtime.dataVolume) {
            cmdline.addAll(listOf("-v", "${project.id.dockerDataVolumeName}:${ProjectRuntime.DATA_DIR}"))
        }
        cmdline.addAll(listOf("-e", "PORT=${ProjectRuntime.PORT}"))
        // Sorted, so that updateProjectConfig sees a reordered map as no change.
        project.runtime.envVars.toSortedMap().forEach { (name, value) ->
            cmdline.addAll(listOf("-e", "$name=${if (redactEnv) "***" else value}"))
        }
        // The image exposes no port, and without this label Traefik routes nothing to the container
        // (R_traefik in design/research.md). Every router of the container uses this one service.
        cmdline.addAll(listOf("--label", "traefik.http.services.shepherd_${project.id.id}.loadbalancer.server.port=${ProjectRuntime.PORT}"))
        if (project.publication.publishOnMainDomain) {
            // No TLS label: the https entrypoint's TLS defaults serve the wildcard, and a label of the
            // router's own would replace them (D_wildcard_cert).
            cmdline.addAll(listOf("--label", "traefik.http.routers.shepherd_${project.id.id}.entrypoints=https"))
            cmdline.addAll(listOf("--label", "traefik.http.routers.shepherd_${project.id.id}.rule=Host(`${project.id.id}.${hostDNS}`)"))
        }
        // Sorted, so that updateProjectConfig sees a reordered set as no change.
        val customDomains = project.publication.additionalDomains.sorted()
        if (customDomains.isNotEmpty()) {
            val hostClause = customDomains.joinToString(separator = " || ") { "Host(`${it}`)" }
            cmdline.addAll(listOf("--label", "traefik.http.routers.shepherd_${project.id.id}_http.entrypoints=http"))
            cmdline.addAll(listOf("--label", "traefik.http.routers.shepherd_${project.id.id}_http.rule=$hostClause"))
            if (project.publication.https) {
                // Temporary, not permanent: a browser would keep a 301 after the owner turned https off.
                cmdline.addAll(listOf("--label", "traefik.http.middlewares.shepherd_${project.id.id}_https.redirectscheme.scheme=https"))
                cmdline.addAll(listOf("--label", "traefik.http.routers.shepherd_${project.id.id}_http.middlewares=shepherd_${project.id.id}_https"))
                // A router per domain, so a domain whose order fails costs no other its certificate; its own
                // resolver label opts it out of the wildcard (D_custom_https).
                customDomains.forEachIndexed { index, domain ->
                    val router = "shepherd_${project.id.id}_custom$index"
                    cmdline.addAll(listOf("--label", "traefik.http.routers.$router.entrypoints=https"))
                    cmdline.addAll(listOf("--label", "traefik.http.routers.$router.rule=Host(`$domain`)"))
                    cmdline.addAll(listOf("--label", "traefik.http.routers.$router.tls.certresolver=$CUSTOM_DOMAINS_RESOLVER"))
                }
            }
        }
        // which image to run: importSlug commits each build as `dockerImageName`.
        cmdline.add("${project.id.dockerImageName}:latest")
        return cmdline
    }

    override fun restartProject(project: Project) {
        // Before the kill, so that a failure leaves the running app as it was.
        if (project.runtime.dataVolume) {
            ensureDataVolume(project.id)
        }
        // no need to kill the associated databases; only kill & restart the main container.
        DockerClient.killIfExists(project.id.dockerContainerName)
        if (project.additionalServices.none { it.type == ServiceType.Postgres }) {
            DockerClient.killIfExists(project.id.dockerPostgresContainerName)
        }
        if (!project.runtime.dataVolume) {
            // After the kill: Docker removes no volume a container uses.
            try {
                deleteDataVolume(project.id)
            } catch (e: ExecException) {
                log.warn("Couldn't delete ${project.id.dockerDataVolumeName}; the project's next restart will try again", e)
            }
        }

        // @todo if the project now uses a database, start the database as well.

        ensureNetwork(project.id)
        // start the main project container. Runtime env vars may hold secrets, which a failure
        // message must not carry.
        execSecret(calculateDockerRunCommand(project), calculateDockerRunCommand(project, redactEnv = true))
        pruneOldImages(project.id)
    }

    /**
     * Removes the project's images that lost the `shepherd/<id>:latest` tag to a newer build, now
     * that no container runs them: one build's `/app` each, 200 to 300 MB, which would otherwise wait
     * for the weekly prune (`D_buildpack`). A failure is logged and left to that prune, never
     * failing the deploy or the delete that called it.
     */
    private fun pruneOldImages(id: ProjectId) {
        try {
            exec("docker", "image", "prune", "--force", "--filter", "label=$PROJECT_LABEL=${id.id}")
        } catch (e: ExecException) {
            log.warn("Couldn't remove the old images of ${id.id}; the weekly prune will", e)
        }
    }

    override fun importSlug(id: ProjectId, slug: InputStream) {
        val container = "slug-${id.id}"
        DockerClient.rmForce(container) // left behind by a deploy that died
        try {
            // A root tar keeps the files' owner, herokuishuser: `docker cp -a` into the container
            // would make every file root's, and /start then exits 8. Extracting only app/ keeps a
            // crafted slug off /start and setuidgid. traefik.enable=false: Traefik sees every container,
            // and logged `port is missing` for this portless one at each deploy. An image keeps its
            // container's labels, so the commit turns it back on for the app.
            exec(listOf("docker", "run", "-i", "--name", container, "--user", "root", "--label", "traefik.enable=false",
                runtimeImage, "tar", "-x", "-C", "/", "app"), slug)
            exec("docker", "commit", "--change", """CMD ["/start","web"]""", "--change", "LABEL traefik.enable=true",
                "--change", "LABEL $PROJECT_LABEL=${id.id}", container, "${id.dockerImageName}:latest")
        } finally {
            DockerClient.rmForce(container)
        }
    }

    override fun getBuildImage(): String {
        val image = exec("docker", "image", "inspect", "-f", """{{index .Config.Labels "shepherd.herokuish"}}""", runtimeImage).trim()
        if (image.isEmpty() || image == "<no value>") {
            throw ExecException(listOf("docker", "image", "inspect", runtimeImage), 0,
                "$runtimeImage has no label shepherd.herokuish: rebuild it from prod-box/runtime")
        }
        return image
    }

    override fun getRunLogs(id: ProjectId): String =
        DockerClient.logs(id.dockerContainerName)

    override fun getRunMetrics(id: ProjectId): ResourcesUsage =
        if (!DockerClient.isRunning(id.dockerContainerName)) ResourcesUsage.zero else DockerClient.containerStats(id.dockerContainerName)

    private companion object {
        private val log = LoggerFactory.getLogger(TraefikDockerRuntimeContainerSystem::class.java)

        /** On every image [importSlug] commits, naming its project even once it has lost its tag. */
        private const val PROJECT_LABEL = "shepherd.project"

        /** Traefik's HTTP-01 resolver, which `prod-box/docker-compose.yaml` declares under this name. */
        private const val CUSTOM_DOMAINS_RESOLVER = "custom_domains"

        /** herokuishuser's uid and gid, which `prod-box/runtime/Dockerfile` fixes. */
        private const val HEROKUISH_UID = 32767
    }
}
