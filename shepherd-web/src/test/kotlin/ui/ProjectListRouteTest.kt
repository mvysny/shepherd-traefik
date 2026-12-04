package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.kaributesting.v10._click
import com.github.mvysny.kaributesting.v10._clickItem
import com.github.mvysny.kaributesting.v10._expect
import com.github.mvysny.kaributesting.v10._expectNone
import com.github.mvysny.kaributesting.v10._expectOne
import com.github.mvysny.kaributesting.v10._get
import com.github.mvysny.kaributesting.v10._getCellComponent
import com.github.mvysny.kaributesting.v10._getFormatted
import com.github.mvysny.kaributesting.v10._value
import com.github.mvysny.kaributesting.v10.expectNotifications
import com.github.mvysny.kaributesting.v10.expectRows
import com.github.mvysny.kaributesting.v10.MockVaadin
import com.github.mvysny.kaributools.navigateTo
import com.github.mvysny.shepherd.web.backend.ProjectId
import com.github.mvysny.shepherd.web.backend.ProjectView
import com.github.mvysny.shepherd.web.AbstractAppTest
import com.github.mvysny.shepherd.web.Services
import com.github.mvysny.shepherd.web.ui.components.BoxSummary
import com.github.mvysny.shepherd.web.ui.components.BuildBadge
import com.vaadin.flow.component.button.Button
import com.vaadin.flow.component.dialog.Dialog
import com.vaadin.flow.component.grid.Grid
import com.vaadin.flow.component.html.Anchor
import com.vaadin.flow.component.textfield.TextField
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.expect

class ProjectListRouteTest : AbstractAppTest() {
    @BeforeEach fun navigate() {
        login()
        navigateTo<ProjectListRoute>()
    }

    private fun grid(): Grid<ProjectView> = _get<Grid<ProjectView>>()

    @Test fun smoke() {
        _expect<ProjectListRoute>()
        val grid = grid()
        grid.expectRows(2)
        expect("my-fake-project2") { grid._get(0).project.id.id }
        expect("vaadin-boot-example-gradle") { grid._get(1).project.id.id }
        expect("Martin Vysny") { grid._getFormatted(0, "owner") }
        expect("256 MB") { grid._getFormatted(0, "memory") }
    }

    @Test fun theBuildColumnShowsTheLastBuild() {
        // my-fake-project2 waits for its first build, which the fake's builder never runs
        expect("Queued") { (grid()._getCellComponent(0, "build") as BuildBadge).text }
        expect("Passed") { (grid()._getCellComponent(1, "build") as BuildBadge).text }
    }

    @Test fun theBuildColumnAndTheSummaryFollowTheBuilder() {
        val id = ProjectId("vaadin-boot-example-gradle")
        try {
            Services.get().builder.build(id)
            MockVaadin.clientRoundtrip()
            expect("Queued") { (grid()._getCellComponent(1, "build") as BuildBadge).text }
            expect("2 projects · apps take 512 of 6144 MB · 2 queued") { _get<BoxSummary>().text }
        } finally {
            Services.get().builder.cancel(id)
        }
        MockVaadin.clientRoundtrip()
        expect("Passed") { (grid()._getCellComponent(1, "build") as BuildBadge).text }
    }

    @Test fun theAppLinkOpensInANewTab() {
        val link = grid()._getCellComponent(1, "url")._get<Anchor>()
        expect("https://vaadin-boot-example-gradle.v-herd.app") { link.href }
        expect("vaadin-boot-example-gradle.v-herd.app") { link.text }
        expect("_blank") { link.target.get() }
    }

    @Test fun aRowOpensItsProject() {
        grid()._clickItem(1)
        _expectOne<ProjectOverviewRoute>()
    }

    @Test fun theGridHoldsNoActions() {
        _expectNone<Button> { text = "Restart" }
        _expectNone<Button> { text = "Delete" }
    }

    @Test fun summary() {
        // my-fake-project2 waits in the queue of the fake's builder, which never runs
        expect("2 projects · apps take 512 of 6144 MB · 1 queued") { _get<BoxSummary>().text }
    }

    @Test fun filter() {
        _get<TextField> { id = "filter" }._value = "BOOT-EXAMPLE"
        grid().expectRows(1)
        expect("vaadin-boot-example-gradle") { grid()._get(0).project.id.id }
        _get<TextField> { id = "filter" }._value = ""
        grid().expectRows(2)
    }

    @Test fun createProjectWithTakenIdFails() {
        _get<Button> { text = "New project" }._click()
        _get<TextField> { id = "projectid" }._value = "my-fake-project2"
        _get<TextField> { id = "description" }._value = "A clash"
        _get<TextField> { id = "gitRepoURL" }._value = "https://github.com/mvysny/foo"
        _get<TextField> { id = "gitRepoBranch" }._value = "main"
        _get<Button> { text = "Save" }._click()

        expectNotifications("There are errors in the form: my-fake-project2: project already exists")
        _expectOne<Dialog>()
    }

    @Test fun userSeesProjectForWhichItIsAdditionalAdmin() {
        loginUser()
        _expect<ProjectListRoute>()
        val grid = grid()
        grid.expectRows(1)
        expect("my-fake-project2") { grid._get(0).project.id.id }
    }
}
