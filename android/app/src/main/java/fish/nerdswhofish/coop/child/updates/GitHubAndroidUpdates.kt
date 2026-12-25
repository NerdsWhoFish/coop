package fish.nerdswhofish.coop.child.updates

import fish.nerdswhofish.coop.child.BuildConfig
import fish.nerdswhofish.coop.child.data.childJson
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

private val assetDigest = Regex("sha256:([a-fA-F0-9]{64})")

internal enum class GitHubUpdateCheck { AVAILABLE, CURRENT, UNAVAILABLE }

internal class GitHubAndroidUpdates(
    private val installed: Int = BuildConfig.VERSION_CODE,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000 },
    private val onCheck: (GitHubUpdateCheck) -> Unit = {},
    private val read: suspend (URI) -> String? = { fetchUpdateJson(it, maximumBytes = 512 * 1024) },
) {
    private val mutex = Mutex()
    private var lastCheck: Long? = null
    private var cached: AndroidRelease? = null

    suspend fun required(refresh: Boolean = false): AndroidRelease? = mutex.withLock {
        if (!refresh && lastCheck?.let { nowMillis() - it < CacheMillis } == true) {
            return@withLock cached
        }
        val result = try {
            withTimeoutOrNull(8_000) { lookup() }
        } catch (_: IOException) {
            null
        } catch (_: SerializationException) {
            null
        }
        cached = result?.release
        lastCheck = nowMillis()
        onCheck(result?.outcome ?: GitHubUpdateCheck.UNAVAILABLE)
        cached
    }

    private suspend fun lookup(): Lookup? {
        val refs = read(URI("$Api/git/matching-refs/tags/android-v")) ?: return null
        val candidates = childJson.decodeFromString<List<TagRef>>(refs)
            .filter { it.ref.startsWith("refs/tags/") }
            .mapNotNull { StableTag.parse(it.ref.removePrefix("refs/tags/")) }
            .filter { it.build > installed }
            .distinctBy { it.name }
            .sortedByDescending { it.build }
        for (tag in candidates.take(3)) {
            val body = read(URI("$Api/releases/tags/${tag.name}")) ?: continue
            val metadata = try {
                childJson.decodeFromString<PublishedRelease>(body)
            } catch (_: SerializationException) {
                continue
            }
            val release = metadata.matchingApk(tag) ?: continue
            return Lookup(GitHubUpdateCheck.AVAILABLE, release)
        }
        return Lookup(if (candidates.isEmpty()) GitHubUpdateCheck.CURRENT else GitHubUpdateCheck.UNAVAILABLE)
    }

    private class Lookup(val outcome: GitHubUpdateCheck, val release: AndroidRelease? = null)

    private companion object {
        const val CacheMillis = 15 * 60 * 1_000L
        const val Api = "https://api.github.com/repos/NerdsWhoFish/coop"
    }
}

@Serializable
private class TagRef(val ref: String)

private class StableTag(val name: String, val version: String, val build: Int) {
    companion object {
        private val pattern = Regex("android-v(0|[1-9][0-9]{0,3})\\.(0|[1-9][0-9]?)\\.(0|[1-9][0-9]?)")

        fun parse(name: String): StableTag? {
            val (major, minor, patch) = pattern.matchEntire(name)?.destructured ?: return null
            if (major.toInt() >= 2_100) return null
            // Same stable-build suffix as scripts/release-version.sh.
            val build = major.toInt() * 1_000_000 + minor.toInt() * 10_000 + patch.toInt() * 100 + 99
            return StableTag(name, "$major.$minor.$patch", build)
        }
    }
}

@Serializable
private class PublishedRelease(
    @SerialName("tag_name") val tag: String,
    val draft: Boolean,
    val prerelease: Boolean,
    val assets: List<ReleaseAsset>,
) {
    fun matchingApk(candidate: StableTag): AndroidRelease? {
        if (tag != candidate.name || draft || prerelease) return null
        val filename = "cooper-watch-${candidate.build}.apk"
        val asset = assets.singleOrNull { it.name == filename && it.state == "uploaded" } ?: return null
        val checksum = asset.digest?.let { assetDigest.matchEntire(it)?.groupValues?.get(1) } ?: return null
        if (asset.size !in 1..AndroidRelease.MAX_APK_BYTES) return null
        val apk = URI("https://github.com/NerdsWhoFish/coop/releases/download/$tag/$filename")
        return AndroidRelease(candidate.build, candidate.version, apk, checksum, asset.size, githubAsset = true)
    }
}

@Serializable
private class ReleaseAsset(
    val name: String,
    val state: String,
    val size: Long,
    val digest: String? = null,
)

internal fun AndroidRelease.assetRedirect(location: String?): URI? {
    if (!githubAsset || location.isNullOrBlank()) return null
    val target = try {
        URI(location)
    } catch (_: URISyntaxException) {
        return null
    }
    return target.takeIf {
        it.scheme == "https" && it.host.equals("release-assets.githubusercontent.com", ignoreCase = true) &&
            (it.port == -1 || it.port == 443) && it.rawUserInfo == null && it.rawFragment == null &&
            it.rawPath.startsWith("/")
    }
}
