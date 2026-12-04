package com.github.mvysny.shepherd.web.ui.components

import com.github.mvysny.kaributesting.v10.MockVaadin
import com.github.mvysny.shepherd.web.AbstractAppTest
import com.vaadin.flow.component.UI
import com.vaadin.flow.component.html.Div
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import kotlin.test.expect

class RefreshEveryTest : AbstractAppTest() {
    @Test fun `ticks while attached, and stops once detached`() {
        var ticks = 0
        val div = Div().apply { refreshEvery(Duration.ofMillis(10)) { ticks++ } }
        expect(0) { ticks }
        UI.getCurrent().add(div)
        expect(1) { ticks }

        val deadline = Instant.now() + Duration.ofSeconds(5)
        while (ticks < 3 && Instant.now() < deadline) {
            Thread.sleep(10)
            MockVaadin.clientRoundtrip()
        }
        expect(true, "$ticks ticks") { ticks >= 3 }

        UI.getCurrent().remove(div)
        MockVaadin.clientRoundtrip()
        val afterDetach = ticks
        Thread.sleep(100)
        MockVaadin.clientRoundtrip()
        expect(afterDetach) { ticks }
    }
}
