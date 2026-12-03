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
 * [folder], 0600 in a 0700 folder. The [BuildWorker] clones with it; the public half is derived by
 * [publicKey], so the two can't disagree.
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
    public fun readPrivateKey(id: ProjectId): String = keyFile(id).readText()

    /**
     * The line [id]'s repo owner adds on the forge.
     * @throws IllegalStateException if [id] has no key.
     */
    public fun publicKey(id: ProjectId): String = DeployKey.publicKeyOf(keyFile(id))

    /**
     * The file holding [id]'s private key, which ssh takes with `-i`.
     * @throws IllegalStateException if [id] has no key.
     */
    public fun keyFile(id: ProjectId): Path {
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
 *     projects/<id>.json    the descriptors, the source of truth Docker is converged onto
 *     deploy-keys/<id>      a private project's deploy key, its private half; 0600
 *     builds/               every project's last builds and their logs (BuildFolder)
 *     users.json            the web admin's user registry
 *     admin-password        the admin's random password, written once with users.json; 0600
 * ```
 *
 * Creates `projects/`, `deploy-keys/` and `builds/` if missing. The operator changes a descriptor
 * through `shepherd-cli update -f FILE`, never by editing the file in place.
 */
public class StateFolder(public val rootFolder: Path = VAR_OPT_SHEPHERD_ADMIN) {
    public val projects: ProjectFolder = ProjectFolder(rootFolder / "projects")
    public val users: Path = rootFolder / "users.json"
    public val adminPassword: Path = rootFolder / "admin-password"
    init {
        Files.createDirectories(projects.folder)
    }
    public val deployKeys: DeployKeyFolder = DeployKeyFolder(rootFolder / "deploy-keys")
    public val builds: BuildFolder = BuildFolder(rootFolder / "builds", projects)
    public companion object {
        private val VAR_OPT_SHEPHERD_ADMIN: Path = Path("/var/opt/shepherd/admin")
    }
}

/**
 * Where the admin's files are on the box. [DockerShepherdClient] takes one; production
 * passes the defaults:
 *
 * ```
 * LocalFS().createClient()
 * ```
 *
 * @property configFile the box-wide settings, written by the installer and edited by the operator;
 * the admin only reads it.
 * @property gmailTokenFile the Gmail token [GmailSender] mails with, which `gmail-consent` makes on the
 * dev box and the installer copies here, root-only. Mail is on exactly when the file exists: a test
 * box gets none.
 * @property apiTokenFile the token the web admin's control API asks of every request, random, which
 * the installer writes, root-only, and `shepherd-cli` and `shepherd-doctor` read on the host.
 */
public class LocalFS(
    public val configFile: Path = Path("/etc/shepherd/config.json"),
    public val stateFolder: StateFolder = StateFolder(),
    public val gmailTokenFile: Path = Path("/etc/shepherd/gmail-token.json"),
    public val apiTokenFile: Path = Path("/etc/shepherd/api-token"),
) {
    public fun loadConfig(): Config = Config.load(configFile)

    /** The box's mail, or null while it has no [gmailTokenFile]. */
    public fun createMailSender(): GmailSender? = if (gmailTokenFile.exists()) GmailSender(gmailTokenFile) else null
}

/**
 * The box's client, its builds mailed through [mail]. Its [DockerShepherdClient.builder] builds
 * nothing until started, which the web admin does with the box's one.
 */
public fun LocalFS.createClient(mail: MailSender? = createMailSender()): DockerShepherdClient {
    val containers = TraefikDockerRuntimeContainerSystem(loadConfig().hostDNS)
    return DockerShepherdClient(this, containers, BuildWorker(this, containers, mail))
}
