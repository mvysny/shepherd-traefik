import com.github.mvysny.shepherd.api.Build
import com.github.mvysny.shepherd.api.Config
import com.github.mvysny.shepherd.api.Mail
import com.github.mvysny.shepherd.api.Project
import com.github.mvysny.shepherd.api.ProjectId
import com.github.mvysny.shepherd.api.ShepherdClient
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.ZoneId
import kotlin.io.path.Path

fun main(args: Array<String>) {
    val a = Args.parse(args)
    a.createClient().use { client ->
        a.command.run(a, client)
    }
}

enum class Command(val argName: String) {
    /**
     * List all projects: their IDs and a quick info about the project: the description, the owner and such.
     */
    ListProjects("list") {
        override fun run(args: Args, client: ShepherdClient) {
            val projects = client.getAllProjects()
            projects.forEach { v ->
                println("${v.project.id.id}: ${v.project.description} (${v.project.owner})")
                println("   Home Page: ${v.project.resolveWebpage()}")
                println("   Sources: ${v.project.gitRepo.url} , Branch: '${v.project.gitRepo.branch}'")
                println("   Published at: ${v.getPublishedURLs(client)}")
                println("   Last Build: ${v.lastBuild?.formatShort()}")
                println()
            }
            if (projects.isEmpty()) {
                println("No projects registered.")
            }
        }
    },

    /**
     * The `show` command, shows all information about certain project as a JSON.
     */
    ShowProject("show") {
        override fun run(args: Args, client: ShepherdClient) {
            val project = client.getProjectInfo(requireProjectId(args))
            val json = Json { prettyPrint = true }
            println(json.encodeToString(project))
        }
    },

    /**
     * The `logs` command, prints the runtime logs of the main container of given project.
     */
    Logs("logs") {
        override fun run(args: Args, client: ShepherdClient) {
            println(client.getRunLogs(requireProjectId(args)))
        }
    },

    /**
     * The `delete` command, Deletes a project. Dangerous operation, requires -y to confirm.
     */
    Delete("delete") {
        override fun run(args: Args, client: ShepherdClient) {
            val pid = requireProjectId(args)
            require(args.deleteSubcommand.yes) { "Pass in -y to confirm that you really want to delete $pid" }
            client.deleteProject(pid)
        }
    },

    /**
     * The `create` command, creates a new project. Fails if the project already exists.
     */
    Create("create") {
        override fun run(args: Args, client: ShepherdClient) {
            val project = loadProject(args.createSubcommand.jsonFile)
            client.createProject(project)
            if (project.gitRepo.private) {
                printDeployKey(project, client.getDeployKey(project.id)!!)
            }
        }
    },

    /**
     * The `deploy-key` command: prints a private project's deploy key, after replacing it with
     * `--new`.
     */
    DeployKey("deploy-key") {
        override fun run(args: Args, client: ShepherdClient) {
            val project = client.getProjectInfo(requireProjectId(args))
            require(project.gitRepo.private) { "${project.id.id} is public: it has no deploy key" }
            val publicKey = if (args.deployKeySubcommand.new) client.rotateDeployKey(project.id) else client.getDeployKey(project.id)!!
            printDeployKey(project, publicKey)
        }
    },

    /**
     * The `metrics` command, shows basic metrics of the project's main container.
     */
    Metrics("metrics") {
        override fun run(args: Args, client: ShepherdClient) {
            val pid = requireProjectId(args)
            val metrics = client.getRunMetrics(pid)
            println("${pid.id} usage: ${metrics.cpu * 100}% CPU, ${metrics.memoryMb}Mi RAM")
        }
    },

    /**
     * The `update` command, updates a project with the new configuration. Fails if the project doesn't exist yet.
     */
    Update("update") {
        override fun run(args: Args, client: ShepherdClient) {
            val project = loadProject(args.updateSubcommand.jsonFile)
            client.updateProject(project)
        }
    },

    /**
     * The `builds` command, lists last 10 builds of given project.
     */
    Builds("builds") {
        override fun run(args: Args, client: ShepherdClient) {
            val pid = requireProjectId(args)
            client.builder.getLastBuilds(pid).forEach { build ->
                println("Build ${build.formatShort()}")
            }
        }
    },

    /**
     * The `buildlog` command, prints the build console log of given project.
     */
    BuildLog("buildlog") {
        override fun run(args: Args, client: ShepherdClient) {
            val pid = requireProjectId(args)
            var buildNumber = args.buildLogSubcommand.buildNumber
            if (buildNumber == null) {
                buildNumber = client.builder.getLastBuilds(pid).maxOfOrNull { it.number }
            }
            require(buildNumber != null) { "Project ${pid.id} has no builds yet" }

            println(client.builder.getBuildLog(pid, buildNumber))
        }
    },

    /**
     * The `stats` command, prints Shepherd+host machine runtime statistics.
     */
    Stats("stats") {
        override fun run(args: Args, client: ShepherdClient) {
            val stats = client.getStats()
            println("Registered projects: ${stats.projectCount}")
            println("Project Memory Quotas:")
            println("   Quota allocated for project runtimes: ${stats.projectMemoryStats.projectRuntimeQuota}")
            println("   Total project quota (runtime+builds): ${stats.projectMemoryStats.totalQuota}")
            println("Host Memory: Mem: ${stats.hostMemoryStats.memory}; Swap: ${stats.hostMemoryStats.swap}")
            println("Disk Usage: ${stats.diskUsage}")
            println("Backend system: ${client.description}")
            println("Builds:")
            println("   Building: ${client.builder.getCurrentlyBeingBuilt()}; Queue: ${client.builder.getQueue()}")
            println("   Every build's cap: ${stats.buildResources}; ${stats.buildTimeoutMinutes} minutes")
            println("   Is shutting down: ${client.builder.isShuttingDown()}")
        }
    },

    /**
     * The `restart` command, restarts given project containers.
     */
    Restart("restart") {
        override fun run(args: Args, client: ShepherdClient) {
            val pid = requireProjectId(args)
            println("Restarting $pid")
            client.restartContainers(pid)
            println("Restarted $pid")
        }
    },

    /**
     * `shutdown`: lets no further build start, and returns once no build runs, so the box can be rebooted.
     * It waits on the running build, never on the queue: quiet-down starts nothing queued, so the
     * queue may never empty, and the running build isn't in it.
     */
    Shutdown(argName = "shutdown") {
        override fun run(args: Args, client: ShepherdClient) {
            val builder = client.builder
            println("Initiating shutdown")
            builder.initiateShutdown()
            var shown: Set<ProjectId> = setOf()
            while (true) {
                val building = builder.getCurrentlyBeingBuilt()
                if (building.isEmpty()) {
                    break
                }
                if (building != shown) {
                    println("Waiting for the running build: ${building.joinToString { it.id }}")
                    shown = building
                }
                Thread.sleep(1000)
            }
            val queued = builder.getQueue()
            if (queued.isNotEmpty()) {
                println("Still queued, not started under quiet-down: ${queued.joinToString { it.id }}")
            }
            println("Shepherd is shut down, it is now safe to reboot the machine")
        }
    },

    /**
     * `test-mail`: sends one mail through the box's Gmail token, to the admin or `--to`, so a box
     * proves its mail works before the failure that mattered.
     */
    TestMail("test-mail") {
        override fun run(args: Args, client: ShepherdClient) {
            val host = client.getConfig().hostDNS
            val to = args.testMailSubcommand.to ?: client.getConfig().adminEmail
            args.createMailSender().send(Mail(setOf(to), "[$host] Shepherd: test mail",
                "A test from `shepherd-cli test-mail` on $host: the box's Gmail token sends mail. Safe to delete."))
            println("Sent a test mail to $to")
        }
    },
    ;

    /**
     * Runs the command, with given [args] over given [client].
     */
    abstract fun run(args: Args, client: ShepherdClient)

    /**
     * Utility function to get the [Args.project], failing if it's missing on the command line.
     */
    protected fun requireProjectId(args: Args): ProjectId {
        require(args.project != null) { "This command requires the project ID" }
        return args.project
    }
}

/**
 * Reads the project descriptor from [file], or from stdin when [file] is `-`: the host's
 * `shepherd-cli` wrapper runs this CLI in a container that sees none of the host's files.
 */
private fun loadProject(file: String): Project =
    if (file == "-") Project.fromJson(System.`in`.reader().readText()) else Project.loadFromFile(Path(file))

/**
 * Tells where [project]'s deploy key goes; the key's line comes last, alone, for a script to `tail -1`:
 *
 * ```
 * my-project clones with this deploy key: its repo's owner adds it, read-only, at https://github.com/mvysny/my-project/settings/keys
 * ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAI… shepherd@v-herd.app
 * ```
 */
private fun printDeployKey(project: Project, publicKey: String) {
    println("${project.id.id} clones with this deploy key: its repo's owner adds it, read-only, at ${project.gitRepo.deployKeysPage}")
    println(publicKey)
}

fun Build.formatShort(): String = "#${number} [${outcome}]: Started ${buildStarted.atZone(ZoneId.systemDefault())}, duration $duration"
