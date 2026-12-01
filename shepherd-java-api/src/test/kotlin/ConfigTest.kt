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
        "maxProjectBuildResources": {
                "memoryMb": 2500,
                "cpu": 2
        },
        "jenkins": {
          "url": "http://localhost:8080/jenkins",
          "username": "jenkins-admin"
        }
}
""")
        expect(JenkinsConfig("http://localhost:8080/jenkins", "jenkins-admin")) {
            Config.load(temp.toPath()).jenkins
        }
        temp.delete()
    }

    /** Jenkins' password lives in LocalFS.jenkinsPasswordFile alone, and an unknown key stops the admin. */
    @Test fun passwordIsNoLongerAKey() {
        val temp = File.createTempFile("testconfig", "json")
        temp.writeText("""{
        "memoryQuotaMb": 14102, "concurrentJenkinsBuilders": 1,
        "maxProjectRuntimeResources": { "memoryMb": 512, "cpu": 1 },
        "maxProjectBuildResources": { "memoryMb": 3072, "cpu": 2 },
        "jenkins": { "url": "http://jenkins:8080", "username": "admin", "password": "admin" }
}
""")
        assertThrows<SerializationException> { Config.load(temp.toPath()) }
        temp.delete()
    }
}
