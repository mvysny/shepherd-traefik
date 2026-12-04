package com.github.mvysny.shepherd.web.ui.components

import com.github.mvysny.kaributesting.v10.MockVaadin
import com.github.mvysny.shepherd.web.AbstractAppTest
import com.vaadin.flow.component.UI
import com.vaadin.flow.component.html.Div
import org.junit.jupiter.api.Test
import kotlin.test.expect

class RefreshOnChangeTest : AbstractAppTest() {
    /** A change source, as `BuildWorker.addChangeListener` is one. */
    private val listeners = mutableListOf<() -> Unit>()
    private fun addListener(listener: () -> Unit): AutoCloseable {
        listeners += listener
        return AutoCloseable { listeners -= listener }
    }
    private fun change() = listeners.toList().forEach { it() }

    @Test fun `refreshes on attach and on each change, until detached`() {
        var refreshes = 0
        val div = Div().apply { refreshOnChange(::addListener) { refreshes++ } }
        expect(0) { refreshes }
        UI.getCurrent().add(div)
        expect(1) { refreshes }

        change()
        MockVaadin.clientRoundtrip()
        expect(2) { refreshes }

        UI.getCurrent().remove(div)
        expect(0, "detach removes the listener") { listeners.size }
    }

    @Test fun `a change queued before the detach doesn't refresh after it`() {
        var refreshes = 0
        val div = Div().apply { refreshOnChange(::addListener) { refreshes++ } }
        UI.getCurrent().add(div)
        change()  // queued: this thread holds the session's lock
        UI.getCurrent().remove(div)
        MockVaadin.clientRoundtrip()
        expect(1) { refreshes }
    }
}
