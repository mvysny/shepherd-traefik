package com.github.mvysny.shepherd.web.ui.components

import com.github.mvysny.karibudsl.v10.VaadinDsl
import com.github.mvysny.karibudsl.v10.init
import com.github.mvysny.shepherd.web.Services
import com.github.mvysny.shepherd.web.backend.Stats
import com.github.mvysny.shepherd.web.backend.formatMbOf
import com.vaadin.flow.component.Composite
import com.vaadin.flow.component.HasComponents
import com.vaadin.flow.component.html.Span

/**
 * The box at a glance, one line for the project list: `3 projects · apps take 768 MB of 6 GB ·
 * builder idle`; the box page has the rest. Empty until [refresh], which the owning route calls
 * wherever it reloads its own content.
 */
class BoxSummary : Composite<Span>() {
    init {
        content.addClassName("secondary")
    }

    /** Fetches the stats anew and shows them in place of what it showed. */
    fun refresh() {
        val stats = Services.get().projects.getStats()
        val quota = stats.projectMemoryStats.projectRuntimeQuota
        content.text = listOf(
            if (stats.projectCount == 1) "1 project" else "${stats.projectCount} projects",
            "apps take ${formatMbOf(quota.usageMb, quota.limitMb)}",
            builder(stats),
        ).joinToString(" · ")
    }

    val text: String get() = content.text

    private fun builder(stats: Stats): String = when {
        stats.shuttingDown -> if (stats.building.isEmpty()) "builds shut down" else "builds shutting down"
        stats.building.isNotEmpty() -> "building ${stats.building.joinToString { it.id }}" +
                if (stats.buildQueue.isEmpty()) "" else ", ${stats.buildQueue.size} queued"
        stats.buildQueue.isNotEmpty() -> "${stats.buildQueue.size} queued"
        else -> "builder idle"
    }
}

fun (@VaadinDsl HasComponents).boxSummary(block: (@VaadinDsl BoxSummary).() -> Unit = {}) = init(BoxSummary(), block)
