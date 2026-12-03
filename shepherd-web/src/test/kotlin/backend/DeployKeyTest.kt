package com.github.mvysny.shepherd.web.backend

import org.junit.jupiter.api.Test
import kotlin.test.expect

class DeployKeyTest {
    @Test fun generate() {
        val key = DeployKey.generate("shepherd@shepherd2.test")
        expect(true, key.privateKey) { key.privateKey.startsWith("-----BEGIN OPENSSH PRIVATE KEY-----\n") }
        expect(true, key.publicKey) { key.publicKey.matches("ssh-ed25519 AAAA\\S+ shepherd@shepherd2\\.test".toRegex()) }
        expect(false) { DeployKey.generate("shepherd@shepherd2.test").publicKey == key.publicKey }
    }

    @Test fun `toString shows the public half alone`() {
        val key = DeployKey.generate("shepherd@shepherd2.test")
        expect("DeployKey(${key.publicKey})") { key.toString() }
    }
}
