package fish.nerdswhofish.coop.child.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

internal class StoredCredential(val server: ServerAddress, val token: String, val pairedAtMillis: Long = 0)

internal interface CredentialStore {
    fun read(): StoredCredential?
    fun write(credential: StoredCredential)
    fun clear()
}

internal class KeystoreCredentialStore(context: Context) : CredentialStore {
    private val file = AtomicFile(File(context.noBackupFilesDir, "coop-child-session"))

    fun hasCredentialFile(): Boolean = file.baseFile.isFile

    override fun read(): StoredCredential? = storage {
        val encrypted = try {
            file.readFully()
        } catch (error: FileNotFoundException) {
            if (file.baseFile.exists()) throw error
            return@storage null
        }
        val key = keyStore().getKey(KEY_ALIAS, null) as? SecretKey
        val credential = if (key == null) null else decrypt(encrypted, key)
        if (credential == null) clear()
        credential
    }

    override fun write(credential: StoredCredential) = storage {
        val cipher = Cipher.getInstance(CIPHER)
        val key = keyStore().getKey(KEY_ALIAS, null) as? SecretKey ?: generateKey()
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val plaintext = childJson.encodeToString(
            CredentialEnvelope(credential.server.base, credential.token, credential.pairedAtMillis),
        ).toByteArray(Charsets.UTF_8)
        val encrypted = try {
            cipher.doFinal(plaintext)
        } finally {
            plaintext.fill(0)
        }
        if (cipher.iv.size != IV_BYTES) throw ChildApiException(ChildFailure.STORAGE)
        val output = file.startWrite()
        try {
            output.write(byteArrayOf(VERSION) + cipher.iv + encrypted)
            file.finishWrite(output)
        } catch (error: IOException) {
            file.failWrite(output)
            throw error
        }
    }

    override fun clear() = storage {
        file.delete()
        if (file.baseFile.exists()) throw IOException("Could not remove credential file")
    }

    private fun decrypt(encrypted: ByteArray, key: SecretKey): StoredCredential? {
        if (encrypted.size < 1 + IV_BYTES + TAG_BITS / Byte.SIZE_BITS || encrypted[0] != VERSION) {
            return null
        }
        val cipher = Cipher.getInstance(CIPHER)
        val tagAndIv = GCMParameterSpec(TAG_BITS, encrypted, 1, IV_BYTES)
        cipher.init(Cipher.DECRYPT_MODE, key, tagAndIv)
        val plaintext = try {
            cipher.doFinal(encrypted, 1 + IV_BYTES, encrypted.size - 1 - IV_BYTES)
        } catch (_: AEADBadTagException) {
            return null
        }
        return try {
            val envelope = childJson.decodeFromString<CredentialEnvelope>(
                plaintext.toString(Charsets.UTF_8),
            )
            if (!isDeviceToken(envelope.token)) return null
            StoredCredential(ServerAddress.normalize(envelope.server), envelope.token, envelope.pairedAtMillis)
        } catch (_: SerializationException) {
            null
        } catch (_: ChildApiException) {
            null
        } finally {
            plaintext.fill(0)
        }
    }

    private fun generateKey(): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private inline fun <T> storage(action: () -> T): T = try {
        action()
    } catch (_: IOException) {
        throw ChildApiException(ChildFailure.STORAGE)
    } catch (_: GeneralSecurityException) {
        throw ChildApiException(ChildFailure.STORAGE)
    } catch (_: ProviderException) {
        throw ChildApiException(ChildFailure.STORAGE)
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val KEY_ALIAS = "coop-child-session-key"
        const val CIPHER = "AES/GCM/NoPadding"
        const val VERSION: Byte = 1
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}

@Serializable
private class CredentialEnvelope(val server: String, val token: String, val pairedAtMillis: Long = 0)

private val DEVICE_TOKEN = Regex("[A-Za-z0-9_-]{1,512}")

internal fun isDeviceToken(token: String): Boolean = DEVICE_TOKEN.matches(token)
