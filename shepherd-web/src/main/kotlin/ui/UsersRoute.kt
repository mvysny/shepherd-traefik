package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.karibudsl.v10.KComposite
import com.github.mvysny.karibudsl.v10.button
import com.github.mvysny.karibudsl.v10.column
import com.github.mvysny.karibudsl.v10.grid
import com.github.mvysny.karibudsl.v10.isExpand
import com.github.mvysny.karibudsl.v10.onClick
import com.github.mvysny.karibudsl.v10.span
import com.github.mvysny.karibudsl.v10.verticalLayout
import com.github.mvysny.shepherd.web.security.User
import com.github.mvysny.shepherd.web.security.UserRegistry
import com.github.mvysny.shepherd.web.security.UserRoles
import com.github.mvysny.shepherd.web.ui.components.FormDialog
import com.github.mvysny.shepherd.web.ui.components.confirmDialog
import com.github.mvysny.shepherd.web.ui.components.iconButtonColumn
import com.github.mvysny.shepherd.web.ui.components.pageHeader
import com.github.mvysny.shepherd.web.ui.components.showInfoNotification
import com.vaadin.flow.component.button.ButtonVariant
import com.vaadin.flow.component.grid.Grid
import com.vaadin.flow.component.icon.VaadinIcon
import com.vaadin.flow.router.PageTitle
import com.vaadin.flow.router.Route
import jakarta.annotation.security.RolesAllowed

/**
 * Allows admins to manage users.
 */
@Route("users", layout = MainLayout::class)
@RolesAllowed("ADMIN")
@PageTitle("Users")
class UsersRoute : KComposite() {
    private lateinit var userGrid: Grid<User>

    private val layout = ui {
        verticalLayout(padding = false) {
            setSizeFull()
            addClassName("page")

            pageHeader("Users") {
                below.span("Who signs in. A Google account's user is made at its first sign-in.") { addClassName("secondary") }
                actions.button("New user", VaadinIcon.PLUS.create()) {
                    addThemeVariants(ButtonVariant.PRIMARY)
                    onClick { createUser() }
                }
            }
            userGrid = grid {
                isExpand = true
                column({ it.email }) {
                    key = "email"
                    setHeader("E-mail")
                    flexGrow = 2
                    isSortable = true
                }
                column({ it.name }) {
                    key = "name"
                    setHeader("Name")
                    flexGrow = 2
                    isSortable = true
                }
                column({ u -> u.roles.sorted().joinToString { it.name.lowercase() } }) {
                    key = "roles"
                    setHeader("Roles")
                    flexGrow = 1
                }
                iconButtonColumn(VaadinIcon.EDIT, "Edit user") { edit(it) }
                iconButtonColumn(VaadinIcon.TRASH, "Delete user") { delete(it) }
            }
        }
    }

    init {
        refresh()
    }

    private fun refresh() {
        userGrid.setItems(UserRegistry.get().getUsers())
    }

    private fun createUser() {
        FormDialog("New user", UserForm(true), User("", "", setOf(UserRoles.USER))) { user ->
            UserRegistry.get().create(user)
            refresh()
        } .open()
    }

    private fun edit(user: User) {
        FormDialog("Edit user", UserForm(false), user) {
            UserRegistry.get().update(user)
            refresh()
        } .open()
    }

    private fun delete(user: User) {
        confirmDialog("Delete user ${user.email}? They can't sign in any more; their projects stay. You can make the user again.",
            "Delete", destructive = true) {
            UserRegistry.get().delete(user.email)
            refresh()
            showInfoNotification("User ${user.email} deleted")
        }
    }
}
