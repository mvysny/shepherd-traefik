package com.github.mvysny.shepherd.web.ui.components

import com.github.mvysny.kaributesting.v10.MockVaadin
import com.github.mvysny.kaributesting.v10._click
import com.github.mvysny.kaributesting.v10._clickRenderer
import com.github.mvysny.kaributesting.v10._expectInvalid
import com.github.mvysny.kaributesting.v10._expectNone
import com.github.mvysny.kaributesting.v10._expectOne
import com.github.mvysny.kaributesting.v10._expectReadOnly
import com.github.mvysny.kaributesting.v10._get
import com.github.mvysny.kaributesting.v10._value
import com.github.mvysny.kaributesting.v10.expectRows
import com.github.mvysny.shepherd.web.generateRandomOfflineKey
import com.github.mvysny.shepherd.web.ui.NamedVar
import com.vaadin.flow.component.UI
import com.vaadin.flow.component.button.Button
import com.vaadin.flow.component.grid.Grid
import com.vaadin.flow.component.textfield.TextField
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.expect

class NamedVarSetFieldTest {
    @BeforeEach fun setupVaadin() { MockVaadin.setup() }
    @AfterEach fun teardownVaadin() { MockVaadin.tearDown() }

    @Test fun smoke() {
        UI.getCurrent().add(NamedVarSetField())
        UI.getCurrent().add(NamedVarSetField("Foo"))
        UI.getCurrent().add(NamedVarSetField(""))

        val f = NamedVarSetField()
        expect(null) { f._value }
    }

    private fun add(name: String, value: String) {
        _get<Button> { text = "Add variable" }._click()
        _expectOne<FormDialog<*>>()

        _get<TextField> { label = "Name" } ._value = name
        _get<TextField> { label = "Value" } ._value = value
        _get<Button> { text = "Save" }._click()
    }

    @Test fun simpleValueAdd() {
        val f = NamedVarSetField()
        UI.getCurrent().add(f)

        add("offlinekey", "value")
        _expectNone<FormDialog<*>>()

        expect(setOf(NamedVar("offlinekey", "value"))) { f._value }
    }

    @Test fun addMultipleValues() {
        val f = NamedVarSetField()
        UI.getCurrent().add(f)

        add("offlinekey", "value")
        _expectNone<FormDialog<*>>()
        add("foo", "bar")
        _expectNone<FormDialog<*>>()
        add("bar", "baz")
        _expectNone<FormDialog<*>>()

        expect(setOf(NamedVar("offlinekey", "value"), NamedVar("foo", "bar"), NamedVar("bar", "baz"))) { f._value }
    }

    @Test fun shouldBeAbleToHandleOfflineKey() {
        val f = NamedVarSetField()
        UI.getCurrent().add(f)

        val offlineKey = generateRandomOfflineKey()
        add("offlinekey", offlineKey)
        _expectNone<FormDialog<*>>()

        expect(setOf(NamedVar("offlinekey", offlineKey))) { f._value }
    }

    @Test fun editValue() {
        val f = NamedVarSetField()
        UI.getCurrent().add(f)
        add("foo", "bar")

        _get<Grid<NamedVar>>()._clickRenderer(0, "edit")
        _get<TextField> { label = "Name" }._expectReadOnly()
        _get<TextField> { label = "Value" }._value = "baz"
        _get<Button> { text = "Save" }._click()

        _expectNone<FormDialog<*>>()
        expect(setOf(NamedVar("foo", "baz"))) { f._value }
    }

    @Test fun deleteValue() {
        val f = NamedVarSetField()
        UI.getCurrent().add(f)
        add("foo", "bar")
        add("baz", "qux")

        _get<Grid<NamedVar>>()._clickRenderer(0, "trash")
        expect(setOf(NamedVar("baz", "qux"))) { f._value }
        _get<Grid<NamedVar>>().expectRows(1)
    }

    @Test fun duplicateNameIsRejected() {
        val f = NamedVarSetField()
        UI.getCurrent().add(f)
        add("foo", "bar")
        add("foo", "baz")

        _expectOne<FormDialog<*>>()
        _get<TextField> { label = "Name" }._expectInvalid("This name is already present")
        expect(setOf(NamedVar("foo", "bar"))) { f._value }
    }

    @Test fun setValueShowsInTheGrid() {
        val f = NamedVarSetField()
        UI.getCurrent().add(f)
        f.value = setOf(NamedVar("foo", "bar"))
        _get<Grid<NamedVar>>().expectRows(1)
        f.value = null
        _get<Grid<NamedVar>>().expectRows(0)
    }
}
