package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.karibudsl.v10.*
import com.github.mvysny.shepherd.web.backend.Build
import com.github.mvysny.shepherd.web.backend.Project
import com.github.mvysny.shepherd.web.backend.ProjectId
import com.github.mvysny.shepherd.web.Services
import com.github.mvysny.shepherd.web.security.checkProjectId
import com.github.mvysny.shepherd.web.ui.components.DurationRenderer
import com.github.mvysny.shepherd.web.ui.components.InstantRenderer
import com.vaadin.flow.component.grid.Grid
import com.vaadin.flow.component.html.AttachmentType
import com.vaadin.flow.component.html.H2
import com.vaadin.flow.router.BeforeEvent
import com.vaadin.flow.router.HasUrlParameter
import com.vaadin.flow.router.PageTitle
import com.vaadin.flow.router.Route
import com.vaadin.flow.server.streams.DownloadHandler
import com.vaadin.flow.server.streams.DownloadResponse
import jakarta.annotation.security.PermitAll

@Route("project/builds", layout = MainLayout::class)
@PageTitle("Builds")
@PermitAll
class ProjectBuildsRoute : KComposite(), HasUrlParameter<String> {
    private lateinit var project: Project
    private lateinit var captionComponent: H2
    private lateinit var buildsGrid: Grid<Build>
    private val layout = ui {
        verticalLayout {
            setSizeFull()

            captionComponent = h2()
            buildsGrid = grid {
                columnFor(Build::number)
                columnFor(Build::outcome)
                columnFor(Build::buildStarted, InstantRenderer(Build::buildStarted))
                columnFor(Build::duration, DurationRenderer(Build::duration))
                componentColumn({ build -> anchor(Downloads.buildLog(project.id, build), "Log", AttachmentType.INLINE) }) {
                    key = "log"
                    setHeader("Build Log")
                }
            }
        }
    }
    override fun setParameter(event: BeforeEvent, parameter: String) {
        project = checkProjectId(parameter)
        captionComponent.text = "${project.id.id}: Builds"
        val builds = Services.get().builds.getLastBuilds(project.id)
        buildsGrid.setItems(builds)
    }
}

object Downloads {
    fun buildLog(id: ProjectId, build: Build): DownloadHandler =
        DownloadHandler.fromInputStream {
            DownloadResponse(Services.get().builds.getBuildLog(id, build.number).byteInputStream(), "${id.id}-buildlog-${build.number}.txt", "text/plain", -1)
        }
    fun runLog(id: ProjectId): DownloadHandler = DownloadHandler.fromInputStream {
        DownloadResponse(Services.get().projects.getRunLogs(id).toByteArray().inputStream(), "${id.id}-log.txt", "text/plain", -1)
    }
}
