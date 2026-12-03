@file:OptIn(ExperimentalSerializationApi::class)

package com.github.mvysny.shepherd.api

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import java.io.FileNotFoundException
import java.net.URI
import java.nio.file.Path

/**
 * The Project ID must:
 *
 * * contain at most 54 characters
 * * contain only lowercase alphanumeric characters or '-'
 * * start with an alphanumeric character
 * * end with an alphanumeric character
 */
@Serializable(with = ProjectIdAsStringSerializer::class)
public data class ProjectId(public val id: String) : Comparable<ProjectId> {
    init {
        require(isValid(id)) { "The ID must contain at most 54 characters, it must contain only lowercase alphanumeric characters or '-', it must start and end with an alphanumeric character" }
    }
    public companion object {
        public const val idValidatorPattern: String = "[a-z0-9][a-z0-9\\-]{0,52}[a-z0-9]"
        private val idValidator = idValidatorPattern.toRegex()
        public fun isValid(id: String): Boolean = idValidator.matches(id)
    }

    override fun compareTo(other: ProjectId): Int = id.compareTo(other.id)

    /**
     * Whether the admin plane keeps this id from every project: `admin`, `admin-status`,
     * `admintools`, `jenkins-admin`, any id beginning with `admin` or ending in `-admin`
     * (D_admin_namespace in design/decisions.md).
     */
    val isReserved: Boolean get() = id.startsWith("admin") || id.endsWith("-admin")
}

public object ProjectIdAsStringSerializer : KSerializer<ProjectId> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("ProjectId", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: ProjectId) {
        encoder.encodeString(value.id)
    }

    override fun deserialize(decoder: Decoder): ProjectId = ProjectId(decoder.decodeString())
}

/**
 * Information about the project owner, how to reach him in case the project needs to be modified/misbehaves.
 * A failed build is mailed to [email] ([Project.emailNotificationSendTo]).
 * @property name e.g. `Martin Vysny`
 * @property email e.g. `mavi@vaadin.com`
 */
@Serializable
public data class ProjectOwner(
    val name: String,
    val email: String
) {
    override fun toString(): String = "$name <$email>"
}

/**
 * Resources the app needs, memory and CPU.
 * @property memoryMb max memory in megabytes
 * @property cpu max CPU cores to use. 1 means 1 CPU core to be used.
 */
@Serializable
public data class Resources(
    val memoryMb: Int,
    val cpu: Float
) {
    init {
        // 64 Mb: a floor well below what any JVM app needs, to catch a value given in GB or a typo
        require(memoryMb >= 64) { "Give the process at least 64 Mb: $memoryMb" }
        require(cpu > 0) { "cpu: must be greater than 0 but got $cpu" }
    }
    public companion object {
        @JvmStatic
        public val defaultRuntimeResources: Resources = Resources(memoryMb = 256, cpu = 1f)
    }

    override fun toString(): String = "Memory: $memoryMb MB; CPU: $cpu cores"
}

/**
 * How the project builds: `prod-box/jenkins/shepherd-build` runs a buildpack over its checkout
 * (`D_buildpack` in `design/decisions.md`), capped at [Config.buildResources], the same for every
 * project.
 * @property buildEnv build-time config vars for what a repo must not commit, such as
 * `VAADIN_OFFLINE_KEY`; what it can commit goes in its own `.env`. Each reaches the buildpack as
 * `BUILD_ENV_<name>` in the Jenkins job, then a file in herokuish's env dir, and lands in no image.
 * @throws IllegalArgumentException if a [buildEnv] name isn't a shell variable name.
 */
@Serializable
public data class BuildSpec @JvmOverloads constructor(
    val buildEnv: Map<String, String> = mapOf()
) {
    init {
        buildEnv.keys.forEach { name ->
            require(envVarName.matches(name)) { "build env var '$name': letters, digits and '_' only, not starting with a digit" }
        }
    }
}

private val envVarName = "[A-Za-z_][A-Za-z0-9_]*".toRegex()

/**
 * A git repository: a public one over https, or a [private] one over SSH.
 *
 * ```
 * GitRepo("https://github.com/mvysny/vaadin-boot-example-gradle", "master")
 * GitRepo("git@github.com:mvysny/shepherd-java-client.git", "main", private = true)
 * ```
 *
 * @property url where the project's sources come from
 * @property branch usually `master` or `main`
 * @property private Jenkins clones it with the project's own deploy key ([DeployKey]), which the
 * repo's owner adds on the forge. Neither half of the key is in the descriptor: [StateFolder.deployKeys]
 * holds it.
 * @throws IllegalArgumentException if [private] and [url] disagree: a private repo takes its SSH
 * clone URL, and an SSH URL, which no forge serves without a key, takes a private repo.
 */
@Serializable
public data class GitRepo(
    val url: String,
    val branch: String,
    val private: Boolean = false,
) {
    init {
        require(!url.containsWhitespaces()) { "url '$url' must not contain whitespaces" }
        validateGitUrl(url)
        require(!branch.containsWhitespaces()) { "branch '$branch' must not contain whitespaces" }
        if (private) {
            require(isSshUrl(url)) { "A private repo takes its SSH clone URL, such as git@github.com:owner/repo.git, not '$url'" }
        } else {
            require(!isSshUrl(url)) { "'$url' is an SSH URL, which takes a private repo: Shepherd clones it with a deploy key of the project's own" }
        }
    }

    /**
     * The forge's page where the repo's owner adds a private repo's deploy key, or null for a
     * public repo: [deployKeysPageOf] its [url].
     */
    public val deployKeysPage: String? get() = if (private) deployKeysPageOf(url) else null

    public companion object {
        // https://mirrors.edge.kernel.org/pub/software/scm/git/docs/git-clone.html#URLS
        private val scpLikeSyntaxRegex = "([A-Za-z][A-Za-z0-9+.-]*@)?[A-Za-z][A-Za-z0-9+.-]*:[A-Za-z0-9+.\\-/~]*".toRegex()
        private val sshSchemes = listOf("ssh://", "git+ssh://", "ssh+git://")

        public fun validateGitUrl(url: String) {
            require(url.contains(':'))  { "url '$url' must contain colon (can not be a local path)" }
            if (url.contains("://")) {
                URI.create(url) // don't convert to URL otherwise this would fail: unknown protocol: ssh
            } else {
                require(scpLikeSyntaxRegex.matches(url)) { "url '$url' doesn't have valid scp-like syntax" }
            }
        }

        /**
         * Whether git reaches [url] over SSH: `ssh://git@github.com/owner/repo.git`, or the scp-like
         * `git@github.com:owner/repo.git`.
         */
        public fun isSshUrl(url: String): Boolean =
            sshSchemes.any { url.startsWith(it) } || (!url.contains("://") && scpLikeSyntaxRegex.matches(url))

        /**
         * The forge's page where the owner of the repo at SSH [url] adds its deploy key, or null
         * when [url] isn't an SSH URL. GitHub's for `github.com`, GitLab's for any other host:
         *
         * ```
         * git@github.com:mvysny/foo.git            → https://github.com/mvysny/foo/settings/keys
         * git@gitlab.vaadin.com:vaadin/foo.git     → https://gitlab.vaadin.com/vaadin/foo/-/settings/repository
         * ```
         */
        public fun deployKeysPageOf(url: String): String? {
            if (!isSshUrl(url)) return null
            val (host, path) = sshHostAndPath(url)
            val repo = path.trim('/').removeSuffix(".git")
            return if (host == "github.com") "https://github.com/$repo/settings/keys" else "https://$host/$repo/-/settings/repository"
        }

        /** `git@github.com:owner/repo.git` and `ssh://git@github.com:22/owner/repo.git` → `github.com` to `owner/repo.git`. */
        private fun sshHostAndPath(url: String): Pair<String, String> {
            val scheme = sshSchemes.firstOrNull { url.startsWith(it) }
            return if (scheme != null) {
                val uri = URI.create("ssh://" + url.removePrefix(scheme))
                uri.host to uri.path
            } else {
                val hostAndPath = url.substringAfter('@').split(':', limit = 2)
                hostAndPath[0] to hostAndPath[1]
            }
        }
    }
}

/**
 * Runtime project config.
 * @property resources what resources the project needs for running, memory and CPU. Please try to keep the memory requirements as low as possible, so that we can host as many projects as possible.
 * @property envVars environment variables, e.g. `SPRING_DATASOURCE_URL` to `jdbc:postgresql://liukuri-postgres:5432/postgres`
 * @throws IllegalArgumentException if an [envVars] name contains whitespace or is `PORT`, which
 * Shepherd sets to [PORT] itself.
 */
@Serializable
public data class ProjectRuntime @JvmOverloads constructor(
    val resources: Resources,
    val envVars: Map<String, String> = mapOf()
) {
    init {
        envVars.keys.forEach { key ->
            require(!key.containsWhitespaces()) { "key $key: must not contain whitespaces" }
            require(key != "PORT") { "PORT is set by Shepherd to $PORT, the port the app must listen on" }
        }
    }

    public companion object {
        /**
         * The port every app listens on: the container gets it as `PORT`, and Traefik routes to it.
         */
        public const val PORT: Int = 8080
    }
}

/**
 * @property id the project ID, must be unique.
 * @property description any additional vital information about the project.
 * @property webpage the project home page. If null, use [GitRepo.url]. Call [Project.resolveWebpage] to do this automatically.
 * Useful to have if [GitRepo.url] points to a private Git repo which is not browseable by the browser.
 * @property gitRepo the git repository from where the project comes from
 * @property owner the project owner: a contact person responsible for the project.
 * @property additionalAdmins if not null, lists e-mails of additional project admins. These users are also allowed
 * to fully manage the project, and are also notified of build failures.
 * @property runtime what resources the project needs for running
 * @property build build info
 * @property publication how to publish project over http/https
 * @property additionalServices any additional services the project needs, e.g. additional databases and such.
 */
@Serializable
public data class Project(
    val id: ProjectId,
    val description: String,
    val webpage: String? = null,
    val gitRepo: GitRepo,
    val owner: ProjectOwner,
    val runtime: ProjectRuntime,
    val build: BuildSpec = BuildSpec(),
    val publication: Publication = Publication(),
    val additionalServices: Set<Service> = setOf(),
    var additionalAdmins: Set<String>? = null,
) {
    /**
     * Returns URLs on which this project runs (can be browsed to). E.g. for `vaadin-boot-example-gradle`
     * on the `v-herd.app` host, this returns `https://vaadin-boot-example-gradle.v-herd.app`.
     */
    public fun getPublishedURLs(client: ShepherdClient): List<String> {
        val additionalDomainProtocol = if (publication.https) "https" else "http"
        val mainDomainURL = if (publication.publishOnMainDomain) listOf(client.getMainDomainDeployURL(id)) else listOf()
        return mainDomainURL + publication.additionalDomains.map { "$additionalDomainProtocol://$it" }
    }

    public fun resolveWebpage(): String = webpage ?: gitRepo.url

    public companion object {
        /**
         * Loads [Project] from given JSON [file].
         * @throws java.io.FileNotFoundException Fails if the file doesn't exist.
         */
        @JvmStatic
        public fun loadFromFile(file: Path): Project = try {
            JsonUtils.fromFile(file)
        } catch (e: FileNotFoundException) {
            throw e
        } catch (e: Exception) {
            throw RuntimeException("Failed to load $file", e)
        }

        @JvmStatic
        public fun fromJson(json: String): Project = Json.decodeFromString(json)
    }

    /**
     * Saves this project as a JSON to given [file]. Pretty-prints the JSON by default;
     * override via the [prettyPrint] parameter.
     */
    @JvmOverloads
    public fun saveToFile(file: Path, prettyPrint: Boolean = true) {
        JsonUtils.saveToFile<Project>(this, file, prettyPrint)
    }

    @JvmOverloads
    public fun toJson(prettyPrint: Boolean = false): String = JsonUtils.toJson(this, prettyPrint)

    /**
     * Checks if given user can manage this project: if he can change the project settings, view the project logs
     * and even delete the project.
     */
    public fun canEdit(userEmail: String): Boolean =
        owner.email == userEmail || (additionalAdmins != null && additionalAdmins!!.contains(userEmail))

    public val allAdmins: Set<String> get() = when {
        additionalAdmins == null -> setOf(owner.email)
        else -> setOf(owner.email) + additionalAdmins!!
    }

    /**
     * Whom a failed build is mailed to: the owner and [additionalAdmins], never a commit's author, whose
     * address is whatever the committer typed.
     */
    public val emailNotificationSendTo: Set<String> get() = allAdmins
}

@Serializable
public enum class ServiceType {
    /**
     * A PostgreSQL database. Use the following values to access the database:
     * * JDBC URI: `jdbc:postgresql://postgres-service:5432/postgres`
     * * username: `postgres`
     * * password: `mysecretpassword`.
     * The database is only accessible by your project; no other project has access to the database.
     */
    Postgres
}

@Serializable
public data class Service(
    val type: ServiceType
)

/**
 * The project publication over http/https.
 * @property publishOnMainDomain if true (the default), the project will be published on the main domain as well.
 * Say the main domain is `v-herd.app`, then the project will be accessible at `PROJECT_ID.v-herd.app`
 * (consult [ShepherdClient.getMainDomainDeployURL] for exact address).
 * @property https only affects [additionalDomains]; if the project is published on the main domain then it always uses https.
 * If true, each of [additionalDomains] gets its own Let's Encrypt certificate, and plain http redirects to https.
 * If false, the project is published on [additionalDomains] via plain http only.
 * Useful e.g. when CloudFlare unwraps https for us.
 * @property additionalDomains additional domains to publish to project at. Must not contain the main domain.
 * E.g. `yourproject.com`.
 */
@Serializable
public data class Publication(
    val publishOnMainDomain: Boolean = true,
    val https: Boolean = true,
    val additionalDomains: Set<String> = setOf(),
) {
    init {
        require(publishOnMainDomain || additionalDomains.isNotEmpty()) { "The publication is empty: no DNS domains configured" }
    }
}
