package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.kaributesting.v10.NotFoundError
import com.github.mvysny.kaributesting.v10._click
import com.github.mvysny.kaributesting.v10._download
import com.github.mvysny.kaributesting.v10._expect
import com.github.mvysny.kaributesting.v10._expectNone
import com.github.mvysny.kaributesting.v10._expectOne
import com.github.mvysny.kaributesting.v10._get
import com.github.mvysny.kaributesting.v10.expectNotifications
import com.github.mvysny.kaributesting.v10.pro._fireConfirm
import com.github.mvysny.kaributools.navigateTo
import com.github.mvysny.shepherd.api.GitRepo
import com.github.mvysny.shepherd.api.Project
import com.github.mvysny.shepherd.api.ProjectId
import com.github.mvysny.shepherd.web.AbstractAppTest
import com.github.mvysny.shepherd.web.Bootstrap
import com.github.mvysny.shepherd.web.ui.components.DeployKeyPanel
import com.vaadin.flow.component.button.Button
import com.vaadin.flow.component.confirmdialog.ConfirmDialog
import com.vaadin.flow.component.html.Anchor
import com.vaadin.flow.component.textfield.TextArea
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.expect

class ProjectOverviewRouteTest : AbstractAppTest() {
    private val adminsProject: Project = Bootstrap.getClient().getAllProjects(null)
        .first { it.project.id.id == "vaadin-boot-example-gradle" }
        .project
    private val projectSharedWithUser: Project = Bootstrap.getClient().getAllProjects(null)
        .first { it.project.id.id == "my-fake-project2" }
        .project

    @BeforeEach fun navigate() {
        login()
        navigateTo(ProjectOverviewRoute::class, adminsProject.id.id)
    }

    @Test fun smoke() {
        _expect<ProjectOverviewRoute>()
    }

    @Test fun userCantSeeAdminsProject() {
        loginUser()
        assertThrows<NotFoundError> {
            navigateTo(ProjectOverviewRoute::class, adminsProject.id.id)
        }
    }

    @Test fun userCanSeeHisProject() {
        loginUser()
        navigateTo(ProjectOverviewRoute::class, projectSharedWithUser.id.id)
    }

    @Test fun adminCanSeeUserProject() {
        navigateTo(ProjectOverviewRoute::class, projectSharedWithUser.id.id)
    }

    @Test fun navigateToNonExistingProject() {
        assertThrows<NotFoundError> {
            navigateTo(ProjectOverviewRoute::class, "non-existing-project")
        }
    }

    @Test fun navigateToURLWithInvalidProjectID() {
        expect(false) { ProjectId.isValid("---invalid") }
        assertThrows<NotFoundError> {
            navigateTo(ProjectOverviewRoute::class, "---invalid")
        }
    }

    @Test fun editProject() {
        _get<Button> { text = "Edit Project" }._click()
        _expectOne<EditProjectRoute>()
    }

    @Test fun lastBuilds() {
        _get<Button> { text = "Last Builds" }._click()
        _expectOne<ProjectBuildsRoute>()
    }

    @Test fun downloadRuntimeLogs() {
        val log = _get<Anchor> { text = "Runtime Logs" }._download().toString(Charsets.UTF_8)
        expect(true, log) { log.contains("Vaadin is running in production mode") }
    }

    @Test fun deleteProject() {
        val doomed = adminsProject.copy(id = ProjectId("doomed"))
        Bootstrap.getClient().createProject(doomed)
        navigateTo(ProjectOverviewRoute::class, doomed.id.id)
        _get<Button> { text = "Delete Project" }._click()
        _get<ConfirmDialog>()._fireConfirm()

        expectNotifications("Project doomed deleted successfully")
        expect(false) { Bootstrap.getClient().existsProject(doomed.id) }
        _expectOne<ProjectListRoute>()
    }
}
