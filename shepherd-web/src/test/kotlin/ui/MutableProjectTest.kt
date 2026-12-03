package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.shepherd.api.FakeShepherdClient
import com.github.mvysny.shepherd.api.Project
import com.github.mvysny.shepherd.api.GitRepo
import com.github.mvysny.shepherd.web.AbstractAppTest
import com.github.mvysny.shepherd.web.Bootstrap
import jakarta.validation.ConstraintViolationException
import jakarta.validation.ValidationException
import org.junit.jupiter.api.assertThrows
import kotlin.test.Test
import kotlin.test.expect

class MutableProjectTest : AbstractAppTest() {
    private val fakeProject: Project = Bootstrap.getClient().getAllProjects(null)[0].project

    @Test fun smoke() {
        fakeProject.toMutable()
    }

    @Test fun allInformationCopiedCorrectly() {
        expect(fakeProject) { fakeProject.toMutable().toProject(FakeShepherdClient()) }
    }

    @Test fun testGitUrls() {
        listOf(
            "https://github.com/mvysny/shepherd-java-client",
            "git@github.com:mvysny/shepherd-java-client.git",
            "ssh://user@host.xz:port/path/to/repo.git/",
            "ssh://user@host.xz/path/to/repo.git/",
            "ssh://host.xz:port/path/to/repo.git/",
            "ssh://host.xz/path/to/repo.git/",
            "ssh://user@host.xz/path/to/repo.git/",
            "ssh://host.xz/path/to/repo.git/",
            "ssh://user@host.xz/~user/path/to/repo.git/",
            "ssh://host.xz/~user/path/to/repo.git/",
            "ssh://user@host.xz/~/path/to/repo.git",
            "ssh://host.xz/~/path/to/repo.git",
            "user@host.xz:/path/to/repo.git/",
            "host.xz:/path/to/repo.git/",
            "user@host.xz:~user/path/to/repo.git/",
            "host.xz:~user/path/to/repo.git/",
            "user@host.xz:path/to/repo.git",
            "host.xz:path/to/repo.git",
            "rsync://host.xz/path/to/repo.git/",
            "git://host.xz/path/to/repo.git/",
            "git://host.xz/~user/path/to/repo.git/",
            "http://host.xz/path/to/repo.git/",
            "https://host.xz/path/to/repo.git/",
        ).forEach {
            val m = fakeProject.toMutable()
            m.gitRepoURL = it
            m.gitRepoPrivate = GitRepo.isSshUrl(it)
            m.validate()
        }
    }

    @Test fun aPrivateRepoTakesAnSshUrl() {
        expectInvalid("takes its SSH clone URL") { gitRepoPrivate = true }
        expectInvalid("takes a private repo") { gitRepoURL = "git@github.com:mvysny/foo.git" }
    }

    private fun expectInvalid(message: String, block: MutableProject.() -> Unit) {
        val ex = assertThrows<ValidationException> { fakeProject.toMutable().apply(block).validate() }
        expect(true, ex.message) { ex.message!!.contains(message) }
    }

    @Test fun validateFieldConstraints() {
        val ex = assertThrows<ConstraintViolationException> { fakeProject.toMutable().apply { description = " " }.validate() }
        expect(listOf("description")) { ex.constraintViolations.map { it.propertyPath.toString() } }
    }

    @Test fun validateReservedId() {
        expectInvalid("Project ID foo-admin is reserved") { id = "foo-admin" }
    }

    @Test fun validatePortNotARuntimeEnvVar() {
        expectInvalid("PORT is set by Shepherd to 8080") { envVars = setOf(NamedVar("PORT", "9090")) }
    }

    @Test fun validateMainDomain() {
        expectInvalid("Additional domains must not contain v-herd.app") { publishAdditionalDomains = mutableSetOf("v-herd.app") }
        expectInvalid("Additional domains must not contain *.v-herd.app") { publishAdditionalDomains = mutableSetOf("foo.v-herd.app") }
    }
}
