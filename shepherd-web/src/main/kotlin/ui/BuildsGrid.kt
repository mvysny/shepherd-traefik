package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.karibudsl.v10.VaadinDsl
import com.github.mvysny.karibudsl.v10.column
import com.github.mvysny.karibudsl.v10.componentColumn
import com.github.mvysny.karibudsl.v10.init
import com.github.mvysny.shepherd.web.backend.Build
import com.github.mvysny.shepherd.web.backend.BuildFolder
import com.github.mvysny.shepherd.web.backend.ProjectId
import com.github.mvysny.shepherd.web.ui.components.BuildBadge
import com.github.mvysny.shepherd.web.ui.components.DurationRenderer
import com.github.mvysny.shepherd.web.ui.components.InstantRenderer
import com.github.mvysny.shepherd.web.ui.components.Logs
import com.github.mvysny.shepherd.web.ui.components.logLink
import com.vaadin.flow.component.HasComponents
import com.vaadin.flow.component.grid.ColumnTextAlign
import com.vaadin.flow.component.grid.Grid
import com.vaadin.flow.component.grid.GridVariant

/**
 * A project's kept builds, the last [BuildFolder.KEEP], newest first, each with a link opening its log
 * in a tab of its own: `buildsGrid { show(id, Services.get().builds.getLastBuilds(id)) }`.
 */
class BuildsGrid : Grid<Build>() {
    private lateinit var projectId: ProjectId

    init {
        isAllRowsVisible = true
        addThemeVariants(GridVariant.NO_BORDER)
        setEmptyStateText("No build yet.")
        column({ b -> "#${b.number}" }) {
            key = "number"
            setHeader("Build")
            width = "80px"
            flexGrow = 0
        }
        componentColumn({ b -> add(BuildBadge(b)) }) {
            key = "outcome"
            setHeader("Result")
            width = "110px"
            flexGrow = 0
        }
        addColumn(InstantRenderer(Build::buildStarted)).apply {
            key = "started"
            setHeader("Started")
        }
        addColumn(DurationRenderer(Build::duration)).apply {
            key = "duration"
            setHeader("Took")
            width = "80px"
            flexGrow = 0
            textAlign = ColumnTextAlign.END
        }
        componentColumn({ b -> logLink("Log", Logs.buildLog(projectId, b)) }) {
            key = "log"
            setHeader("Log")
            width = "80px"
            flexGrow = 0
            textAlign = ColumnTextAlign.END
        }
    }

    /** @param builds [id]'s, oldest first, as [BuildFolder.getLastBuilds] lists them. */
    fun show(id: ProjectId, builds: List<Build>) {
        projectId = id
        setItems(builds.reversed())
    }
}

fun (@VaadinDsl HasComponents).buildsGrid(block: (@VaadinDsl BuildsGrid).() -> Unit = {}) = init(BuildsGrid(), block)
