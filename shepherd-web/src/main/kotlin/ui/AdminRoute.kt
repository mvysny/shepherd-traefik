package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.karibudsl.v10.KComposite
import com.github.mvysny.karibudsl.v10.button
import com.github.mvysny.karibudsl.v10.div
import com.github.mvysny.karibudsl.v10.onClick
import com.github.mvysny.karibudsl.v10.span
import com.github.mvysny.karibudsl.v10.verticalLayout
import com.github.mvysny.shepherd.web.Services
import com.github.mvysny.shepherd.web.host
import com.github.mvysny.shepherd.web.backend.MemoryUsageStats
import com.github.mvysny.shepherd.web.ui.components.card
import com.github.mvysny.shepherd.web.ui.components.confirmDialog
import com.github.mvysny.shepherd.web.ui.components.meter
import com.github.mvysny.shepherd.web.ui.components.pageHeader
import com.github.mvysny.shepherd.web.ui.components.simpleKeyValueTable
import com.vaadin.flow.component.HasComponents
import com.vaadin.flow.component.button.Button
import com.vaadin.flow.component.button.ButtonVariant
import com.vaadin.flow.component.html.Div
import com.vaadin.flow.component.html.Span
import com.vaadin.flow.component.icon.VaadinIcon
import com.vaadin.flow.router.PageTitle
import com.vaadin.flow.router.Route
import jakarta.annotation.security.RolesAllowed

/**
 * The box, for the admin: the memory quota, the host's memory and disk, the builder; and the builds'
 * shutdown before the host's upkeep.
 */
@Route("admin", layout = MainLayout::class)
@RolesAllowed("ADMIN")
@PageTitle("Box")
class AdminRoute : KComposite() {
    private lateinit var shutDown: Button
    private lateinit var quota: Div
    private lateinit var hostStats: Div
    private lateinit var status: Span
    private lateinit var builder: Div

    private val layout = ui {
        verticalLayout(padding = false) {
            addClassName("page")

            pageHeader("Box") {
                below.span(host) { addClassName("secondary") }
                shutDown = actions.button("Shut down builds", VaadinIcon.STOP.create()) {
                    addThemeVariants(ButtonVariant.ERROR)
                    setTooltipText("Before the host's upkeep: no build starts until the admin restarts")
                    onClick { shutDownBuilds() }
                }
            }
            div {
                addClassName("cards")
                card("Memory quota") { quota = column() }
                card("Host") { hostStats = column() }
                card("Builds") {
                    column().apply {
                        status = span()
                        builder = div()
                    }
                }
            }
        }
    }

    init {
        refresh()
    }

    private fun refresh() {
        val stats = Services.get().projects.getStats()
        val memory = stats.projectMemoryStats

        quota.removeAll()
        quota.meter("Apps", memory.projectRuntimeQuota)
        quota.meter("Apps and a build", memory.totalQuota)
        quota.span("Each app's memory counts in full, and one build's ${stats.buildResources.memoryMb} MB, " +
                "since builds run one at a time.") { addClassName("secondary") }

        hostStats.removeAll()
        hostStats.meter("Memory", stats.hostMemoryStats.memory)
        hostStats.meter("Swap", stats.hostMemoryStats.swap)
        hostStats.meter("Disk", stats.diskUsage)

        val worker = Services.get().builder
        val building = worker.getCurrentlyBeingBuilt()
        status.text = when {
            !worker.isShuttingDown() -> "Working normally"
            building.isEmpty() -> "Shepherd is shut down, you can now update the host machine. Restarting the admin resumes the builds"
            else -> "Shepherd shutting down; waiting for the running build: ${building.joinToString { it.id }}"
        }
        shutDown.isEnabled = !worker.isShuttingDown()
        builder.removeAll()
        builder.simpleKeyValueTable {
            addRow("Building", building.joinToString { it.id }.ifEmpty { "—" })
            addRow("Queued", stats.buildQueue.joinToString { it.id }.ifEmpty { "—" })
            addRow("Each build", "${stats.buildResources}; at most ${stats.buildTimeoutMinutes} minutes")
        }
    }

    private fun shutDownBuilds() {
        confirmDialog("Shut the builds down? No build starts until the admin restarts; the build under way runs to its end.",
            "Shut down", destructive = true) {
            Services.get().builder.initiateShutdown()
            refresh()
        }
    }
}

private fun HasComponents.column(): Div = div {
    style.set("display", "flex").set("flex-direction", "column").set("gap", "var(--vaadin-gap-m)")
}

private fun HasComponents.meter(label: String, usage: MemoryUsageStats) =
    meter(label, usage.usageMb.toDouble(), usage.limitMb.toDouble(), "${usage.usageMb} of ${usage.limitMb} MB")
