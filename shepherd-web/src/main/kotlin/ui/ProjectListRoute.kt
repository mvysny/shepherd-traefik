package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.karibudsl.v10.KComposite
import com.github.mvysny.karibudsl.v10.button
import com.github.mvysny.karibudsl.v10.isExpand
import com.github.mvysny.karibudsl.v10.onClick
import com.github.mvysny.karibudsl.v10.textField
import com.github.mvysny.karibudsl.v10.verticalLayout
import com.github.mvysny.kaributools.navigateTo
import com.github.mvysny.shepherd.web.Services
import com.github.mvysny.shepherd.web.backend.ProjectId
import com.github.mvysny.shepherd.web.security.getCurrentUser
import com.github.mvysny.shepherd.web.ui.components.BoxSummary
import com.github.mvysny.shepherd.web.ui.components.FormDialog
import com.github.mvysny.shepherd.web.ui.components.boxSummary
import com.github.mvysny.shepherd.web.ui.components.confirmDialog
import com.github.mvysny.shepherd.web.ui.components.pageHeader
import com.github.mvysny.shepherd.web.ui.components.refreshOnChange
import com.github.mvysny.shepherd.web.ui.components.showInfoNotification
import com.vaadin.flow.component.button.ButtonVariant
import com.vaadin.flow.component.icon.VaadinIcon
import com.vaadin.flow.data.value.ValueChangeMode
import com.vaadin.flow.router.BeforeEnterEvent
import com.vaadin.flow.router.BeforeEnterObserver
import com.vaadin.flow.router.PageTitle
import com.vaadin.flow.router.Route
import jakarta.annotation.security.PermitAll

/**
 * The projects the user may edit, all of them for the admin: a list to find one in, and the door to
 * a new one. A project's actions are on its own page ([ProjectOverviewRoute]). The build badges and
 * the summary's builder follow the builder while the list is open.
 */
@Route("", layout = MainLayout::class)
@PageTitle("Projects")
@PermitAll
class ProjectListRoute : KComposite(), BeforeEnterObserver {
    private lateinit var summary: BoxSummary
    private lateinit var projectGrid: ProjectGrid

    private val layout = ui {
        verticalLayout(padding = false) {
            setSizeFull()
            addClassName("page")

            pageHeader("Projects") {
                summary = below.boxSummary()
                actions.textField {
                    setId("filter")
                    placeholder = "Filter"
                    prefixComponent = VaadinIcon.SEARCH.create()
                    isClearButtonVisible = true
                    valueChangeMode = ValueChangeMode.LAZY
                    addValueChangeListener { projectGrid.filter = it.value }
                }
                actions.button("New project", VaadinIcon.PLUS.create()) {
                    addThemeVariants(ButtonVariant.PRIMARY)
                    onClick { createNewProject() }
                }
            }
            projectGrid = projectGrid {
                isExpand = true
            }
        }
    }

    init {
        refreshOnChange({ Services.get().builder.addChangeListener(it) }) { load() }
    }

    // Loaded on every navigation, not once in the constructor: the router reuses this instance when
    // navigating to the list from the list itself, as deleteProject() does.
    override fun beforeEnter(event: BeforeEnterEvent) {
        load()
    }

    private fun load() {
        summary.refresh()
        val user = getCurrentUser()
        val ownerEmail = if (user.isAdmin) null else user.email
        projectGrid.projects = Services.get().projects.list(ownerEmail)
    }

    private fun createNewProject() {
        val project = MutableProject.newEmpty(getCurrentUser())
        val form = ProjectForm(true)
        FormDialog("New project", form, project) {
            val projects = Services.get().projects
            projects.create(project.toProject(projects), form.deployKey)
            navigateTo(ProjectOverviewRoute::class, project.id!!)
        }.apply { width = "min(820px, 100%)" }.open()
    }
}

/**
 * Asks, then deletes project [id] with all it has on the box, and goes to the project list.
 */
fun deleteProject(id: ProjectId) {
    confirmDialog("Delete project ${id.id}, its app, its builds and its build cache? This can't be undone, and may take up to a minute.",
        "Delete", destructive = true) {
        Services.get().projects.delete(id)
        showInfoNotification("Project ${id.id} deleted")
        navigateTo<ProjectListRoute>()
    }
}
