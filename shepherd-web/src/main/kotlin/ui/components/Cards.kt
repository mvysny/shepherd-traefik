package com.github.mvysny.shepherd.web.ui.components

import com.github.mvysny.karibudsl.v10.VaadinDsl
import com.github.mvysny.karibudsl.v10.div
import com.github.mvysny.karibudsl.v10.init
import com.github.mvysny.karibudsl.v10.span
import com.vaadin.flow.component.HasComponents
import com.vaadin.flow.component.card.Card
import com.vaadin.flow.component.card.CardVariant
import com.vaadin.flow.component.html.Div
import com.vaadin.flow.component.progressbar.ProgressBar
import com.vaadin.flow.component.progressbar.ProgressBarVariant

/** An outlined card titled [title]; inside a `cards` div, cards line up in a row that wraps. */
fun (@VaadinDsl HasComponents).card(title: String, block: (@VaadinDsl Card).() -> Unit = {}): Card =
    init(Card()) {
        setTitle(title, 3)
        addThemeVariants(CardVariant.OUTLINED)
        block()
    }

/**
 * [label] over a bar filled to [used] of [limit], [text] saying how much; red from 90% on. A [limit]
 * of 0, such as a box with no swap, shows an empty bar.
 */
fun (@VaadinDsl HasComponents).meter(label: String, used: Double, limit: Double, text: String): Div = div {
    addClassName("meter")
    div {
        style.set("display", "flex").set("justify-content", "space-between").set("gap", "var(--vaadin-gap-m)")
        span(label)
        span(text) { addClassName("secondary") }
    }
    val ratio = if (limit <= 0.0) 0.0 else (used / limit).coerceIn(0.0, 1.0)
    add(ProgressBar(0.0, 1.0, ratio).apply {
        if (ratio >= 0.9) addThemeVariants(ProgressBarVariant.ERROR)
    })
}
