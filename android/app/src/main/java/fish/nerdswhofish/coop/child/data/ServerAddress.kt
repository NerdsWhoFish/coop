package fish.nerdswhofish.coop.child.data

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets.UTF_8
import java.util.Locale

@ConsistentCopyVisibility
data class ServerAddress private constructor(internal val base: String) {
    val origin: String
        get() = URI(base).let { "${it.scheme}://${it.rawAuthority}" }

    internal val apiBase: String
        get() = "$base/api/v1"

    fun resolveMediaUrl(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val resolved = parseUri(value)?.let(URI("$base/")::resolve) ?: return null
        return resolved.takeIf {
            it.scheme.equals("https", ignoreCase = true) && it.host != null &&
                it.userInfo == null
        }?.toASCIIString()
    }

    companion object {
        fun normalize(value: String): ServerAddress {
            val trimmed = value.trim()
            if (trimmed.isEmpty()) throw ChildApiException(ChildFailure.INVALID_SERVER)
            val address = if (SCHEME.containsMatchIn(trimmed)) trimmed else "https://$trimmed"
            val uri = parseUri(address) ?: throw ChildApiException(ChildFailure.INVALID_SERVER)
            if (!uri.scheme.equals("https", ignoreCase = true)) {
                throw ChildApiException(ChildFailure.HTTPS_REQUIRED)
            }
            val host = uri.host?.lowercase(Locale.ROOT)
            if (host == null || uri.userInfo != null || uri.query != null || uri.fragment != null ||
                (uri.port != -1 && uri.port !in 1..65535)
            ) {
                throw ChildApiException(ChildFailure.INVALID_SERVER)
            }
            val port = uri.port.takeUnless { it == -1 || it == 443 }?.let { ":$it" }.orEmpty()
            val path = uri.rawPath.trimEnd('/')
            return ServerAddress("https://$host$port$path")
        }
    }
}

internal class PairingLink private constructor(val server: ServerAddress, val code: String) {
    companion object {
        fun parse(value: String): PairingLink {
            val uri = parseUri(value.trim())
                ?: throw ChildApiException(ChildFailure.INVALID_PAIRING_LINK)
            val code = uri.queryValue("code")
            if (!uri.scheme.equals("https", ignoreCase = true) ||
                !uri.rawPath.orEmpty().endsWith("/pair") || code.isNullOrBlank() ||
                uri.rawAuthority == null || uri.rawFragment != null
            ) {
                throw ChildApiException(ChildFailure.INVALID_PAIRING_LINK)
            }
            val server = ServerAddress.normalize(
                "${uri.scheme}://${uri.rawAuthority}${uri.rawPath.removeSuffix("/pair")}",
            )
            return PairingLink(server, code)
        }
    }
}

internal class WebLinkApproval private constructor(val id: String, val token: String) {
    companion object {
        fun parse(value: String, pairedServer: ServerAddress): WebLinkApproval {
            val uri = parseUri(value.trim())
                ?: throw ChildApiException(ChildFailure.INVALID_WEB_LINK)
            val serverAddress = uri.queryValue("server")
            val id = uri.queryValue("id")
            val token = uri.queryValue("approval")
            if (uri.scheme != "coop" || uri.host != "link" || uri.userInfo != null ||
                uri.port != -1 || !uri.path.isNullOrEmpty() || uri.fragment != null ||
                serverAddress == null || id == null || !UUID_FORMAT.matches(id) ||
                token.isNullOrBlank()
            ) {
                throw ChildApiException(ChildFailure.INVALID_WEB_LINK)
            }

            if (!parseUri(serverAddress)?.scheme.equals("https", ignoreCase = true)) {
                throw ChildApiException(ChildFailure.INVALID_WEB_LINK)
            }
            val server = try {
                ServerAddress.normalize(serverAddress)
            } catch (_: ChildApiException) {
                throw ChildApiException(ChildFailure.INVALID_WEB_LINK)
            }
            if (server.origin != pairedServer.origin) {
                throw ChildApiException(ChildFailure.DIFFERENT_SERVER)
            }
            return WebLinkApproval(id, token)
        }
    }
}

private val SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]*://")
private val UUID_FORMAT =
    Regex("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")

private fun parseUri(value: String): URI? = try {
    URI(value)
} catch (_: URISyntaxException) {
    null
}

private fun URI.queryValue(name: String): String? = rawQuery
    ?.split('&')
    ?.firstOrNull { it.substringBefore('=') == name }
    ?.substringAfter('=', "")
    ?.let { URLDecoder.decode(it.replace("+", "%2B"), UTF_8.name()) }

internal fun encodeUrlValue(value: String): String =
    URLEncoder.encode(value, UTF_8.name()).replace("+", "%20")
