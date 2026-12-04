package com.github.mvysny.shepherd.web.ui.components

import com.github.mvysny.karibudsl.v10.VaadinDsl
import com.github.mvysny.karibudsl.v10.buildSingleComponent
import com.github.mvysny.karibudsl.v10.init
import com.vaadin.flow.component.Component
import com.vaadin.flow.component.Composite
import com.vaadin.flow.component.HasComponents
import com.vaadin.flow.component.html.Div
import com.vaadin.flow.component.html.Span

/**
 * Labels and their values, two columns, one pair a line:
 *
 * ```
 * simpleKeyValueTable {
 *     addRow("Branch", "main")
 *     row("Home page") { anchor(url, url) }
 * }
 * ```
 */
class SimpleKeyValueTable : Composite<Div>() {
    init {
        content.addClassName("kv")
    }

    fun addRow(header: String, body: String) {
        addRow(header, Span(body))
    }

    fun addRow(header: String, body: Component) {
        content.add(Span(header).apply { addClassName("key") })
        content.add(Div(body).apply { addClassName("value") })
    }

    fun row(header: String, dsl: (@VaadinDsl HasComponents).() -> Unit) {
        addRow(header, buildSingleComponent(block = dsl))
    }

    fun removeAll() {
        content.removeAll()
    }
}

fun (@VaadinDsl HasComponents).simpleKeyValueTable(block: (@VaadinDsl SimpleKeyValueTable).() -> Unit = {}) = init(SimpleKeyValueTable(), block)
