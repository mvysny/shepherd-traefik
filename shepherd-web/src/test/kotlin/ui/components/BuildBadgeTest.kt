package com.github.mvysny.shepherd.web.ui.components

import com.github.mvysny.kaributesting.v10.MockVaadin
import com.github.mvysny.shepherd.web.backend.Build
import com.github.mvysny.shepherd.web.backend.BuildResult
import com.vaadin.flow.component.icon.Icon
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import kotlin.test.expect

class BuildBadgeTest {
    @BeforeEach fun setupVaadin() { MockVaadin.setup() }
    @AfterEach fun teardownVaadin() { MockVaadin.tearDown() }

    private fun build(outcome: BuildResult) = Build(1, Duration.ZERO, Duration.ofMinutes(5), Instant.now(), outcome)
    private val BuildBadge.iconName: String? get() = (icon as Icon?)?.element?.getAttribute("icon")

    @Test fun passedShowsACheck() {
        val badge = BuildBadge(build(BuildResult.SUCCESS))
        expect("Passed") { badge.text }
        expect("vaadin:check") { badge.iconName }
    }

    @Test fun buildingShowsATurningArrow() {
        val badge = BuildBadge(build(BuildResult.BUILDING))
        expect("Building") { badge.text }
        expect("vaadin:refresh") { badge.iconName }
        expect(true) { badge.icon.element.classList.contains("spinning") }
    }

    @Test fun theRestHaveNoIcon() {
        expect(null) { BuildBadge(build(BuildResult.FAILURE)).icon }
        expect(null) { BuildBadge(null).icon }
        expect(null) { BuildBadge(null, queued = true).icon }
    }
}
