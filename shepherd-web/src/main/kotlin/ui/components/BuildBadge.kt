package com.github.mvysny.shepherd.web.ui.components

import com.github.mvysny.shepherd.web.backend.Build
import com.github.mvysny.shepherd.web.backend.BuildResult
import com.vaadin.flow.component.badge.Badge
import com.vaadin.flow.component.badge.BadgeVariant
import com.vaadin.flow.component.icon.VaadinIcon
import com.vaadin.flow.component.shared.Tooltip

/**
 * How a build went, as a coloured badge: *Passed* with a check, *Failed*, *Building* with a turning
 * arrow, *Aborted*; for a project's last build, also *Queued* while it waits for the builder, and
 * *Not built* before its first build. The tooltip names the build and when it started.
 * @param build the build; null before a project's first.
 * @param queued whether the project waits in the build queue.
 */
class BuildBadge(build: Build?, queued: Boolean = false) : Badge() {
    init {
        val building = build != null && !build.isCompleted
        val (label, variant, badgeIcon) = when {
            queued && !building -> Triple("Queued", null, null)
            build == null -> Triple("Not built", null, null)
            else -> when (build.outcome) {
                BuildResult.SUCCESS -> Triple("Passed", BadgeVariant.SUCCESS, VaadinIcon.CHECK.create())
                BuildResult.FAILURE -> Triple("Failed", BadgeVariant.ERROR, null)
                BuildResult.BUILDING, BuildResult.REBUILDING -> Triple("Building", BadgeVariant.WARNING,
                    VaadinIcon.REFRESH.create().apply { addClassName("spinning") })
                BuildResult.ABORTED, BuildResult.CANCELLED -> Triple("Aborted", BadgeVariant.WARNING, null)
                else -> Triple(build.outcome.name.lowercase().replaceFirstChar { it.uppercase() }, null, null)
            }
        }
        text = label
        if (variant != null) addThemeVariants(variant)
        if (badgeIcon != null) icon = badgeIcon
        if (build != null) {
            Tooltip.forComponent(this).text = "Build #${build.number}, started ${build.buildStarted.ago()}"
        }
    }
}
