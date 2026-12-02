package com.github.mvysny.shepherd.api.containers

import com.github.mvysny.shepherd.api.ClientFeatures
import com.github.mvysny.shepherd.api.ExecException
import com.github.mvysny.shepherd.api.Project
import com.github.mvysny.shepherd.api.ProjectId
import com.github.mvysny.shepherd.api.ProjectRuntime
import com.github.mvysny.shepherd.api.Resources
import com.github.mvysny.shepherd.api.ResourcesUsage
import com.github.mvysny.shepherd.api.ServiceType
import com.github.mvysny.shepherd.api.exec
import com.github.mvysny.shepherd.api.execSecret
import org.slf4j.LoggerFactory
import java.io.InputStream
import java.util.EnumSet

/**
 * Interacts with the [Shepherd-Traefik](https://github.com/mvysny/shepherd-traefik) system running via Docker+Traefik.
 * @property hostDNS the main/default DNS domain where Shepherd is running, e.g. `v-herd.app`.
 * @property runtimeImage the image every app runs on, with herokuish's `/start` (`installer/runtime`).
 * @property builderContainer Jenkins' container, inside which every build runs on podman.
 */
public class TraefikDockerRuntimeContainerSystem(
    public val hostDNS: String,
    public val runtimeImage: String = "shepherd-runtime",
    public val builderContainer: String = "int_jenkins",
) : RuntimeContainerSystem {
    private val ProjectId.dockerNetworkName: String get() = "${id}.shepherd"
    private val ProjectId.dockerContainerName: String get() = "shepherd_${id}"
    private val ProjectId.dockerPostgresContainerName: String get() = "shepherd_${id}_psql"
    private val ProjectId.dockerImageName: String get() = "shepherd/${id}"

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
        // The weekly prune removes only dangling images, and a project registered later under the
        // same id would run this one's image until its first build passed.
        DockerClient.rmiIfExists("${id.dockerImageName}:latest")
        pruneOldImages(id)
        if (DockerClient.doesNetworkExist(id.dockerNetworkName)) {
            DockerClient.networkRm(id.dockerNetworkName)
        }
    }

    override fun deleteBuildCache(id: ProjectId) {
        val volume = "cache-${id.id}"
        // As Jenkins' own user, whose rootless store holds the volume (D_rootless_build). Listed
        // first: `podman volume rm` fails on a missing volume.
        val volumes = exec("docker", "exec", "--user", "jenkins", builderContainer, "podman", "volume", "ls", "--quiet")
        if (volume in volumes.lines()) {
            // --force: a build still running on the volume goes with it.
            exec("docker", "exec", "--user", "jenkins", builderContainer, "podman", "volume", "rm", "--force", volume)
        }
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
        cmdline.addAll(listOf("-e", "PORT=${ProjectRuntime.PORT}"))
        // Sorted, so that updateProjectConfig sees a reordered map as no change.
        project.runtime.envVars.toSortedMap().forEach { (name, value) ->
            cmdline.addAll(listOf("-e", "$name=${if (redactEnv) "***" else value}"))
        }
        // The image exposes no port, and without this label Traefik routes nothing to the container
        // (R_traefik in design/research.md). Every router of the container uses this one service.
        cmdline.addAll(listOf("--label", "traefik.http.services.shepherd_${project.id.id}.loadbalancer.server.port=${ProjectRuntime.PORT}"))
        if (project.publication.publishOnMainDomain) {
            cmdline.addAll(listOf("--label", "traefik.http.routers.shepherd_${project.id.id}.entrypoints=https"))
            cmdline.addAll(listOf("--label", "traefik.http.routers.shepherd_${project.id.id}.rule=Host(`${project.id.id}.${hostDNS}`)"))
            cmdline.addAll(listOf("--label", "traefik.http.routers.shepherd_${project.id.id}.tls=true"))
            cmdline.addAll(listOf("--label", "traefik.http.routers.shepherd_${project.id.id}.tls.certresolver=default_shepherd"))
            cmdline.addAll(listOf("--label", "traefik.http.routers.shepherd_${project.id.id}.tls.domains[0].main=${hostDNS}"))
            cmdline.addAll(listOf("--label", "traefik.http.routers.shepherd_${project.id.id}.tls.domains[0].sans=*.${hostDNS}"))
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
        // which image to run. Jenkins is configured to build to `dockerImageName`.
        cmdline.add("${project.id.dockerImageName}:latest")
        return cmdline
    }

    override fun restartProject(project: Project) {
        // no need to kill the associated databases; only kill & restart the main container.
        DockerClient.killIfExists(project.id.dockerContainerName)
        if (project.additionalServices.none { it.type == ServiceType.Postgres }) {
            DockerClient.killIfExists(project.id.dockerPostgresContainerName)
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
     * for the weekly prune (`D_deploy_endpoint`). A failure is logged and left to that prune, never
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

    override fun capBuilder(resources: Resources): Resources {
        val hostCpus = exec("docker", "info", "--format", "{{.NCPU}}").trim().toInt()
        val cap = resources.copy(cpu = minOf(resources.cpu, hostCpus.toFloat()))
        // --memory-swap as --memory: no swap, so an overrun is killed rather than thrashing.
        exec("docker", "update", "--memory", "${cap.memoryMb}m", "--memory-swap", "${cap.memoryMb}m",
            "--cpus", cap.cpu.toString(), builderContainer)
        return cap
    }

    override fun getBuildImage(): String {
        val image = exec("docker", "image", "inspect", "-f", """{{index .Config.Labels "shepherd.herokuish"}}""", runtimeImage).trim()
        if (image.isEmpty() || image == "<no value>") {
            throw ExecException(listOf("docker", "image", "inspect", runtimeImage), 0,
                "$runtimeImage has no label shepherd.herokuish: rebuild it from installer/runtime")
        }
        return image
    }

    override fun getRunLogs(id: ProjectId): String =
        DockerClient.logs(id.dockerContainerName)

    override fun getRunMetrics(id: ProjectId): ResourcesUsage =
        if (!DockerClient.isRunning(id.dockerContainerName)) ResourcesUsage.zero else DockerClient.containerStats(id.dockerContainerName)

    override fun getMainDomainDeployURL(id: ProjectId): String = "https://${id.id}.${hostDNS}"

    override val features: ClientFeatures
        get() = ClientFeatures(
            supportsPrivateRepos = false,
            supportsCustomDomains = true,
            supportsHttpsOnCustomDomains = true,
            supportedServices = EnumSet.noneOf(ServiceType::class.java)
        )

    override val name: String
        get() = "Traefik"

    private companion object {
        private val log = LoggerFactory.getLogger(TraefikDockerRuntimeContainerSystem::class.java)

        /** On every image [importSlug] commits, naming its project even once it has lost its tag. */
        private const val PROJECT_LABEL = "shepherd.project"

        /** Traefik's HTTP-01 resolver, which `installer/docker-compose.yaml` declares under this name. */
        private const val CUSTOM_DOMAINS_RESOLVER = "custom_domains"
    }
}
