package com.github.mvysny.shepherd.web.backend

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.expect

val fakeProject = Project(
    id = ProjectId("vaadin-boot-example-gradle"),
    description = "Example project for Vaadin Boot built via Gradle",
    gitRepo = GitRepo("https://github.com/mvysny/vaadin-boot-example-gradle", "master"),
    owner = ProjectOwner("Martin Vysny", "mavi@vaadin.com"),
    runtime = ProjectRuntime(Resources.defaultRuntimeResources),
)
private const val serializedJson = """{"id":"vaadin-boot-example-gradle","description":"Example project for Vaadin Boot built via Gradle","gitRepo":{"url":"https://github.com/mvysny/vaadin-boot-example-gradle","branch":"master"},"owner":{"name":"Martin Vysny","email":"mavi@vaadin.com"},"runtime":{"resources":{"memoryMb":256,"cpu":1.0}}}"""

val fakeProject2 = Project(
    id = ProjectId("jdbi-orm-vaadin-crud-demo"),
    description = "JDBI-ORM example project",
    webpage = "https://github.com/mvysny/jdbi-orm-vaadin-crud-demo",
    gitRepo = GitRepo("git@github.com:mvysny/jdbi-orm-vaadin-crud-demo.git", "master", private = true),
    owner = ProjectOwner("Martin Vysny", "mavi@vaadin.com"),
    runtime = ProjectRuntime(
        Resources.defaultRuntimeResources,
        envVars = mapOf(
            "JDBC_URL" to "jdbc:postgresql://postgres-service:5432/postgres",
            "JDBC_USERNAME" to "postgres",
            "JDBC_PASSWORD" to "mysecretpassword"
        )
    ),
    build = BuildSpec(
        buildEnv = mapOf(
            "VAADIN_OFFLINE_KEY" to "q3984askdjalkd9823",
            "GREETING" to "it's ok"
        )
    ),
    publication = Publication(
        publishOnMainDomain = false,
        additionalDomains = setOf("demo.jdbiorm.eu")
    ),
    additionalServices = setOf(Service(ServiceType.Postgres)),
    additionalAdmins = setOf("someone.else@foo.eu", "foo@bar.baz")
)
private const val serializedJson2 = """{"id":"jdbi-orm-vaadin-crud-demo","description":"JDBI-ORM example project","webpage":"https://github.com/mvysny/jdbi-orm-vaadin-crud-demo","gitRepo":{"url":"git@github.com:mvysny/jdbi-orm-vaadin-crud-demo.git","branch":"master","private":true},"owner":{"name":"Martin Vysny","email":"mavi@vaadin.com"},"runtime":{"resources":{"memoryMb":256,"cpu":1.0},"envVars":{"JDBC_URL":"jdbc:postgresql://postgres-service:5432/postgres","JDBC_USERNAME":"postgres","JDBC_PASSWORD":"mysecretpassword"}},"build":{"buildEnv":{"VAADIN_OFFLINE_KEY":"q3984askdjalkd9823","GREETING":"it's ok"}},"publication":{"publishOnMainDomain":false,"additionalDomains":["demo.jdbiorm.eu"]},"additionalServices":[{"type":"Postgres"}],"additionalAdmins":["someone.else@foo.eu","foo@bar.baz"]}"""


class ProjectIdTest {
    @Test fun `validation pass`() {
        ProjectId("vaadin-boot-example-gradle")
        ProjectId("manolo-26-2")
    }
    @Test fun `validation fails`() {
        var ex = assertThrows<IllegalArgumentException> {
            ProjectId("-foo")
        }
        assertTrue(ex.message!!.contains("The ID must contain"), ex.message)

        ex = assertThrows<IllegalArgumentException> {
            ProjectId("")
        }
        expect(true, ex.message) { ex.message!!.contains("The ID must contain") }

        ex = assertThrows<IllegalArgumentException> {
            ProjectId("bar-")
        }
        expect(true, ex.message) { ex.message!!.contains("The ID must contain") }

        ex = assertThrows<IllegalArgumentException> {
            ProjectId("Bar")
        }
        expect(true, ex.message) { ex.message!!.contains("The ID must contain") }
    }
    @Test fun `admin's namespace is reserved`() {
        for (id in listOf("admin", "admin-status", "admintools", "jenkins-admin")) {
            expect(true, id) { ProjectId(id).isReserved }
        }
        for (id in listOf("my-admin-demo", "sysadmin", "vaadin-boot-example-gradle")) {
            expect(false, id) { ProjectId(id).isReserved }
        }
    }
}

class ProjectTest {
    @Test fun `json serialization`() {
        expect(serializedJson) { fakeProject.toJson() }
        expect(serializedJson2) { fakeProject2.toJson() }
    }
    @Test fun `a data volume in json`() {
        // a descriptor saved before the field existed
        expect(false) { Project.fromJson(serializedJson).runtime.dataVolume }
        val ticked = fakeProject.copy(runtime = fakeProject.runtime.copy(dataVolume = true))
        expect(true, ticked.toJson()) { ticked.toJson().contains(""""runtime":{"resources":{"memoryMb":256,"cpu":1.0},"dataVolume":true}""") }
        expect(ticked) { Project.fromJson(ticked.toJson()) }
    }
    @Test fun `json deserialization`() {
        expect(fakeProject) { Project.fromJson(serializedJson) }
        expect(fakeProject2) { Project.fromJson(serializedJson2) }
    }
    @Test fun basicProperties() {
        expect(setOf("mavi@vaadin.com")) { fakeProject.allAdmins }
        expect(setOf("mavi@vaadin.com")) { fakeProject.emailNotificationSendTo }
        expect(true) { fakeProject.canEdit("mavi@vaadin.com") }
        expect(false) { fakeProject.canEdit("foo@bar.baz") }

        expect(setOf("mavi@vaadin.com", "someone.else@foo.eu", "foo@bar.baz")) { fakeProject2.allAdmins }
        expect(setOf("mavi@vaadin.com", "someone.else@foo.eu", "foo@bar.baz")) { fakeProject2.emailNotificationSendTo }
        expect(true) { fakeProject2.canEdit("mavi@vaadin.com") }
        expect(true) { fakeProject2.canEdit("foo@bar.baz") }
    }
    @Test fun `canEdit ignores case`() {
        expect(true) { fakeProject.canEdit("Mavi@Vaadin.com") }
        expect(true) { fakeProject2.copy(additionalAdmins = setOf("Jane.Doe@vaadin.com")).canEdit("jane.doe@vaadin.com") }
        expect(false) { fakeProject2.canEdit("jane.doe@vaadin.com") }
    }
    @Test fun publishedURLs() {
        expect("https://foo.v-herd.app") { ProjectId("foo").mainDomainURL("v-herd.app") }
        expect(listOf("https://vaadin-boot-example-gradle.v-herd.app")) { fakeProject.getPublishedURLs("v-herd.app") }
        expect(listOf("https://demo.jdbiorm.eu")) { fakeProject2.getPublishedURLs("v-herd.app") }
        val alsoOnMainDomain = fakeProject2.copy(publication = Publication(https = false, additionalDomains = setOf("demo.jdbiorm.eu")))
        expect(listOf("https://jdbi-orm-vaadin-crud-demo.v-herd.app", "http://demo.jdbiorm.eu")) { alsoOnMainDomain.getPublishedURLs("v-herd.app") }
    }
}

class GitRepoTest {
    // https://stackoverflow.com/q/31801271/377320
    private val sshUrls = listOf(
        "git@github.com:mvysny/shepherd-java-client.git",
        "ssh://user@host.xz:port/path/to/repo.git/",
        "ssh://user@host.xz/path/to/repo.git/",
        "ssh://host.xz:port/path/to/repo.git/",
        "ssh://host.xz/path/to/repo.git/",
        "ssh://user@host.xz/~user/path/to/repo.git/",
        "ssh://host.xz/~user/path/to/repo.git/",
        "ssh://user@host.xz/~/path/to/repo.git",
        "ssh://host.xz/~/path/to/repo.git",
        "git+ssh://host.xz/path/to/repo.git",
        "user@host.xz:/path/to/repo.git/",
        "host.xz:/path/to/repo.git/",
        "user@host.xz:~user/path/to/repo.git/",
        "host.xz:~user/path/to/repo.git/",
        "user@host.xz:path/to/repo.git",
        "host.xz:path/to/repo.git",
        "git@github.com:onuridrisoglu/mtk-ballpark.git",
        "git@github.com:vaadin/skeleton_starter.git",
    )
    private val otherUrls = listOf(
        "https://github.com/mvysny/shepherd-java-client",
        "git://host.xz/path/to/repo.git/",
        "git://host.xz/~user/path/to/repo.git/",
        "http://host.xz/path/to/repo.git/",
        "https://host.xz/path/to/repo.git/",
    )

    @Test fun validation() {
        sshUrls.forEach { GitRepo(it, "master", private = true) }
        otherUrls.forEach { GitRepo(it, "master") }

        assertThrows<IllegalArgumentException> { GitRepo("foo", "master") }
        assertThrows<IllegalArgumentException> { GitRepo("foo git@github.com:mvysny/shepherd-java-client.git", "master", private = true) }
    }

    @Test fun `only a remote repo`() {
        listOf("/var/opt/shepherd/admin", "./repo", "../repo:x", "file:///etc/shepherd", "file://localhost/etc/shepherd",
            "ext::sh", "fd::3", "rsync://host.xz/path/to/repo.git/", "ftp://host.xz/repo.git", "https:///repo.git").forEach { url ->
            assertThrows<IllegalArgumentException>(url) { GitRepo(url, "master") }
            assertThrows<IllegalArgumentException>(url) { GitRepo(url, "master", private = true) }
        }
    }

    @Test fun `a private repo takes an SSH URL, and an SSH URL a private repo`() {
        sshUrls.forEach { expect(true, it) { GitRepo.isSshUrl(it) } }
        otherUrls.forEach { expect(false, it) { GitRepo.isSshUrl(it) } }
        sshUrls.forEach { url ->
            val ex = assertThrows<IllegalArgumentException>(url) { GitRepo(url, "master") }
            expect(true, ex.message) { ex.message!!.contains("takes a private repo") }
        }
        otherUrls.forEach { url ->
            val ex = assertThrows<IllegalArgumentException>(url) { GitRepo(url, "master", private = true) }
            expect(true, ex.message) { ex.message!!.contains("takes its SSH clone URL") }
        }
    }

    @Test fun deployKeysPage() {
        expect("https://github.com/mvysny/foo/settings/keys") { GitRepo("git@github.com:mvysny/foo.git", "main", private = true).deployKeysPage }
        expect("https://github.com/mvysny/foo/settings/keys") { GitRepo("ssh://git@github.com/mvysny/foo", "main", private = true).deployKeysPage }
        expect("https://gitlab.vaadin.com/vaadin/sub/foo/-/settings/repository") { GitRepo("git@gitlab.vaadin.com:vaadin/sub/foo.git", "main", private = true).deployKeysPage }
        expect("https://gitlab.vaadin.com/vaadin/foo/-/settings/repository") { GitRepo("ssh://git@gitlab.vaadin.com:2222/vaadin/foo.git", "main", private = true).deployKeysPage }
        expect(null) { GitRepo("https://github.com/mvysny/foo", "main").deployKeysPage }
    }

    @Test fun projectIdOf() {
        expect(ProjectId("vaadin-boot-example-gradle")) { GitRepo.projectIdOf("https://github.com/mvysny/vaadin-boot-example-gradle") }
        expect(ProjectId("repo")) { GitRepo.projectIdOf("https://host.xz/path/to/repo.git/") }
        expect(ProjectId("my-demo")) { GitRepo.projectIdOf("git@github.com:vaadin/My_Demo.git") }
        expect(ProjectId("my-demo")) { GitRepo.projectIdOf("host.xz:--My..Demo--.git") }
        expect(ProjectId("a".repeat(54))) { GitRepo.projectIdOf("git@github.com:vaadin/${"a".repeat(60)}.git") }
        expect(null) { GitRepo.projectIdOf("git@github.com:vaadin/x.git") }
        expect(null) { GitRepo.projectIdOf("git@github.com:vaadin/___.git") }
    }

    @Test fun webPageOf() {
        expect("https://github.com/mvysny/foo") { GitRepo.webPageOf("https://github.com/mvysny/foo") }
        expect("https://github.com/mvysny/foo") { GitRepo.webPageOf("https://github.com/mvysny/foo.git/") }
        expect("http://host.xz/path/to/repo") { GitRepo.webPageOf("http://host.xz/path/to/repo.git") }
        expect(null) { GitRepo.webPageOf("git@github.com:mvysny/foo.git") }
        expect(null) { GitRepo.webPageOf("ssh://host.xz/path/to/repo.git/") }
        expect(null) { GitRepo.webPageOf("git://host.xz/path/to/repo.git/") }
    }
}

class ProjectRuntimeTest {
    @Test fun `PORT is Shepherd's to set`() {
        val ex = assertThrows<IllegalArgumentException> {
            ProjectRuntime(Resources.defaultRuntimeResources, mapOf("PORT" to "9090"))
        }
        expect(true, ex.message) { ex.message!!.contains("8080") }
    }
}

class BuildSpecTest {
    @Test fun `a build env var name is a shell variable name`() {
        BuildSpec(mapOf("VAADIN_OFFLINE_KEY" to "x", "_a1" to "y"))
        assertThrows<IllegalArgumentException> { BuildSpec(mapOf("1A" to "x")) }
        assertThrows<IllegalArgumentException> { BuildSpec(mapOf("A-B" to "x")) }
        assertThrows<IllegalArgumentException> { BuildSpec(mapOf("" to "x")) }
    }
}
