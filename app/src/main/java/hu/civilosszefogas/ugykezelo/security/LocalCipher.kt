package hu.civilosszefogas.ugykezelo.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.io.ByteArrayOutputStream
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface LocalCipher {
    fun encrypt(bytes: ByteArray): ByteArray
    fun decrypt(bytes: ByteArray): ByteArray
}

class AesLocalCipher(private val key: () -> SecretKey) : LocalCipher {
    override fun encrypt(bytes: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val encrypted = transform(cipher, bytes)
        check(iv.size == 12 && encrypted.size == bytes.size + 16) { "Hiányos titkosítási eredmény." }
        return iv + encrypted
    }
    override fun decrypt(bytes: ByteArray): ByteArray {
        require(bytes.size >= 28) { "Sérült helyi adat." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        return transform(cipher, bytes, 12)
    }
    // Keep individual provider/Binder updates small on older Android Keystore implementations.
    // Wire format is unchanged: 12-byte IV, ciphertext, 16-byte authentication tag.
    // No decrypted bytes escape this method until doFinal has authenticated the entire value.
    private fun transform(cipher: Cipher, input: ByteArray, start: Int = 0): ByteArray {
        val output = ByteArrayOutputStream(input.size)
        for(offset in start until input.size step 16384) {
            cipher.update(input, offset, minOf(16384, input.size - offset))?.let(output::write)
        }
        output.write(cipher.doFinal())
        return output.toByteArray()
    }
}

object DeviceKey {
    private const val ALIAS = "civil_local_v1"
    @Synchronized fun load(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
        }.generateKey()
    }
}
