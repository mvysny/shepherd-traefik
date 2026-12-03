package com.github.mvysny.shepherd.api

import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.io.path.div
import kotlin.io.path.readText

/**
 * An ed25519 key pair that clones one private project's repo ([GitRepo.private]): the repo's owner
 * adds [publicKey] on the forge as a read-only deploy key, and the build clones with [privateKey].
 *
 * ```
 * val key = DeployKey.generate("shepherd@v-herd.app")
 * key.publicKey   // ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAI… shepherd@v-herd.app
 * ```
 *
 * [toString] shows the public half alone.
 *
 * @property privateKey in OpenSSH's format, `-----BEGIN OPENSSH PRIVATE KEY-----…`; never shown to a user.
 * @property publicKey one `authorized_keys` line, what the forge takes.
 */
public class DeployKey(public val privateKey: String, public val publicKey: String) {
    override fun toString(): String = "DeployKey($publicKey)"

    public companion object {
        /**
         * Makes a new pair with `ssh-keygen`, in a temp directory of its own, deleted afterwards.
         * @param comment ends the public key's line.
         * @throws ExecException if `ssh-keygen` fails.
         */
        @JvmStatic
        public fun generate(comment: String): DeployKey {
            val dir = createTempDirectory("deploy-key")  // rwx------
            try {
                val key = dir / "key"
                exec("ssh-keygen", "-q", "-t", "ed25519", "-N", "", "-C", comment, "-f", key.toString())
                return DeployKey(key.readText(), (dir / "key.pub").readText().trim())
            } finally {
                dir.toFile().deleteRecursively()
            }
        }

        /**
         * The public half of the private key in [file], by `ssh-keygen -y`.
         * @throws ExecException if `ssh-keygen` reads no key there, or others may read the file.
         */
        internal fun publicKeyOf(file: Path): String =
            exec("ssh-keygen", "-y", "-f", file.toString()).lines().last { it.isNotBlank() }.trim()
    }
}
