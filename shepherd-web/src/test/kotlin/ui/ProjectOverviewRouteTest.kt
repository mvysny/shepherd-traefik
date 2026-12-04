package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.kaributesting.v10.MockVaadin
import com.github.mvysny.kaributesting.v10.NotFoundError
import com.github.mvysny.kaributesting.v10._click
import com.github.mvysny.kaributesting.v10._download
import com.github.mvysny.kaributesting.v10._expect
import com.github.mvysny.kaributesting.v10._expectNone
import com.github.mvysny.kaributesting.v10._expectOne
import com.github.mvysny.kaributesting.v10._get
import com.github.mvysny.kaributesting.v10._getCellComponent
import com.github.mvysny.kaributesting.v10._getFormatted
import com.github.mvysny.kaributesting.v10.expectNotifications
import com.github.mvysny.kaributesting.v10.expectRows
import com.github.mvysny.kaributesting.v10.pro._fireConfirm
import com.github.mvysny.kaributools.navigateTo
import com.github.mvysny.shepherd.web.backend.BuildRecord
import com.github.mvysny.shepherd.web.backend.BuildResult
import com.github.mvysny.shepherd.web.backend.GitRepo
import com.github.mvysny.shepherd.web.backend.Project
import com.github.mvysny.shepherd.web.backend.ProjectId
import com.github.mvysny.shepherd.web.AbstractAppTest
import com.github.mvysny.shepherd.web.Services
import com.github.mvysny.shepherd.web.ui.components.BoxSummary
import com.github.mvysny.shepherd.web.ui.components.BuildBadge
import com.github.mvysny.shepherd.web.ui.components.PageHeader
import com.vaadin.flow.component.UI
import com.vaadin.flow.component.button.Button
import com.vaadin.flow.component.confirmdialog.ConfirmDialog
import com.vaadin.flow.component.html.Anchor
import com.vaadin.flow.component.html.Span
import com.vaadin.flow.component.textfield.TextArea
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import kotlin.test.expect

class ProjectOverviewRouteTest : AbstractAppTest() {
    private val adminsProject: Project = Services.get().projects.list()
        .first { it.project.id.id == "vaadin-boot-example-gradle" }
        .project
    private val projectSharedWithUser: Project = Services.get().projects.list()
        .first { it.project.id.id == "my-fake-project2" }
        .project

    @BeforeEach fun navigate() {
        login()
        navigateTo(ProjectOverviewRoute::class, adminsProject.id.id)
    }

    @Test fun smoke() {
        _expect<ProjectOverviewRoute>()
        expect("vaadin-boot-example-gradle") { _get<PageHeader>().title }
        expect("Passed") { _get<PageHeader>()._get<BuildBadge>().text }
        _expectOne<Anchor> { text = "https://vaadin-boot-example-gradle.v-herd.app" }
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

    @Test fun homePageThatIsNoWebAddressIsText() {
        val gitDaemon = adminsProject.copy(id = ProjectId("zz-git-daemon"), gitRepo = adminsProject.gitRepo.copy(url = "git://10.99.1.1/hello"))
        Services.get().projects.create(gitDaemon)
        try {
            navigateTo(ProjectOverviewRoute::class, gitDaemon.id.id)
            _expect<Span>(2) { text = "git://10.99.1.1/hello" } // the repository and the home page
        } finally {
            Services.get().projects.delete(gitDaemon.id)
        }
    }

    @Test fun editProject() {
        _get<Button> { text = "Edit" }._click()
        _expectOne<EditProjectRoute>()
    }

    @Test fun buildNow() {
        val id = ProjectId("zz-build-now")
        Services.get().projects.create(adminsProject.copy(id = id))
        try {
            // the fake's builder never runs, so the build create() queued waits as the one asked for
            navigateTo(ProjectOverviewRoute::class, id.id)
            _get<Button> { text = "Build now" }._click()
            expectNotifications("Build of zz-build-now queued")
            expect(true) { id in Services.get().builder.getQueue() }
            MockVaadin.clientRoundtrip()  // the push the builder's listener queues
            expect("Queued") { _get<PageHeader>()._get<BuildBadge>().text }
        } finally {
            Services.get().projects.delete(id)
        }
    }

    @Test fun theBuildsFollowTheBuilder() {
        val id = ProjectId("zz-follow")
        Services.get().projects.create(adminsProject.copy(id = id))
        try {
            navigateTo(ProjectOverviewRoute::class, id.id)
            expect("Queued") { _get<PageHeader>()._get<BuildBadge>().text }
            _get<BuildsGrid>().expectRows(0)

            // as the build thread does: the build's first record, then the change
            Services.get().builds.write(id, BuildRecord(1, Instant.now().toEpochMilli(), BuildResult.BUILDING))
            Services.get().builder.cancel(id)
            MockVaadin.clientRoundtrip()
            expect("Building") { _get<PageHeader>()._get<BuildBadge>().text }
            _get<BuildsGrid>().expectRows(1)
        } finally {
            Services.get().projects.delete(id)
        }
    }

    @Test fun theRuntimeShowsWhatTheAppUses() {
        // the fake's every app takes 128 MB and half a core
        val runtime = _get<RuntimePanel>()
        runtime._expectOne<Span> { text = "128 of 256 MB" }
        runtime._expectOne<Span> { text = "0.5 of 1.0 cores" }
    }

    @Test fun restart() {
        _get<Button> { text = "Restart" }._click()
        expectNotifications("Project vaadin-boot-example-gradle restarted")
    }

    @Test fun builds() {
        val grid = _get<BuildsGrid>()
        grid.expectRows(1)
        expect("#1") { grid._getFormatted(0, "number") }
        expect("Passed") { (grid._getCellComponent(0, "outcome") as BuildBadge).text }
    }

    @Test fun buildLogOpensInTheBrowser() {
        // a fresh cell component, which registers its download handler once attached
        val link = _get<BuildsGrid>()._getCellComponent(0, "log") as Anchor
        UI.getCurrent().add(link)
        expect(false) { link.element.hasAttribute("download") }
        expect("_blank") { link.target.get() }
        val log = link._download().toString(Charsets.UTF_8)
        expect(true, log) { log.contains("Deployed vaadin-boot-example-gradle") }
    }

    @Test fun runtimeLogOpensInTheBrowser() {
        val link = _get<Anchor> { text = "Runtime log" }
        expect(false) { link.element.hasAttribute("download") }
        expect("_blank") { link.target.get() }
        val log = link._download().toString(Charsets.UTF_8)
        expect(true, log) { log.contains("Vaadin is running in production mode") }
    }

    @Test fun aPublicProjectHasNoDeployKey() {
        _expectNone<TextArea> { id = "deployKey" }
    }

    @Test fun aPrivateProjectShowsItsDeployKey() {
        val private = adminsProject.copy(id = ProjectId("zz-private"), gitRepo = GitRepo("git@github.com:mvysny/zz-private.git", "main", private = true))
        Services.get().projects.create(private)
        try {
            navigateTo(ProjectOverviewRoute::class, private.id.id)
            expect(Services.get().projects.getDeployKey(private.id)) { _get<TextArea> { id = "deployKey" }.value }
            expect("https://github.com/mvysny/zz-private/settings/keys") { _get<Anchor> { text = "The repo's deploy keys" }.href }
        } finally {
            Services.get().projects.delete(private.id)
        }
    }

    @Test fun deleteProject() {
        val doomed = adminsProject.copy(id = ProjectId("doomed"))
        Services.get().projects.create(doomed)
        navigateTo(ProjectOverviewRoute::class, doomed.id.id)
        _get<Button> { text = "Delete" }._click()
        _get<ConfirmDialog>()._fireConfirm()

        expectNotifications("Project doomed deleted")
        expect(false) { Services.get().descriptors.existsProject(doomed.id) }
        _expectOne<ProjectListRoute>()
        expect(true, _get<BoxSummary>().text) { _get<BoxSummary>().text.startsWith("2 projects ") }
    }
}
