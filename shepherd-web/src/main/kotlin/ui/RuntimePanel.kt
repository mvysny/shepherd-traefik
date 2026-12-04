package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.karibudsl.v10.div
import com.github.mvysny.karibudsl.v10.span
import com.github.mvysny.shepherd.web.Services
import com.github.mvysny.shepherd.web.backend.Project
import com.github.mvysny.shepherd.web.backend.ResourcesUsage
import com.github.mvysny.shepherd.web.backend.formatCoresOf
import com.github.mvysny.shepherd.web.backend.formatMbOf
import com.github.mvysny.shepherd.web.ui.components.Logs
import com.github.mvysny.shepherd.web.ui.components.Meter
import com.github.mvysny.shepherd.web.ui.components.logLink
import com.github.mvysny.shepherd.web.ui.components.refreshEvery
import com.vaadin.flow.component.Composite
import com.vaadin.flow.component.html.Div
import java.time.Duration

/**
 * The memory and CPU [project]'s app uses against its limits, read anew every two seconds while
 * it's shown, and the link to what the app printed.
 */
class RuntimePanel(project: Project) : Composite<Div>() {
    private val memory = Meter("Memory")
    private val cpu = Meter("CPU")

    init {
        val id = project.id
        val limits = project.runtime.resources
        content.addClassName("column")
        content.add(memory, cpu)
        content.div {
            logLink("Runtime log", Logs.runLog(id))
            span(" · what the app printed") { addClassName("secondary") }
        }
        // `docker stats` takes a second: read off the session's lock
        refreshEvery(Duration.ofSeconds(2), {
            // a project deleted in another tab uses nothing, rather than failing every tick
            if (Services.get().descriptors.existsProject(id)) Services.get().projects.getRunMetrics(id) else ResourcesUsage.zero
        }) { usage ->
            memory.show(usage.memoryMb.toDouble(), limits.memoryMb.toDouble(), formatMbOf(usage.memoryMb, limits.memoryMb))
            cpu.show(usage.cpu.toDouble(), limits.cpu.toDouble(), formatCoresOf(usage.cpu, limits.cpu))
        }
    }
}
