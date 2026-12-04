package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.kaributesting.v10.MockAccessDeniedException
import com.github.mvysny.kaributesting.v10._click
import com.github.mvysny.kaributesting.v10._expectDisabled
import com.github.mvysny.kaributesting.v10._expectNone
import com.github.mvysny.kaributesting.v10._expectOne
import com.github.mvysny.kaributesting.v10._get
import com.github.mvysny.kaributesting.v10.pro._fireCancel
import com.github.mvysny.kaributesting.v10.pro._fireConfirm
import com.github.mvysny.kaributools.navigateTo
import com.github.mvysny.shepherd.web.AbstractAppTest
import com.github.mvysny.shepherd.web.Services
import com.vaadin.flow.component.button.Button
import com.vaadin.flow.component.confirmdialog.ConfirmDialog
import com.vaadin.flow.component.html.Span
import com.vaadin.flow.component.sidenav.SideNavItem
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.expect

class AdminRouteTest : AbstractAppTest() {
    @Test
    fun cantNavigateWithoutLoggingIn() {
        navigateTo<AdminRoute>()
        _expectOne<LoginRoute>()
    }

    @Test
    fun adminCanNavigate() {
        login()
        navigateTo<AdminRoute>()
        _expectOne<AdminRoute>()
    }

    @Test
    fun userCantNavigate() {
        loginUser()
        assertThrows<MockAccessDeniedException> { navigateTo<AdminRoute>() }
    }

    @Test
    fun userSeesNoAdminMenu() {
        loginUser()
        _expectNone<SideNavItem> { predicates.add { it.label in setOf("Users", "Box") } }
    }

    @Test
    fun shutDown() {
        login()
        navigateTo<AdminRoute>()
        _expectOne<Span> { text = "Working normally" }

        // it asks first
        _get<Button> { text = "Shut down builds" }._click()
        _get<ConfirmDialog>()._fireCancel()
        expect(false) { Services.get().builder.isShuttingDown() }

        _get<Button> { text = "Shut down builds" }._click()
        _get<ConfirmDialog>()._fireConfirm()
        _expectOne<Span> { text = "Shepherd is shut down, you can now update the host machine. Restarting the admin resumes the builds" }
        expect(true) { Services.get().builder.isShuttingDown() }
        _get<Button> { text = "Shut down builds" }._expectDisabled()
    }
}
