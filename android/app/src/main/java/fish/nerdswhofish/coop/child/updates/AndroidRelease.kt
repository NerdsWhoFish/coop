package fish.nerdswhofish.coop.child.updates

import fish.nerdswhofish.coop.child.BuildConfig
import fish.nerdswhofish.coop.child.data.ServerAddress
import fish.nerdswhofish.coop.child.data.childJson
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

internal class AndroidRelease(
    val versionCode: Int,
    val versionName: String,
    val apk: URI,
    val sha256: String,
    val size: Long,
) {
    companion object {
        const val MAX_APK_BYTES = 256L * 1024 * 1024

        fun required(
            manifest: URI,
            body: String,
            installed: Int,
        ): AndroidRelease? {
            val payload = try {
                childJson.decodeFromString<ReleaseManifest>(body)
            } catch (_: SerializationException) {
                return null
            }
            if (payload.versionCode <= installed || payload.versionName.isBlank() ||
                payload.versionName.length > 64 || payload.size !in 1..MAX_APK_BYTES ||
                !Regex("[a-fA-F0-9]{64}").matches(payload.sha256)
            ) return null

            val apk = try {
                httpsUri(manifest.resolve(URI(payload.apkUrl)).toString())
            } catch (_: URISyntaxException) {
                null
            } ?: return null
            if (!apk.host.equals(manifest.host, ignoreCase = true) ||
                apk.httpsPort != manifest.httpsPort || !apk.path.endsWith(".apk")
            ) return null
            return AndroidRelease(
                payload.versionCode,
                payload.versionName,
                apk,
                payload.sha256,
                payload.size,
            )
        }
    }
}

@Serializable
private class ReleaseManifest(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val size: Long,
)

@Serializable
private class ServerSetup(val androidUpdates: AndroidUpdates? = null)

@Serializable
private class AndroidUpdates(val manifestUrl: String)

internal class AndroidReleaseClient(
    private val installed: Int = BuildConfig.VERSION_CODE,
    private val read: suspend (URI) -> String? = { fetchJson(it) },
) {
    suspend fun required(server: ServerAddress): AndroidRelease? {
        return try {
            val setup = read(URI("${server.apiBase}/setup")) ?: return null
            val manifest = httpsUri(childJson.decodeFromString<ServerSetup>(setup).androidUpdates?.manifestUrl)
                ?: return null
            val body = read(manifest) ?: return null
            AndroidRelease.required(manifest, body, installed)
        } catch (_: IOException) {
            null
        } catch (_: SerializationException) {
            null
        }
    }
}

private val URI.httpsPort: Int get() = if (port == -1) 443 else port

private fun httpsUri(value: String?): URI? {
    if (value.isNullOrBlank()) return null
    val uri = try {
        URI(value)
    } catch (_: URISyntaxException) {
        return null
    }
    return uri.takeIf {
        it.scheme == "https" && it.host != null && it.userInfo == null &&
            it.rawQuery == null && it.rawFragment == null && it.httpsPort in 1..65535
    }
}

private suspend fun fetchJson(uri: URI): String? = withContext(Dispatchers.IO) {
    val connection = uri.toURL().openConnection() as HttpsURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.connectTimeout = 4_000
        connection.readTimeout = 4_000
        connection.setRequestProperty("Accept", "application/json")
        if (connection.responseCode != 200) return@withContext null
        connection.inputStream.use { input ->
            val body = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (true) {
                val count = input.read(buffer)
                if (count == -1) break
                if (body.size() + count > 65_536) return@withContext null
                body.write(buffer, 0, count)
            }
            body.toString(Charsets.UTF_8.name())
        }
    } finally {
        connection.disconnect()
    }
}
