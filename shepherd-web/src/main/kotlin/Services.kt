package com.github.mvysny.shepherd.web

import com.github.mvysny.shepherd.api.FakeShepherdClient
import com.github.mvysny.shepherd.api.LocalFS
import com.github.mvysny.shepherd.api.ShepherdClient
import com.github.mvysny.shepherd.api.createClient
import com.github.mvysny.shepherd.web.security.UserRegistry
import java.io.Closeable

data class Services(
    val client: ShepherdClient,
    val userRegistry: UserRegistry
): Closeable {
    override fun close() {
        client.close()
    }

    companion object {
        private var services: Services? = null
        fun newFake() {
            destroy()
            val client = FakeShepherdClient().withFakeProject()
            services = Services(client, UserRegistry(client.stateFolder.users))
        }
        fun newReal(fs: LocalFS) {
            destroy()
            val client = fs.createClient()
            services = Services(client, UserRegistry(fs.stateFolder.users))
        }
        val initialized: Boolean get() = services != null
        fun get(): Services = checkNotNull(services) { "App not initialized" }
        fun destroy() {
            services?.close()
            services = null
        }
    }
}