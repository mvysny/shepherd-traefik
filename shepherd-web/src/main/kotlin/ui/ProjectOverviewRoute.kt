package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.karibudsl.v10.KComposite
import com.github.mvysny.karibudsl.v10.anchor
import com.github.mvysny.karibudsl.v10.button
import com.github.mvysny.karibudsl.v10.h3
import com.github.mvysny.karibudsl.v10.horizontalLayout
import com.github.mvysny.karibudsl.v10.onClick
import com.github.mvysny.karibudsl.v10.verticalLayout
import com.github.mvysny.kaributools.navigateTo
import com.github.mvysny.shepherd.web.backend.Project
import com.github.mvysny.shepherd.web.Services
import com.github.mvysny.shepherd.web.security.checkProjectId
import com.github.mvysny.shepherd.web.ui.components.DeployKeyPanel
import com.github.mvysny.shepherd.web.ui.components.ProjectQuickDetailsTable
import com.github.mvysny.shepherd.web.ui.components.confirmDialog
import com.github.mvysny.shepherd.web.ui.components.deployKeyPanel
import com.github.mvysny.shepherd.web.ui.components.projectQuickDetailsTable
import com.github.mvysny.shepherd.web.ui.components.showInfoNotification
import com.vaadin.flow.component.button.ButtonVariant
import com.vaadin.flow.component.html.Anchor
import com.vaadin.flow.component.orderedlayout.VerticalLayout
import com.vaadin.flow.router.BeforeEvent
import com.vaadin.flow.router.HasUrlParameter
import com.vaadin.flow.router.PageTitle
import com.vaadin.flow.router.Route
import com.vaadin.flow.server.InputStreamFactory
import jakarta.annotation.security.PermitAll

@Route("project/overview", layout = MainLayout::class)
@PageTitle("Project Overview")
@PermitAll
class ProjectOverviewRoute : KComposite(), HasUrlParameter<String> {
    private lateinit var quickDetails: ProjectQuickDetailsTable
    private lateinit var project: Project
    private lateinit var downloadRuntimeLogs: Anchor
    private lateinit var deployKey: VerticalLayout
    private lateinit var deployKeyPanel: DeployKeyPanel

    private val layout = ui {
        verticalLayout {
            setSizeFull()

            quickDetails = projectQuickDetailsTable()

            horizontalLayout {
                button("Edit Project") {
                    onClick {
                        navigateTo(EditProjectRoute::class, project.id.id)
                    }
                }
                button("Last Builds") {
                    onClick {
                        navigateTo(ProjectBuildsRoute::class, project.id.id)
                    }
                }
                downloadRuntimeLogs = anchor(text = "Runtime Logs")
                button("Delete Project") {
                    addThemeVariants(ButtonVariant.LUMO_PRIMARY, ButtonVariant.LUMO_ERROR)
                    onClick { deleteProject(project.id) }
                }
            }

            deployKey = verticalLayout {
                isPadding = false
                isVisible = false
                h3("Deploy Key")
                deployKeyPanel = deployKeyPanel()
                button("New Key") {
                    onClick { rotateDeployKey() }
                }
            }
        }
    }

    override fun setParameter(event: BeforeEvent, parameter: String) {
        project = checkProjectId(parameter)
        quickDetails.showProject(project)
        val runMetrics = Services.get().projects.getRunMetrics(project.id)
        quickDetails.addRow("Runtime Usage", runMetrics.toString())
        downloadRuntimeLogs.setHref(Downloads.runLog(project.id))
        deployKey.isVisible = project.gitRepo.private
        if (project.gitRepo.private) {
            deployKeyPanel.publicKey = Services.get().projects.getDeployKey(project.id)!!
            deployKeyPanel.gitRepoUrl = project.gitRepo.url
        }
    }

    private fun rotateDeployKey() {
        confirmDialog("Replace the deploy key with a new one? Builds fail to clone until the new key replaces the old one on the forge.") {
            deployKeyPanel.publicKey = Services.get().projects.rotateDeployKey(project.id)
            showInfoNotification("New deploy key made: replace the old one on the forge")
        }
    }
}
