@file:OptIn(ExperimentalSerializationApi::class)

package com.github.mvysny.shepherd.api

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import java.nio.file.Path
import kotlin.io.path.inputStream

/**
 * @property memoryQuotaMb The max memory for running projects and their builds: the machine memory minus
 * Traefik and the web admin, minus the OS (say 200mb). Jenkins counts inside [buildResources].
 * @property maxProjectRuntimeResources how much memory+cpu a project can ask for its runtime.
 * @property buildResources the memory and CPUs of every build, the same for every project: a project
 * can't ask for more or less. The admin caps Jenkins' container at it, the build and Jenkins
 * together, as each build starts ([ShepherdClient.startBuild]), so an edit takes effect at the next
 * build.
 * @property buildTimeoutMinutes how long every build may run before it is killed, read as
 * [buildResources] is. At most [MAX_BUILD_TIMEOUT_MINUTES].
 * @property hostDNS where Shepherd is running: apps are published at `https://PROJECTID.hostDNS`.
 * @property adminEmail the one `ADMIN`, created at the web admin's first start with a random
 * password in [StateFolder.adminPassword] (D_admin_login in design/decisions.md).
 * @property jenkins where Jenkins is and whom the admin signs in as; the password is
 * [LocalFS.jenkinsPasswordFile].
 * @property googleSSOClientId (Shepherd-Web only): enable Google SSO login and use this client ID. See https://mvysny.github.io/vaadin-google-oauth/ for more details.
 * @property ssoOnlyAllowEmailsEndingWith (Shepherd-Web only): if not null, only e-mails ending with this string are allowed. Example: `@vaadin.com`. If null or empty, all e-mails are allowed.
 * @throws IllegalArgumentException if [buildTimeoutMinutes] is outside 1..[MAX_BUILD_TIMEOUT_MINUTES].
 */
@Serializable
public data class Config(
    val memoryQuotaMb: Int,
    val maxProjectRuntimeResources: Resources,
    val buildResources: Resources,
    val buildTimeoutMinutes: Int,
    val hostDNS: String,
    val adminEmail: String,
    val jenkins: JenkinsConfig = JenkinsConfig(),
    val googleSSOClientId: String? = null,
    val ssoOnlyAllowEmailsEndingWith: String? = null,
) {
    init {
        require(buildTimeoutMinutes in 1..MAX_BUILD_TIMEOUT_MINUTES) {
            "buildTimeoutMinutes must be 1 to $MAX_BUILD_TIMEOUT_MINUTES but is $buildTimeoutMinutes"
        }
    }

    public companion object {
        /**
         * The longest [buildTimeoutMinutes]: ten minutes under the Jenkins job's own timeout, a
         * backstop for a hang outside the build container, so the clone and the deploy still fit.
         */
        public const val MAX_BUILD_TIMEOUT_MINUTES: Int = SimpleJenkinsClient.JOB_TIMEOUT_MINUTES - 10

        /**
         * Loads the current config file from the filesystem (from [file]).
         */
        public fun load(file: Path): Config = file.inputStream().buffered().use { Json.decodeFromStream(it) }
    }
}

@Serializable
public data class JenkinsConfig(
    val url: String = "http://localhost:8080",
    val username: String = "admin",
)
