package com.github.mvysny.shepherd.web.backend

import org.junit.jupiter.api.Test
import java.net.URI
import kotlin.test.expect

class GitHubRepoLookupTest {
    @Test fun apiUrlOf() {
        val foo = URI("https://api.github.com/repos/mvysny/foo")
        expect(foo) { GitHubRepoLookup.apiUrlOf("https://github.com/mvysny/foo") }
        expect(foo) { GitHubRepoLookup.apiUrlOf("https://github.com/mvysny/foo/") }
        expect(foo) { GitHubRepoLookup.apiUrlOf("https://github.com/mvysny/foo.git") }
        expect(URI("https://api.github.com/repos/vaadin/.github")) { GitHubRepoLookup.apiUrlOf("https://github.com/vaadin/.github") }
        expect(URI("https://api.github.com/repos/mvysny/foo.github")) { GitHubRepoLookup.apiUrlOf("https://github.com/mvysny/foo.github") }
    }

    @Test fun `no other URL`() {
        listOf(
            "git@github.com:mvysny/foo.git", "ssh://git@github.com/mvysny/foo", "http://github.com/mvysny/foo",
            "https://gitlab.com/mvysny/foo", "https://github.com/mvysny", "https://github.com/mvysny/foo/tree/main",
            "https://github.com/../foo", "https://github.com/mvysny/..", "https://github.com/mvysny/foo?x=1",
        ).forEach { url -> expect(null, url) { GitHubRepoLookup.apiUrlOf(url) } }
    }

    @Test fun `no other URL reaches GitHub`() {
        expect(null) { GitHubRepoLookup().lookup("git@github.com:mvysny/foo.git") }
    }
}
