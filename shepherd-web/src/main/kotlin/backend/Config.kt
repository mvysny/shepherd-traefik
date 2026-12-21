@file:OptIn(ExperimentalSerializationApi::class)

package com.github.mvysny.shepherd.web.backend

import com.github.mvysny.shepherd.web.backend.containers.DiskCaps
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import java.nio.file.Path
import kotlin.io.path.inputStream

/**
 * @property memoryQuotaMb what every project's runtime memory plus [buildResources] once must fit in
 * ([ProjectMemoryStats.totalQuota]): the machine's memory less the OS, Traefik and the admin, as
 * `install` works it out (D_quota in design/decisions.md).
 * @property maxProjectRuntimeResources how much memory+cpu a project can ask for its runtime.
 * @property buildResources the memory and CPUs of every build, the same for every project: a project
 * can't ask for more or less. [BuildWorker] caps each build's container at it, read as the build
 * starts, so an edit takes effect at the next build.
 * @property buildTimeoutMinutes how long every build may run before it is killed, read as
 * [buildResources] is. At most [MAX_BUILD_TIMEOUT_MINUTES].
 * @property hostDNS where Shepherd is running: apps are published at `https://PROJECTID.hostDNS`.
 * @property adminEmail the one `ADMIN`, created at the web admin's first start with a random
 * password in [StateFolder.adminPassword] (D_admin_login in design/decisions.md).
 * @property googleSSOClientId (Shepherd-Web only): enable Google SSO login and use this client ID. See https://mvysny.github.io/vaadin-google-oauth/ for more details.
 * @property ssoOnlyAllowEmailsEndingWith (Shepherd-Web only): if not null, only e-mails ending with this string are allowed. Example: `@vaadin.com`. If null or empty, all e-mails are allowed.
 * @property dataVolumeMb the cap on each project's `/data`, the same for every project, as are
 * [buildCacheMb] on its build cache and [writableLayerMb] on its app's writable layer: [diskCaps]. Each
 * is set as the app or the build starts, and on every running app as the admin starts. Only ever
 * raised: a folder over a lowered cap fails every write (D_disk_quota in design/decisions.md). The
 * defaults stand for a `config.json` written before the caps.
 * @throws IllegalArgumentException if [buildTimeoutMinutes] is outside 1..[MAX_BUILD_TIMEOUT_MINUTES],
 * or a cap isn't positive.
 */
@Serializable
data class Config(
    val memoryQuotaMb: Int,
    val maxProjectRuntimeResources: Resources,
    val buildResources: Resources,
    val buildTimeoutMinutes: Int,
    val hostDNS: String,
    val adminEmail: String,
    val googleSSOClientId: String? = null,
    val ssoOnlyAllowEmailsEndingWith: String? = null,
    val dataVolumeMb: Int = 1024,
    val buildCacheMb: Int = 3072,
    val writableLayerMb: Int = 1024,
) {
    init {
        require(buildTimeoutMinutes in 1..MAX_BUILD_TIMEOUT_MINUTES) {
            "buildTimeoutMinutes must be 1 to $MAX_BUILD_TIMEOUT_MINUTES but is $buildTimeoutMinutes"
        }
        require(dataVolumeMb > 0 && buildCacheMb > 0 && writableLayerMb > 0) {
            "dataVolumeMb, buildCacheMb and writableLayerMb must be positive but are $dataVolumeMb, $buildCacheMb and $writableLayerMb"
        }
    }

    val diskCaps: DiskCaps get() = DiskCaps(dataVolumeMb, buildCacheMb, writableLayerMb)

    /**
     * Whether [email] ends in [ssoOnlyAllowEmailsEndingWith], case ignored: who may sign in, and who
     * may be made a co-admin, so the box never mails an address outside it (D_build_mail in
     * design/decisions.md).
     */
    fun allowsEmail(email: String): Boolean =
        ssoOnlyAllowEmailsEndingWith == null || email.endsWith(ssoOnlyAllowEmailsEndingWith, ignoreCase = true)

    companion object {
        /**
         * The longest [buildTimeoutMinutes]: ten minutes under [BuildWorker.BACKSTOP_MINUTES], so the
         * image's pull and the tars in and out still fit.
         */
        const val MAX_BUILD_TIMEOUT_MINUTES: Int = BuildWorker.BACKSTOP_MINUTES - 10

        /**
         * Loads the current config file from the filesystem (from [file]).
         */
        fun load(file: Path): Config = file.inputStream().buffered().use { Json.decodeFromStream(it) }
    }
}
