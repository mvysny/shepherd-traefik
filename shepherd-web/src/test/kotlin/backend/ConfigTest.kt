package com.github.mvysny.shepherd.web.backend

import com.github.mvysny.shepherd.web.backend.containers.DiskCaps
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
        "adminEmail": "mavi@vaadin.com"
}
""")
        val config = Config.load(temp.toPath())
        expect(Resources(4096, 4f)) { config.buildResources }
        expect(15) { config.buildTimeoutMinutes }
        expect("mavi@vaadin.com") { config.adminEmail }
        // a config.json written before the caps, as v-herd.app's, gets them all the same
        expect(DiskCaps(1024, 3072, 1024)) { config.diskCaps }
        temp.delete()
    }

    @Test fun allowsEmail() {
        val config = Config(10240, Resources(512, 1f), Resources(4096, 4f), 15, "v-herd.app", "mavi@vaadin.com",
            ssoOnlyAllowEmailsEndingWith = "@vaadin.com")
        expect(true) { config.allowsEmail("jane@vaadin.com") }
        expect(true) { config.allowsEmail("Jane@Vaadin.COM") }
        expect(false) { config.allowsEmail("jane@gmail.com") }
        expect(false) { config.allowsEmail("jane@evilvaadin.com") }
        expect(true) { config.copy(ssoOnlyAllowEmailsEndingWith = null).allowsEmail("jane@gmail.com") }
    }

    /** The caps as install writes them, and a cap that isn't positive refused. */
    @Test fun diskCaps() {
        val temp = File.createTempFile("testconfig", "json")
        temp.writeText("""{
        "memoryQuotaMb": 14102,
        "maxProjectRuntimeResources": { "memoryMb": 512, "cpu": 1 },
        "buildResources": { "memoryMb": 4096, "cpu": 4 }, "buildTimeoutMinutes": 15,
        "dataVolumeMb": 2048, "buildCacheMb": 4096, "writableLayerMb": 512,
        "hostDNS": "v-herd.app", "adminEmail": "mavi@vaadin.com"
}
""")
        val config = Config.load(temp.toPath())
        expect(DiskCaps(2048, 4096, 512)) { config.diskCaps }
        assertThrows<IllegalArgumentException> { config.copy(dataVolumeMb = 0) }
        assertThrows<IllegalArgumentException> { config.copy(buildCacheMb = -1) }
        assertThrows<IllegalArgumentException> { config.copy(writableLayerMb = 0) }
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

    /** An unknown key stops the admin: a box whose config.json still names Jenkins included. */
    @Test fun unknownKeyStopsTheAdmin() {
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

    /** A build must end before the worker's backstop does, with room for the clone and the deploy. */
    @Test fun buildTimeoutMinutes() {
        val config = Config(4000, Resources(512, 1f), Resources(4096, 4f), 15, "v-herd.app", "mavi@vaadin.com")
        config.copy(buildTimeoutMinutes = 1)
        config.copy(buildTimeoutMinutes = Config.MAX_BUILD_TIMEOUT_MINUTES)
        assertThrows<IllegalArgumentException> { config.copy(buildTimeoutMinutes = 0) }
        assertThrows<IllegalArgumentException> { config.copy(buildTimeoutMinutes = Config.MAX_BUILD_TIMEOUT_MINUTES + 1) }
        expect(true) { Config.MAX_BUILD_TIMEOUT_MINUTES < BuildWorker.BACKSTOP_MINUTES }
    }
}
