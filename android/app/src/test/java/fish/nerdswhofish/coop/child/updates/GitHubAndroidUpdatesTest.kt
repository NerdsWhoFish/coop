package fish.nerdswhofish.coop.child.updates

import fish.nerdswhofish.coop.child.data.ServerAddress
import java.io.IOException
import java.net.URI
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GitHubAndroidUpdatesTest {
    private val server = ServerAddress.normalize("coop.example")
    private val setup = URI("https://coop.example/api/v1/setup")
    private val tags = URI("https://api.github.com/repos/NerdsWhoFish/coop/git/matching-refs/tags/android-v")
    private val latest = "android-v1.10.0"
    private val checksum = "eefef8eccb122a3e6031947f0aa6e3edfae29239926eeecb44d22bcd70172c9f"

    @Test
    fun `uses the newest stable Android tag and its uploaded APK digest`() = runTest {
        val requests = mutableListOf<URI>()
        val github = GitHubAndroidUpdates(installed = 1_090_299) { uri ->
            requests += uri
            when (uri) {
                tags -> refs("v9.0.0", "android-v2.0.0-rc.1", "android-v1.9.9", latest)
                releaseUrl(latest) -> release(latest, 1_100_099)
                else -> error("Unexpected request $uri")
            }
        }

        val update = AndroidReleaseClient(github = github) { uri, firstParty ->
            assertEquals(setup, uri)
            assertEquals(true, firstParty)
            """{"needsSetup":false}"""
        }.required(server)

        assertEquals(listOf(tags, releaseUrl(latest)), requests)
        assertEquals(1_100_099, update?.versionCode)
        assertEquals("1.10.0", update?.versionName)
        assertEquals(checksum, update?.sha256)
        assertEquals(4_462_486L, update?.size)
        assertEquals(
            URI("https://github.com/NerdsWhoFish/coop/releases/download/$latest/cooper-watch-1100099.apk"),
            update?.apk,
        )
    }

    @Test
    fun `skips incomplete and prerelease metadata when checking strictly newer builds`() = runTest {
        val github = GitHubAndroidUpdates(installed = 1_090_299) { uri ->
            when (uri) {
                tags -> refs("android-v2.0.0", latest, "android-v1.9.9", "android-v1.9.2")
                releaseUrl("android-v2.0.0") -> release("android-v2.0.0", 2_000_099, prerelease = true)
                releaseUrl(latest) -> release(latest, 1_100_099, digest = null)
                releaseUrl("android-v1.9.9") -> release("android-v1.9.9", 1_090_999, state = "new")
                else -> error("Unexpected request $uri")
            }
        }
        assertNull(github.required())
    }

    @Test
    fun `a draft with a complete asset never requires an update`() = runTest {
        val github = GitHubAndroidUpdates(installed = 1_090_299) { uri ->
            when (uri) {
                tags -> refs(latest)
                releaseUrl(latest) -> release(latest, 1_100_099, draft = true)
                else -> error("Unexpected request $uri")
            }
        }
        assertNull(github.required())
    }

    @Test
    fun `best available published release can be older than an unpublished tag`() = runTest {
        val github = GitHubAndroidUpdates(installed = 1_090_299) { uri ->
            when (uri) {
                tags -> refs("android-v2.0.0", latest)
                releaseUrl("android-v2.0.0") -> null
                releaseUrl(latest) -> release(latest, 1_100_099)
                else -> error("Unexpected request $uri")
            }
        }
        assertEquals(1_100_099, github.required()?.versionCode)
    }

    @Test
    fun `caches lookups and opens normally after a refreshed request fails`() = runTest {
        val outcomes = mutableListOf<GitHubUpdateCheck>()
        var requests = 0
        var available = true
        var now = 1_000L
        val github = GitHubAndroidUpdates(
            installed = 1_090_299,
            nowMillis = { now },
            onCheck = { outcomes += it },
        ) { uri ->
            requests++
            if (!available) throw IOException()
            when (uri) {
                tags -> refs(latest)
                releaseUrl(latest) -> release(latest, 1_100_099)
                else -> error("Unexpected request $uri")
            }
        }
        assertEquals(1_100_099, github.required()?.versionCode)
        assertEquals(1_100_099, github.required()?.versionCode)
        assertEquals(2, requests)
        now += 15 * 60 * 1_000L
        available = false
        assertNull(github.required())
        assertNull(github.required())
        assertEquals(3, requests)
        available = true
        assertEquals(1_100_099, github.required(refresh = true)?.versionCode)
        assertEquals(5, requests)
        assertEquals(
            listOf(GitHubUpdateCheck.AVAILABLE, GitHubUpdateCheck.UNAVAILABLE, GitHubUpdateCheck.AVAILABLE),
            outcomes,
        )
    }

    @Test
    fun `custom update policy never falls back to GitHub`() = runTest {
        val github = GitHubAndroidUpdates { error("GitHub should not be used") }
        val custom = URI("https://releases.example/latest.json")
        val client = AndroidReleaseClient(installed = 1, github = github) { uri, firstParty ->
            when (uri) {
                setup -> """{"androidUpdates":{"manifestUrl":"$custom"}}"""
                custom -> {
                    assertEquals(false, firstParty)
                    null
                }
                else -> error("Unexpected request $uri")
            }
        }
        assertNull(client.required(server))
        assertNull(AndroidReleaseClient(github = github) { _, _ -> null }.required(server))
    }

    @Test
    fun `only a GitHub release accepts the exact HTTPS asset host and signed query`() {
        val source = URI("https://github.com/NerdsWhoFish/coop/releases/download/$latest/watch.apk")
        val github = AndroidRelease(2, "1.10.0", source, checksum, 3, githubAsset = true)
        val custom = AndroidRelease(2, "1.10.0", source, checksum, 3)
        val authorized = "https://release-assets.githubusercontent.com/assets/watch.apk?sig=encoded%2Bvalue"
        assertEquals(URI(authorized), github.assetRedirect(authorized))
        assertNull(custom.assetRedirect(authorized))
        for (target in listOf(
            "http://release-assets.githubusercontent.com/file",
            "https://release-assets.githubusercontent.com:444/file",
            "https://release-assets.githubusercontent.com.example/file",
            "https://example.com@release-assets.githubusercontent.com/file",
            "https://release-assets.githubusercontent.com/file#fragment",
            "//release-assets.githubusercontent.com/file",
            "/file",
        )) {
            assertNull(target, github.assetRedirect(target))
        }
    }

    private fun refs(vararg names: String) =
        names.joinToString(",", "[", "]") { """{"ref":"refs/tags/$it"}""" }

    private fun releaseUrl(tag: String) =
        URI("https://api.github.com/repos/NerdsWhoFish/coop/releases/tags/$tag")

    private fun release(
        tag: String,
        build: Int,
        state: String = "uploaded",
        prerelease: Boolean = false,
        draft: Boolean = false,
        digest: String? = "sha256:$checksum",
    ) = """
        {"tag_name":"$tag","draft":$draft,"prerelease":$prerelease,"assets":[
          {"name":"cooper-watch-$build.apk","state":"$state","size":4462486,
           "digest":${digest?.let { "\"$it\"" } ?: "null"}}
        ]}
    """.trimIndent()
}
