package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.kaributesting.v10.MockAccessDeniedException
import com.github.mvysny.kaributesting.v10._click
import com.github.mvysny.kaributesting.v10._expectOne
import com.github.mvysny.kaributesting.v10._get
import com.github.mvysny.kaributools.navigateTo
import com.github.mvysny.shepherd.web.AbstractAppTest
import com.github.mvysny.shepherd.web.Bootstrap
import com.github.mvysny.shepherd.web.ui.components.ShepherdStatsTable
import com.vaadin.flow.component.button.Button
import com.vaadin.flow.component.html.Span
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
    fun shutDown() {
        login()
        navigateTo<AdminRoute>()
        _expectOne<Span> { text = "Working normally" }
        val stats = { _get<ShepherdStatsTable>().element.textRecursively }
        expect(true, stats()) { stats().contains("Builder: StatsOK; ") }
        _get<Button> { text = "Shut Down" }._click()
        _expectOne<Span> { text = "Shepherd is shut down, you can now update the host machine. Note that updating Jenkins can abort the shutdown mode and resume Shepherd" }
        expect(true) { Bootstrap.getClient().builder.isShuttingDown() }
        expect(true, stats()) { stats().contains("Builder: StatsSHUT DOWN; ") }
    }
}
