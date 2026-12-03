package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.kaributesting.v10._expectOne
import com.github.mvysny.kaributesting.v10._find
import com.github.mvysny.shepherd.web.AbstractAppTest
import com.vaadin.flow.component.html.Span
import com.vaadin.flow.component.sidenav.SideNavItem
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.expect

class MainLayoutTest : AbstractAppTest() {
    @BeforeEach fun navigate() {
        login()
    }

    @Test fun `the menu names the admin's build`() {
        _expectOne<Span> { text = "Shepherd dev" }
    }

    @Test fun `the menu links the guide, in a tab of its own`() {
        val help = _find<SideNavItem>().single { it.label == "Help" }
        expect("https://mvysny.github.io/shepherd-traefik/user/") { help.path }
        expect(true) { help.isOpenInNewBrowserTab }
    }
}
