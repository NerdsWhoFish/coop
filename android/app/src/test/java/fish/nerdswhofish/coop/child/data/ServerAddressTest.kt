package fish.nerdswhofish.coop.child.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ServerAddressTest {
    @Test
    fun `normalize adds the secure scheme and API prefix while retaining server ports and paths`() {
        assertEquals("https://coop.example/api/v1", ServerAddress.normalize("coop.example").apiBase)
        val server = ServerAddress.normalize("  https://COOP.example:8443/prefix///  ")
        assertEquals("https://coop.example:8443", server.origin)
        assertEquals("https://coop.example:8443/prefix/api/v1", server.apiBase)
        assertEquals(
            "https://[2001:db8::1]:8443/api/v1",
            ServerAddress.normalize("[2001:db8::1]:8443").apiBase,
        )
    }

    @Test
    fun `insecure and ambiguous server addresses are rejected`() {
        assertEquals(
            ChildFailure.HTTPS_REQUIRED,
            assertThrows(ChildApiException::class.java) {
                ServerAddress.normalize("http://coop.example")
            }.kind,
        )
        val invalid = listOf("", "https://", "https://user@coop.example", "https://coop.example/?x=1")
        for (address in invalid) {
            assertEquals(
                ChildFailure.INVALID_SERVER,
                assertThrows(ChildApiException::class.java) {
                    ServerAddress.normalize(address)
                }.kind,
            )
        }
    }

    @Test
    fun `media resolution accepts secure instance and CDN URLs`() {
        val server = ServerAddress.normalize("coop.example/prefix")
        assertEquals(
            "https://coop.example/api/v1/thumb/image",
            server.resolveMediaUrl("/api/v1/thumb/image"),
        )
        assertEquals(
            "https://img.example/channel.png",
            server.resolveMediaUrl("https://img.example/channel.png"),
        )
        assertNull(server.resolveMediaUrl("http://img.example/channel.png"))
        assertNull(server.resolveMediaUrl("https://user@img.example/channel.png"))
        assertNull(server.resolveMediaUrl("javascript:alert(1)"))
    }
}
