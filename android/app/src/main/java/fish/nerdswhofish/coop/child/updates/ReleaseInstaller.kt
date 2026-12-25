package fish.nerdswhofish.coop.child.updates

import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

internal enum class InstallState { IDLE, INSTALLING, CONFIRM, FAILED }

internal object ReleaseInstaller {
    private val mutableState = MutableStateFlow(InstallState.IDLE)
    val state = mutableState.asStateFlow()

    fun openPermissionSettings(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    suspend fun install(context: Context, release: AndroidRelease) = withContext(Dispatchers.IO) {
        val manager = context.packageManager
        if (!manager.canRequestPackageInstalls() ||
            !mutableState.compareAndSet(InstallState.IDLE, InstallState.INSTALLING) &&
            !mutableState.compareAndSet(InstallState.FAILED, InstallState.INSTALLING)
        ) return@withContext

        val installer = manager.packageInstaller
        var sessionId: Int? = null
        var committed = false
        var apk: File? = null
        var step = "download"
        try {
            apk = File.createTempFile("coop-release-", ".apk", context.cacheDir)
            download(release, apk)
            step = "verify"
            verifyPackage(context, apk, release)

            step = "installer"
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                .apply {
                    setAppPackageName(context.packageName)
                    setSize(release.size)
                    if (Build.VERSION.SDK_INT >= 31) {
                        setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
                    }
                }
            sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                session.openWrite("base.apk", 0, release.size).use { output ->
                    apk.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
                val callback = Intent(context, ReleaseInstallReceiver::class.java)
                val sender = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    callback,
                    PendingIntent.FLAG_UPDATE_CURRENT or
                        if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0,
                )
                session.commit(sender.intentSender)
                committed = true
            }
        } catch (_: IOException) {
            failed(step)
        } catch (_: SecurityException) {
            failed(step)
        } catch (_: IllegalArgumentException) {
            failed(step)
        } catch (_: IllegalStateException) {
            failed(step)
        } finally {
            if (!committed) {
                sessionId?.let { runCatching { installer.abandonSession(it) } }
                mutableState.compareAndSet(InstallState.INSTALLING, InstallState.IDLE)
            }
            apk?.delete()
        }
    }

    internal fun onInstallStatus(status: Int) {
        mutableState.value = when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> InstallState.CONFIRM
            PackageInstaller.STATUS_SUCCESS -> InstallState.IDLE
            else -> InstallState.FAILED
        }
        if (mutableState.value == InstallState.FAILED) failed("confirmation")
    }

    private fun failed(step: String) {
        Log.w("CoopUpdate", "operation=install_update stage=$step outcome=failure")
        mutableState.value = InstallState.FAILED
    }

    private fun download(release: AndroidRelease, destination: File) {
        var address: URI = release.apk
        repeat(2) { hop ->
            val connection = address.toURL().openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                val status = connection.responseCode
                if (status == 200) {
                    connection.inputStream.use { input ->
                        destination.outputStream().use { output ->
                            copyVerifiedUpdate(input, output, release)
                        }
                    }
                    return
                }
                if (hop != 0 || status !in AssetRedirectCodes) throw IOException("Update download failed")
                address = release.assetRedirect(connection.getHeaderField("Location"))
                    ?: throw IOException("Update download redirect rejected")
            } finally {
                connection.disconnect()
            }
        }
    }

    @Suppress("DEPRECATION") // Typed flag overloads require API 33.
    private fun verifyPackage(context: Context, apk: File, release: AndroidRelease) {
        val manager = context.packageManager
        val installed = manager.getPackageInfo(context.packageName, signingFlags)
        val candidate = manager.getPackageArchiveInfo(apk.absolutePath, signingFlags)
        val currentSigners = installed.currentSigners()
        val apkSigners = candidate?.currentSigners().orEmpty()
        if (candidate?.packageName != context.packageName || candidate.longVersionCode != release.versionCode.toLong() ||
            candidate.longVersionCode <= installed.longVersionCode || currentSigners.isEmpty() ||
            currentSigners != apkSigners
        ) throw IOException("Update APK did not match the installed app")
    }

    @Suppress("DEPRECATION") // Typed flag overloads require API 33.
    fun isOfficialInstall(context: Context): Boolean {
        val installed = try {
            context.packageManager.getPackageInfo(context.packageName, signingFlags)
        } catch (_: PackageManager.NameNotFoundException) {
            return false
        }
        val signer = installed.currentSigners().singleOrNull() ?: return false
        return MessageDigest.getInstance("SHA-256").digest(signer.toByteArray()).hex() == ReleaseSigner
    }

    private val AssetRedirectCodes = setOf(301, 302, 303, 307, 308)
    private const val ReleaseSigner = "99f62ba98d3312976e435b4f503548bcb2f2ea24363c0ca2e298e34d6dcd4b0a"
}

@Suppress("DEPRECATION")
private val signingFlags: Int
    get() = if (Build.VERSION.SDK_INT == 28) {
        // Android 9 only collects archive certificates when GET_SIGNATURES is present.
        PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
    } else {
        PackageManager.GET_SIGNING_CERTIFICATES
    }

@Suppress("DEPRECATION")
private fun PackageInfo.currentSigners() = (signingInfo?.apkContentsSigners ?: signatures)?.toSet().orEmpty()

private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

internal fun copyVerifiedUpdate(input: InputStream, output: OutputStream, release: AndroidRelease) {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var received = 0L
    while (true) {
        val count = input.read(buffer)
        if (count == -1) break
        received += count
        if (received > release.size) throw IOException("Update exceeded its published size")
        digest.update(buffer, 0, count)
        output.write(buffer, 0, count)
    }
    val checksum = digest.digest().hex()
    if (received != release.size || !checksum.equals(release.sha256, ignoreCase = true)) {
        throw IOException("Update did not match its published size and checksum")
    }
}

class ReleaseInstallReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION") // The typed overload starts on API 33.
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        ReleaseInstaller.onInstallStatus(status)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            try {
                if (confirm != null) context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                else ReleaseInstaller.onInstallStatus(PackageInstaller.STATUS_FAILURE)
            } catch (_: ActivityNotFoundException) {
                ReleaseInstaller.onInstallStatus(PackageInstaller.STATUS_FAILURE)
            }
        }
    }
}
