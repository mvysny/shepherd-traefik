package com.github.mvysny.shepherd.web

import com.github.mvysny.kaributools.BrowserTimeZone
import com.github.mvysny.shepherd.web.backend.LocalFS
import com.github.mvysny.shepherd.web.security.UserLoginService
import com.github.mvysny.shepherd.web.ui.LoginRoute
import com.github.mvysny.vaadinsimplesecurity.SimpleNavigationAccessControl
import com.vaadin.flow.component.UI
import com.vaadin.flow.component.dependency.StyleSheet
import com.vaadin.flow.component.notification.Notification
import com.vaadin.flow.component.notification.NotificationVariant
import com.vaadin.flow.component.page.AppShellConfigurator
import com.vaadin.flow.component.page.Push
import com.vaadin.flow.server.PWA
import com.vaadin.flow.server.ServiceInitEvent
import com.vaadin.flow.server.VaadinServiceInitListener
import com.vaadin.flow.server.VaadinSession
import com.vaadin.flow.theme.aura.Aura
import jakarta.servlet.ServletContextEvent
import jakarta.servlet.ServletContextListener
import jakarta.servlet.annotation.WebListener
import org.slf4j.LoggerFactory

lateinit var host: String

/**
 * The commit the admin was built from, as `install-box` stamped it with `git describe`, e.g.
 * `430c857-dirty`; `dev` when run from the IDE or a test.
 */
val shepherdVersion: String = Bootstrap::class.java.`package`.implementationVersion ?: "dev"

@WebListener
class Bootstrap : ServletContextListener {
    override fun contextInitialized(sce: ServletContextEvent?) {
        if (!Services.initialized) {
            Services.newReal(LocalFS())
        }
        host = Services.get().config.hostDNS
    }

    override fun contextDestroyed(sce: ServletContextEvent?) {
        Services.destroy()
    }
}

/** Aura, made denser in `styles.css`; push, so that a page follows the box live: `D_admin_ui`. */
@PWA(name = "Shepherd", shortName = "Shepherd")
@Push
@StyleSheet(Aura.STYLESHEET)
@StyleSheet("styles.css")
class AppShell : AppShellConfigurator

/**
 * Configures Vaadin. Registered via the Java Service Loader API.
 */
class MyServiceInitListener : VaadinServiceInitListener {
    // Handles authorization - pulls in the currently-logged-in user from given service and checks
    // whether the user can access given route.
    //
    // InMemoryLoginService remembers the currently logged-in user in the Vaadin Session; it
    // retrieves the users from the InMemoryUserRegistry.
    private val accessControl = SimpleNavigationAccessControl.usingService(UserLoginService::get)

    init {
        accessControl.setLoginView(LoginRoute::class.java)
    }

    override fun serviceInit(event: ServiceInitEvent) {
        event.source.addSessionInitListener { initSession(it.session) }
        event.source.addUIInitListener {
            BrowserTimeZone.fetch()
            it.ui.addBeforeEnterListener(accessControl)
        }
    }

    private fun initSession(session: VaadinSession) {
        session.setErrorHandler {
            log.error("Internal error", it.throwable)
            if (UI.getCurrent() != null) {
                val n = Notification.show(
                    "We're sorry, an internal error occurred: ${it.throwable}",
                    3000,
                    Notification.Position.TOP_CENTER
                )
                n.addThemeVariants(NotificationVariant.ERROR)
                n.open()
            }
        }
    }

    companion object {
        @JvmStatic
        private val log = LoggerFactory.getLogger(MyServiceInitListener::class.java)
    }
}
