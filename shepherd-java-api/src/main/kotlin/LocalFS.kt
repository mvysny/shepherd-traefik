package com.github.mvysny.shepherd.api

import com.github.mvysny.shepherd.api.containers.TraefikDockerRuntimeContainerSystem
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.*

/**
 * The project descriptors, one `<id>.json` per project in [folder]. Only `*.json` names count as
 * projects: a write's temp file, or an editor's swap file, is skipped.
 */
public class ProjectFolder(public val folder: Path) {
    /**
     * Returns all registered projects, sorted ascending by their IDs.
     */
    public fun getAllProjects(): List<ProjectId> = Files.list(folder).use { files ->
        files.map { it.name }
            .filter { it.endsWith(".json") }
            .map { ProjectId(it.removeSuffix(".json")) }
            .toList()
            .sorted()
    }

    private fun getDescriptorFile(id: ProjectId): Path = folder.resolve(id.id + ".json")

    public fun requireProjectExists(id: ProjectId): Path {
        val file = getDescriptorFile(id)
        if (!file.exists()) {
            throw NoSuchProjectException(id)
        }
        return file
    }

    public fun requireProjectDoesntExist(id: ProjectId) {
        val file = getDescriptorFile(id)
        require(!file.exists()) { "Project $id already exists: the file $file exists" }
    }

    /**
     * Loads the descriptor of given project. Fails if the project json file doesn't exist.
     */
    public fun getProjectInfo(id: ProjectId): Project =
        Project.loadFromFile(requireProjectExists(id))

    public fun writeProjectJson(project: Project) {
        val file = getDescriptorFile(project.id)
        log.info("Writing project json file to $file")
        project.saveToFile(file)
    }

    /**
     * Deletes the descriptor of given project. Does nothing if the file doesn't exist.
     */
    public fun deleteIfExists(id: ProjectId) {
        val f = getDescriptorFile(id)
        if (!f.deleteIfExists()) {
            log.warn("File $f doesn't exist, not deleted")
        } else {
            log.info("Deleted project file $f")
        }
    }

    /**
     * Deletes the descriptor of given project.
     * @throws NoSuchProjectException if the file doesn't exist.
     */
    public fun delete(id: ProjectId) {
        val f = getDescriptorFile(id)
        if (!f.deleteIfExists()) {
            throw NoSuchProjectException(id)
        } else {
            log.info("Deleted project file $f")
        }
    }

    public fun existsProject(id: ProjectId): Boolean = getDescriptorFile(id).exists()

    public companion object {
        @JvmStatic
        private val log = LoggerFactory.getLogger(ProjectFolder::class.java)
    }
}

/**
 * The admin's state, which the admin alone writes:
 *
 * ```
 * /var/opt/shepherd/admin/
 *     projects/<id>.json    the descriptors, the source of truth Jenkins and Docker are converged onto
 *     users.json            the web admin's user registry
 * ```
 *
 * Creates `projects/` if missing. The operator changes a descriptor through `shepherd-cli update -f -`,
 * never by editing the file in place.
 */
public class StateFolder(public val rootFolder: Path = VAR_OPT_SHEPHERD_ADMIN) {
    public val projects: ProjectFolder = ProjectFolder(rootFolder / "projects")
    public val users: Path = rootFolder / "users.json"
    init {
        Files.createDirectories(projects.folder)
    }
    public companion object {
        private val VAR_OPT_SHEPHERD_ADMIN: Path = Path("/var/opt/shepherd/admin")
    }
}

/**
 * Obtain from [LocalFS.cacheFolder].
 */
public class CacheFolder(
    public val rootFolder: Path = VAR_CACHE_SHEPHERD
) {
    public val docker: Path = rootFolder / "docker"
    public companion object {
        private val VAR_CACHE_SHEPHERD = Path("/var/cache/shepherd")
    }
    public fun getDockerCachePath(id: ProjectId): Path = docker / id.id

    @OptIn(ExperimentalPathApi::class)
    public fun deleteCacheIfExists(id: ProjectId) {
        getDockerCachePath(id).deleteRecursively()
    }
}

/**
 * Where the admin's files are on the box. [JenkinsBasedShepherdClient] takes one; production
 * passes the defaults:
 *
 * ```
 * LocalFS().createClient()
 * ```
 *
 * @property configFile the box-wide settings, written by the installer and edited by the operator;
 * the admin only reads it.
 * @property jenkinsPasswordFile the password of Jenkins' one account, random, written by the installer.
 * Jenkins reads the same file (`installer/jenkins/casc.yaml`), so it is the password's only copy.
 * @property deployTokenFile the token Jenkins' build step shows the admin's `/jenkins/` endpoints,
 * random, written by the installer beside [jenkinsPasswordFile]; Jenkins reads the same file.
 */
public class LocalFS(
    public val configFile: Path = Path("/etc/shepherd/config.json"),
    public val stateFolder: StateFolder = StateFolder(),
    public val cacheFolder: CacheFolder = CacheFolder(),
    public val jenkinsPasswordFile: Path = Path("/etc/shepherd/jenkins/admin-password"),
    public val deployTokenFile: Path = Path("/etc/shepherd/jenkins/deploy-token"),
) {
    public fun loadConfig(): Config = Config.load(configFile)
}

public fun LocalFS.createClient(): ShepherdClient {
    val config = loadConfig()
    return JenkinsBasedShepherdClient(this, TraefikDockerRuntimeContainerSystem(config.hostDNS))
}
