package com.github.mvysny.shepherd.web.backend.containers

import com.github.mvysny.shepherd.web.backend.ExecException
import com.github.mvysny.shepherd.web.backend.exec
import java.io.IOException

/**
 * The size caps of every project's disk, in MiB as `docker run -m` counts them: `config.json`'s
 * `dataVolumeMb`, `buildCacheMb` and `writableLayerMb` (`D_disk_quota` in design/decisions.md).
 */
data class DiskCaps(val dataVolumeMb: Int, val buildCacheMb: Int, val writableLayerMb: Int)

/**
 * A folder to cap at [mb]: a volume's, or a container's writable layer. Its [toString] is the target
 * `prod-box/shepherd-quota` takes, `volume:data-foo:1024`.
 */
data class QuotaTarget(val kind: String, val name: String, val mb: Int) {
    override fun toString(): String = "$kind:$name:$mb"

    companion object {
        fun volume(name: String, mb: Int): QuotaTarget = QuotaTarget("volume", name, mb)
        fun container(name: String, mb: Int): QuotaTarget = QuotaTarget("container", name, mb)
    }
}

/**
 * Caps folders of the box's disk, each at its own size, and raises a cap later:
 *
 * ```
 * quota.cap(listOf(QuotaTarget.container("shepherd_foo", 1024), QuotaTarget.volume("data-foo", 1024)))  // the app not started yet
 * val uncapped = quota.limit(targets)  // apps running: only folders capped before get the new size
 * ```
 */
interface DiskQuota {
    /**
     * Caps each target's folder, which nothing may write to meanwhile: a stopped app's volume, a container
     * created and not yet started.
     * @throws NoQuotaException if the box can cap nothing, having done nothing.
     * @throws IOException if a target wasn't capped; the others are.
     */
    fun cap(targets: List<QuotaTarget>)

    /**
     * Sets the size of each target's folder that is capped already, safe while its app writes there.
     * @return the targets left alone, never capped.
     * @throws NoQuotaException if the box can cap nothing, having done nothing.
     * @throws IOException if a target failed; the others are done.
     */
    fun limit(targets: List<QuotaTarget>): List<QuotaTarget>
}

/** The box can cap nothing: its root has no project quota enforced, which `prod-box/install` turns on. */
class NoQuotaException(message: String) : IOException(message)

/**
 * Caps folders of the box's root through `prod-box/shepherd-quota`, which a one-off container runs on the
 * host: privileged, in the host's PID namespace, it `nsenter`s the host's mounts and runs the script
 * there as root. The admin runs as `shepherd` under `NoNewPrivileges`, so Docker is its one way to root
 * (`D_disk_quota`).
 * @property runtimeImage any image with `nsenter`; it only starts the script.
 */
class HostDiskQuota(
    private val runtimeImage: String = "shepherd-runtime",
    private val script: String = "/opt/shepherd/shepherd-quota",
) : DiskQuota {
    override fun cap(targets: List<QuotaTarget>) {
        run("cap", targets)
    }

    override fun limit(targets: List<QuotaTarget>): List<QuotaTarget> {
        val uncapped = run("limit", targets).lines().filter { it.startsWith("uncapped ") }
            .map { it.removePrefix("uncapped ").trim() }.toSet()
        return targets.filter { it.toString() in uncapped }
    }

    private fun run(verb: String, targets: List<QuotaTarget>): String {
        if (targets.isEmpty()) return ""
        val command = listOf("docker", "run", "--rm", "--privileged", "--pid=host", "--network", "none",
            "--label", "traefik.enable=false", runtimeImage, "nsenter", "-t", "1", "-m", "--", script, verb) +
                targets.map { it.toString() }
        try {
            return exec(*command.toTypedArray())
        } catch (e: ExecException) {
            if (e.exitValue == NO_QUOTA_EXIT) throw NoQuotaException(e.output.trim())
            throw e
        }
    }

    private companion object {
        /** `shepherd-quota`'s exit code for a root with no project quota enforced. */
        private const val NO_QUOTA_EXIT = 3
    }
}
