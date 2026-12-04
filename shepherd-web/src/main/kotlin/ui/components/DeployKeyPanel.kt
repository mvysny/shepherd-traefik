package com.github.mvysny.shepherd.web.ui.components

import com.github.mvysny.karibudsl.v10.KComposite
import com.github.mvysny.karibudsl.v10.VaadinDsl
import com.github.mvysny.karibudsl.v10.anchor
import com.github.mvysny.karibudsl.v10.button
import com.github.mvysny.karibudsl.v10.div
import com.github.mvysny.karibudsl.v10.init
import com.github.mvysny.karibudsl.v10.onClick
import com.github.mvysny.karibudsl.v10.span
import com.github.mvysny.karibudsl.v10.textArea
import com.github.mvysny.karibudsl.v10.verticalLayout
import com.github.mvysny.shepherd.web.backend.GitRepo
import com.vaadin.flow.component.HasComponents
import com.vaadin.flow.component.UI
import com.vaadin.flow.component.button.ButtonVariant
import com.vaadin.flow.component.html.Anchor
import com.vaadin.flow.component.icon.VaadinIcon
import com.vaadin.flow.component.textfield.TextArea

/**
 * A private project's deploy key, and where its repo's owner adds it:
 *
 * ```
 * deployKeyPanel {
 *     publicKey = Services.get().projects.getDeployKey(project.id)
 *     gitRepoUrl = project.gitRepo.url     // links the repo's own deploy-key page
 * }
 * ```
 */
class DeployKeyPanel : KComposite() {
    private lateinit var key: TextArea
    private lateinit var page: Anchor

    private val root = ui {
        verticalLayout(padding = false, spacing = false) {
            style.set("gap", "var(--vaadin-gap-s)")
            span("Add this key to the repo as a deploy key, with write access off: on GitHub, the repo's " +
                    "Settings → Deploy keys → Add deploy key; on GitLab, Settings → Repository → Deploy keys → " +
                    "Add new key. Until it's there, every build fails to clone.") {
                addClassName("secondary")
            }
            key = textArea {
                setId("deployKey")
                addClassName("mono")
                isReadOnly = true
                setWidthFull()
            }
            div {
                style.set("display", "flex").set("gap", "var(--vaadin-gap-m)").set("align-items", "baseline")
                button("Copy", VaadinIcon.COPY.create()) {
                    addThemeVariants(ButtonVariant.SMALL)
                    onClick {
                        UI.getCurrent().page.executeJs("navigator.clipboard.writeText($0)", key.value)
                        showInfoNotification("Copied")
                    }
                }
                page = anchor(text = "The repo's deploy keys") {
                    setTarget("_blank")
                    isVisible = false
                }
            }
        }
    }

    /** The line the forge takes, `ssh-ed25519 AAAA… shepherd@v-herd.app`. */
    var publicKey: String
        get() = key.value
        set(value) { key.value = value }

    /** The repo's SSH clone URL; anything else links no page. */
    var gitRepoUrl: String? = null
        set(value) {
            field = value
            val url = value?.let { GitRepo.deployKeysPageOf(it) }
            page.isVisible = url != null
            if (url != null) page.href = url else page.removeHref()
        }
}

fun (@VaadinDsl HasComponents).deployKeyPanel(block: DeployKeyPanel.() -> Unit = {}) = init(DeployKeyPanel(), block)
