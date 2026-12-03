package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.kaributesting.v10._download
import com.github.mvysny.kaributesting.v10._expect
import com.github.mvysny.kaributesting.v10._get
import com.github.mvysny.kaributesting.v10._getCellComponent
import com.github.mvysny.kaributesting.v10.expectRows
import com.github.mvysny.kaributools.navigateTo
import com.github.mvysny.shepherd.web.backend.Build
import com.github.mvysny.shepherd.web.backend.Project
import com.github.mvysny.shepherd.web.backend.ProjectId
import com.github.mvysny.shepherd.web.AbstractAppTest
import com.github.mvysny.shepherd.web.Services
import com.vaadin.flow.component.UI
import com.vaadin.flow.component.grid.Grid
import com.vaadin.flow.component.html.Anchor
import com.vaadin.flow.component.html.H2
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.expect

class ProjectBuildsRouteTest : AbstractAppTest() {
    // the one Services.newFake() seeds with a build
    private val fakeProject: Project = Services.get().descriptors.getProjectInfo(ProjectId("vaadin-boot-example-gradle"))

    @BeforeEach fun navigate() {
        login()
        navigateTo(ProjectBuildsRoute::class, fakeProject.id.id)
    }

    @Test fun smoke() {
        _expect<ProjectBuildsRoute>()
        _expect<H2> { text = "${fakeProject.id.id}: Builds" }
    }

    @Test fun downloadBuildLog() {
        val grid = _get<Grid<Build>>()
        grid.expectRows(1)
        // a fresh cell component, which registers its download handler once attached
        val link = grid._getCellComponent(0, "log") as Anchor
        UI.getCurrent().add(link)
        val log = link._download().toString(Charsets.UTF_8)
        expect(true, log) { log.contains("Deployed vaadin-boot-example-gradle") }
    }
}
