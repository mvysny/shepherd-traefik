package com.github.mvysny.shepherd.api

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import kotlin.test.expect

class ShepherdClientTest {
    @Nested inner class TestProjectMemoryStats {
        @Test fun empty() {
            expect(ProjectMemoryStats(MemoryUsageStats(0, 2), MemoryUsageStats(0, 2))) {
                ProjectMemoryStats.calculateQuota(Config(2, 2, Resources.defaultRuntimeResources, Resources.defaultBuildResources), listOf())
            }
        }
        @Test fun `1 project`() {
            expect(ProjectMemoryStats(MemoryUsageStats(256, 928), MemoryUsageStats(3328, 4000))) {
                ProjectMemoryStats.calculateQuota(Config(4000, 2, Resources.defaultRuntimeResources, Resources.defaultBuildResources), listOf(fakeProject))
            }
        }
        @Test fun `2 projects`() {
            expect(ProjectMemoryStats(MemoryUsageStats(512, 1856), MemoryUsageStats(6656, 8000))) {
                ProjectMemoryStats.calculateQuota(Config(8000, 2, Resources.defaultRuntimeResources, Resources.defaultBuildResources), listOf(fakeProject, fakeProject2))
            }
        }
        @Test fun `2 projects 1 builder`() {
            expect(ProjectMemoryStats(MemoryUsageStats(512, 2928), MemoryUsageStats(3584, 6000))) {
                ProjectMemoryStats.calculateQuota(Config(6000, 1, Resources.defaultRuntimeResources, Resources.defaultBuildResources), listOf(fakeProject, fakeProject2))
            }
        }
    }
    @Nested inner class TestHostMemoryUsageStats {
        @Test fun smoke() {
            println(HostMemoryUsageStats.getHostStats())
        }
    }
}
