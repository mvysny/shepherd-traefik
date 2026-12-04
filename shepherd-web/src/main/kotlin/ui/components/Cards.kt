package com.github.mvysny.shepherd.web.ui.components

import com.github.mvysny.karibudsl.v10.VaadinDsl
import com.github.mvysny.karibudsl.v10.init
import com.github.mvysny.shepherd.web.backend.MemoryUsageStats
import com.github.mvysny.shepherd.web.backend.formatMbOf
import com.vaadin.flow.component.Composite
import com.vaadin.flow.component.HasComponents
import com.vaadin.flow.component.card.Card
import com.vaadin.flow.component.card.CardVariant
import com.vaadin.flow.component.html.Div
import com.vaadin.flow.component.html.Span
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
 * [label] over a bar filled to the used part of a limit, and a text saying how much; red from 90% on.
 * [show] updates it in place, so a page that refreshes it sends the browser only what changed:
 *
 * ```
 * val memory = meter("Memory")
 * memory.show(200.0, 256.0, formatMbOf(200, 256))   // 200 of 256 MB
 * ```
 */
class Meter(label: String) : Composite<Div>() {
    private val text = Span().apply { addClassName("secondary") }
    private val bar = ProgressBar(0.0, 1.0, 0.0)

    init {
        content.addClassName("meter")
        content.add(Div(Span(label), text).apply {
            style.set("display", "flex").set("justify-content", "space-between").set("gap", "var(--vaadin-gap-m)")
        })
        content.add(bar)
    }

    /** A [limit] of 0, such as a box with no swap, shows an empty bar. */
    fun show(used: Double, limit: Double, text: String) {
        this.text.text = text
        val ratio = if (limit <= 0.0) 0.0 else (used / limit).coerceIn(0.0, 1.0)
        bar.value = ratio
        if (ratio >= 0.9) bar.addThemeVariants(ProgressBarVariant.ERROR) else bar.removeThemeVariants(ProgressBarVariant.ERROR)
    }
}

fun (@VaadinDsl HasComponents).meter(label: String, block: (@VaadinDsl Meter).() -> Unit = {}): Meter = init(Meter(label), block)

/** Shows [usage] as `768 MB of 6 GB`. */
fun Meter.show(usage: MemoryUsageStats) {
    show(usage.usageMb.toDouble(), usage.limitMb.toDouble(), formatMbOf(usage.usageMb, usage.limitMb))
}

/** A [Meter] showing [used] of [limit] as [text], for a page that draws it once. */
fun (@VaadinDsl HasComponents).meter(label: String, used: Double, limit: Double, text: String): Meter =
    meter(label) { show(used, limit, text) }
