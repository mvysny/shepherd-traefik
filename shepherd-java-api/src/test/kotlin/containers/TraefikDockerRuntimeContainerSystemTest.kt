package com.github.mvysny.shepherd.api.containers

import com.github.mvysny.shepherd.api.ProjectRuntime
import com.github.mvysny.shepherd.api.Publication
import com.github.mvysny.shepherd.api.Resources
import com.github.mvysny.shepherd.api.Service
import com.github.mvysny.shepherd.api.ServiceType
import com.github.mvysny.shepherd.api.fakeProject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.expect

class TraefikDockerRuntimeContainerSystemTest {
    @Test fun calculateDockerRunCommand() {
        val c = TraefikDockerRuntimeContainerSystem("v-herd.app")
        expect(listOf("docker", "run", "-d", "-t", "--name", "shepherd_vaadin-boot-example-gradle", "--restart", "always",
            "--network", "vaadin-boot-example-gradle.shepherd", "-m", "256m", "--cpus", "1.0",
            "-e", "PORT=8080",
            "--label", "traefik.http.services.shepherd_vaadin-boot-example-gradle.loadbalancer.server.port=8080",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle.entrypoints=https",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle.rule=Host(`vaadin-boot-example-gradle.v-herd.app`)",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle.tls=true",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle.tls.certresolver=default_shepherd",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle.tls.domains[0].main=v-herd.app",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle.tls.domains[0].sans=*.v-herd.app",
            "shepherd/vaadin-boot-example-gradle:latest")) { c.calculateDockerRunCommand(fakeProject) }

        val fakeProjectWithCustomDomain = fakeProject.copy(publication = Publication(false, false, setOf("Hello")))
        expect(listOf("docker", "run", "-d", "-t", "--name", "shepherd_vaadin-boot-example-gradle", "--restart", "always",
            "--network", "vaadin-boot-example-gradle.shepherd", "-m", "256m", "--cpus", "1.0",
            "-e", "PORT=8080",
            "--label", "traefik.http.services.shepherd_vaadin-boot-example-gradle.loadbalancer.server.port=8080",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle_http.entrypoints=http",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle_http.rule=Host(`Hello`)",
            "shepherd/vaadin-boot-example-gradle:latest")) { c.calculateDockerRunCommand(fakeProjectWithCustomDomain) }

        val fakeProjectWithCustomDomain2 = fakeProject.copy(publication = Publication(true, false, setOf("Hello")))
        expect(listOf("docker", "run", "-d", "-t", "--name", "shepherd_vaadin-boot-example-gradle", "--restart", "always",
            "--network", "vaadin-boot-example-gradle.shepherd", "-m", "256m", "--cpus", "1.0",
            "-e", "PORT=8080",
            "--label", "traefik.http.services.shepherd_vaadin-boot-example-gradle.loadbalancer.server.port=8080",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle.entrypoints=https",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle.rule=Host(`vaadin-boot-example-gradle.v-herd.app`)",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle.tls=true",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle.tls.certresolver=default_shepherd",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle.tls.domains[0].main=v-herd.app",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle.tls.domains[0].sans=*.v-herd.app",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle_http.entrypoints=http",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle_http.rule=Host(`Hello`)",
            "shepherd/vaadin-boot-example-gradle:latest")) { c.calculateDockerRunCommand(fakeProjectWithCustomDomain2) }
    }

    @Test fun httpsOnCustomDomains() {
        val c = TraefikDockerRuntimeContainerSystem("v-herd.app")
        val p = fakeProject.copy(publication = Publication(false, true, linkedSetOf("demo.jdbiorm.eu", "demo.foo.com")))
        expect(listOf("docker", "run", "-d", "-t", "--name", "shepherd_vaadin-boot-example-gradle", "--restart", "always",
            "--network", "vaadin-boot-example-gradle.shepherd", "-m", "256m", "--cpus", "1.0",
            "-e", "PORT=8080",
            "--label", "traefik.http.services.shepherd_vaadin-boot-example-gradle.loadbalancer.server.port=8080",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle_http.entrypoints=http",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle_http.rule=Host(`demo.foo.com`) || Host(`demo.jdbiorm.eu`)",
            "--label", "traefik.http.middlewares.shepherd_vaadin-boot-example-gradle_https.redirectscheme.scheme=https",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle_http.middlewares=shepherd_vaadin-boot-example-gradle_https",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle_custom0.entrypoints=https",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle_custom0.rule=Host(`demo.foo.com`)",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle_custom0.tls.certresolver=custom_domains",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle_custom1.entrypoints=https",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle_custom1.rule=Host(`demo.jdbiorm.eu`)",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle_custom1.tls.certresolver=custom_domains",
            "shepherd/vaadin-boot-example-gradle:latest")) { c.calculateDockerRunCommand(p) }
        expect(true) { c.features.supportsHttpsOnCustomDomains }
    }

    @Test fun runtimeEnvVarsSortedByName() {
        val c = TraefikDockerRuntimeContainerSystem("v-herd.app")
        val p = withEnv("SPRING_PROFILES_ACTIVE" to "prod", "DB_PASSWORD" to "s3cret")
        val cmdline = c.calculateDockerRunCommand(p)
        expect(listOf("-e", "PORT=8080", "-e", "DB_PASSWORD=s3cret", "-e", "SPRING_PROFILES_ACTIVE=prod")) {
            cmdline.subList(cmdline.indexOf("-e"), cmdline.indexOf("--label"))
        }
    }

    @Test fun redactedEnvVarsHideOnlyTheValues() {
        val c = TraefikDockerRuntimeContainerSystem("v-herd.app")
        val p = withEnv("DB_PASSWORD" to "s3cret")
        val shown = c.calculateDockerRunCommand(p, redactEnv = true)
        expect(true, shown.toString()) { shown.containsAll(listOf("PORT=8080", "DB_PASSWORD=***")) }
        expect(false, shown.toString()) { shown.any { it.contains("s3cret") } }
        expect(c.calculateDockerRunCommand(p).size) { shown.size }
    }

    @Test fun updateProjectConfigNeedsRestartWhenTheCommandLineChanges() {
        val c = TraefikDockerRuntimeContainerSystem("v-herd.app")
        expect(false) { c.updateProjectConfig(fakeProject.copy(description = "new"), fakeProject) }
        expect(true) { c.updateProjectConfig(fakeProject.copy(runtime = ProjectRuntime(Resources(512, 1f))), fakeProject) }
        expect(true) { c.updateProjectConfig(fakeProject.copy(publication = Publication(additionalDomains = setOf("foo.com"))), fakeProject) }
        expect(false) {
            c.updateProjectConfig(fakeProject.copy(publication = Publication(additionalDomains = linkedSetOf("a.com", "b.com"))),
                fakeProject.copy(publication = Publication(additionalDomains = linkedSetOf("b.com", "a.com"))))
        }
        expect(true) {
            c.updateProjectConfig(fakeProject.copy(publication = Publication(https = false, additionalDomains = setOf("foo.com"))),
                fakeProject.copy(publication = Publication(https = true, additionalDomains = setOf("foo.com"))))
        }
        expect(true) { c.updateProjectConfig(withEnv("A" to "1"), fakeProject) }
        expect(true) { c.updateProjectConfig(withEnv("A" to "2"), withEnv("A" to "1")) }
        expect(false) { c.updateProjectConfig(withEnv("A" to "1", "B" to "2"), withEnv("B" to "2", "A" to "1")) }
    }

    private fun withEnv(vararg envVars: Pair<String, String>) =
        fakeProject.copy(runtime = fakeProject.runtime.copy(envVars = linkedMapOf(*envVars)))

    @Test fun servicesNotSupported() {
        val c = TraefikDockerRuntimeContainerSystem("v-herd.app")
        assertThrows<IllegalArgumentException> {
            c.createProject(fakeProject.copy(additionalServices = setOf(Service(ServiceType.Postgres))))
        }
        expect(false) { c.features.supportsPrivateRepos }
        expect("Traefik") { c.name }
        expect("https://vaadin-boot-example-gradle.v-herd.app") { c.getMainDomainDeployURL(fakeProject.id) }
    }
}