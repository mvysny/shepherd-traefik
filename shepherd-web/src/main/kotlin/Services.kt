package com.github.mvysny.shepherd.web

import com.github.mvysny.shepherd.api.FakeShepherdClient
import com.github.mvysny.shepherd.api.LocalFS
import com.github.mvysny.shepherd.api.ShepherdClient
import com.github.mvysny.shepherd.api.createClient
import com.github.mvysny.shepherd.web.security.User
import com.github.mvysny.shepherd.web.security.UserRegistry
import com.github.mvysny.shepherd.web.security.UserRoles
import com.github.mvysny.shepherd.web.security.randomPasswordAdmin
import java.io.Closeable
import java.nio.file.Path
import kotlin.io.path.createTempFile
import kotlin.io.path.writeText

/**
 * @property deployTokenFile the token [JenkinsServlet] asks of every request, [LocalFS.deployTokenFile];
 * the fake's is `dev-token`, in a temp file.
 */
data class Services(
    val client: ShepherdClient,
    val userRegistry: UserRegistry,
    val deployTokenFile: Path,
): Closeable {
    override fun close() {
        client.close()
    }

    companion object {
        private var services: Services? = null
        /**
         * Development and tests, with no box: the admin is the fake config's `adminEmail` with the
         * password `admin`, a seed only this fake ever makes.
         */
        fun newFake() {
            destroy()
            val client = FakeShepherdClient().withFakeProject()
            val token = createTempFile("shepherd-deploy-token").apply { writeText("dev-token") }
            val seedAdmin = {
                User(client.getConfig().adminEmail, "Martin Vysny", setOf(UserRoles.USER, UserRoles.ADMIN))
                    .apply { setPassword("admin") }
            }
            services = Services(client, UserRegistry(client.stateFolder.users, seedAdmin), token)
        }
        fun newReal(fs: LocalFS) {
            destroy()
            val client = fs.createClient()
            val seedAdmin = randomPasswordAdmin(client.getConfig().adminEmail, fs.stateFolder.adminPassword)
            services = Services(client, UserRegistry(fs.stateFolder.users, seedAdmin), fs.deployTokenFile)
        }
        val initialized: Boolean get() = services != null
        fun get(): Services = checkNotNull(services) { "App not initialized" }
        fun destroy() {
            services?.close()
            services = null
        }
    }
}
