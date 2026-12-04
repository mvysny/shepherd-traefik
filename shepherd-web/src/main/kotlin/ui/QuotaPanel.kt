package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.karibudsl.v10.VaadinDsl
import com.github.mvysny.karibudsl.v10.init
import com.github.mvysny.shepherd.web.Services
import com.github.mvysny.shepherd.web.backend.ProjectMemoryStats
import com.github.mvysny.shepherd.web.backend.formatMb
import com.github.mvysny.shepherd.web.ui.components.Meter
import com.github.mvysny.shepherd.web.ui.components.refreshEvery
import com.github.mvysny.shepherd.web.ui.components.show
import com.vaadin.flow.component.Composite
import com.vaadin.flow.component.HasComponents
import com.vaadin.flow.component.html.Div
import com.vaadin.flow.component.html.Span
import java.time.Duration

/** The box's memory quota ([ProjectMemoryStats]), read anew every two seconds while it's shown. */
class QuotaPanel : Composite<Div>() {
    private val apps = Meter("Apps")
    private val appsAndBuild = Meter("Apps and a build")
    private val note = Span().apply { addClassName("secondary") }

    init {
        content.addClassName("column")
        content.add(apps, appsAndBuild, note)
        refreshEvery(Duration.ofSeconds(2)) {
            val stats = Services.get().projects.getStats()
            apps.show(stats.projectMemoryStats.projectRuntimeQuota)
            appsAndBuild.show(stats.projectMemoryStats.totalQuota)
            note.text = "Each app's memory counts in full, and one build's ${formatMb(stats.buildResources.memoryMb)}, " +
                    "since builds run one at a time."
        }
    }
}

fun (@VaadinDsl HasComponents).quotaPanel(block: (@VaadinDsl QuotaPanel).() -> Unit = {}) = init(QuotaPanel(), block)
