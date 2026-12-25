package fish.nerdswhofish.coop.child.updates

import fish.nerdswhofish.coop.child.data.ServerAddress
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class AndroidReleaseTest {
    private val manifest = URI("https://releases.example/coop/latest.json")
    private val checksum = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    @Test
    fun `paired origin advertises a newer release without providing a credential to the host`() = runTest {
        val requests = mutableListOf<URI>()
        val client = AndroidReleaseClient(installed = 1) { uri, firstParty ->
            requests += uri
            assertEquals(uri.host == "coop.example", firstParty)
            when (uri) {
                URI("https://coop.example/api/v1/setup") ->
                    """{"needsSetup":false,"androidUpdates":{"manifestUrl":"$manifest"}}"""
                manifest -> payload("cooper-watch-2.apk")
                else -> error("Unexpected update request")
            }
        }
        val release = client.required(ServerAddress.normalize("coop.example"))
        assertEquals(listOf(URI("https://coop.example/api/v1/setup"), manifest), requests)
        assertEquals(URI("https://releases.example/coop/cooper-watch-2.apk"), release?.apk)
        assertEquals(2, release?.versionCode)
    }

    @Test
    fun `release discovery fails open when the optional manifest is unavailable`() = runTest {
        val server = ServerAddress.normalize("coop.example")
        assertNull(AndroidReleaseClient(installed = 1) { _, _ -> null }.required(server))
        assertNull(AndroidReleaseClient(installed = 1) { _, _ -> throw IOException() }.required(server))
        assertNull(AndroidReleaseClient(installed = 1) { _, _ -> """{"needsSetup":false}""" }.required(server))
    }

    @Test
    fun `stale releases and file URLs with the wrong origin cannot block the app`() {
        assertNull(AndroidRelease.required(manifest, payload("watch.apk"), installed = 2))
        for (url in listOf("http://releases.example/watch.apk", "//other.example/watch.apk",
            "https://releases.example:444/watch.apk", "watch.apk?token=bad", "watch.html",
        )) {
            assertNull(url, AndroidRelease.required(manifest, payload(url), installed = 1))
        }
    }

    @Test
    fun `update stream must match the advertised length and digest`() {
        val release = requireNotNull(AndroidRelease.required(manifest, payload("watch.apk"), installed = 1))
        val output = ByteArrayOutputStream()
        copyVerifiedUpdate("abc".byteInputStream(), output, release)
        assertArrayEquals("abc".toByteArray(), output.toByteArray())
        for (invalid in listOf("ab", "abcd", "xyz")) {
            assertThrows(IOException::class.java) {
                copyVerifiedUpdate(invalid.byteInputStream(), ByteArrayOutputStream(), release)
            }
        }
    }

    private fun payload(url: String) =
        """{"versionCode":2,"versionName":"0.2.0","apkUrl":"$url","sha256":"$checksum","size":3}"""
}
