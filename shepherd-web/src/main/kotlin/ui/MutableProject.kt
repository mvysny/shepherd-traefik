package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.shepherd.web.backend.BuildSpec
import com.github.mvysny.shepherd.web.backend.Config
import com.github.mvysny.shepherd.web.backend.GitRepo
import com.github.mvysny.shepherd.web.backend.Project
import com.github.mvysny.shepherd.web.backend.ProjectId
import com.github.mvysny.shepherd.web.backend.ProjectOwner
import com.github.mvysny.shepherd.web.backend.ProjectRuntime
import com.github.mvysny.shepherd.web.backend.Publication
import com.github.mvysny.shepherd.web.backend.Resources
import com.github.mvysny.shepherd.web.backend.Service
import com.github.mvysny.shepherd.web.backend.ServiceType
import com.github.mvysny.shepherd.web.backend.Projects
import com.github.mvysny.shepherd.web.host
import com.github.mvysny.shepherd.web.jsr303Validate
import com.github.mvysny.shepherd.web.security.User
import jakarta.validation.ValidationException
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern
import org.hibernate.validator.constraints.Length
import org.hibernate.validator.constraints.URL
import java.math.BigDecimal

/**
 * An editable version of [Project].
 * @property id The project ID, must be unique. The project will be published and running at https://$host/PROJECT_ID
 * @property description any additional vital information about the project.
 * @property webpage WebPage: the project home page. May be empty, in such case GitRepo URL is considered the home page
 * @property gitRepoURL the git repository from where the project comes from, e.g. `https://github.com/mvysny/vaadin-boot-example-gradle`
 * @property gitRepoBranch usually `master` or `main`
 * @property gitRepoPrivate the repo is private: [GitRepo.private].
 * @property projectOwnerName The project owner name.
 * @property projectOwnerEmail How to reach the project owner in case the project needs to be modified/misbehaves.
 * Shepherd mails the failed builds here.
 * @property runtimeMemoryMb how much memory the project needs for running, in MB. Please try to keep the memory requirements as low as possible, so that we can host as many projects as possible. 256 MB with `-Xmx128m` suits a small Vaadin demo; the user guide's *Memory* (`docs/user/project-settings.md`) has the rest.
 * @property runtimeCpu max CPU cores to use. 1 means 1 CPU core to be used.
 * @property envVars runtime environment variables, e.g. `SPRING_DATASOURCE_URL` to `jdbc:postgresql://liukuri-postgres:5432/postgres`
 * @property dataVolume the app keeps `/data` across builds: [ProjectRuntime.dataVolume].
 * @property buildEnv build-time config vars the repo must not commit, such as the Vaadin licence key `VAADIN_OFFLINE_KEY`; see [BuildSpec.buildEnv].
 * @property publishOnMainDomain if true (the default), the project will be published on the main domain as well.
 * Say the main domain is `v-herd.app`, then the project will be accessible at `PROJECT_ID.v-herd.app`.
 * @property publishAdditionalDomainsHttps only affects additional domains; if the project is published on the main domain then it always uses https.
 * Defaults to true. If false, the project is published on additional domains via plain http.
 * Useful e.g. when CloudFlare unwraps https for us. Ignored if there are no additional domains.
 * @property publishAdditionalDomains additional domains to publish to project at. Must not contain the main domain.
 * E.g. `yourproject.com`. You need to configure your domain DNS record to point to v-herd.app IP address first!
 * @property additionalServices additional services, only accessible by your project. If you enable PostgreSQL, then use the following values to access the database:
 * JDBC URI: `jdbc:postgresql://postgres-service:5432/postgres`, username: `postgres`, password: `mysecretpassword`.
 */
data class MutableProject(
    @field:NotNull
    @field:NotBlank
    @field:Pattern(regexp = ProjectId.ID_VALIDATOR_PATTERN, message = "The ID must contain at most 54 characters, it must contain only lowercase alphanumeric characters or '-', it must start and end with an alphanumeric character")
    // additional validations in ProjectForm
    var id: String?,
    @field:NotNull
    @field:NotBlank
    @field:Length(max = 255)
    var description: String?,
    @field:URL
    @field:Length(max = 255)
    var webpage: String?,
    @field:NotNull
    @field:NotBlank
    @field:Length(max = 255)
    // additional validations in ProjectForm
    var gitRepoURL: String?,
    @field:NotNull
    @field:NotBlank
    @field:Length(max = 255)
    var gitRepoBranch: String?,
    var gitRepoPrivate: Boolean,
    @field:NotNull
    @field:NotBlank
    @field:Length(max = 255)
    var projectOwnerName: String?,
    @field:NotNull
    @field:NotBlank
    @field:Email
    @field:Length(max = 255)
    var projectOwnerEmail: String?,
    @field:NotNull
    var projectAdmins: Set<String>,
    @field:NotNull
    @field:Min(64)
//    @field:Max(1024)  // defined in maxProjectRuntimeResources
    var runtimeMemoryMb: Int,
    @field:NotNull
    @field:DecimalMin("0.1")
    var runtimeCpu: BigDecimal,
    @field:NotNull
    var envVars: Set<NamedVar>,
    var dataVolume: Boolean,
    @field:NotNull
    var buildEnv: Set<NamedVar>,

    var publishOnMainDomain: Boolean,
    var publishAdditionalDomainsHttps: Boolean,
    @field:NotNull
    var publishAdditionalDomains: MutableSet<String>,

    @field:NotNull
    var additionalServices: MutableSet<ServiceType>
) {
    companion object {
        fun newEmpty(owner: User) = MutableProject(
            id = null,
            description = null,
            webpage = null,
            gitRepoURL = null,
            gitRepoBranch = null, // never a guess: a wrong one builds an old branch, and nobody notices
            gitRepoPrivate = false,
            projectOwnerName = owner.name,
            projectOwnerEmail = owner.email,
            projectAdmins = mutableSetOf(),
            runtimeMemoryMb = Resources.defaultRuntimeResources.memoryMb,
            runtimeCpu = Resources.defaultRuntimeResources.cpu.toBigDecimal(),
            envVars = setOf(),
            dataVolume = false,
            buildEnv = setOf(),
            publishOnMainDomain = true,
            publishAdditionalDomainsHttps = true,
            publishAdditionalDomains = mutableSetOf(),
            additionalServices = mutableSetOf()
        )
    }

    /**
     * Validates values in this bean.
     * @throws ValidationException if validation fails.
     */
    fun validate() {
        jsr303Validate(this)
        if (ProjectId(id!!).isReserved) {
            throw ValidationException("Project ID $id is reserved, can not create such project")
        }
        if (publishAdditionalDomains.contains(host)) {
            throw ValidationException("Additional domains must not contain $host")
        }
        if (publishAdditionalDomains.any { it.endsWith(".$host") }) {
            throw ValidationException("Additional domains must not contain *.$host")
        }
        try {
            GitRepo(gitRepoURL!!, gitRepoBranch!!, gitRepoPrivate)
        } catch (e: IllegalArgumentException) {
            throw ValidationException(e.message, e)
        }
        if (envVars.any { it.name == "PORT" }) {
            throw ValidationException("Runtime env var PORT is set by Shepherd to ${ProjectRuntime.PORT}, the port the app must listen on")
        }
    }

    fun toProject(projects: Projects): Project {
        validate()
        val result = Project(
            id = ProjectId(id!!),
            description = description!!,
            webpage = webpage,
            gitRepo = GitRepo(
                gitRepoURL!!,
                gitRepoBranch!!,
                gitRepoPrivate
            ),
            owner = ProjectOwner(projectOwnerName!!, projectOwnerEmail!!),
            runtime = ProjectRuntime(
                resources = Resources(
                    runtimeMemoryMb,
                    runtimeCpu.toFloat()
                ), envVars = envVars.associate { it.name to it.value },
                dataVolume = dataVolume),
            build = BuildSpec(buildEnv.associate { it.name to it.value }),
            publication = Publication(
                publishOnMainDomain = publishOnMainDomain,
                https = publishAdditionalDomainsHttps,
                additionalDomains = publishAdditionalDomains.toSet(),
            ),
            additionalServices = additionalServices.map { Service(it) } .toSet(),
            additionalAdmins = if (projectAdmins.isEmpty()) null else projectAdmins.toSet(),
        )
        projects.validate(result)
        return result
    }
}

data class NamedVar(
    @field:NotNull
    @field:NotBlank
    @field:Length(max = 255)
    val name: String = "",
    @field:NotNull
    @field:NotBlank
    @field:Length(max = 255)
    val value: String = ""
)

fun Project.toMutable(): MutableProject = MutableProject(
    id = id.id,
    description = description,
    webpage = webpage,
    gitRepoURL = gitRepo.url,
    gitRepoBranch = gitRepo.branch,
    gitRepoPrivate = gitRepo.private,
    projectOwnerName = owner.name,
    projectOwnerEmail = owner.email,
    projectAdmins = additionalAdmins?.toMutableSet() ?: setOf(),
    runtimeMemoryMb = runtime.resources.memoryMb,
    runtimeCpu = runtime.resources.cpu.toBigDecimal(),
    envVars = runtime.envVars.map { NamedVar(it.key, it.value) } .toSet(),
    dataVolume = runtime.dataVolume,
    buildEnv = build.buildEnv.map { NamedVar(it.key, it.value) } .toSet(),
    publishOnMainDomain = publication.publishOnMainDomain,
    publishAdditionalDomainsHttps = publication.https,
    publishAdditionalDomains = publication.additionalDomains.toMutableSet(),
    additionalServices = additionalServices.map { it.type } .toMutableSet()
)
