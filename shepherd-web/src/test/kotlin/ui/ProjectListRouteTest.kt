package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.kaributesting.v10._click
import com.github.mvysny.kaributesting.v10._clickRenderer
import com.github.mvysny.kaributesting.v10._expect
import com.github.mvysny.kaributesting.v10._expectOne
import com.github.mvysny.kaributesting.v10._get
import com.github.mvysny.kaributesting.v10._value
import com.github.mvysny.kaributesting.v10.expectNotifications
import com.github.mvysny.kaributesting.v10.expectRow
import com.github.mvysny.kaributesting.v10.expectRows
import com.github.mvysny.kaributesting.v10.pro._fireConfirm
import com.github.mvysny.kaributesting.v10.pro._getText
import com.github.mvysny.kaributools.navigateTo
import com.github.mvysny.shepherd.web.backend.ProjectId
import com.github.mvysny.shepherd.web.backend.ProjectView
import com.github.mvysny.shepherd.web.AbstractAppTest
import com.github.mvysny.shepherd.web.Services
import com.github.mvysny.shepherd.web.ui.components.ShepherdStatsTable
import com.vaadin.flow.component.UI
import com.vaadin.flow.component.button.Button
import com.vaadin.flow.component.confirmdialog.ConfirmDialog
import com.vaadin.flow.component.dialog.Dialog
import com.vaadin.flow.component.grid.Grid
import com.vaadin.flow.component.textfield.TextField
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.expect

class ProjectListRouteTest : AbstractAppTest() {
    private val fakeProject = Services.get().descriptors.getProjectInfo(ProjectId("vaadin-boot-example-gradle"))

    @BeforeEach fun navigate() {
        login()
        navigateTo<ProjectListRoute>()
    }

    @Test fun smoke() {
        _expect<ProjectListRoute>()
        val grid = _get<Grid<ProjectView>>()
        grid.expectRows(2)
        grid.expectRow(0,  "HorizontalLayout[@style='justify-content:flex-start;align-items:baseline']", "RouterLink[text='my-fake-project2']", "Martin Vysny <mavi@vaadin.com>", "Anchor[text='https://github.com/mvysny/vaadin-boot-example-gradle', href='https://github.com/mvysny/vaadin-boot-example-gradle']", "VerticalLayout[@style='width:100%;justify-content:flex-start;align-items:flex-start']", "Button[icon='vaadin:refresh', @theme='icon small tertiary-inline']", "Button[icon='vaadin:trash', @theme='icon small tertiary-inline']")
        grid.expectRow(1,  "HorizontalLayout[@style='justify-content:flex-start;align-items:baseline']", "RouterLink[text='vaadin-boot-example-gradle']", "Martin Vysny <mavi@vaadin.com>", "Anchor[text='https://github.com/mvysny/vaadin-boot-example-gradle', href='https://github.com/mvysny/vaadin-boot-example-gradle']", "VerticalLayout[@style='width:100%;justify-content:flex-start;align-items:flex-start']", "Button[icon='vaadin:refresh', @theme='icon small tertiary-inline']", "Button[icon='vaadin:trash', @theme='icon small tertiary-inline']")
    }

    @Test fun homePageThatIsNoWebAddressIsText() {
        val gitDaemon = ProjectId("zz-git-daemon")
        Services.get().projects.create(fakeProject.copy(id = gitDaemon, gitRepo = fakeProject.gitRepo.copy(url = "git://10.99.1.1/hello")))
        try {
            UI.getCurrent().page.reload()
            _get<Grid<ProjectView>>().expectRow(2, "HorizontalLayout[@style='justify-content:flex-start;align-items:baseline']", "RouterLink[text='zz-git-daemon']", "Martin Vysny <mavi@vaadin.com>", "Span[text='git://10.99.1.1/hello']", "VerticalLayout[@style='width:100%;justify-content:flex-start;align-items:flex-start']", "Button[icon='vaadin:refresh', @theme='icon small tertiary-inline']", "Button[icon='vaadin:trash', @theme='icon small tertiary-inline']")
        } finally {
            Services.get().projects.delete(gitDaemon)
        }
    }

    @Test fun restart() {
        _get<Grid<ProjectView>>()._clickRenderer(0, "refresh")
        expectNotifications("Project my-fake-project2 restarted successfully")
    }

    @Test fun delete() {
        val doomed = ProjectId("zz-doomed")
        Services.get().projects.create(fakeProject.copy(id = doomed))
        try {
            UI.getCurrent().page.reload()
            val grid = _get<Grid<ProjectView>>()
            grid.expectRows(3)
            val stats = { _get<ShepherdStatsTable>().element.textRecursively }
            expect(true, stats()) { stats().contains("Project Count3") }
            grid._clickRenderer(2, "trash")
            expect(true, _get<ConfirmDialog>()._getText()) { _get<ConfirmDialog>()._getText().contains("Delete project zz-doomed?") }
            _get<ConfirmDialog>()._fireConfirm()

            expectNotifications("Project zz-doomed deleted successfully")
            expect(false) { Services.get().descriptors.existsProject(doomed) }
            _get<Grid<ProjectView>>().expectRows(2)
            // the stats as well as the grid: the route is reused, not rebuilt
            expect(true, stats()) { stats().contains("Project Count2") }
        } finally {
            Services.get().projects.delete(doomed)
        }
    }

    @Test fun createProjectWithTakenIdFails() {
        _get<Button> { text = "Create New Project" }._click()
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
        val grid = _get<Grid<ProjectView>>()
        grid.expectRows(1)
        grid.expectRow(0,  "HorizontalLayout[@style='justify-content:flex-start;align-items:baseline']", "RouterLink[text='my-fake-project2']", "Martin Vysny <mavi@vaadin.com>", "Anchor[text='https://github.com/mvysny/vaadin-boot-example-gradle', href='https://github.com/mvysny/vaadin-boot-example-gradle']", "VerticalLayout[@style='width:100%;justify-content:flex-start;align-items:flex-start']", "Button[icon='vaadin:refresh', @theme='icon small tertiary-inline']", "Button[icon='vaadin:trash', @theme='icon small tertiary-inline']")
    }
}
