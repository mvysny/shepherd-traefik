package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.karibudsl.v10.KComposite
import com.github.mvysny.karibudsl.v10.anchor
import com.github.mvysny.karibudsl.v10.button
import com.github.mvysny.karibudsl.v10.div
import com.github.mvysny.karibudsl.v10.onClick
import com.github.mvysny.karibudsl.v10.span
import com.github.mvysny.karibudsl.v10.verticalLayout
import com.github.mvysny.kaributools.navigateTo
import com.github.mvysny.shepherd.web.Services
import com.github.mvysny.shepherd.web.backend.Project
import com.github.mvysny.shepherd.web.host
import com.github.mvysny.shepherd.web.security.checkProjectId
import com.github.mvysny.shepherd.web.ui.components.BuildBadge
import com.github.mvysny.shepherd.web.ui.components.DeployKeyPanel
import com.github.mvysny.shepherd.web.ui.components.Logs
import com.github.mvysny.shepherd.web.ui.components.PageHeader
import com.github.mvysny.shepherd.web.ui.components.card
import com.github.mvysny.shepherd.web.ui.components.confirmDialog
import com.github.mvysny.shepherd.web.ui.components.deployKeyPanel
import com.github.mvysny.shepherd.web.ui.components.logLink
import com.github.mvysny.shepherd.web.ui.components.meter
import com.github.mvysny.shepherd.web.ui.components.pageHeader
import com.github.mvysny.shepherd.web.ui.components.showInfoNotification
import com.github.mvysny.shepherd.web.ui.components.simpleKeyValueTable
import com.vaadin.flow.component.Component
import com.vaadin.flow.component.button.Button
import com.vaadin.flow.component.button.ButtonVariant
import com.vaadin.flow.component.card.Card
import com.vaadin.flow.component.html.Anchor
import com.vaadin.flow.component.html.Div
import com.vaadin.flow.component.html.Span
import com.vaadin.flow.component.icon.VaadinIcon
import com.vaadin.flow.router.BeforeEvent
import com.vaadin.flow.router.HasDynamicTitle
import com.vaadin.flow.router.HasUrlParameter
import com.vaadin.flow.router.Route
import jakarta.annotation.security.PermitAll

/**
 * One project, and the one place for its actions (`D_admin_ui`): its build and where it runs in the
 * header, beside *Build now*, *Restart*, *Edit* and *Delete*; then its details, what its app uses
 * now, its kept builds with their logs, and a private repo's deploy key.
 */
@Route("project/overview", layout = MainLayout::class)
@PermitAll
class ProjectOverviewRoute : KComposite(), HasUrlParameter<String>, HasDynamicTitle {
    private lateinit var project: Project
    private lateinit var header: PageHeader
    private lateinit var details: Div
    private lateinit var runtime: Div
    private lateinit var builds: BuildsGrid
    private lateinit var deployKey: Card
    private lateinit var deployKeyPanel: DeployKeyPanel

    private val layout = ui {
        verticalLayout(padding = false) {
            addClassName("page")

            header = pageHeader {
                actions.button("Build now", VaadinIcon.HAMMER.create()) {
                    setTooltipText("Build the branch's head now, changed or not")
                    onClick { buildNow() }
                }
                actions.button("Restart", VaadinIcon.REFRESH.create()) {
                    setTooltipText("Restart the app's container")
                    onClick { restart() }
                }
                actions.button("Edit", VaadinIcon.EDIT.create()) {
                    onClick { navigateTo(EditProjectRoute::class, project.id.id) }
                }
                actions.button("Delete", VaadinIcon.TRASH.create()) {
                    addThemeVariants(ButtonVariant.ERROR, ButtonVariant.TERTIARY)
                    onClick { deleteProject(project.id) }
                }
            }
            div {
                addClassName("cards")
                card("Details") { details = div() }
                card("Runtime") { runtime = div { style.set("display", "flex").set("flex-direction", "column").set("gap", "var(--vaadin-gap-m)") } }
            }
            card("Builds") {
                setWidthFull()
                builds = buildsGrid()
            }
            deployKey = card("Deploy key") {
                setWidthFull()
                isVisible = false
                headerSuffix = Button("New key", VaadinIcon.KEY.create()) { rotateDeployKey() }.apply {
                    addThemeVariants(ButtonVariant.TERTIARY, ButtonVariant.SMALL)
                }
                deployKeyPanel = deployKeyPanel()
            }
        }
    }

    override fun setParameter(event: BeforeEvent, parameter: String) {
        project = checkProjectId(parameter)
        refresh()
    }

    override fun getPageTitle(): String = project.id.id

    private fun refresh() {
        val id = project.id
        val lastBuild = Services.get().builds.getLastBuilds(id).lastOrNull()
        header.title = id.id
        header.beside.removeAll()
        header.beside.add(BuildBadge(lastBuild, id in Services.get().builder.getQueue()))
        header.below.removeAll()
        header.below.add(Span(project.description).apply { addClassName("secondary") })
        header.below.add(Div().apply {
            project.getPublishedURLs(host).forEach { url ->
                add(Anchor(url, url).apply { setTarget("_blank"); style.set("margin-right", "var(--vaadin-gap-m)") })
            }
        })

        details.removeAll()
        details.simpleKeyValueTable {
            addRow("Repository", linkOrText(project.gitRepo.url))
            addRow("Branch", project.gitRepo.branch)
            addRow("Home page", homePage(project))
            addRow("Owner", project.owner.toString())
            addRow("Co-admins", project.additionalAdmins.orEmpty().joinToString().ifEmpty { "—" })
        }

        runtime.removeAll()
        val limits = project.runtime.resources
        val usage = Services.get().projects.getRunMetrics(id)
        runtime.meter("Memory", usage.memoryMb.toDouble(), limits.memoryMb.toDouble(), "${usage.memoryMb} of ${limits.memoryMb} MB")
        runtime.meter("CPU", usage.cpu.toDouble(), limits.cpu.toDouble(), "${usage.cpu} of ${limits.cpu} cores")
        runtime.div {
            logLink("Runtime log", Logs.runLog(id))
            span(" · what the app printed") { addClassName("secondary") }
        }

        builds.showBuildsOf(id)

        deployKey.isVisible = project.gitRepo.private
        if (project.gitRepo.private) {
            deployKeyPanel.publicKey = Services.get().projects.getDeployKey(id)!!
            deployKeyPanel.gitRepoUrl = project.gitRepo.url
        }
    }

    private fun buildNow() {
        Services.get().builder.build(project.id)
        showInfoNotification("Build of ${project.id.id} queued")
        refresh()
    }

    private fun restart() {
        Services.get().projects.restart(project.id)
        showInfoNotification("Project ${project.id.id} restarted")
        refresh()
    }

    private fun rotateDeployKey() {
        confirmDialog("Replace the deploy key with a new one? Builds fail to clone until the new key replaces the old one on the forge.", "New key") {
            deployKeyPanel.publicKey = Services.get().projects.rotateDeployKey(project.id)
            showInfoNotification("New deploy key made: replace the old one on the forge")
        }
    }
}

/**
 * The project's home page: a link when it is a web address, else its text. A repo's `git://` or
 * `git@host:` URL, or whatever its owner typed, is none, and Vaadin refuses an [Anchor] to one with
 * an exception that would fail the whole page.
 */
fun homePage(project: Project): Component = linkOrText(project.resolveWebpage())

/** A link opening [url] in a new tab when it's a web address, else [url] as text. */
private fun linkOrText(url: String): Component =
    if (url.startsWith("https://") || url.startsWith("http://")) Anchor(url, url).apply { setTarget("_blank") } else Span(url)
