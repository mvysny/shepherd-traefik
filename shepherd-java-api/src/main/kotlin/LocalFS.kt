package com.github.mvysny.shepherd.api

import com.github.mvysny.shepherd.api.containers.TraefikDockerRuntimeContainerSystem
import org.slf4j.LoggerFactory
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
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
 * Each private project's deploy key ([GitRepo.private]), the private half alone, as `<id>` in
 * [folder], 0600 in a 0700 folder. Jenkins clones with a copy, pushed with the job; the public half
 * is derived by [publicKey], so the two can't disagree.
 */
public class DeployKeyFolder(public val folder: Path) {
    init {
        if (!folder.exists()) {
            Files.createDirectories(folder)
            if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
                folder.setPosixFilePermissions(PosixFilePermissions.fromString("rwx------"))
            }
        }
    }

    private fun file(id: ProjectId): Path = folder / id.id

    public fun exists(id: ProjectId): Boolean = file(id).exists()

    /**
     * Stores [key]'s private half as [id]'s, replacing any; atomically, as [JsonUtils.saveToFile] does.
     */
    public fun write(id: ProjectId, key: DeployKey) {
        log.info("Writing ${id.id}'s deploy key to ${file(id)}")
        JsonUtils.writeAtomically(file(id), key.privateKey.toByteArray())
    }

    /**
     * @throws IllegalStateException if [id] has no key.
     */
    public fun readPrivateKey(id: ProjectId): String = requireKeyFile(id).readText()

    /**
     * The line [id]'s repo owner adds on the forge.
     * @throws IllegalStateException if [id] has no key.
     */
    public fun publicKey(id: ProjectId): String = DeployKey.publicKeyOf(requireKeyFile(id))

    private fun requireKeyFile(id: ProjectId): Path {
        val file = file(id)
        check(file.exists()) { "${id.id} is private but has no deploy key at $file: `shepherd-cli deploy-key -p ${id.id} --new` makes one" }
        return file
    }

    public fun deleteIfExists(id: ProjectId) {
        if (file(id).deleteIfExists()) {
            log.info("Deleted ${id.id}'s deploy key")
        }
    }

    public companion object {
        @JvmStatic
        private val log = LoggerFactory.getLogger(DeployKeyFolder::class.java)
    }
}

/**
 * The admin's state, which the admin alone writes:
 *
 * ```
 * /var/opt/shepherd/admin/
 *     projects/<id>.json    the descriptors, the source of truth Jenkins and Docker are converged onto
 *     deploy-keys/<id>      a private project's deploy key, its private half; 0600
 *     users.json            the web admin's user registry
 *     admin-password        the admin's random password, written once with users.json; 0600
 * ```
 *
 * Creates `projects/` and `deploy-keys/` if missing. The operator changes a descriptor through
 * `shepherd-cli update -f -`, never by editing the file in place.
 */
public class StateFolder(public val rootFolder: Path = VAR_OPT_SHEPHERD_ADMIN) {
    public val projects: ProjectFolder = ProjectFolder(rootFolder / "projects")
    public val users: Path = rootFolder / "users.json"
    public val adminPassword: Path = rootFolder / "admin-password"
    init {
        Files.createDirectories(projects.folder)
    }
    public val deployKeys: DeployKeyFolder = DeployKeyFolder(rootFolder / "deploy-keys")
    public companion object {
        private val VAR_OPT_SHEPHERD_ADMIN: Path = Path("/var/opt/shepherd/admin")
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
 * Jenkins reads the same file (`prod-box/jenkins/casc.yaml`), so it is the password's only copy.
 * @property deployTokenFile the token Jenkins' build step shows the admin's `/jenkins/` endpoints,
 * random, written by the installer beside [jenkinsPasswordFile]; Jenkins reads the same file.
 * @property gmailTokenFile the Gmail token [GmailSender] mails with, which `gmail-consent` makes on the
 * dev box and the installer copies here, root-only. Jenkins never mounts it. Mail is on exactly when
 * the file exists: a test box gets none.
 */
public class LocalFS(
    public val configFile: Path = Path("/etc/shepherd/config.json"),
    public val stateFolder: StateFolder = StateFolder(),
    public val jenkinsPasswordFile: Path = Path("/etc/shepherd/jenkins/admin-password"),
    public val deployTokenFile: Path = Path("/etc/shepherd/jenkins/deploy-token"),
    public val gmailTokenFile: Path = Path("/etc/shepherd/gmail-token.json"),
) {
    public fun loadConfig(): Config = Config.load(configFile)

    /** The box's mail, or null while it has no [gmailTokenFile]. */
    public fun createMailSender(): GmailSender? = if (gmailTokenFile.exists()) GmailSender(gmailTokenFile) else null
}

public fun LocalFS.createClient(): ShepherdClient {
    val config = loadConfig()
    return JenkinsBasedShepherdClient(this, TraefikDockerRuntimeContainerSystem(config.hostDNS))
}
