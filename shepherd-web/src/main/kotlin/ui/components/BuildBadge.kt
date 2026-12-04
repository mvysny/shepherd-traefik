package com.github.mvysny.shepherd.web.ui.components

import com.github.mvysny.shepherd.web.backend.Build
import com.github.mvysny.shepherd.web.backend.BuildResult
import com.vaadin.flow.component.badge.Badge
import com.vaadin.flow.component.badge.BadgeVariant
import com.vaadin.flow.component.shared.Tooltip

/**
 * How a build went, as a coloured badge: *Passed*, *Failed*, *Building*, *Aborted*; for a project's
 * last build, also *Queued* while it waits for the builder, and *Not built* before its first build.
 * The tooltip names the build and when it started.
 * @param build the build; null before a project's first.
 * @param queued whether the project waits in the build queue.
 */
class BuildBadge(build: Build?, queued: Boolean = false) : Badge() {
    init {
        val building = build != null && !build.isCompleted
        val (label, variant) = when {
            queued && !building -> "Queued" to null
            build == null -> "Not built" to null
            else -> when (build.outcome) {
                BuildResult.SUCCESS -> "Passed" to BadgeVariant.SUCCESS
                BuildResult.FAILURE -> "Failed" to BadgeVariant.ERROR
                BuildResult.BUILDING, BuildResult.REBUILDING -> "Building" to BadgeVariant.WARNING
                BuildResult.ABORTED, BuildResult.CANCELLED -> "Aborted" to BadgeVariant.WARNING
                else -> build.outcome.name.lowercase().replaceFirstChar { it.uppercase() } to null
            }
        }
        text = label
        if (variant != null) addThemeVariants(variant)
        if (build != null) {
            Tooltip.forComponent(this).text = "Build #${build.number}, started ${build.buildStarted.ago()}"
        }
    }
}
