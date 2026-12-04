package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.kaributesting.v10.MockAccessDeniedException
import com.github.mvysny.kaributesting.v10.MockVaadin
import com.github.mvysny.kaributesting.v10._click
import com.github.mvysny.kaributesting.v10._expectDisabled
import com.github.mvysny.kaributesting.v10._expectNone
import com.github.mvysny.kaributesting.v10._expectOne
import com.github.mvysny.kaributesting.v10._find
import com.github.mvysny.kaributesting.v10._get
import com.github.mvysny.kaributesting.v10.pro._fireCancel
import com.github.mvysny.kaributesting.v10.pro._fireConfirm
import com.github.mvysny.kaributools.navigateTo
import com.github.mvysny.shepherd.web.AbstractAppTest
import com.github.mvysny.shepherd.web.Services
import com.github.mvysny.shepherd.web.backend.ProjectId
import com.github.mvysny.shepherd.web.ui.components.Meter
import com.vaadin.flow.component.button.Button
import com.vaadin.flow.component.confirmdialog.ConfirmDialog
import com.vaadin.flow.component.html.Span
import com.vaadin.flow.component.sidenav.SideNavItem
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.expect

class BoxRouteTest : AbstractAppTest() {
    /** Whether the panel names [id], as building or queued. */
    private fun BuildsPanel.shows(id: ProjectId): Boolean = _find<Span>().any { id.id in it.text.split(", ") }

    @Test
    fun cantNavigateWithoutLoggingIn() {
        navigateTo<BoxRoute>()
        _expectOne<LoginRoute>()
    }

    @Test
    fun adminCanNavigate() {
        login()
        navigateTo<BoxRoute>()
        _expectOne<BoxRoute>()
    }

    @Test
    fun userCantNavigate() {
        loginUser()
        assertThrows<MockAccessDeniedException> { navigateTo<BoxRoute>() }
    }

    @Test
    fun userSeesNoAdminMenu() {
        loginUser()
        _expectNone<SideNavItem> { predicates.add { it.label in setOf("Users", "Box") } }
    }

    @Test
    fun shutDown() {
        login()
        navigateTo<BoxRoute>()
        _expectOne<Span> { text = "Working normally" }

        // it asks first
        _get<Button> { text = "Shut down builds" }._click()
        _get<ConfirmDialog>()._fireCancel()
        expect(false) { Services.get().builder.isShuttingDown() }

        _get<Button> { text = "Shut down builds" }._click()
        _get<ConfirmDialog>()._fireConfirm()
        MockVaadin.clientRoundtrip()  // the push that BuildsPanel's listener queues
        _expectOne<Span> { text = "Shepherd is shut down, you can now update the host machine. Restarting the admin resumes the builds" }
        expect(true) { Services.get().builder.isShuttingDown() }
        _get<Button> { text = "Shut down builds" }._expectDisabled()
    }

    @Test
    fun theBuildsFollowTheBuilder() {
        login()
        navigateTo<BoxRoute>()
        val panel = _get<BuildsPanel>()
        val id = ProjectId("vaadin-boot-example-gradle")
        expect(false) { panel.shows(id) }
        try {
            Services.get().builder.build(id)
            MockVaadin.clientRoundtrip()
            expect(true) { panel.shows(id) }
        } finally {
            Services.get().builder.cancel(id)
        }
        MockVaadin.clientRoundtrip()
        expect(false) { panel.shows(id) }
    }

    @Test
    fun aDetachedPanelStopsFollowing() {
        login()
        navigateTo<BoxRoute>()
        val panel = _get<BuildsPanel>()
        navigateTo<ProjectListRoute>()
        val id = ProjectId("vaadin-boot-example-gradle")
        try {
            Services.get().builder.build(id)
            MockVaadin.clientRoundtrip()
            expect(false) { panel.shows(id) }
        } finally {
            Services.get().builder.cancel(id)
        }
    }

    @Test
    fun meters() {
        login()
        navigateTo<BoxRoute>()
        expect(2) { _get<QuotaPanel>()._find<Meter>().size }
        expect(3) { _get<HostPanel>()._find<Meter>().size }
    }
}
