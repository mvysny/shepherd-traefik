package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.karibudsl.v10.VaadinDsl
import com.github.mvysny.karibudsl.v10.init
import com.github.mvysny.shepherd.web.Services
import com.github.mvysny.shepherd.web.backend.BuildWorker
import com.github.mvysny.shepherd.web.ui.components.SimpleKeyValueTable
import com.vaadin.flow.component.Composite
import com.vaadin.flow.component.HasComponents
import com.vaadin.flow.component.html.Div
import com.vaadin.flow.component.html.Span

/**
 * The builder: whether it works or is shut down, the build under way, the queue, and what each build
 * gets. While attached it follows [BuildWorker.addChangeListener], so a build shows the moment it's
 * queued, starts or ends.
 */
class BuildsPanel : Composite<Div>() {
    private val status = Span()
    private val table = SimpleKeyValueTable()
    private var registration: AutoCloseable? = null

    init {
        content.addClassName("column")
        content.add(status, table)
        addAttachListener { e ->
            refresh()
            val ui = e.ui
            // access, never accessSynchronously: this runs on the build thread or in another session's
            // request, and neither may wait for this session's lock
            registration = Services.get().builder.addChangeListener { ui.access { refresh() } }
        }
        addDetachListener {
            registration?.close()
            registration = null
        }
    }

    private fun refresh() {
        val builder = Services.get().builder
        val config = Services.get().config
        val building = builder.getCurrentlyBeingBuilt().joinToString { it.id }
        status.text = when {
            !builder.isShuttingDown() -> "Working normally"
            building.isEmpty() -> "Shepherd is shut down, you can now update the host machine. Restarting the admin resumes the builds"
            else -> "Shepherd shutting down; waiting for the running build: $building"
        }
        table.removeAll()
        table.addRow("Building", building.ifEmpty { "—" })
        table.addRow("Queued", builder.getQueue().joinToString { it.id }.ifEmpty { "—" })
        table.addRow("Each build", "${config.buildResources}; at most ${config.buildTimeoutMinutes} minutes")
    }
}

fun (@VaadinDsl HasComponents).buildsPanel(block: (@VaadinDsl BuildsPanel).() -> Unit = {}) = init(BuildsPanel(), block)
