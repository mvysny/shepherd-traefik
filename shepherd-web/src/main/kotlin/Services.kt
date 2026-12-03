package com.github.mvysny.shepherd.web

import com.github.mvysny.shepherd.api.BuildWorker
import com.github.mvysny.shepherd.api.FakeShepherdClient
import com.github.mvysny.shepherd.api.LocalFS
import com.github.mvysny.shepherd.api.MailSender
import com.github.mvysny.shepherd.api.ShepherdClient
import com.github.mvysny.shepherd.api.createClient
import com.github.mvysny.shepherd.web.security.User
import com.github.mvysny.shepherd.web.security.UserRegistry
import com.github.mvysny.shepherd.web.security.UserRoles
import com.github.mvysny.shepherd.web.security.randomPasswordAdmin
import org.slf4j.LoggerFactory
import java.io.Closeable
import java.nio.file.Path
import kotlin.io.path.createTempFile
import kotlin.io.path.writeText

/**
 * @property apiTokenFile the token [ApiServlet] asks of every request, [LocalFS.apiTokenFile]; the
 * fake's is `dev-token`, in a temp file.
 * @property mail the box's mail, null while it has none; the fake logs each mail instead.
 * @property buildWorker the box's builds; null in the fake, which builds nothing.
 */
data class Services(
    val client: ShepherdClient,
    val userRegistry: UserRegistry,
    val apiTokenFile: Path,
    val mail: MailSender?,
    val buildWorker: BuildWorker? = null,
): Closeable {
    override fun close() {
        buildWorker?.close()
        client.close()
    }

    companion object {
        private val log = LoggerFactory.getLogger(Services::class.java)
        private var services: Services? = null
        /**
         * Development and tests, with no box: the admin is the fake config's `adminEmail` with the
         * password `admin`, a seed only this fake ever makes.
         */
        fun newFake() {
            destroy()
            val client = FakeShepherdClient().withFakeProject()
            val token = createTempFile("shepherd-api-token").apply { writeText("dev-token") }
            val seedAdmin = {
                User(client.getConfig().adminEmail, "Martin Vysny", setOf(UserRoles.USER, UserRoles.ADMIN))
                    .apply { setPassword("admin") }
            }
            val mail = MailSender { log.info("A mail, not sent:\n${it.toRfc822()}") }
            services = Services(client, UserRegistry(client.stateFolder.users, seedAdmin), token, mail)
        }
        fun newReal(fs: LocalFS) {
            destroy()
            val mail = fs.createMailSender()
            val client = fs.createClient(mail)
            val seedAdmin = randomPasswordAdmin(client.getConfig().adminEmail, fs.stateFolder.adminPassword)
            services = Services(client, UserRegistry(fs.stateFolder.users, seedAdmin), fs.apiTokenFile, mail, client.builder.start())
        }
        val initialized: Boolean get() = services != null
        fun get(): Services = checkNotNull(services) { "App not initialized" }
        fun destroy() {
            services?.close()
            services = null
        }
    }
}
