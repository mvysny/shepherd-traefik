package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.karibudsl.v10.VaadinDsl
import com.github.mvysny.karibudsl.v10.anchor
import com.github.mvysny.karibudsl.v10.column
import com.github.mvysny.karibudsl.v10.componentColumn
import com.github.mvysny.karibudsl.v10.div
import com.github.mvysny.karibudsl.v10.init
import com.github.mvysny.karibudsl.v10.routerLink
import com.github.mvysny.karibudsl.v10.span
import com.github.mvysny.kaributools.navigateTo
import com.github.mvysny.shepherd.web.Services
import com.github.mvysny.shepherd.web.backend.ProjectId
import com.github.mvysny.shepherd.web.backend.ProjectView
import com.github.mvysny.shepherd.web.backend.formatMb
import com.github.mvysny.shepherd.web.host
import com.github.mvysny.shepherd.web.ui.components.BuildBadge
import com.vaadin.flow.component.HasComponents
import com.vaadin.flow.component.grid.ColumnTextAlign
import com.vaadin.flow.component.grid.Grid
import com.vaadin.flow.component.grid.dataview.GridListDataView

/**
 * The projects, one a row: the id over the description, how the last build went, where the app runs,
 * the owner and the memory it takes. A click on a row opens the project's page, which holds the
 * project's actions; the grid holds none (`D_admin_ui`).
 *
 * ```
 * projectGrid {
 *     projects = Services.get().projects.list(ownerEmail)
 *     filter = "vaadin"   // the rows whose id, description or owner contains it
 * }
 * ```
 */
class ProjectGrid : Grid<ProjectView>() {
    private var dataView: GridListDataView<ProjectView> = setItems(listOf())
    private var queued: Set<ProjectId> = setOf()

    /**
     * The projects shown, filtered by [filter]; the build queue is read anew with them. The same
     * projects with the same queue leave the rows be, so a page may set them on every builder change.
     */
    var projects: List<ProjectView> = listOf()
        set(value) {
            val queue = Services.get().builder.getQueue()
            if (value == field && queue == queued) return
            field = value
            queued = queue
            dataView = setItems(value)
            applyFilter()
        }

    /** Shows only the projects whose id, description or owner contains it, ignoring case; blank shows all. */
    var filter: String = ""
        set(value) {
            field = value.trim()
            applyFilter()
        }

    init {
        setEmptyStateText("No projects. New project registers one.")
        componentColumn({ p ->
            div {
                addClassName("project-cell")
                routerLink(text = p.project.id.id, viewType = ProjectOverviewRoute::class, parameter = p.project.id.id) {
                    addClassName("id")
                }
                span(p.project.description) { addClassNames("secondary", "ellipsis") }
            }
        }) {
            key = "project"
            setHeader("Project")
            flexGrow = 3
            setComparator { p -> p.project.id }
        }
        componentColumn({ p -> add(BuildBadge(p.lastBuild, p.project.id in queued)) }) {
            key = "build"
            setHeader("Build")
            width = "110px"
            flexGrow = 0
        }
        componentColumn({ p ->
            div {
                addClassName("ellipsis")
                val urls = p.project.getPublishedURLs(host)
                anchor(urls.first(), urls.first().substringAfter("://")) { setTarget("_blank") }
                if (urls.size > 1) span(" +${urls.size - 1}") { addClassName("secondary") }
            }
        }) {
            key = "url"
            setHeader("Runs at")
            flexGrow = 2
        }
        column({ p -> p.project.owner.name }) {
            key = "owner"
            setHeader("Owner")
            flexGrow = 1
            isSortable = true
            setTooltipGenerator { p -> p.project.owner.email }
        }
        column({ p -> formatMb(p.project.runtime.resources.memoryMb) }) {
            key = "memory"
            setHeader("Memory")
            width = "100px"
            flexGrow = 0
            textAlign = ColumnTextAlign.END
            setComparator { p -> p.project.runtime.resources.memoryMb }
        }
        addItemClickListener { e -> navigateTo(ProjectOverviewRoute::class, e.item.project.id.id) }
    }

    private fun applyFilter() {
        val f = filter
        dataView.setFilter { p ->
            f.isEmpty() || listOf(p.project.id.id, p.project.description, p.project.owner.name, p.project.owner.email)
                .any { it.contains(f, ignoreCase = true) }
        }
    }
}

fun (@VaadinDsl HasComponents).projectGrid(block: (@VaadinDsl ProjectGrid).() -> Unit = {}) = init(ProjectGrid(), block)
