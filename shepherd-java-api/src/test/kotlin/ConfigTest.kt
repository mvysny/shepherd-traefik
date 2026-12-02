package com.github.mvysny.shepherd.api

import kotlinx.serialization.SerializationException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.File
import kotlin.test.expect

class ConfigTest {
    @Test fun load() {
        val temp = File.createTempFile("testconfig", "json")
        temp.writeText("""{
        "memoryQuotaMb": 14102,
        "maxProjectRuntimeResources": {
                "memoryMb": 512,
                "cpu": 1
        },
        "buildResources": {
                "memoryMb": 4096,
                "cpu": 4
        },
        "buildTimeoutMinutes": 15,
        "hostDNS": "v-herd.app",
        "adminEmail": "mavi@vaadin.com",
        "jenkins": {
          "url": "http://localhost:8080/jenkins",
          "username": "jenkins-admin"
        }
}
""")
        val config = Config.load(temp.toPath())
        expect(JenkinsConfig("http://localhost:8080/jenkins", "jenkins-admin")) { config.jenkins }
        expect(Resources(4096, 4f)) { config.buildResources }
        expect(15) { config.buildTimeoutMinutes }
        expect("mavi@vaadin.com") { config.adminEmail }
        temp.delete()
    }

    /** The installer writes the box's domain and its admin; the admin names neither in its code. */
    @Test fun hostDNSAndAdminEmailAreRequired() {
        val temp = File.createTempFile("testconfig", "json")
        temp.writeText("""{
        "memoryQuotaMb": 14102,
        "maxProjectRuntimeResources": { "memoryMb": 512, "cpu": 1 },
        "buildResources": { "memoryMb": 4096, "cpu": 4 }, "buildTimeoutMinutes": 15,
        "hostDNS": "v-herd.app"
}
""")
        val ex = assertThrows<SerializationException> { Config.load(temp.toPath()) }
        expect(true, ex.message) { ex.message!!.contains("adminEmail") }
        temp.delete()
    }

    /** Jenkins' password lives in LocalFS.jenkinsPasswordFile alone, and an unknown key stops the admin. */
    @Test fun passwordIsNoLongerAKey() {
        val temp = File.createTempFile("testconfig", "json")
        temp.writeText("""{
        "memoryQuotaMb": 14102,
        "maxProjectRuntimeResources": { "memoryMb": 512, "cpu": 1 },
        "buildResources": { "memoryMb": 4096, "cpu": 4 }, "buildTimeoutMinutes": 15,
        "hostDNS": "v-herd.app", "adminEmail": "mavi@vaadin.com",
        "jenkins": { "url": "http://jenkins:8080", "username": "admin", "password": "admin" }
}
""")
        assertThrows<SerializationException> { Config.load(temp.toPath()) }
        temp.delete()
    }

    /** A build must end before the Jenkins job's own timeout does, with room for the clone and the deploy. */
    @Test fun buildTimeoutMinutes() {
        val config = Config(4000, Resources(512, 1f), Resources(4096, 4f), 15, "v-herd.app", "mavi@vaadin.com")
        config.copy(buildTimeoutMinutes = 1)
        config.copy(buildTimeoutMinutes = Config.MAX_BUILD_TIMEOUT_MINUTES)
        assertThrows<IllegalArgumentException> { config.copy(buildTimeoutMinutes = 0) }
        assertThrows<IllegalArgumentException> { config.copy(buildTimeoutMinutes = Config.MAX_BUILD_TIMEOUT_MINUTES + 1) }
        expect(true) { Config.MAX_BUILD_TIMEOUT_MINUTES < SimpleJenkinsClient.JOB_TIMEOUT_MINUTES }
    }
}
