package com.github.mvysny.shepherd.api

import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.images.builder.ImageFromDockerfile
import org.testcontainers.images.builder.Transferable
import kotlin.io.path.Path

/**
 * shepherd-jenkins as the box runs it, built from `installer/jenkins`, with [PASSWORD] as its admin's
 * password where the box mounts the installer's file. The image is kept, so a rerun with unchanged
 * plugins reuses its layers rather than downloading every plugin again.
 */
class JenkinsContainer : GenericContainer<JenkinsContainer>(
    ImageFromDockerfile("shepherd-jenkins-test", false)
        .withDockerfile(Path("../installer/jenkins/Dockerfile"))
) {
    init {
        withExposedPorts(8080)
        withCopyToContainer(Transferable.of(PASSWORD, "444".toInt(8)), "/run/secrets/admin-password")
        // /login answers 200 only once Jenkins is up; anything else answers 403 to an anonymous request.
        waitingFor(Wait.forHttp("/login"))
    }

    companion object {
        const val PASSWORD = "test-password"
    }
}
