package com.github.mvysny.shepherd.api

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Duration
import java.time.Instant
import kotlin.test.expect

class ShepherdClientTest {
    @Nested inner class TestProjectMemoryStats {
        @Test fun empty() {
            expect(ProjectMemoryStats(MemoryUsageStats(0, 2), MemoryUsageStats(0, 2))) {
                ProjectMemoryStats.calculateQuota(Config(2, 2, Resources.defaultRuntimeResources, Resources(3072, 2f), 15), listOf())
            }
        }
        @Test fun `1 project`() {
            expect(ProjectMemoryStats(MemoryUsageStats(256, 928), MemoryUsageStats(3328, 4000))) {
                ProjectMemoryStats.calculateQuota(Config(4000, 2, Resources.defaultRuntimeResources, Resources(3072, 2f), 15), listOf(fakeProject))
            }
        }
        @Test fun `2 projects`() {
            expect(ProjectMemoryStats(MemoryUsageStats(512, 1856), MemoryUsageStats(6656, 8000))) {
                ProjectMemoryStats.calculateQuota(Config(8000, 2, Resources.defaultRuntimeResources, Resources(3072, 2f), 15), listOf(fakeProject, fakeProject2))
            }
        }
        @Test fun `2 projects 1 builder`() {
            expect(ProjectMemoryStats(MemoryUsageStats(512, 2928), MemoryUsageStats(3584, 6000))) {
                ProjectMemoryStats.calculateQuota(Config(6000, 1, Resources.defaultRuntimeResources, Resources(3072, 2f), 15), listOf(fakeProject, fakeProject2))
            }
        }
    }
    @Nested inner class TestHostMemoryUsageStats {
        @Test fun smoke() {
            println(HostMemoryUsageStats.getHostStats())
        }
    }

    @Test fun memoryUsageStatsToString() {
        expect("256 Mb of 1024 Mb (25%)") { MemoryUsageStats(256, 1024).toString() }
        expect("0 Mb of 0 Mb (0%)") { MemoryUsageStats(0, 0).toString() }
    }

    @Test fun resourcesUsage() {
        expect("Memory: 128 MB; CPU: 0.5 cores") { ResourcesUsage(128, 0.5f).toString() }
        assertThrows<IllegalArgumentException> { ResourcesUsage(-1, 0f) }
        assertThrows<IllegalArgumentException> { ResourcesUsage(0, -1f) }
    }

    @Test fun build() {
        val started = Instant.parse("2026-12-01T10:00:00Z")
        val building = Build(3, Duration.ZERO, Duration.ofMinutes(5), started, BuildResult.BUILDING)
        expect(false) { building.isCompleted }
        expect(null) { building.buildEnded }
        expect(true) { ProjectView(fakeProject, building).lastBuildOngoing }

        val done = building.copy(duration = Duration.ofMinutes(4), outcome = BuildResult.SUCCESS)
        expect(true) { done.isCompleted }
        expect(Instant.parse("2026-12-01T10:04:00Z")) { done.buildEnded }
        expect(false) { ProjectView(fakeProject, done).lastBuildOngoing }
        expect(false) { ProjectView(fakeProject, null).lastBuildOngoing }
    }

    @Test fun publishedURLs() {
        val client = FakeShepherdClient()
        expect(listOf("https://vaadin-boot-example-gradle.v-herd.app")) { ProjectView(fakeProject, null).getPublishedURLs(client) }
        expect(listOf("https://demo.jdbiorm.eu")) { fakeProject2.getPublishedURLs(client) }
        val alsoOnMainDomain = fakeProject2.copy(publication = Publication(https = false, additionalDomains = setOf("demo.jdbiorm.eu")))
        expect(listOf("https://jdbi-orm-vaadin-crud-demo.v-herd.app", "http://demo.jdbiorm.eu")) { alsoOnMainDomain.getPublishedURLs(client) }
    }

    @Test fun stats() {
        val client = FakeShepherdClient().withFakeProject()
        val stats = client.getStats()
        expect(2) { stats.concurrentJenkinsBuilders }
        expect(Resources(4096, 4f)) { stats.buildResources }
        expect(15) { stats.buildTimeoutMinutes }
        expect(1) { stats.projectCount }
        expect(ProjectMemoryStats.calculateQuota(client.getConfig(), listOf(client.getProjectInfo(fakeProject.id)))) { stats.projectMemoryStats }
        expect(true, "${stats.diskUsage}") { stats.diskUsage.limitMb > 0 }
        expect(setOf()) { stats.building }
        expect(setOf()) { stats.buildQueue }
    }
}
