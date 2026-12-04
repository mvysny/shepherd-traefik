package com.github.mvysny.shepherd.web.ui.components

import com.vaadin.flow.component.Component
import com.vaadin.flow.component.ModalityMode
import com.vaadin.flow.component.button.Button
import com.vaadin.flow.component.button.ButtonVariant
import com.vaadin.flow.component.dialog.Dialog

/**
 * A dialog titled [title], editing given [form]; *Save* and *Cancel* at its foot.
 * @param bean the bean to edit.
 * @param onSave when Save is pressed and validation passes. When this doesn't throw, the dialog is closed automatically.
 */
class FormDialog<B: Any>(title: String, val form: Form<B>, private val bean: B, val onSave: (B) -> Unit) : Dialog() {
    init {
        headerTitle = title
        modality = ModalityMode.VISUAL
        isCloseOnEsc = false
        isCloseOnOutsideClick = false

        add(form as Component)
        footer.add(Button("Cancel") { close() }.apply { addThemeVariants(ButtonVariant.TERTIARY) })
        footer.add(Button("Save") { save() }.apply { addThemeVariants(ButtonVariant.PRIMARY) })

        form.read(bean)
    }

    private fun save() {
        if (form.writeIfValid(bean)) {
            onSave(bean)
            close()
        }
    }
}
