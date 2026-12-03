package com.github.mvysny.shepherd.api

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import org.slf4j.LoggerFactory
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.net.URLEncoder
import java.net.CookieManager
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse
import java.net.http.HttpResponse.BodyHandlers
import java.time.Duration
import java.time.Instant

/**
 * The Jenkins API documentation is offered by Jenkins itself: go to the running
 * Jenkins instance and search the "REST API" link at the bottom of the screen.
 * @property jenkinsUrl the URL where Jenkins can be controlled
 * @property jenkinsUsername username
 * @property jenkinsPassword password
 */
internal class SimpleJenkinsClient @JvmOverloads constructor(
    private val jenkinsUrl: String = "http://localhost:8080",
    private val jenkinsUsername: String = "admin",
    private val jenkinsPassword: String = "admin",
) {
    private val ProjectId.jenkinsJobName: String get() = id
    private val Project.jenkinsJobName: String get() = id.jenkinsJobName

    private val httpClient: HttpClient = HttpClient.newBuilder().apply {
        followRedirects(HttpClient.Redirect.NORMAL)
        cookieHandler(CookieManager())  // Jenkins Crumbs require that the session cookie is preserved between requests
    } .build()

    /**
     * Starts a build manually.
     */
    fun build(id: ProjectId) {
        log.info("Running Jenkins build of ${id.jenkinsJobName}")

        post("job/${id.jenkinsJobName}/build/api/json")
    }

    /**
     * Retrieves a new crumb from Jenkins. This prevents CSRF.
     */
    private fun getCrumb(): JenkinsCrumb {
        val url = URI("$jenkinsUrl/crumbIssuer/api/json")
        val request = url.buildRequest {
            basicAuth(jenkinsUsername, jenkinsPassword)
        }
        return httpClient.exec(request) {
            it.json<JenkinsCrumb>(json)
        }
    }

    private fun HttpRequest.Builder.crumb() {
        getCrumb().applyTo(this)
    }

    internal fun getJobXml(project: Project): String {
        val emailNotificationSendTo = project.emailNotificationSendTo.joinToString(" ")
        // Jenkins runs a script with no #! line as `sh -xe`, which would print every export, the
        // licence key's included, into the build log the admin shows.
        val command = listOf("#!/bin/sh -e") +
                project.build.buildEnv.map { (name, value) -> "export BUILD_ENV_$name=${value.shellQuoted()}" } +
                "set -x" +
                "shepherd-build ${project.id.id}"  // on PATH: shepherd-jenkins' image carries it
        val credentials = if (!project.gitRepo.private) {
            ""
        } else {
            "\n        <credentialsId>${project.id.jenkinsCredentialId.escapeXml()}</credentialsId>"
        }

        // you can get the job XML from e.g. http://localhost:8080/job/beverage-buddy-vok/config.xml
        val xml = """
<?xml version='1.1' encoding='UTF-8'?>
<project>
  <actions/>
  <description>${project.description.escapeXml()}. Web page: ${project.resolveWebpage().escapeXml()}. Owner: ${project.owner.toString().escapeXml()}</description>
  <keepDependencies>false</keepDependencies>
  <properties>
    <jenkins.model.BuildDiscarderProperty>
      <strategy class="hudson.tasks.LogRotator">
        <daysToKeep>3</daysToKeep>
        <numToKeep>-1</numToKeep>
        <artifactDaysToKeep>-1</artifactDaysToKeep>
        <artifactNumToKeep>-1</artifactNumToKeep>
      </strategy>
    </jenkins.model.BuildDiscarderProperty>
  </properties>
  <scm class="hudson.plugins.git.GitSCM" plugin="git">
    <configVersion>2</configVersion>
    <userRemoteConfigs>
      <hudson.plugins.git.UserRemoteConfig>
        <url>${project.gitRepo.url.escapeXml()}</url>$credentials
      </hudson.plugins.git.UserRemoteConfig>
    </userRemoteConfigs>
    <branches>
      <hudson.plugins.git.BranchSpec>
        <name>*/${project.gitRepo.branch.escapeXml()}</name>
      </hudson.plugins.git.BranchSpec>
    </branches>
    <doGenerateSubmoduleConfigurations>false</doGenerateSubmoduleConfigurations>
    <submoduleCfg class="empty-list"/>
    <extensions/>
  </scm>
  <canRoam>true</canRoam>
  <disabled>false</disabled>
  <blockBuildWhenDownstreamBuilding>false</blockBuildWhenDownstreamBuilding>
  <blockBuildWhenUpstreamBuilding>false</blockBuildWhenUpstreamBuilding>
  <triggers>
    <hudson.triggers.SCMTrigger>
      <spec>H/5 * * * *</spec>
      <ignorePostCommitHooks>false</ignorePostCommitHooks>
    </hudson.triggers.SCMTrigger>
  </triggers>
  <concurrentBuild>false</concurrentBuild>
  <builders>
    <hudson.tasks.Shell>
      <command>${command.joinToString("\n").escapeXml()}</command>
      <configuredLocalRules/>
    </hudson.tasks.Shell>
  </builders>
  <publishers>
    <hudson.tasks.Mailer plugin="mailer">
      <recipients>${emailNotificationSendTo.escapeXml()}</recipients>
      <dontNotifyEveryUnstableBuild>false</dontNotifyEveryUnstableBuild>
      <sendToIndividuals>false</sendToIndividuals>
    </hudson.tasks.Mailer>
  </publishers>
  <buildWrappers>
    <hudson.plugins.timestamper.TimestamperBuildWrapper plugin="timestamper"/>
    <hudson.plugins.build__timeout.BuildTimeoutWrapper plugin="build-timeout">
      <strategy class="hudson.plugins.build_timeout.impl.AbsoluteTimeOutStrategy">
        <timeoutMinutes>$JOB_TIMEOUT_MINUTES</timeoutMinutes>
      </strategy>
      <operationList/>
    </hudson.plugins.build__timeout.BuildTimeoutWrapper>
  </buildWrappers>
</project>            
        """.trim()
        return xml
    }

    private fun getJobNames(): Set<String> {
        val url = URI("$jenkinsUrl/api/json?tree=jobs[name]")
        val request = url.buildRequest {
            basicAuth(jenkinsUsername, jenkinsPassword)
        }
        return httpClient.exec(request) { response ->
            val jobs: JenkinsJobNames = response.json<JenkinsJobNames>(json)
            jobs.jobs.map { it.name } .toSet()
        }
    }

    private fun hasJob(id: ProjectId) = getJobNames().contains(id.jenkinsJobName)

    /**
     * Creates a new Jenkins job for given project, or updates existing job if it already exists.
     */
    fun createJob(project: Project) {
        val xml = getJobXml(project)
        if (!hasJob(project.id)) {
            log.info("Creating Jenkins job ${project.jenkinsJobName}")
            post("createItem/api/json?name=${project.jenkinsJobName}", xml) {
                header("Content-type", "text/xml; charset=utf-8")
            }
        } else {
            log.warn("Jenkins job for ${project.id.id} already exists, updating existing instead")
            updateJob(project)
        }
    }

    /**
     * Updates Jenkins job. Fails if the job doesn't exist.
     */
    fun updateJob(project: Project) {
        log.info("Updating Jenkins job ${project.jenkinsJobName}")

        val xml = getJobXml(project)
        post("job/${project.jenkinsJobName}/config.xml/api/json", xml) {
            header("Content-type", "text/xml; charset=utf-8")
        }
    }

    /**
     * Creates or replaces [id]'s credential, [jenkinsCredentialId]: an SSH key with user `git`, in
     * Jenkins' global store, where its job's SCM finds it.
     */
    fun putCredential(id: ProjectId, privateKey: String) {
        val xml = """
<com.cloudbees.jenkins.plugins.sshcredentials.impl.BasicSSHUserPrivateKey plugin="ssh-credentials">
  <scope>GLOBAL</scope>
  <id>${id.jenkinsCredentialId.escapeXml()}</id>
  <description>${id.id.escapeXml()}: the deploy key Shepherd made</description>
  <username>git</username>
  <privateKeySource class="com.cloudbees.jenkins.plugins.sshcredentials.impl.BasicSSHUserPrivateKey${'$'}DirectEntryPrivateKeySource">
    <privateKey>${privateKey.escapeXml()}</privateKey>
  </privateKeySource>
</com.cloudbees.jenkins.plugins.sshcredentials.impl.BasicSSHUserPrivateKey>
        """.trim()
        if (hasCredential(id)) {
            log.info("Updating Jenkins credential ${id.jenkinsCredentialId}")
            post("$CREDENTIALS/credential/${id.jenkinsCredentialId}/config.xml", xml) {
                header("Content-type", "application/xml; charset=utf-8")
            }
        } else {
            log.info("Creating Jenkins credential ${id.jenkinsCredentialId}")
            post("$CREDENTIALS/createCredentials", xml) {
                header("Content-type", "application/xml; charset=utf-8")
            }
        }
    }

    fun hasCredential(id: ProjectId): Boolean = try {
        get("$CREDENTIALS/credential/${id.jenkinsCredentialId}/api/json") {}
        true
    } catch (e: FileNotFoundException) {
        log.debug("No Jenkins credential ${id.jenkinsCredentialId}", e)
        false
    }

    /**
     * Deletes [id]'s credential; does nothing if there's none.
     */
    fun deleteCredentialIfExists(id: ProjectId) {
        if (hasCredential(id)) {
            log.info("Deleting Jenkins credential ${id.jenkinsCredentialId}")
            post("$CREDENTIALS/credential/${id.jenkinsCredentialId}/doDelete")
        }
    }

    private fun post(path: String, body: String? = null, block: HttpRequest.Builder.()->Unit = {}) {
        val url = URI("$jenkinsUrl/$path")
        val request = url.buildRequest {
            POST(if (body == null) BodyPublishers.noBody() else BodyPublishers.ofString(body))
            block()
            basicAuth(jenkinsUsername, jenkinsPassword)
            // crumbFlag=true is necessary: https://serverfault.com/questions/990224/jenkins-server-throws-403-while-accessing-rest-api-or-using-jenkins-java-client/1131973
            crumb()
        }
        httpClient.exec(request) {}
    }

    /**
     * Deletes Jenkins job for given project, and its workspace, the last checkout, with the
     * workspace's `@tmp` sibling. Does nothing if the job doesn't exist - logs a warning log instead.
     *
     * All ongoing builds of the project are automatically canceled.
     *
     * The function returns only after all the builds are canceled and the project is deleted.
     *
     * ## Implementation notes
     * Both are wiped first, while the job can still name them: Jenkins' delete keeps them
     * (`R_jenkins_image`). `@tmp` is where a private repo's clone keeps its key while it runs, and
     * no REST call removes it, so a script does. A build caught checking out at that moment may
     * write a few files back before the delete cancels it.
     */
    fun deleteJobIfExists(id: ProjectId) {
        if (!hasJob(id)) {
            log.warn("Jenkins job ${id.jenkinsJobName} doesn't exist, not deleting Jenkins job")
            return
        }

        log.info("Deleting Jenkins job ${id.jenkinsJobName}. This also cancels all ongoing builds of this project.")
        post("job/${id.jenkinsJobName}/doWipeOutWorkspace")
        runScript("""
            def j = jenkins.model.Jenkins.get()
            def ws = j.getWorkspaceFor(j.getItemByFullName('${id.jenkinsJobName}'))
            hudson.slaves.WorkspaceList.tempDir(ws).deleteRecursive()
        """.trimIndent())
        // deletes the job (=project in Jenkins terminology), canceling any ongoing builds of this job.
        post("job/${id.jenkinsJobName}/doDelete/api/json")
    }

    /**
     * Runs the Groovy [script] in Jenkins' script console, `/scriptText`, and returns what it printed.
     * @throws IOException if the script fails: the console answers 200 with its stack trace, so a
     * script that ends without one prints a marker this checks for.
     */
    internal fun runScript(script: String): String {
        val url = URI("$jenkinsUrl/scriptText")
        val form = "script=" + URLEncoder.encode("$script\nprint '$SCRIPT_DONE'", Charsets.UTF_8)
        val request = url.buildRequest {
            POST(BodyPublishers.ofString(form))
            header("Content-type", "application/x-www-form-urlencoded")
            basicAuth(jenkinsUsername, jenkinsPassword)
            crumb()
        }
        val output = httpClient.send(request, BodyHandlers.ofString()).checkOk().body()
        if (!output.endsWith(SCRIPT_DONE)) {
            throw IOException("Jenkins' script failed: $output")
        }
        return output.removeSuffix(SCRIPT_DONE)
    }

    /**
     * Jenkins will enter into the "quiet down" mode which prevents any new builds from taking place.
     * Done by sending a POST request with optional `reason` query parameter.
     * You can also send another request to this URL to update the reason.
     */
    fun quietDown() {
        // documentation: https://ci.jenkins.io/api/
        post("quietDown")
    }

    /**
     * Jenkins will cancel the "quiet down" mode.
     */
    fun cancelQuietDown() {
        // documentation: https://ci.jenkins.io/api/
        post("cancelQuietDown")
    }

    /**
     * On environments where Jenkins can restart itself (such as when Jenkins is installed as a Windows service), POSTing to this URL will start the restart sequence once no jobs are running.
     * (Pipeline builds may prevent Jenkins from restarting for a short period of time in some cases, but if so, they will be paused at the next available opportunity and then resumed after Jenkins restarts.)
     */
    fun safeRestart() {
        // documentation: https://ci.jenkins.io/api/
        post("safeRestart")
    }

    /**
     * Shutdown jenkins
     */
    fun exit() {
        // https://wiki.jenkins-ci.org/display/JENKINS/Administering+Jenkins
        post("exit")
    }

    /**
     * Restarts jenkins.
     */
    fun restart() {
        // https://wiki.jenkins-ci.org/display/JENKINS/Administering+Jenkins
        post("restart")
    }

    /**
     * Reload the configuration.
     */
    fun reload() {
        // https://wiki.jenkins-ci.org/display/JENKINS/Administering+Jenkins
        post("reload")
    }

    /**
     * Returns the current build queue. This does not include projects that are currently being built.
     */
    fun getQueue(): Set<ProjectId> {
        // https://ci.jenkins.io/queue/api/
        val queue: JenkinsQueue = get("queue/api/json?tree=items[task[name]]") {
            it.json<JenkinsQueue>(json)
        }
        val jobNames = queue.items.map { it.task.name } .toSet()
        return jobNames.map { ProjectId(it) } .toSet()
    }

    private fun <T> get(path: String, responseBlock: (HttpResponse<InputStream>) -> T): T {
        val url = URI("$jenkinsUrl/$path")
        val request = url.buildRequest {
            basicAuth(jenkinsUsername, jenkinsPassword)
        }
        return httpClient.exec(request, responseBlock)
    }

    /**
     * Returns projects currently being built.
     */
    fun getBuildExecutorStatus(): Set<ProjectId> {
        // https://ci.jenkins.io/computer/api/
        val computers: JenkinsComputers = get("computer/api/json?tree=computer[executors[currentExecutable[fullDisplayName]]]") {
            it.json<JenkinsComputers>(json)
        }
        val executors = computers.computer.flatMap { it.executors }
        return executors.mapNotNull { it.currentExecutable?.pid } .toSet()
    }

    companion object {
        @JvmStatic
        private val log = LoggerFactory.getLogger(SimpleJenkinsClient::class.java)

        private fun String.escapeXml(): String = this
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("'", "&apos;")

        /** One shell word, whatever the value holds: `it's` → `'it'\''s'`. */
        private fun String.shellQuoted(): String = "'" + replace("'", "'\\''") + "'"

        /**
         * Checks whether a full Jenkins project rebuild is necessary after changes in the project config file.
         */
        fun needsProjectRebuild(newProject: Project, oldProject: Project): Boolean =
            newProject.build.buildEnv != oldProject.build.buildEnv ||
                    newProject.gitRepo != oldProject.gitRepo ||
                    // if the project fails to build, new owner needs to know.
                    newProject.owner != oldProject.owner

        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

        /** The credentials plugin's REST API, on Jenkins' own store's global domain. */
        private const val CREDENTIALS = "credentials/store/system/domain/_"

        /** What [runScript]'s script prints last, once nothing failed. */
        private const val SCRIPT_DONE = "shepherd-script-done"

        /**
         * Jenkins aborts every job after this long: a backstop for a hang outside the build
         * container, such as the clone or the deploy. The build itself is cut sooner, at
         * [Config.buildTimeoutMinutes], inside its container.
         *
         * ## Implementation notes
         * Not Jenkins' timeout alone: an abort kills the `docker` client, which forwards the signal
         * to the build container's PID 1, which ignores it, so the build runs on until Jenkins
         * escalates to KILL. And a job's XML is rewritten only when its project is saved, so an
         * edited `config.json` would not reach it.
         */
        const val JOB_TIMEOUT_MINUTES: Int = 60
    }

    /**
     * Returns all jenkins jobs (=projects).
     */
    fun getJobsOverview(): List<JenkinsJob> {
        // API description: http://localhost:8080/api/
        // get all jobs: http://localhost:8080/api/json?pretty=true
        // very detailed info, NOT RECOMMENDED for production use: http://localhost:8080/api/json?pretty=true&depth=2
        // full URL: http://localhost:8080/api/json?tree=jobs[name,lastBuild[number,result,timestamp,duration,estimatedDuration]]
        return get("api/json?tree=jobs[name,lastBuild[number,result,timestamp,duration,estimatedDuration]]") {
            it.json<JenkinsJobs>(json).jobs
        }
    }

    /**
     * Returns the last 30 builds for given project [id]. The builds are sorted by [JenkinsBuild.number] ascending.
     * @throws java.io.FileNotFoundException if the project doesn't exist.
     */
    fun getLastBuilds(id: ProjectId): List<JenkinsBuild> {
        // general project info: http://localhost:8080/job/vaadin-boot-example-gradle/api/json?depth=2
        // http://localhost:8080/job/vaadin-boot-example-gradle/api/json?tree=builds[number,result,timestamp,duration,estimatedDuration]
        val builds: List<JenkinsBuild> = get("job/${id.jenkinsJobName}/api/json?tree=builds[number,result,timestamp,duration,estimatedDuration]") {
            it.json<JenkinsBuilds>(json).builds
        }
        return builds.sortedBy { it.number } .takeLast(30)
    }

    fun getBuildConsoleText(id: ProjectId, buildNumber: Int): String {
        // e.g. http://localhost:8080/job/vaadin-boot-example-gradle/27/consoleText
        val url = URI("$jenkinsUrl/job/${id.jenkinsJobName}/$buildNumber/logText/progressiveText")
        val request = url.buildRequest {
            basicAuth(jenkinsUsername, jenkinsPassword)
        }
        return httpClient.send(request, BodyHandlers.ofString())
            .checkOk()
            .body()
    }

    fun isQuietingDown(): Boolean {
        val status = get("api/json?tree=quietingDown") { it.bodyAsString() }
        val e: JsonObject = json.parseToJsonElement(status) as JsonObject
        return (e["quietingDown"] as JsonPrimitive).boolean
    }

    /**
     * Checks whether Jenkins is fully stopped: it is quieting down and there are
     * no ongoing builds. If this function returns true, it is safe to stop or restart Jenkins.
     */
    fun isFullyStopped() = isQuietingDown() && getBuildExecutorStatus().isEmpty()
}

/**
 * The Jenkins credential a private project's job clones with, `deploy-<id>`: derived from the id,
 * never typed, so a project can't name another's.
 */
internal val ProjectId.jenkinsCredentialId: String get() = "deploy-$id"

@Serializable
internal data class JenkinsJobs(
    val jobs: List<JenkinsJob>
)

/**
 * A Jenkins job (=project); [name] equals to [ProjectId.id].
 */
@Serializable
internal data class JenkinsJob(
    val name: String,
    val lastBuild: JenkinsBuild?
)

@Serializable
internal data class JenkinsJobNames(
    val jobs: List<JenkinsJobName>
)

@Serializable
internal data class JenkinsQueue(val items: List<JenkinsQueueItem>)
@Serializable
internal data class JenkinsQueueItem(val task: JenkinsJobName)
@Serializable
internal data class JenkinsComputers(val computer: List<JenkinsComputer>)
@Serializable
internal data class JenkinsComputer(val executors: List<JenkinsExecutor>)
@Serializable
internal data class JenkinsExecutor(val currentExecutable: FreeStyleBuild? = null)

/**
 * @property fullDisplayName something like "vaadin-boot-example-gradle #15"
 */
@Serializable
internal data class FreeStyleBuild(val fullDisplayName: String) {
    val pid: ProjectId get() {
        val parts = fullDisplayName.splitByWhitespaces()
        return ProjectId(parts[0])
    }
}

/**
 * A Jenkins job (=project); [name] equals to [ProjectId.id].
 */
@Serializable
internal data class JenkinsJobName(
    val name: String
)

@Serializable
internal data class JenkinsBuilds(
    val builds: List<JenkinsBuild>
)

/**
 * @property number the build number, starts at 1, second build is number 2, etc.
 * @property result the build result. jenkins passes in null when the project is still building.
 * @property timestamp when the project started to build. Millis since epoch.
 * @property duration build duration, in millis.
 * @property estimatedDuration build estimated duration, in millis.
 */
@Serializable
internal data class JenkinsBuild(
    val number: Int,
    val result: BuildResult = BuildResult.BUILDING,
    val timestamp: Long,
    val duration: Long,
    val estimatedDuration: Long
) {
    fun toBuild(): Build = Build(number, Duration.ofMillis(duration), Duration.ofMillis(estimatedDuration), Instant.ofEpochMilli(timestamp), result)
}

@Serializable
internal data class JenkinsCrumb(
    val crumb: String,
    val crumbRequestField: String
) {
    fun applyTo(r: HttpRequest.Builder) {
        r.header(crumbRequestField, crumb)
    }
}
