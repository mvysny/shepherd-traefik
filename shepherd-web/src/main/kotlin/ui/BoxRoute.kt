package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.karibudsl.v10.KComposite
import com.github.mvysny.karibudsl.v10.button
import com.github.mvysny.karibudsl.v10.div
import com.github.mvysny.karibudsl.v10.onClick
import com.github.mvysny.karibudsl.v10.span
import com.github.mvysny.karibudsl.v10.verticalLayout
import com.github.mvysny.shepherd.web.Services
import com.github.mvysny.shepherd.web.host
import com.github.mvysny.shepherd.web.ui.components.card
import com.github.mvysny.shepherd.web.ui.components.confirmDialog
import com.github.mvysny.shepherd.web.ui.components.pageHeader
import com.vaadin.flow.component.button.Button
import com.vaadin.flow.component.button.ButtonVariant
import com.vaadin.flow.component.icon.VaadinIcon
import com.vaadin.flow.router.PageTitle
import com.vaadin.flow.router.Route
import jakarta.annotation.security.RolesAllowed

/**
 * The box, for the admin, kept current while open: the memory quota and the host's memory and disk
 * ([QuotaPanel], [HostPanel]), the builder ([BuildsPanel]); and the builds' shutdown before the
 * host's upkeep.
 */
@Route("box", layout = MainLayout::class)
@RolesAllowed("ADMIN")
@PageTitle("Box")
class BoxRoute : KComposite() {
    private lateinit var shutDown: Button

    private val layout = ui {
        verticalLayout(padding = false) {
            addClassName("page")

            pageHeader("Box") {
                below.span(host) { addClassName("secondary") }
                shutDown = actions.button("Shut down builds", VaadinIcon.STOP.create()) {
                    addThemeVariants(ButtonVariant.ERROR)
                    setTooltipText("Before the host's upkeep: no build starts until the admin restarts")
                    isEnabled = !Services.get().builder.isShuttingDown()
                    onClick { shutDownBuilds() }
                }
            }
            div {
                addClassName("cards")
                card("Memory quota") { quotaPanel() }
                card("Host") { hostPanel() }
                card("Builds") { buildsPanel() }
            }
        }
    }

    private fun shutDownBuilds() {
        confirmDialog("Shut the builds down? No build starts until the admin restarts; the build under way runs to its end.",
            "Shut down", destructive = true) {
            Services.get().builder.initiateShutdown()
            shutDown.isEnabled = false
        }
    }
}
