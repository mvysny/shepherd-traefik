package com.github.mvysny.shepherd.web.ui.components

import com.github.mvysny.karibudsl.v10.VaadinDsl
import com.github.mvysny.karibudsl.v10.init
import com.github.mvysny.shepherd.web.Services
import com.github.mvysny.shepherd.web.backend.Build
import com.github.mvysny.shepherd.web.backend.ProjectId
import com.vaadin.flow.component.HasComponents
import com.vaadin.flow.component.html.Anchor
import com.vaadin.flow.component.html.AttachmentType
import com.vaadin.flow.server.streams.DownloadHandler
import com.vaadin.flow.server.streams.DownloadResponse

/**
 * A project's logs as plain text that the browser shows, rather than a file it saves: the handler
 * answers `Content-Disposition: inline` and the link ([logLink]) carries no `download` attribute; it
 * takes both.
 */
object Logs {
    /** Build [build]'s log, as `BuildFolder.getBuildLog` keeps it. */
    fun buildLog(id: ProjectId, build: Build): DownloadHandler = text("${id.id}-build-${build.number}.txt") {
        Services.get().builds.getBuildLog(id, build.number)
    }

    /** What the app printed, as `Projects.getRunLogs` reads it; empty while it doesn't run. */
    fun runLog(id: ProjectId): DownloadHandler = text("${id.id}-run.txt") {
        Services.get().projects.getRunLogs(id)
    }

    private fun text(fileName: String, read: () -> String): DownloadHandler = DownloadHandler.fromInputStream {
        DownloadResponse(read().byteInputStream(), fileName, "text/plain; charset=utf-8", -1)
    }.inline()
}

/** A link opening a [Logs] [handler]'s log in a tab of its own. */
fun (@VaadinDsl HasComponents).logLink(text: String, handler: DownloadHandler, block: (@VaadinDsl Anchor).() -> Unit = {}): Anchor =
    init(Anchor(handler, AttachmentType.INLINE, text)) {
        setTarget("_blank")
        block()
    }
