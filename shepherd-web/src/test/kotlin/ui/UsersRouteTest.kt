package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.kaributesting.v10.MockAccessDeniedException
import com.github.mvysny.kaributesting.v10._click
import com.github.mvysny.kaributesting.v10._clickRenderer
import com.github.mvysny.kaributesting.v10._expectDisabled
import com.github.mvysny.kaributesting.v10._expectNoDialogs
import com.github.mvysny.kaributesting.v10._expectOne
import com.github.mvysny.kaributesting.v10._findAll
import com.github.mvysny.kaributesting.v10._get
import com.github.mvysny.kaributesting.v10._value
import com.github.mvysny.kaributesting.v10.expectNotifications
import com.github.mvysny.kaributesting.v10.pro._fireConfirm
import com.github.mvysny.kaributools.navigateTo
import com.github.mvysny.shepherd.web.AbstractAppTest
import com.github.mvysny.shepherd.web.security.User
import com.github.mvysny.shepherd.web.security.UserRegistry
import com.github.mvysny.shepherd.web.security.UserRoles
import com.github.mvysny.shepherd.web.ui.components.FormDialog
import com.vaadin.flow.component.button.Button
import com.vaadin.flow.component.confirmdialog.ConfirmDialog
import com.vaadin.flow.component.grid.Grid
import com.vaadin.flow.component.textfield.EmailField
import com.vaadin.flow.component.textfield.PasswordField
import com.vaadin.flow.component.textfield.TextField
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.expect

class UsersRouteTest : AbstractAppTest() {
    @Test fun cantNavigateWithoutLoggingIn() {
        navigateTo<UsersRoute>()
        _expectOne<LoginRoute>()
    }

    @Test fun adminCanNavigate() {
        login()
        navigateTo<UsersRoute>()
        _expectOne<UsersRoute>()
    }

    @Test
    fun userCantNavigate() {
        loginUser()
        assertThrows<MockAccessDeniedException> { navigateTo<UsersRoute>() }
    }

    private fun usersGrid(): Grid<User> = _get<Grid<User>>()
    private fun rowOf(email: String): Int = usersGrid()._findAll().indexOfFirst { it.email == email }

    @Test fun createUser() {
        login()
        navigateTo<UsersRoute>()
        _get<Button> { text = "Create User" }._click()
        _get<EmailField> { label = "E-mail" }._value = "new@vaadin.com"
        _get<TextField> { label = "Name" }._value = "New User"
        _get<PasswordField> { label = "Password" }._value = "secret"
        _get<Button> { text = "Save" }._click()

        _expectNoDialogs()
        expect(true) { UserRegistry.get().findByEmail("new@vaadin.com")!!.passwordMatches("secret") }
        expect(true) { rowOf("new@vaadin.com") >= 0 }
    }

    @Test fun createInvalidUserKeepsTheDialogOpen() {
        login()
        navigateTo<UsersRoute>()
        _get<Button> { text = "Create User" }._click()
        _get<EmailField> { label = "E-mail" }._value = "not an e-mail"
        _get<Button> { text = "Save" }._click()

        expectNotifications("There are errors in the form")
        _expectOne<FormDialog<*>>()
        expect(null) { UserRegistry.get().findByEmail("not an e-mail") }
    }

    @Test fun editUser() {
        UserRegistry.get().create(User("edited@vaadin.com", "Before", setOf(UserRoles.USER)).apply { setPassword("pwd") })
        login()
        navigateTo<UsersRoute>()
        usersGrid()._clickRenderer(rowOf("edited@vaadin.com"), "edit")
        _get<EmailField> { label = "E-mail" }._expectDisabled()
        _get<TextField> { label = "Name" }._value = "After"
        _get<Button> { text = "Save" }._click()

        _expectNoDialogs()
        val user = UserRegistry.get().findByEmail("edited@vaadin.com")!!
        expect("After") { user.name }
        expect(true) { user.passwordMatches("pwd") } // an empty password field keeps the password
    }

    @Test fun deleteUser() {
        UserRegistry.get().create(User("doomed@vaadin.com", "Doomed", setOf(UserRoles.USER)))
        login()
        navigateTo<UsersRoute>()
        usersGrid()._clickRenderer(rowOf("doomed@vaadin.com"), "trash")
        _get<ConfirmDialog>()._fireConfirm()

        expectNotifications("User doomed@vaadin.com deleted successfully")
        expect(null) { UserRegistry.get().findByEmail("doomed@vaadin.com") }
        expect(-1) { rowOf("doomed@vaadin.com") }
    }
}
