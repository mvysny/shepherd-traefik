package com.github.mvysny.shepherd.web.backend

import com.github.mvysny.shepherd.web.backend.containers.InMemoryRuntimeContainerSystem
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.random.Random
import kotlin.test.expect

/**
 * Builds a local git repo, served by `git daemon`, on the local Docker daemon, as the box does, with a
 * stand-in for herokuish:
 * Debian with a `/build` that copies the checkout to `/app`, or fails when the repo holds `fail`.
 */
class BuildWorkerTest {
    companion object {
        private val suffix = Random.nextInt(0, Int.MAX_VALUE).toString(16)
        private val image = "shepherd-test-herokuish-$suffix"

        @BeforeAll @JvmStatic fun buildImage() {
            val dockerfile = """
                FROM debian:stable-slim
                RUN printf '#!/bin/sh\nset -e\necho "fake build of $(cat /tmp/app/name)"\n[ ! -e /tmp/app/fail ] || { echo failing as asked; exit 1; }\nmkdir -p /app\ncp -r /tmp/app/. /app/\ncat /tmp/env/* > /app/env-seen\n' > /build && chmod +x /build
            """.trimIndent()
            exec(listOf("docker", "build", "-t", image, "-"), dockerfile.byteInputStream())
        }

        @AfterAll @JvmStatic fun removeImage() {
            exec("docker", "rmi", "-f", image)
            runCatching { exec("docker", "network", "rm", network) }  // none when no test built
        }

        private val network = "shepherd-test-$suffix.int"
    }

    private val project = fakeProject.copy(id = ProjectId("shepherd-test-$suffix"), build = BuildSpec(mapOf("SECRET" to "canary-5d1e")))
    private val id = project.id
    private val containers = InMemoryRuntimeContainerSystem().apply { herokuishImage = image }
    private lateinit var root: Path
    private lateinit var repo: Path
    private lateinit var fs: LocalFS
    private val builds get() = fs.stateFolder.builds
    private val mails = mutableListOf<Mail>()
    private lateinit var worker: BuildWorker

    private fun git(vararg args: String): String =
        exec("git", "-C", repo.toString(), "-c", "user.name=Test", "-c", "user.email=test@vaadin.com", *args).trim()

    private fun commit(file: String, content: String?) {
        if (content == null) (repo / file).deleteExisting() else (repo / file).writeText(content)
        git("add", "-A")
        git("commit", "-q", "-m", "change $file")
    }

    @BeforeEach fun setup(@TempDir root: Path) {
        this.root = root
        repo = (root / "repo").createDirectories()
        git("init", "-q", "-b", "master")
        (repo / "pom.xml").writeText("<project/>")
        commit("name", "hello")
        fs = LocalFS(root / "config.json", StateFolder(root / "state"))
        JsonUtils.saveToFile(Config(10240, Resources(512, 1f), Resources(1024, 1f), 15, "v-herd.app", "mavi@vaadin.com"), fs.configFile)
        val p = project.copy(gitRepo = GitRepo("git://127.0.0.1:${serveRepo()}/repo", "master"))
        fs.stateFolder.projects.writeProjectJson(p)
        containers.createProject(p)
        worker = BuildWorker(fs, containers, { mails += it }, "shepherd-test-$suffix-build", network)
    }

    private var daemon: Process? = null

    /**
     * Serves [repo] with `git daemon` on 127.0.0.1, since a project takes only a remote repo; returns
     * the port once it answers.
     */
    private fun serveRepo(): Int {
        val port = ServerSocket(0).use { it.localPort }
        daemon = ProcessBuilder("git", "daemon", "--reuseaddr", "--listen=127.0.0.1", "--port=$port", "--export-all",
            "--base-path=$root", root.toString())
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        repeat(50) {
            if (runCatching { Socket("127.0.0.1", port).close() }.isSuccess) return port
            Thread.sleep(100)
        }
        error("git daemon didn't answer on $port within 5 s")
    }

    @AfterEach fun cleanup() {
        daemon?.apply { destroy(); waitFor() }
        exec("docker", "volume", "rm", "--force", "cache-${id.id}")
    }

    /** [file] in the slug the last deploy took. */
    private fun slugFile(file: String): String {
        val tar = (root / "slug.tar").apply { writeBytes(containers.slugs[id]!!) }
        return exec("tar", "-xOf", tar.toString(), "app/$file")
    }

    @Test fun changeListener() {
        var changes = 0
        val registration = worker.addChangeListener { changes++ }
        worker.build(id)
        expect(1) { changes }
        worker.build(id)
        expect(1, "already queued") { changes }
        worker.cancel(id)
        expect(2) { changes }
        worker.runBuild(id)
        expect(5, "its first record, its last, and its end") { changes }
        worker.initiateShutdown()
        expect(6) { changes }

        registration.close()
        worker.build(id)
        expect(6) { changes }
    }

    @Test fun aListenerSeesTheBuildWithItsRecord() {
        val seen = mutableListOf<String>()
        worker.addChangeListener {
            seen += "${worker.getCurrentlyBeingBuilt().joinToString { it.id }}: ${builds.records(id).lastOrNull()?.result}"
        }
        worker.runBuild(id)
        expect(listOf("${id.id}: BUILDING", "${id.id}: SUCCESS", ": SUCCESS")) { seen }
    }

    @Test fun buildDeployFailFix() {
        worker.runBuild(id)
        val first = builds.records(id).single()
        expect(BuildResult.SUCCESS) { first.result }
        expect(git("rev-parse", "HEAD")) { first.sha }
        expect("hello") { slugFile("name") }
        expect("canary-5d1e") { slugFile("env-seen") }
        expect(true) { id in containers.running }
        val log = builds.getBuildLog(id, 1)
        expect(true, log) { log.contains("Buildpack: https://github.com/heroku/heroku-buildpack-java#v84") }
        expect(true, log) { log.contains("fake build of hello") }
        expect(false, log) { log.contains("canary-5d1e") }
        // the cache made and capped before the build mounted it
        expect(true) { id in containers.buildCaches }
        expect(true, log) { log.contains("its cache capped at 3 GB") }
        expect(listOf()) { mails }
        expect(setOf()) { worker.getCurrentlyBeingBuilt() }

        commit("fail", "")
        worker.runBuild(id)
        expect(BuildResult.FAILURE) { builds.records(id).last().result }
        expect(true) { builds.getBuildLog(id, 2).contains("failing as asked") }
        expect("[v-herd.app] ${id.id}: build #2 failed") { mails.single().subject }
        expect(setOf("mavi@vaadin.com")) { mails.single().to }

        commit("fail", null)
        worker.runBuild(id)
        worker.runBuild(id)
        expect(listOf(BuildResult.FAILURE, BuildResult.SUCCESS, BuildResult.SUCCESS)) { builds.records(id).map { it.result } }
        expect(listOf("[v-herd.app] ${id.id}: build #2 failed", "[v-herd.app] ${id.id}: build #3 is fixed")) { mails.map { it.subject } }
    }

    @Test fun pollQueuesWhatMoved() {
        worker.poll()
        expect(setOf(id)) { worker.getQueue() }  // never built
        expect(id) { worker.takeNext() }
        worker.runBuild(id)
        worker.poll()
        expect(setOf()) { worker.getQueue() }
        commit("name", "moved")
        worker.poll()
        expect(setOf(id)) { worker.getQueue() }
    }

    /** As [Projects.delete] does it: the descriptor, then the build, then its folder. */
    @Test fun deletedWhileItBuilt() {
        containers.beforeImport = {
            fs.stateFolder.projects.deleteIfExists(id)
            builds.deleteAll(id)
            throw java.io.IOException("killed")
        }
        worker.runBuild(id)
        expect(false) { (builds.folder / id.id).exists() }
        expect(listOf()) { mails }
        expect(setOf()) { worker.getCurrentlyBeingBuilt() }
    }

    @Test fun aFailedBuildIsNotRetriedUntilTheBranchMoves() {
        commit("fail", "")
        worker.runBuild(id)
        worker.poll()
        expect(setOf()) { worker.getQueue() }
    }

    @Test fun noBuildFile() {
        commit("pom.xml", null)
        worker.runBuild(id)
        expect(BuildResult.FAILURE) { builds.records(id).single().result }
        val log = builds.getBuildLog(id, 1)
        expect(true, log) { log.contains("no pom.xml, build.gradle or build.gradle.kts") }
    }

    @Test fun recoverAbortsTheBuildARestartCutOff() {
        builds.write(id, BuildRecord(1, 1000, BuildResult.BUILDING))
        worker.recover()
        expect(BuildResult.ABORTED) { builds.records(id).single().result }
        worker.poll()
        expect(setOf(id)) { worker.getQueue() }  // built again
    }

    @Test fun buildOfNoProjectRecordsNothing() {
        fs.stateFolder.projects.deleteIfExists(id)
        assertThrows<NoSuchProjectException> { worker.runBuild(id) }
        expect(false) { (builds.folder / id.id).exists() }
        expect(setOf()) { worker.getCurrentlyBeingBuilt() }
    }

    /**
     * A private repo clones over SSH with its deploy key. No forge has the key, so sign-in fails, after
     * ssh checked the forge's host key against the pinned ones. Needs the network.
     */
    @Test fun hostKeysArePinned() {
        fun lsRemote(url: String): String {
            val p = project.copy(gitRepo = GitRepo(url, "master", private = true))
            fs.stateFolder.deployKeys.write(id, DeployKey.generate("test"))
            return try { worker.lsRemote(p); "" } catch (e: ExecException) { e.output }
        }
        val github = lsRemote("git@github.com:mvysny/vaadin-boot-example-gradle.git")
        expect(true, github) { github.contains("Permission denied (publickey)") }
        val gitlab = lsRemote("git@gitlab.vaadin.com:vaadin/no-such-repo.git")
        expect(true, gitlab) { gitlab.contains("Permission denied (publickey)") }
        val bitbucket = lsRemote("git@bitbucket.org:mvysny/no-such-repo.git")
        expect(true, bitbucket) { bitbucket.contains("Host key verification failed") }
    }

    @Test fun buildpackOf() {
        val app = (root / "app").createDirectories()
        (app / "build.gradle.kts").writeText("")
        expect("https://github.com/heroku/heroku-buildpack-gradle#v51") { BuildWorker.buildpackOf(app) }
        (app / ".env").writeText("export BUILDPACK_URL=https://example.com/bp\n")
        expect(null) { BuildWorker.buildpackOf(app) }
    }
}
