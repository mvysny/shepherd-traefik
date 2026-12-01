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
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle_http.entrypoints=http",
            "--label", "traefik.http.routers.shepherd_vaadin-boot-example-gradle_http.rule=Host(`Hello`)",
            "shepherd/vaadin-boot-example-gradle:latest")) { c.calculateDockerRunCommand(fakeProjectWithCustomDomain) }

        val fakeProjectWithCustomDomain2 = fakeProject.copy(publication = Publication(true, false, setOf("Hello")))
        expect(listOf("docker", "run", "-d", "-t", "--name", "shepherd_vaadin-boot-example-gradle", "--restart", "always",
            "--network", "vaadin-boot-example-gradle.shepherd", "-m", "256m", "--cpus", "1.0",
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

    @Test fun updateProjectConfigNeedsRestartWhenTheCommandLineChanges() {
        val c = TraefikDockerRuntimeContainerSystem("v-herd.app")
        expect(false) { c.updateProjectConfig(fakeProject.copy(description = "new"), fakeProject) }
        expect(true) { c.updateProjectConfig(fakeProject.copy(runtime = ProjectRuntime(Resources(512, 1f))), fakeProject) }
        expect(true) { c.updateProjectConfig(fakeProject.copy(publication = Publication(additionalDomains = setOf("foo.com"))), fakeProject) }
    }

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