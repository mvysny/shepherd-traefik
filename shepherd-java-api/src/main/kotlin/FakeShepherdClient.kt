package com.github.mvysny.shepherd.api

import java.io.InputStream
import java.time.Duration
import java.time.Instant
import java.util.EnumSet
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.*
import kotlin.random.Random

private val fakeProject = Project(
    id = ProjectId("vaadin-boot-example-gradle"),
    description = "Gradle example for Vaadin Boot",
    gitRepo = GitRepo("https://github.com/mvysny/vaadin-boot-example-gradle", "master"),
    owner = ProjectOwner("Martin Vysny", "mavi@vaadin.com"),
    runtime = ProjectRuntime(Resources.defaultRuntimeResources),
)

/**
 * A fake implementation of [ShepherdClient], doesn't require Jenkins or Docker running. Initially
 * populated with one fake project.
 */
public class FakeShepherdClient @JvmOverloads constructor(
    private val cfg: Config = Config(
        10240,
        maxProjectRuntimeResources = Resources(512, 1f),
        buildResources = Resources(4096, 4f),
        buildTimeoutMinutes = 15,
        hostDNS = "v-herd.app",
        adminEmail = "mavi@vaadin.com",
    )
) : ShepherdClient {
    private val rootFolder = createTempDirectory("shepherd-fake-client")
    public val stateFolder: StateFolder = StateFolder(rootFolder)
    private val descriptors = stateFolder.projects

    public fun withFakeProject(): FakeShepherdClient = apply {
        createProject(fakeProject)
    }

    override fun getAllProjectIDs(): List<ProjectId> = descriptors.getAllProjects()

    override fun getAllProjects(ownerEmail: String?): List<ProjectView> {
        var projects = getAllProjectIDs().map { getProjectInfo(it) }
        if (ownerEmail != null) {
            projects = projects.filter { it.canEdit(ownerEmail) }
        }
        return projects.map { ProjectView(it, Build(1, Duration.ofMinutes(3), Duration.ofMinutes(5), Instant.now(), BuildResult.BUILDING)) }
    }

    override fun getProjectInfo(id: ProjectId): Project = descriptors.getProjectInfo(id)
    override fun existsProject(id: ProjectId): Boolean = descriptors.existsProject(id)

    private val deployKeys = stateFolder.deployKeys

    override fun createProject(project: Project, deployKey: DeployKey?) {
        descriptors.requireProjectDoesntExist(project.id)
        require(deployKey == null || project.gitRepo.private) { "${project.id.id} is public: a deploy key is for a private repo" }
        validate(project)
        descriptors.writeProjectJson(project)
        if (project.gitRepo.private) {
            deployKeys.write(project.id, deployKey ?: generateDeployKey())
        }
    }

    override fun getDeployKey(id: ProjectId): String? =
        if (descriptors.getProjectInfo(id).gitRepo.private) deployKeys.publicKey(id) else null

    override fun rotateDeployKey(id: ProjectId): String {
        require(descriptors.getProjectInfo(id).gitRepo.private) { "${id.id} is public: it has no deploy key" }
        deployKeys.write(id, generateDeployKey())
        return deployKeys.publicKey(id)
    }

    override fun updateProject(project: Project) {
        val oldProject = descriptors.getProjectInfo(project.id)
        require(oldProject.gitRepo.url == project.gitRepo.url) { "gitRepo URL is not allowed to be changed: new ${project.gitRepo.url} old ${oldProject.gitRepo.url}" }
        validate(project)

        descriptors.writeProjectJson(project)
    }

    override fun deleteProject(id: ProjectId) {
        deployKeys.deleteIfExists(id)
        descriptors.deleteIfExists(id)
    }

    override fun getRunLogs(id: ProjectId): String {
        descriptors.requireProjectExists(id)
        return """
    2023-05-15 11:49:40.109 [main] INFO com.github.mvysny.vaadinboot.VaadinBoot - Starting App
    2023-05-15 11:49:40.195 [main] INFO com.github.mvysny.vaadinboot.Env - Vaadin production mode is on: jar:file:/app/lib/app.jar!/META-INF/VAADIN/config/flow-build-info.json contains '"productionMode": true'
    2023-05-15 11:49:40.622 [main] INFO com.github.mvysny.vaadinboot.Env - WebRoot is served from jar:file:/app/lib/app.jar!/webapp
    2023-05-15 11:49:46.417 [main] INFO com.vaadin.flow.server.startup.ServletDeployer - Skipping automatic servlet registration because there is already a Vaadin servlet with the name com.vaadin.flow.server.VaadinServlet-3701eaf6
    
    
    =================================================
    Started in PT6.718S. Running on Java Eclipse Adoptium 17.0.6, OS amd64 Linux 5.15.0-71-generic
    Please open http://localhost:8080/ in your browser.
    =================================================
    
    Press ENTER or CTRL+C to shutdown
    No stdin available. press CTRL+C to shutdown
    2023-05-22 21:04:15.328 [qtp473581465-15] INFO com.vaadin.flow.server.DefaultDeploymentConfiguration - Vaadin is running in production mode.
        """.trim()
    }

    override fun getRunMetrics(id: ProjectId): ResourcesUsage {
        descriptors.requireProjectExists(id)
        return ResourcesUsage(
            Random.nextInt(64, 256),
            Random.nextFloat()
        )
    }

    override val builder: BuilderClient = object : BuilderClient {
        override fun build(id: ProjectId) {
        }

        override fun getBuildLog(
            id: ProjectId,
            buildNumber: Int
        ): String {
            descriptors.requireProjectExists(id)
            return "Dummy build log"
        }

        override fun getLastBuilds(id: ProjectId): List<Build> {
            descriptors.requireProjectExists(id)
            return listOf(
                Build(
                    1,
                    Duration.ofMinutes(3),
                    Duration.ofMinutes(5),
                    Instant.now(),
                    BuildResult.BUILDING
                )
            )
        }

        override fun getCurrentlyBeingBuilt(): Set<ProjectId> = setOf()
        override fun getQueue(): Set<ProjectId> = setOf()
        private var shuttingDown = false
        override fun isShuttingDown(): Boolean = shuttingDown
        override fun initiateShutdown() {
            shuttingDown = true
        }
    }

    override fun getConfig(): Config = cfg
    override fun restartContainers(id: ProjectId) {}

    /**
     * Each project's last slug that [deploy] took, read whole.
     */
    public val deployedSlugs: MutableMap<ProjectId, ByteArray> = ConcurrentHashMap()

    override fun deploy(id: ProjectId, slug: InputStream) {
        descriptors.requireProjectExists(id)
        deployedSlugs[id] = slug.readBytes()
    }

    override fun startBuild(id: ProjectId): BuildSettings {
        descriptors.requireProjectExists(id)
        return BuildSettings(cfg.buildResources, cfg.buildTimeoutMinutes, "docker.io/gliderlabs/herokuish:fake")
    }
    override fun getMainDomainDeployURL(id: ProjectId): String = "https://${id.id}.${cfg.hostDNS}"

    override fun close() {}

    override val features: ClientFeatures
        get() = ClientFeatures(
            supportsPrivateRepos = true,
            supportsCustomDomains = true,
            supportsHttpsOnCustomDomains = true,
            supportedServices = EnumSet.allOf(ServiceType::class.java)
        )

    override val description: String
        get() = "Fake"
}
