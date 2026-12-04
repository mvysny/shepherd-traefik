package com.github.mvysny.shepherd.web.backend

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.time.Duration

/**
 * What a forge tells about a repo, for the new-project form to fill in.
 * @property defaultBranch the branch a clone checks out.
 */
@Serializable
data class RepoInfo(
    val description: String? = null,
    @SerialName("default_branch") val defaultBranch: String,
)

/** Looks a repo up by its clone URL: [GitHubRepoLookup] on the box, a canned one in the fake. */
fun interface RepoLookup {
    /** Null when the repo's forge doesn't tell; blocks for a few seconds at most. */
    fun lookup(url: String): RepoInfo?
}

/**
 * Asks GitHub's API about the public repo at an `https://github.com/owner/repo` URL:
 *
 * ```
 * GitHubRepoLookup().lookup("https://github.com/mvysny/vaadin-boot-example-maven")
 * // RepoInfo(description="Vaadin example app running in Embedded Jetty", defaultBranch="master")
 * ```
 *
 * Null for any other URL, for a private repo, and when GitHub doesn't answer in three seconds. It
 * asks without a token, which GitHub allows 60 times an hour from one address.
 */
class GitHubRepoLookup(
    private val httpClient: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build(),
) : RepoLookup {
    override fun lookup(url: String): RepoInfo? {
        val apiUrl = apiUrlOf(url) ?: return null
        val request = apiUrl.buildRequest {
            header("Accept", "application/vnd.github+json")
            timeout(Duration.ofSeconds(3))
        }
        return try {
            httpClient.exec(request) { it.json<RepoInfo>(json) }
        } catch (e: IOException) {
            log.info("GitHub tells nothing about $url: $e")
            null
        } catch (e: SerializationException) {
            log.warn("GitHub's answer about $url isn't a repo's", e)
            null
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(GitHubRepoLookup::class.java)
        private val json = Json { ignoreUnknownKeys = true }
        /** The characters GitHub's owner and repo names take. */
        private val gitHubUrl = "https://github\\.com/([A-Za-z0-9-]+)/([A-Za-z0-9_.-]+?)(?:\\.git)?/?".toRegex()

        /**
         * ```
         * https://github.com/mvysny/foo.git  → https://api.github.com/repos/mvysny/foo
         * git@github.com:mvysny/foo.git      → null
         * ```
         */
        internal fun apiUrlOf(url: String): URI? {
            val (owner, repo) = gitHubUrl.matchEntire(url)?.destructured ?: return null
            if (repo.all { it == '.' }) return null // `..` would leave /repos/
            return URI("https://api.github.com/repos/$owner/$repo")
        }
    }
}
