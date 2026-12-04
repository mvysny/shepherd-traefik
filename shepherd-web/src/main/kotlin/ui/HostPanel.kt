package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.karibudsl.v10.VaadinDsl
import com.github.mvysny.karibudsl.v10.init
import com.github.mvysny.shepherd.web.Services
import com.github.mvysny.shepherd.web.ui.components.Meter
import com.github.mvysny.shepherd.web.ui.components.refreshEvery
import com.github.mvysny.shepherd.web.ui.components.show
import com.vaadin.flow.component.Composite
import com.vaadin.flow.component.HasComponents
import com.vaadin.flow.component.html.Div
import java.time.Duration

/** The host's memory, swap and disk, read anew every two seconds while it's shown. */
class HostPanel : Composite<Div>() {
    private val memory = Meter("Memory")
    private val swap = Meter("Swap")
    private val disk = Meter("Disk")

    init {
        content.addClassName("column")
        content.add(memory, swap, disk)
        refreshEvery(Duration.ofSeconds(2)) {
            val stats = Services.get().projects.getStats()
            memory.show(stats.hostMemoryStats.memory)
            swap.show(stats.hostMemoryStats.swap)
            disk.show(stats.diskUsage)
        }
    }
}

fun (@VaadinDsl HasComponents).hostPanel(block: (@VaadinDsl HostPanel).() -> Unit = {}) = init(HostPanel(), block)
