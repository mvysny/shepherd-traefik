package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.kaributesting.v10._expectValid
import com.github.mvysny.kaributesting.v10._get
import com.github.mvysny.kaributesting.v10._setValue
import com.github.mvysny.shepherd.web.backend.GitRepo
import com.github.mvysny.shepherd.web.backend.Project
import com.github.mvysny.shepherd.web.AbstractAppTest
import com.github.mvysny.shepherd.web.Services
import com.github.mvysny.shepherd.web.security.getCurrentUser
import com.github.mvysny.shepherd.web.ui.components.SimpleStringSetField
import com.vaadin.flow.component.UI
import com.vaadin.flow.component.checkbox.Checkbox
import com.vaadin.flow.component.textfield.TextField
import org.junit.jupiter.api.Test
import kotlin.test.expect

class ProjectFormTest : AbstractAppTest() {
    private val fakeProject: Project = Services.get().projects.list()[0].project

    @Test fun smoke() {
        login()
        var form = ProjectForm(false)
        form.binder.readBean(fakeProject.toMutable())
        form.binder.readBean(fakeProject.toMutable())
        form = ProjectForm(true)
        form.binder.readBean(fakeProject.toMutable())
        form.binder.readBean(fakeProject.toMutable())
    }

    @Test fun createProjectFillAllFields() {
        login()
        var form = ProjectForm(true)
        val project = MutableProject.newEmpty(getCurrentUser())
        form.binder.readBean(project)
        UI.getCurrent().add(form)
        _get<TextField> { id = "projectid" }._setValue("my-project-2")
        _get<TextField> { id = "description" } ._setValue("A cool project")
        _get<TextField> { id = "gitRepoURL" } ._setValue("git@github.com:mvysny/shepherd-java-client.git")
        _get<TextField> { id = "gitRepoBranch" } ._setValue("main")
        _get<Checkbox> { id = "gitRepoPrivate" } ._setValue(true)
        _get<SimpleStringSetField> { id = "additionalAdmins" } ._setValue(setOf("foo", "bar", "baz"))

        form.binder._expectValid()
        expect(true) { form.writeIfValid(project) }

        val myproject = project.toProject(Services.get().projects)
        expect("my-project-2") { myproject.id.id }
        expect("A cool project") { myproject.description }
        expect(GitRepo("git@github.com:mvysny/shepherd-java-client.git", "main", private = true)) { myproject.gitRepo }
        expect(true) { form.deployKey!!.publicKey.startsWith("ssh-ed25519 ") }
        expect(setOf("mavi@vaadin.com", "foo", "bar", "baz")) { myproject.allAdmins }
    }

    private fun newProjectForm(): ProjectForm {
        login()
        val form = ProjectForm(true)
        form.binder.readBean(MutableProject.newEmpty(getCurrentUser()))
        UI.getCurrent().add(form)
        return form
    }

    private fun field(id: String): TextField = _get<TextField> { this.id = id }

    @Test fun `the branch starts empty, and is required`() {
        val form = newProjectForm()
        expect("") { field("gitRepoBranch").value }
        field("projectid")._setValue("my-project")
        field("description")._setValue("A cool project")
        field("gitRepoURL")._setValue("https://github.com/mvysny/foo")
        expect(false) { form.binder.validate().isOk }
        field("gitRepoBranch")._setValue("main")
        form.binder._expectValid()
    }

    @Test fun `the repository URL fills in the rest`() {
        newProjectForm()
        field("gitRepoURL")._setValue("https://github.com/mvysny/vaadin-boot-example-maven")
        expect("vaadin-boot-example-maven") { field("projectid").value }
        expect("https://github.com/mvysny/vaadin-boot-example-maven") { field("webpage").value }
        expect("Vaadin example app running in Embedded Jetty") { field("description").value }
        expect("master") { field("gitRepoBranch").value }
        expect("Publish at https://vaadin-boot-example-maven.v-herd.app") { _get<Checkbox> { id = "publishOnMainDomain" }.label }
    }

    @Test fun `another URL replaces what the last one filled in, never what the user typed`() {
        newProjectForm()
        field("description")._setValue("My demo")
        field("gitRepoURL")._setValue("https://github.com/mvysny/vaadin-boot-example-maven")
        expect("My demo") { field("description").value }
        expect("master") { field("gitRepoBranch").value }

        field("projectid")._setValue("my-demo")
        field("gitRepoURL")._setValue("git@github.com:vaadin/Secret_Demo.git")
        expect("my-demo") { field("projectid").value }
        expect("My demo") { field("description").value }
        expect("") { field("webpage").value }
        expect("") { field("gitRepoBranch").value }

        field("projectid")._setValue("")
        field("gitRepoURL")._setValue("git@github.com:vaadin/other-demo.git")
        expect("other-demo") { field("projectid").value }
    }

    @Test fun `an SSH URL ticks private, and shows the deploy key`() {
        val form = newProjectForm()
        val private = _get<Checkbox> { id = "gitRepoPrivate" }
        field("gitRepoURL")._setValue("git@github.com:vaadin/secret-demo.git")
        expect(true) { private.value }
        expect(true) { form.deployKey!!.publicKey.startsWith("ssh-ed25519 ") }

        field("gitRepoURL")._setValue("https://github.com/vaadin/secret-demo")
        expect(false) { private.value }
        expect(null) { form.deployKey }

        // even over the user's own tick: a private repo takes an SSH URL
        private._setValue(true)
        field("gitRepoURL")._setValue("https://github.com/vaadin/other-demo")
        expect(false) { private.value }
    }

    @Test fun `editing fills in nothing`() {
        login()
        val form = ProjectForm(false)
        form.binder.readBean(fakeProject.toMutable())
        UI.getCurrent().add(form)
        expect(fakeProject.webpage.orEmpty()) { field("webpage").value }
        expect(fakeProject.description) { field("description").value }
    }
}
