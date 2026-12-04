package com.github.mvysny.shepherd.web.ui.components

import com.github.mvysny.karibudsl.v10.VaadinDsl
import com.github.mvysny.karibudsl.v10.init
import com.vaadin.flow.component.Composite
import com.vaadin.flow.component.HasComponents
import com.vaadin.flow.component.html.Div
import com.vaadin.flow.component.html.H2
import com.vaadin.flow.component.html.Header

/**
 * The head of every page, the same on each: its title on the left, with [beside] next to it and
 * [below] under it, and the page's actions on the right, so a page's buttons are always in one place
 * (`D_admin_ui`):
 *
 * ```
 * pageHeader("my-app") {
 *     beside.add(BuildBadge(lastBuild))
 *     below.span("A Vaadin demo")
 *     actions.button("Edit") { onClick { … } }
 * }
 * ```
 */
class PageHeader(title: String = "") : Composite<Header>() {
    private val h2 = H2(title)

    /** What follows the title on its line, such as a badge. */
    val beside: Div = Div().apply { style.set("display", "contents") }

    /** The lines under the title: a description, a link. */
    val below: Div = Div().apply { style.set("display", "contents") }

    /** The page's actions, buttons and links. */
    val actions: Div = Div().apply { addClassName("actions") }

    var title: String
        get() = h2.text
        set(value) { h2.text = value }

    init {
        content.addClassName("page-header")
        val titleRow = Div(h2, beside).apply { addClassName("title-row") }
        val heading = Div(titleRow, below).apply { addClassName("heading") }
        content.add(heading, actions)
    }
}

fun (@VaadinDsl HasComponents).pageHeader(title: String = "", block: (@VaadinDsl PageHeader).() -> Unit = {}): PageHeader =
    init(PageHeader(title), block)
