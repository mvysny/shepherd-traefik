package com.github.mvysny.shepherd.web.backend.containers

import com.github.mvysny.shepherd.web.backend.ResourcesUsage
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.expect

class DockerClientTest {
    @Test fun parseContainerStats() {
        expectUsage(128, 0.0016f, "0.16% 128.1MiB / 256MiB")
        expectUsage(259, 0.002f, "0.20% 259MiB / 7.549GiB")
        expectUsage(2097, 0.002f, "0.20% 2.048GiB / 7.549GiB")
        // Docker's 100% is one core
        expectUsage(128, 1.5f, "150.00% 128MiB / 256MiB")
    }

    private fun expectUsage(memoryMb: Int, cpu: Float, stats: String) {
        val usage: ResourcesUsage = DockerClient.parseContainerStats(stats)
        expect(memoryMb, stats) { usage.memoryMb }
        assertEquals(cpu, usage.cpu, 0.00001f, stats)
    }
}