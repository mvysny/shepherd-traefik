package com.github.mvysny.shepherd.web

import com.github.mvysny.shepherd.web.backend.BuildFolder
import com.github.mvysny.shepherd.web.backend.BuildRecord
import com.github.mvysny.shepherd.web.backend.BuildResult
import com.github.mvysny.shepherd.web.backend.BuildWorker
import com.github.mvysny.shepherd.web.backend.Config
import com.github.mvysny.shepherd.web.backend.GitHubRepoLookup
import com.github.mvysny.shepherd.web.backend.GitRepo
import com.github.mvysny.shepherd.web.backend.JsonUtils
import com.github.mvysny.shepherd.web.backend.LocalFS
import com.github.mvysny.shepherd.web.backend.MailSender
import com.github.mvysny.shepherd.web.backend.Project
import com.github.mvysny.shepherd.web.backend.ProjectFolder
import com.github.mvysny.shepherd.web.backend.ProjectId
import com.github.mvysny.shepherd.web.backend.ProjectOwner
import com.github.mvysny.shepherd.web.backend.ProjectRuntime
import com.github.mvysny.shepherd.web.backend.RepoInfo
import com.github.mvysny.shepherd.web.backend.RepoLookup
import com.github.mvysny.shepherd.web.backend.Projects
import com.github.mvysny.shepherd.web.backend.Resources
import com.github.mvysny.shepherd.web.backend.StateFolder
import com.github.mvysny.shepherd.web.backend.containers.InMemoryRuntimeContainerSystem
import com.github.mvysny.shepherd.web.backend.containers.RuntimeContainerSystem
import com.github.mvysny.shepherd.web.backend.containers.TraefikDockerRuntimeContainerSystem
import com.github.mvysny.shepherd.web.security.User
import com.github.mvysny.shepherd.web.security.UserRegistry
import com.github.mvysny.shepherd.web.security.UserRoles
import com.github.mvysny.shepherd.web.security.randomPasswordAdmin
import org.slf4j.LoggerFactory
import java.io.Closeable
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteRecursively
import kotlin.io.path.div
import kotlin.io.path.writeText

/**
 * The admin's backend, one per process, which the routes and [ApiServlet] reach through [get]:
 *
 * ```
 * Services.get().projects.create(project)
 * Services.get().builder.build(id)
 * Services.get().builds.getLastBuilds(id)
 * ```
 *
 * [newReal] wires the box. [newFake] wires a box of its own in a temp folder, for the dev mode and
 * the tests: the same [Projects] over [InMemoryRuntimeContainerSystem] and a [BuildWorker] never
 * started, so nothing needs Docker or builds, while every check and quota is the box's own.
 *
 * @property builder the box's builds; the fake's never starts, so a build asked for stays queued.
 * @property mail the box's mail, null while it has none; the fake logs each mail instead.
 * @property repoLookup GitHub's; the fake knows `https://github.com/mvysny/vaadin-boot-example-maven` alone.
 */
class Services private constructor(
    val fs: LocalFS,
    val containers: RuntimeContainerSystem,
    val builder: BuildWorker,
    val userRegistry: UserRegistry,
    val mail: MailSender?,
    val repoLookup: RepoLookup,
    private val fakeRoot: Path? = null,
) : Closeable {
    val projects: Projects = Projects(fs, containers, builder)
    val config: Config get() = fs.loadConfig()
    val descriptors: ProjectFolder get() = fs.stateFolder.projects
    val builds: BuildFolder get() = fs.stateFolder.builds

    @OptIn(ExperimentalPathApi::class)
    override fun close() {
        builder.close()
        (mail as? AutoCloseable)?.close()
        fakeRoot?.deleteRecursively()
    }

    companion object {
        private val log = LoggerFactory.getLogger(Services::class.java)
        private var services: Services? = null

        private val fakeConfig = Config(
            10240,
            maxProjectRuntimeResources = Resources(512, 1f),
            buildResources = Resources(4096, 4f),
            buildTimeoutMinutes = 15,
            hostDNS = "v-herd.app",
            adminEmail = "mavi@vaadin.com",
            ssoOnlyAllowEmailsEndingWith = "@vaadin.com",
        )

        private val fakeProject = Project(
            id = ProjectId("vaadin-boot-example-gradle"),
            description = "Gradle example for Vaadin Boot",
            gitRepo = GitRepo("https://github.com/mvysny/vaadin-boot-example-gradle", "master"),
            owner = ProjectOwner("Martin Vysny", "mavi@vaadin.com"),
            runtime = ProjectRuntime(Resources.defaultRuntimeResources),
        )

        /**
         * The dev mode and the tests, with no box: one project, `vaadin-boot-example-gradle`,
         * built once and running; the admin `mavi@vaadin.com` with the password `admin`, a seed only
         * this fake ever makes; the API token `dev-token`.
         */
        fun newFake() {
            destroy()
            val root = createTempDirectory("shepherd-fake")
            val fs = LocalFS(root / "config.json", StateFolder(root / "state"), root / "gmail-token.json", root / "api-token")
            JsonUtils.saveToFile(fakeConfig, fs.configFile)
            fs.apiTokenFile.writeText("dev-token")
            val containers = InMemoryRuntimeContainerSystem()
            val mail = MailSender { log.info("A mail, not sent:\n${it.toRfc822()}") }
            val seedAdmin = {
                User(fakeConfig.adminEmail, "Martin Vysny", setOf(UserRoles.USER, UserRoles.ADMIN)).apply { setPassword("admin") }
            }
            val repoLookup = RepoLookup { url ->
                if (url == "https://github.com/mvysny/vaadin-boot-example-maven") RepoInfo("Vaadin example app running in Embedded Jetty", "master") else null
            }
            services = Services(fs, containers, BuildWorker(fs, containers, mail), UserRegistry(fs.stateFolder.users, seedAdmin), mail, repoLookup, root)
            seedBuiltProject(fs, containers, fakeProject)
        }

        /** Puts [project] on the fake box as one that built once and runs, which no fake build could. */
        private fun seedBuiltProject(fs: LocalFS, containers: InMemoryRuntimeContainerSystem, project: Project) {
            val id = project.id
            fs.stateFolder.projects.writeProjectJson(project)
            containers.createProject(project)
            containers.restartProject(project)
            val started = Instant.now() - Duration.ofHours(1)
            fs.stateFolder.builds.write(id, BuildRecord(1, started.toEpochMilli(), BuildResult.SUCCESS, "4f2a9c1", Duration.ofSeconds(66).toMillis()))
            fs.stateFolder.builds.logFile(id, 1).writeText("""
                $started Building ${id.id} #1: ${project.gitRepo.branch} of ${project.gitRepo.url}
                $started Buildpack: https://github.com/heroku/heroku-buildpack-gradle#v51
                BUILD SUCCESSFUL in 52s
                ${started + Duration.ofSeconds(66)} Deployed ${id.id}
            """.trimIndent() + "\n")
        }

        fun newReal(fs: LocalFS) {
            destroy()
            val config = fs.loadConfig()
            val mail = fs.createMailSender()?.start()
            val containers = TraefikDockerRuntimeContainerSystem(config.hostDNS, diskCaps = { fs.loadConfig().diskCaps })
            // Before the builds start, whose deploys restart apps too.
            val descriptors = fs.stateFolder.projects
            containers.capRunningApps(descriptors.getAllProjects().mapNotNull { id ->
                try {
                    descriptors.getProjectInfo(id)
                } catch (e: Exception) {
                    log.warn("${id.id}: its descriptor doesn't read, so its disk isn't capped", e)
                    null
                }
            })
            val seedAdmin = randomPasswordAdmin(config.adminEmail, fs.stateFolder.adminPassword)
            val userRegistry = UserRegistry(fs.stateFolder.users, seedAdmin)
            services = Services(fs, containers, BuildWorker(fs, containers, mail).start(), userRegistry, mail, GitHubRepoLookup())
        }
        val initialized: Boolean get() = services != null
        fun get(): Services = checkNotNull(services) { "App not initialized" }
        fun destroy() {
            services?.close()
            services = null
        }
    }
}
