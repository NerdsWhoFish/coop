package fish.nerdswhofish.coop.child.data

import fish.nerdswhofish.coop.child.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URL
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class ChildRequest(
    val method: String,
    val url: String,
    val token: String?,
    val body: String?,
    val traceparent: String,
)

internal class ChildResponse(
    val status: Int,
    val body: String,
    val nativeTelemetryEnabled: Boolean = false,
)

internal fun interface ChildTransport {
    suspend fun execute(request: ChildRequest): ChildResponse
}

internal fun newChildTraceparent(): String {
    val traceId = UUID.randomUUID().toString().replace("-", "")
    val spanId = UUID.randomUUID().toString().replace("-", "").take(16)
    return "00-$traceId-$spanId-01"
}

internal object HttpsChildTransport : ChildTransport {
    private const val TIMEOUT_MS = 15_000
    private const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024

    override suspend fun execute(request: ChildRequest): ChildResponse =
        withContext(Dispatchers.IO) {
            try {
                executeBlocking(request)
            } catch (_: IOException) {
                throw ChildApiException(ChildFailure.CONNECTION)
            }
        }

    private fun executeBlocking(request: ChildRequest): ChildResponse {
        val connection = URL(request.url).openConnection() as HttpsURLConnection
        return try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.useCaches = false
            connection.requestMethod = request.method
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("traceparent", request.traceparent)
            connection.setRequestProperty("X-Coop-Client-Build", BuildConfig.VERSION_CODE.toString())
            connection.setRequestProperty("X-Coop-Client-Version", BuildConfig.VERSION_NAME)
            connection.setRequestProperty("X-Coop-Client-Platform", "android")
            request.token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            request.body?.let { body ->
                val bytes = body.toByteArray(Charsets.UTF_8)
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            val body = if (status in 200..299 && status != 204) {
                readBody(connection)
            } else {
                ""
            }
            ChildResponse(status, body, connection.getHeaderField("X-Coop-Native-Telemetry") == "1")
        } finally {
            connection.disconnect()
        }
    }

    private fun readBody(connection: HttpsURLConnection): String =
        connection.inputStream.use { input ->
            val bytes = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count == -1) break
                if (bytes.size() + count > MAX_RESPONSE_BYTES) {
                    throw ChildApiException(ChildFailure.UNEXPECTED)
                }
                bytes.write(buffer, 0, count)
            }
            bytes.toString(Charsets.UTF_8.name())
        }
}
