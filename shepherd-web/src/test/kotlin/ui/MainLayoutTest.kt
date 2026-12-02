package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.kaributesting.v10._expectOne
import com.github.mvysny.shepherd.web.AbstractAppTest
import com.vaadin.flow.component.html.Span
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class MainLayoutTest : AbstractAppTest() {
    @BeforeEach fun navigate() {
        login()
    }

    @Test fun `the menu names the admin's build`() {
        _expectOne<Span> { text = "Shepherd dev" }
    }
}
