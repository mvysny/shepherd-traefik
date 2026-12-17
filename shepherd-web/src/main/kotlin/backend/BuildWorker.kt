package com.github.mvysny.shepherd.web.backend

import com.github.mvysny.shepherd.web.backend.containers.RuntimeContainerSystem
import org.slf4j.LoggerFactory
import org.zeroturnaround.exec.ProcessExecutor
import java.io.IOException
import java.lang.ProcessBuilder.Redirect
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread
import kotlin.io.path.*

/**
 * Runs the box's builds, one at a time, on a thread of its own. Every five minutes it asks each project's forge for its branch's head, and queues a build where that isn't
 * the commit of the project's last finished build; it builds its queue oldest first. The queue, the
 * build under way and a shutdown live in this object alone, so they end with the process; the builds'
 * records and logs are [BuildFolder]'s. The web admin runs exactly one:
 *
 * ```
 * val builder = BuildWorker(fs, containers, mail).start()
 * builder.build(id)
 * builder.close()   // the build under way dies with it, and is built again at the next start
 * ```
 *
 * One never started only queues, and touches no Docker: the web admin's dev mode runs one so.
 *
 * [addChangeListener] follows the builder: the queue, the build under way and its record, a shutdown.
 *
 * A build clones the branch, runs herokuish's `/build` in a fresh container [container], capped at
 * [Config.buildResources] and cut at [Config.buildTimeoutMinutes], with the project's `cache-<id>`
 * volume as its cache, capped at [Config.buildCacheMb]; the built `/app` becomes the app ([RuntimeContainerSystem.importSlug]). A
 * failed build, and a passed one after a failed one, is mailed to [Project.emailNotificationSendTo].
 *
 * The build runs a repo nobody vetted, with its dependencies: its container mounts nothing but its own
 * cache, holds no deploy key (the clone is the admin's), and sits on [network], a network of its own,
 * which reaches the internet and no app.
 */
class BuildWorker(
    private val fs: LocalFS,
    private val containers: RuntimeContainerSystem,
    private val mail: MailSender?,
    private val container: String = CONTAINER,
    private val network: String = NETWORK,
) : AutoCloseable {
    private val projects get() = fs.stateFolder.projects
    private val builds get() = fs.stateFolder.builds
    private val knownHosts: Path = builds.folder / "known_hosts"
    @Volatile private var stopped = false
    private val worker = thread(start = false, isDaemon = true, name = "build-worker") { loop() }

    /** The builds asked for, oldest first; also the lock over [current] and [shuttingDown]. */
    private val queue = LinkedHashSet<ProjectId>()
    @Volatile private var current: ProjectId? = null
    @Volatile private var shuttingDown = false
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    /**
     * Calls [listener] after each change of [getQueue], [getCurrentlyBeingBuilt] or [isShuttingDown],
     * and after a build's record ([BuildFolder.records]) is written as it starts and as it ends; on
     * the thread that made it: the build thread, or a caller of [build]. It must not block, as the
     * build waits for it. Close the result to remove it:
     *
     * ```
     * val registration = builder.addChangeListener { ui.access { refresh() } }
     * registration.close()
     * ```
     */
    fun addChangeListener(listener: () -> Unit): AutoCloseable {
        listeners += listener
        return AutoCloseable { listeners -= listener }
    }

    private fun fireChanged() {
        for (listener in listeners) {
            try {
                listener()
            } catch (e: Exception) {
                log.warn("A builder listener failed", e)
            }
        }
    }

    /** Clears what a previous run left ([recover]), then starts the thread. */
    fun start(): BuildWorker = apply {
        recover()
        worker.start()
    }

    /**
     * Kills a build the previous run left, which a restart cut off: it is recorded
     * [BuildResult.ABORTED], so the next poll builds it again.
     */
    internal fun recover() {
        cmd(listOf("docker", "rm", "-f", container), 1)
        for (id in projects.getAllProjects()) {
            builds.records(id).filter { it.result == BuildResult.BUILDING }.forEach {
                builds.write(id, it.copy(result = BuildResult.ABORTED))
            }
        }
    }

    private fun loop() {
        var nextPoll = Instant.now()
        while (!stopped) {
            try {
                if (Instant.now() >= nextPoll) {
                    poll()
                    nextPoll = Instant.now() + POLL_INTERVAL
                }
                val id = takeNext()
                if (id == null) Thread.sleep(2000) else runBuild(id)
            } catch (_: InterruptedException) {
                return
            } catch (e: Exception) {
                log.error("The build worker failed, and goes on", e)
            }
        }
    }

    /**
     * Queues a build of [id]; a build already queued stays one.
     * @throws NoSuchProjectException if the project doesn't exist.
     */
    fun build(id: ProjectId) {
        projects.requireProjectExists(id)
        if (synchronized(queue) { queue.add(id) }) fireChanged()
    }

    /**
     * Takes the oldest queued build off the queue as the build under way; null when none is queued
     * or the builds are shut down. One step under the lock, so once [initiateShutdown] returns, no
     * build starts that [getCurrentlyBeingBuilt] doesn't show.
     */
    internal fun takeNext(): ProjectId? = synchronized(queue) {
        if (shuttingDown) return null
        queue.firstOrNull()?.also {
            queue.remove(it)
            current = it
        }
    }

    /**
     * Forgets [id], whose descriptor is gone: takes it off the queue and kills its build under way,
     * which then records nothing.
     */
    fun cancel(id: ProjectId) {
        if (synchronized(queue) { queue.remove(id) }) fireChanged()
        if (current == id) cmd(listOf("docker", "rm", "-f", container), 1)
    }

    /** The builds asked for and not yet started, oldest first; the one under way isn't among them. */
    fun getQueue(): Set<ProjectId> = synchronized(queue) { queue.toSet() }

    /** The build under way, if any: at most one. */
    fun getCurrentlyBeingBuilt(): Set<ProjectId> = setOfNotNull(current)

    /** Whether [initiateShutdown] was called. */
    fun isShuttingDown(): Boolean = shuttingDown

    /** Lets no further build start, until the process ends; the build under way runs to its end. */
    fun initiateShutdown() {
        synchronized(queue) { shuttingDown = true }
        fireChanged()
    }

    /** Queues a build of every project whose branch moved past its last finished build. */
    internal fun poll() {
        for (id in projects.getAllProjects()) {
            if (id in getQueue() || id == current) continue
            try {
                val head = lsRemote(projects.getProjectInfo(id))
                if (head != builds.records(id).lastOrNull { it.isFinished }?.sha) {
                    log.info("${id.id}: its branch is at $head, building")
                    build(id)
                }
            } catch (e: Exception) {
                log.warn("${id.id}: couldn't ask its forge for the branch", e)
            }
        }
    }

    /**
     * Builds [id] and deploys it, recording the build as it starts and once it's over. Blocks until
     * then.
     */
    internal fun runBuild(id: ProjectId) {
        // No fireChanged() yet: a listener would see the build under way beside its last build's
        // outcome. buildAndDeploy fires once it has written the build's first record.
        current = id
        try {
            buildAndDeploy(projects.getProjectInfo(id))
        } finally {
            current = null
            fireChanged()
        }
    }

    private fun buildAndDeploy(project: Project) {
        val id = project.id
        val config = fs.loadConfig()
        val previous = builds.records(id).lastOrNull { it.isFinished }
        var record = BuildRecord(builds.nextNumber(id), Instant.now().toEpochMilli(), BuildResult.BUILDING)
        builds.write(id, record)
        fireChanged()
        val logFile = builds.logFile(id, record.number)
        val tmp = createTempDirectory("build-${id.id}")
        try {
            logFile.say("Building ${id.id} #${record.number}: ${project.gitRepo.branch} of ${project.gitRepo.url}")
            record = record.copy(sha = lsRemote(project))
            builds.write(id, record)
            record = record.copy(sha = clone(project, tmp / "app", logFile))
            slug(project, config, tmp, logFile)
            logFile.say("Deploying ${id.id}: ${formatMb((tmp / "slug.tar").fileSize() / 1024 / 1024)}")
            (tmp / "slug.tar").inputStream().use { containers.importSlug(id, it) }
            containers.restartProject(projects.getProjectInfo(id))
            logFile.say("Deployed ${id.id}")
            record = record.copy(result = BuildResult.SUCCESS)
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            if (!projects.existsProject(id)) {
                // Its deletion killed the build and took its log folder: nothing to say, nowhere to say it.
                log.info("${id.id}: deleted while it built")
                builds.deleteAll(id)
                return
            }
            log.info("${id.id}: build #${record.number} failed", e)
            logFile.say("The build of ${id.id} failed: ${e.message}")
            record = record.copy(result = BuildResult.FAILURE)
        } finally {
            @OptIn(ExperimentalPathApi::class)
            tmp.deleteRecursively()
        }
        record = record.copy(durationMs = Instant.now().toEpochMilli() - record.started)
        if (!projects.existsProject(id)) {
            builds.deleteAll(id)  // deleted while it built
            return
        }
        builds.write(id, record)
        builds.prune(id)
        fireChanged()  // before the mail, which can take a while
        notify(project, config, record, previous)
    }

    /** Clones [project]'s branch into [dir] and returns the commit checked out. */
    private fun clone(project: Project, dir: Path, log: Path): String {
        val repo = project.gitRepo
        val rc = run(listOf("git", "clone", "--depth", "1", "--single-branch", "--branch", repo.branch, repo.url, dir.toString()),
            log, CLONE_MINUTES, gitEnv(project))
        if (rc != 0) throw IOException("git clone failed with exit code $rc")
        return cmd(listOf("git", "-C", dir.toString(), "rev-parse", "HEAD"), 1).trim()
    }

    /**
     * Runs herokuish's `/build` on the checkout in [tmp]`/app`, leaving the built `/app` as
     * [tmp]`/slug.tar`.
     */
    private fun slug(project: Project, config: Config, tmp: Path, log: Path) {
        val id = project.id
        val buildpack = buildpackOf(tmp / "app")
        log.say(if (buildpack == null) "Buildpack: the one the repo names" else "Buildpack: $buildpack")
        val env = (tmp / "env").createDirectories()
        project.build.buildEnv.forEach { (name, value) -> (env / name).writeText(value) }
        exec("tar", "-c", "-f", (tmp / "in.tar").toString(), "-C", tmp.toString(), "--exclude=.git", "app", "env")

        val hostCpus = cmd(listOf("docker", "info", "--format", "{{.NCPU}}"), 1).trim().toFloat()
        val cap = config.buildResources.copy(cpu = minOf(config.buildResources.cpu, hostCpus))
        val minutes = config.buildTimeoutMinutes
        val image = containers.getBuildImage()
        // traefik.enable=false: Traefik sees every container, and logs a portless one as an error.
        // --memory-swap as -m: no swap, so an overrun is killed rather than thrashing. Only until systemd's
        // next reload, which lifts a container's own 0; on the box shepherd.slice holds it (D_swap).
        // The repo's code runs as herokuishuser, which no setuid binary lifts back to root under
        // no-new-privileges; root, herokuish's own, keeps only what it takes to unpack the input, chown
        // the paths to herokuishuser, drop to it and, at the deadline, kill it.
        val command = listOf("docker", "run", "-i", "--name", container, "--label", "traefik.enable=false",
            "--network", network, "--security-opt", "no-new-privileges", "--pids-limit", PIDS_LIMIT.toString(),
            "--cap-drop", "ALL") + BUILD_CAPABILITIES.flatMap { listOf("--cap-add", it) } + listOf(
            "-m", "${cap.memoryMb}m", "--memory-swap", "${cap.memoryMb}m", "--cpus", cap.cpu.toString(),
            "-e", "USER=herokuishuser", "-v", "cache-${id.id}:/tmp/cache") +
                (if (buildpack == null) listOf() else listOf("-e", "BUILDPACK_URL=$buildpack")) +
                listOf(image, "sh", "-c", "tar -x -C /tmp && timeout -k 10 ${minutes * 60} /build >&2 && tar -c -C / app")
        log.say("Building ${id.id} on $image, within ${cap.memoryMb} MB and ${cap.cpu} CPUs, for at most $minutes minutes, " +
                "its cache capped at ${formatMb(config.buildCacheMb)}")
        cmd(listOf("docker", "rm", "-f", container), 1)
        // The weekly prune removes the network whenever no build is on it.
        if (runCatching { cmd(listOf("docker", "network", "inspect", network), 1) }.isFailure) {
            cmd(listOf("docker", "network", "create", network), 1)
        }
        containers.prepareBuildCache(id)
        try {
            val rc = run(command, log, BACKSTOP_MINUTES.toLong(), stdin = tmp / "in.tar", stdout = tmp / "slug.tar")
            if (rc != 0) {
                // No container when Docker couldn't create it, say for a missing image.
                val oom = runCatching { cmd(listOf("docker", "inspect", "-f", "{{.State.OOMKilled}}", container), 1) }
                    .getOrDefault("").trim() == "true"
                throw IOException(when {
                    oom -> "the build ran out of its ${formatMb(cap.memoryMb)}"
                    rc == 124 || rc == 137 -> "the build ran past its $minutes-minute limit"
                    else -> "exit code $rc"
                })
            }
        } finally {
            cmd(listOf("docker", "rm", "-f", container), 1)
        }
    }

    /** The commit at the head of [project]'s branch, as the forge reports it. */
    internal fun lsRemote(project: Project): String {
        val repo = project.gitRepo
        val output = cmd(listOf("git", "ls-remote", repo.url, "refs/heads/${repo.branch}"), 1, gitEnv(project))
        return output.lines().map { it.split('\t') }.firstOrNull { it.size == 2 && it[1] == "refs/heads/${repo.branch}" }?.get(0)
            ?: throw IOException("${repo.url} has no branch ${repo.branch}")
    }

    /** No prompt ever; a private repo goes over SSH with its deploy key, to a pinned host only. */
    private fun gitEnv(project: Project): Map<String, String> {
        val env = mutableMapOf("GIT_TERMINAL_PROMPT" to "0")
        if (project.gitRepo.private) {
            knownHosts.writeText(PINNED_HOST_KEYS)
            val key = fs.stateFolder.deployKeys.keyFile(project.id)
            env["GIT_SSH_COMMAND"] = "ssh -i $key -o IdentitiesOnly=yes -o BatchMode=yes " +
                    "-o StrictHostKeyChecking=yes -o UserKnownHostsFile=$knownHosts"
        }
        return env
    }

    private fun notify(project: Project, config: Config, record: BuildRecord, previous: BuildRecord?) {
        val sender = mail ?: return
        val what = when {
            record.result == BuildResult.FAILURE -> "failed"
            record.result == BuildResult.SUCCESS && previous?.result == BuildResult.FAILURE -> "is fixed"
            else -> return
        }
        val id = project.id.id
        // The project's page, which lists its builds with their logs.
        val link = "https://admin.${config.hostDNS}/project/overview/$id"
        try {
            sender.send(Mail(project.emailNotificationSendTo, "[${config.hostDNS}] $id: build #${record.number} $what",
                "Build #${record.number} of $id $what.\n\nIts log: $link\n"))
        } catch (e: IOException) {
            log.warn("$id: couldn't mail build #${record.number}", e)
        }
    }

    override fun close() {
        if (worker.state == Thread.State.NEW) return
        stopped = true
        worker.interrupt()
        worker.join(Duration.ofSeconds(10))
        cmd(listOf("docker", "rm", "-f", container), 1)
    }

    companion object {
        private val log = LoggerFactory.getLogger(BuildWorker::class.java)

        /** The build's container, at most one on the box. */
        const val CONTAINER: String = "int_build"

        /**
         * The build's network: Docker's bridges keep it from every app's network, and from the admin,
         * which listens on the host's loopback alone (`R_bridge`).
         */
        const val NETWORK: String = "build.int"

        /** What herokuish's root needs of Docker's default capabilities; the rest are dropped. */
        private val BUILD_CAPABILITIES = listOf("CHOWN", "DAC_OVERRIDE", "FOWNER", "FSETID", "KILL", "SETUID", "SETGID")

        /** Tasks, threads included, a build may run: room for Gradle and npm, not for a fork bomb. */
        private const val PIDS_LIMIT = 4096

        /**
         * Kills the build container's `docker run` when it outlasts [Config.buildTimeoutMinutes] by
         * so much that the hang is outside `timeout`'s reach inside it: the image's pull, the tars
         * in and out. The clone has [CLONE_MINUTES] of its own.
         */
        const val BACKSTOP_MINUTES: Int = 60
        private const val CLONE_MINUTES = 10L
        private val POLL_INTERVAL = Duration.ofMinutes(5)

        private const val JAVA_BUILDPACK = "https://github.com/heroku/heroku-buildpack-java#v84"
        private const val GRADLE_BUILDPACK = "https://github.com/heroku/heroku-buildpack-gradle#v51"
        private val BUILDPACK_URL_LINE = "^\\s*(export\\s+)?BUILDPACK_URL=.*".toRegex()

        /**
         * A private repo clones over SSH from GitHub or gitlab.vaadin.com: ssh accepts these host
         * keys and refuses any other host. Where each came from: `D_private_repos`.
         */
        private val PINNED_HOST_KEYS = """
            github.com ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl
            gitlab.vaadin.com ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIHbM3BszeI/p6C1sTc9qE27rOHyaw6QnU8SGo9SN1X7G
        """.trimIndent() + "\n"

        /**
         * The buildpack for the checkout in [app]: null when the repo names its own, since a
         * BUILDPACK_URL in herokuish's environment makes it ignore a `.buildpacks`.
         * @throws IOException if the repo names none and has no Maven or Gradle build.
         */
        internal fun buildpackOf(app: Path): String? = when {
            (app / ".buildpacks").exists() -> null
            (app / ".env").exists() && (app / ".env").readLines().any { BUILDPACK_URL_LINE.matches(it) } -> null
            (app / "pom.xml").exists() -> JAVA_BUILDPACK
            (app / "build.gradle").exists() || (app / "build.gradle.kts").exists() -> GRADLE_BUILDPACK
            else -> throw IOException("no pom.xml, build.gradle or build.gradle.kts, and no buildpack named in .env or .buildpacks")
        }

        /** Appends [line], stamped with the time, to this build log. */
        private fun Path.say(line: String) {
            Files.writeString(this, "${Instant.now()} $line\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND)
        }

        /**
         * Runs [command], its output and errors appended to [log], or [stdout] in place of the
         * output, and returns its exit code.
         * @throws IOException if it runs past [minutes]; it is killed.
         */
        private fun run(command: List<String>, log: Path, minutes: Long, env: Map<String, String> = mapOf(),
                        stdin: Path? = null, stdout: Path? = null): Int {
            val builder = ProcessBuilder(command)
                .redirectError(Redirect.appendTo(log.toFile()))
                .redirectOutput(if (stdout == null) Redirect.appendTo(log.toFile()) else Redirect.to(stdout.toFile()))
            if (stdin != null) builder.redirectInput(stdin.toFile())
            builder.environment().putAll(env)
            val process = builder.start()
            if (!process.waitFor(minutes, TimeUnit.MINUTES)) {
                process.destroyForcibly()
                throw IOException("${command.take(2).joinToString(" ")} ran past $minutes minutes")
            }
            return process.exitValue()
        }

        /**
         * Runs [command] and returns its output, errors included.
         * @throws ExecException if it fails or runs past [minutes].
         */
        private fun cmd(command: List<String>, minutes: Long, env: Map<String, String> = mapOf()): String {
            val result = try {
                ProcessExecutor().command(command).environment(env).readOutput(true)
                    .timeout(minutes, TimeUnit.MINUTES).execute()
            } catch (e: TimeoutException) {
                throw ExecException(command, -1, "ran past $minutes minutes: $e")
            }
            if (result.exitValue != 0) throw ExecException(command, result.exitValue, result.outputString())
            return result.outputString()
        }
    }
}
