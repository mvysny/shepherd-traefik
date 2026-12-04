package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.karibudsl.v10.button
import com.github.mvysny.karibudsl.v10.div
import com.github.mvysny.karibudsl.v10.drawer
import com.github.mvysny.karibudsl.v10.drawerToggle
import com.github.mvysny.karibudsl.v10.navbar
import com.github.mvysny.karibudsl.v10.onClick
import com.github.mvysny.karibudsl.v10.span
import com.github.mvysny.karibudsl.v23.route
import com.github.mvysny.karibudsl.v23.sideNav
import com.github.mvysny.karibudsl.v23.item as navItem
import com.github.mvysny.shepherd.web.host
import com.github.mvysny.shepherd.web.shepherdVersion
import com.github.mvysny.shepherd.web.security.UserLoginService
import com.github.mvysny.shepherd.web.security.getCurrentUser
import com.vaadin.flow.component.applayout.AppLayout
import com.vaadin.flow.component.avatar.Avatar
import com.vaadin.flow.component.button.ButtonVariant
import com.vaadin.flow.component.icon.VaadinIcon
import jakarta.annotation.security.PermitAll

/** The guide's half for users, which GitHub Pages publishes from `docs/user/`. */
const val GUIDE_URL = "https://mvysny.github.io/shepherd-traefik/user/"

/**
 * Every page's frame: the drawer with the brand, the menu, the signed-in user and the admin's build.
 * Each page draws its own title and actions ([com.github.mvysny.shepherd.web.ui.components.PageHeader]),
 * so the navbar holds only the drawer's toggle, and shows only where the drawer folds away.
 */
@PermitAll
class MainLayout : AppLayout() {
    init {
        primarySection = Section.DRAWER
        navbar {
            drawerToggle()
            span("Shepherd") { addClassName("brand-name") }
        }
        drawer {
            div {
                addClassName("drawer")
                div {
                    addClassName("brand")
                    add(VaadinIcon.CLUSTER.create())
                    div {
                        style.set("display", "flex").set("flex-direction", "column")
                        span("Shepherd") { addClassName("brand-name") }
                        span(host) { addClassName("secondary") }
                    }
                }
                sideNav {
                    route(ProjectListRoute::class, VaadinIcon.CUBES, "Projects") {
                        // the project's own pages, project/overview/<id> and project/edit/<id>, are under it
                        pathAliases = setOf("project")
                        isMatchNested = true
                    }
                    if (getCurrentUser().isAdmin) {
                        route(UsersRoute::class, VaadinIcon.USERS, "Users")
                        route(AdminRoute::class, VaadinIcon.SERVER, "Box")
                    }
                    navItem("Help", GUIDE_URL) {
                        prefixComponent = VaadinIcon.QUESTION_CIRCLE_O.create()
                        suffixComponent = VaadinIcon.EXTERNAL_LINK.create().apply { style.set("width", "0.8em") }
                        isOpenInNewBrowserTab = true
                    }
                }
                val user = getCurrentUser()
                div {
                    addClassName("drawer-user")
                    add(Avatar(user.name))
                    div {
                        addClassName("who")
                        span(user.name) { addClassName("ellipsis") }
                        span(user.email) { addClassNames("secondary", "ellipsis") }
                    }
                    button(icon = VaadinIcon.SIGN_OUT.create()) {
                        addThemeVariants(ButtonVariant.TERTIARY)
                        setTooltipText("Log out")
                        setAriaLabel("Log out")
                        onClick { UserLoginService.get().logout() }
                    }
                }
                span("Shepherd $shepherdVersion") { addClassName("shepherd-version") }
            }
        }
    }
}
