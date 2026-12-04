package com.github.mvysny.shepherd.web.ui.components

import com.github.mvysny.kaributesting.v10.MockVaadin
import com.github.mvysny.shepherd.web.AbstractAppTest
import com.vaadin.flow.component.UI
import com.vaadin.flow.component.html.Div
import com.vaadin.flow.server.VaadinSession
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.expect

class RefreshEveryTest : AbstractAppTest() {
    /** Round trips until [done], for at most five seconds. */
    private fun roundtripUntil(done: () -> Boolean) {
        val deadline = Instant.now() + Duration.ofSeconds(5)
        while (!done() && Instant.now() < deadline) {
            Thread.sleep(10)
            MockVaadin.clientRoundtrip()
        }
    }

    @Test fun `ticks while attached, and stops once detached`() {
        var ticks = 0
        val div = Div().apply { refreshEvery(Duration.ofMillis(10)) { ticks++ } }
        expect(0) { ticks }
        UI.getCurrent().add(div)
        expect(1) { ticks }

        roundtripUntil { ticks >= 3 }
        expect(true, "$ticks ticks") { ticks >= 3 }

        UI.getCurrent().remove(div)
        MockVaadin.clientRoundtrip()
        val afterDetach = ticks
        Thread.sleep(100)
        MockVaadin.clientRoundtrip()
        expect(afterDetach) { ticks }
    }

    @Test fun `a tick reads off the session's lock, and shows under it`() {
        val session = VaadinSession.getCurrent()
        val readLocked = CopyOnWriteArrayList<Boolean>()
        val shown = mutableListOf<Int>()
        val div = Div().apply {
            refreshEvery(Duration.ofMillis(10), { readLocked += session.hasLock(); readLocked.size }) { n ->
                expect(true) { session.hasLock() }
                shown += n
            }
        }
        UI.getCurrent().add(div)
        expect(listOf(1)) { shown }

        roundtripUntil { shown.size >= 3 }
        expect(listOf(true, false, false), "the first read on attach, under the lock") { readLocked.take(3) }
        expect(listOf(1, 2, 3)) { shown.take(3) }
        UI.getCurrent().remove(div)
    }

    @Test fun `a failing read skips its tick, not the later ones`() {
        var reads = 0
        val shown = mutableListOf<Int>()
        val div = Div().apply {
            refreshEvery(Duration.ofMillis(10), { (++reads).also { check(it != 2) { "the second read fails" } } }) { shown += it }
        }
        UI.getCurrent().add(div)
        roundtripUntil { shown.size >= 3 }
        expect(listOf(1, 3, 4)) { shown.take(3) }
        UI.getCurrent().remove(div)
    }
}
