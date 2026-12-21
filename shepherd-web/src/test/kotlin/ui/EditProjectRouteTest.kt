package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.kaributesting.v10._click
import com.github.mvysny.kaributesting.v10._expect
import com.github.mvysny.kaributesting.v10._expectDisabled
import com.github.mvysny.kaributesting.v10._expectEnabled
import com.github.mvysny.kaributesting.v10._expectInvalid
import com.github.mvysny.kaributesting.v10._expectNone
import com.github.mvysny.kaributesting.v10._expectOne
import com.github.mvysny.kaributesting.v10._expectValid
import com.github.mvysny.kaributesting.v10._get
import com.github.mvysny.kaributesting.v10._setValue
import com.github.mvysny.kaributesting.v10._value
import com.github.mvysny.kaributesting.v10.expectNotifications
import com.github.mvysny.kaributools.navigateTo
import com.github.mvysny.shepherd.web.backend.GitRepo
import com.github.mvysny.shepherd.web.backend.Project
import com.github.mvysny.shepherd.web.backend.ProjectId
import com.github.mvysny.shepherd.web.backend.ProjectOwner
import com.github.mvysny.shepherd.web.backend.ProjectRuntime
import com.github.mvysny.shepherd.web.backend.Resources
import com.github.mvysny.shepherd.web.AbstractAppTest
import com.github.mvysny.shepherd.web.Services
import com.github.mvysny.shepherd.web.ui.components.DeployKeyPanel
import com.github.mvysny.shepherd.web.ui.components.SimpleStringSetField
import com.vaadin.flow.component.button.Button
import com.vaadin.flow.component.dialog.Dialog
import com.vaadin.flow.component.checkbox.Checkbox
import com.vaadin.flow.component.html.Anchor
import com.vaadin.flow.component.textfield.EmailField
import com.vaadin.flow.component.textfield.TextArea
import com.vaadin.flow.component.textfield.TextField
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.expect

class EditProjectRouteTest : AbstractAppTest() {
    private val fakeProject: Project = Services.get().projects.list()[0].project

    @BeforeEach fun navigate() {
        login()
        navigateTo(EditProjectRoute::class, fakeProject.id.id)
    }

    @Test fun smoke() {
        _expect<EditProjectRoute>()
        _expectOne<Checkbox> { label = "Publish at ${fakeProject.id.mainDomainURL("v-herd.app")}" }
    }

    @Test fun cancel() {
        _get<TextField> { id = "gitRepoBranch" } ._setValue("foobar")
        _get<Button> { text = "Cancel" } ._click()
        _expectOne<ProjectOverviewRoute>()
        expect(fakeProject.gitRepo.branch) { Services.get().projects.list()[0].project.gitRepo.branch }
    }

    @Test fun cantChangeStuffWhenEditingProject() {
        _get<TextField> { id = "projectid" } ._expectDisabled()
        _get<TextField> { id = "gitRepoURL" } ._expectDisabled()
        _get<TextField> { id = "gitRepoBranch" } ._expectEnabled()
        _get<Checkbox> { id = "gitRepoPrivate" } ._expectDisabled()
        _expectNone<DeployKeyPanel>()
    }

    @Test fun changeGitBranch() {
        _get<TextField> { id = "gitRepoBranch" } ._setValue("foobar")

        _get<ProjectForm>().binder._expectValid()
        _get<Button> { text = "Save & Apply" } ._click()
        _expectOne<ProjectOverviewRoute>()
        val project = Services.get().projects.list()[0].project
        expect("foobar") { project.gitRepo.branch }
    }

    @Test fun tickDataVolume() {
        _get<Checkbox> { id = "dataVolume" } ._setValue(true)
        _get<Button> { text = "Save & Apply" } ._click()
        _expectOne<ProjectOverviewRoute>()
        expect(true) { Services.get().projects.list()[0].project.runtime.dataVolume }
    }

    @Test fun ownerNamesCoAdmins() {
        val usersProject = ProjectId("users-project")
        Services.get().projects.create(Project(usersProject, "A user's project",
            gitRepo = GitRepo("https://github.com/mvysny/vaadin-boot-example-gradle", "master"),
            owner = ProjectOwner("User", "user@vaadin.com"),
            runtime = ProjectRuntime(Resources.defaultRuntimeResources)))
        loginUser()
        navigateTo(EditProjectRoute::class, usersProject.id)

        // handing the project over stays the admin's
        _get<TextField> { id = "projectOwnerName" } ._expectDisabled()
        _get<EmailField> { id = "projectOwnerEmail" } ._expectDisabled()
        val coAdmins = _get<SimpleStringSetField> { id = "additionalAdmins" }
        coAdmins._expectEnabled()
        val newCoAdmin = coAdmins._get<TextField> { id = "addItemTextField" }
        newCoAdmin._value = "jane@gmail.com"
        coAdmins._get<Button> { id = "addItemButton" } ._click()
        newCoAdmin._expectInvalid("Must be a @vaadin.com address")
        newCoAdmin._value = "Jane@vaadin.com"
        coAdmins._get<Button> { id = "addItemButton" } ._click()
        _get<Button> { text = "Save & Apply" } ._click()

        _expectOne<ProjectOverviewRoute>()
        val project = Services.get().descriptors.getProjectInfo(usersProject)
        expect(setOf("Jane@vaadin.com")) { project.additionalAdmins }
        expect(true) { project.canEdit("jane@vaadin.com") }
    }

    @Test fun createProjectAllFieldsEnabled() {
        navigateTo<ProjectListRoute>()
        _get<Button> { text = "New project" } ._click()
        _get<TextField> { id = "projectid" } ._expectEnabled()
        _get<TextField> { id = "gitRepoURL" } ._expectEnabled()
        _get<TextField> { id = "gitRepoBranch" } ._expectEnabled()
        _get<Checkbox> { id = "gitRepoPrivate" } ._expectEnabled()
    }

    @Test fun createBasicProject() {
        navigateTo<ProjectListRoute>()
        _expectNone<Dialog>()
        _get<Button> { text = "New project" } ._click()
        _expectOne<Dialog>()
        _get<TextField> { id = "projectid" } ._setValue("my-project")
        _get<TextField> { id = "description" } ._setValue("A cool project")
        _get<TextField> { id = "gitRepoURL" } ._setValue("https://github.com/mvysny/shepherd-java-client")
        _get<TextField> { id = "gitRepoBranch" } ._setValue("main")
        _expectNone<DeployKeyPanel>()

        _get<ProjectForm>().binder._expectValid()
        _get<Button> { text = "Save" } ._click()
        _expectNone<Dialog>()
        // the new project's page, which shows its first build queued
        _expectOne<ProjectOverviewRoute>()

        val allProjects = Services.get().projects.list()
        expect(true) {
            allProjects.any { it.project.id.id == "my-project" }
        }
        val myproject = allProjects.first { it.project.id.id == "my-project" } .project
        expect("my-project") { myproject.id.id }
        expect("A cool project") { myproject.description }
        expect(GitRepo("https://github.com/mvysny/shepherd-java-client", "main")) { myproject.gitRepo }
        expect(null) { Services.get().projects.getDeployKey(myproject.id) }
    }

    @Test fun createPrivateProject() {
        navigateTo<ProjectListRoute>()
        _get<Button> { text = "New project" } ._click()
        _get<TextField> { id = "projectid" } ._setValue("my-private-project")
        _get<TextField> { id = "description" } ._setValue("A cool project")
        _get<TextField> { id = "gitRepoURL" } ._setValue("git@github.com:mvysny/shepherd-java-client.git")
        _get<TextField> { id = "gitRepoBranch" } ._setValue("main")

        // ticking private shows the key at once, before Save, and where it goes
        _get<Checkbox> { id = "gitRepoPrivate" } ._setValue(true)
        val shown = _get<TextArea> { id = "deployKey" }.value
        expect(true, shown) { shown.startsWith("ssh-ed25519 ") }
        expect("https://github.com/mvysny/shepherd-java-client/settings/keys") { _get<Anchor> { text = "The repo's deploy keys" }.href }

        // an untick and a tick again keep the key the user may already have added
        _get<Checkbox> { id = "gitRepoPrivate" } ._setValue(false)
        _expectNone<DeployKeyPanel>()
        _get<Checkbox> { id = "gitRepoPrivate" } ._setValue(true)
        expect(shown) { _get<TextArea> { id = "deployKey" }.value }

        _get<Button> { text = "Save" } ._click()
        _expectNone<Dialog>()
        val project = Services.get().descriptors.getProjectInfo(ProjectId("my-private-project"))
        expect(GitRepo("git@github.com:mvysny/shepherd-java-client.git", "main", private = true)) { project.gitRepo }
        expect(shown) { Services.get().projects.getDeployKey(project.id) }
    }

    @Test fun anSshUrlTakesAPrivateRepo() {
        navigateTo<ProjectListRoute>()
        _get<Button> { text = "New project" } ._click()
        _get<TextField> { id = "projectid" } ._setValue("my-unticked-project")
        _get<TextField> { id = "description" } ._setValue("A cool project")
        _get<TextField> { id = "gitRepoURL" } ._setValue("git@github.com:mvysny/shepherd-java-client.git")
        _get<TextField> { id = "gitRepoBranch" } ._setValue("main")
        _get<Checkbox> { id = "gitRepoPrivate" } ._setValue(false)
        _get<Button> { text = "Save" } ._click()
        _expectOne<Dialog>()
        expectNotifications("There are errors in the form: 'git@github.com:mvysny/shepherd-java-client.git' is an SSH URL, which takes a private repo: Shepherd clones it with a deploy key of the project's own")
        expect(false) { Services.get().descriptors.existsProject(ProjectId("my-unticked-project")) }
    }
}