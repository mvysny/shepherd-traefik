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
        "concurrentJenkinsBuilders": 2,
        "maxProjectRuntimeResources": {
                "memoryMb": 512,
                "cpu": 1
        },
        "buildResources": {
                "memoryMb": 4096,
                "cpu": 4
        },
        "jenkins": {
          "url": "http://localhost:8080/jenkins",
          "username": "jenkins-admin"
        }
}
""")
        val config = Config.load(temp.toPath())
        expect(JenkinsConfig("http://localhost:8080/jenkins", "jenkins-admin")) { config.jenkins }
        expect(Resources(4096, 4f)) { config.buildResources }
        temp.delete()
    }

    /** Jenkins' password lives in LocalFS.jenkinsPasswordFile alone, and an unknown key stops the admin. */
    @Test fun passwordIsNoLongerAKey() {
        val temp = File.createTempFile("testconfig", "json")
        temp.writeText("""{
        "memoryQuotaMb": 14102, "concurrentJenkinsBuilders": 1,
        "maxProjectRuntimeResources": { "memoryMb": 512, "cpu": 1 },
        "buildResources": { "memoryMb": 4096, "cpu": 4 },
        "jenkins": { "url": "http://jenkins:8080", "username": "admin", "password": "admin" }
}
""")
        assertThrows<SerializationException> { Config.load(temp.toPath()) }
        temp.delete()
    }
}
