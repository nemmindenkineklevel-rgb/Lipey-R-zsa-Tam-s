package hu.civilosszefogas.ugykezelo.security

import java.io.*
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Portable streaming backup encryption, format 1.
 * Each 64 KiB chunk is independently authenticated and bound to its index, length and header.
 * An authenticated zero-length final chunk prevents truncation; bytes after it are rejected.
 * A fresh salt derives a separate key per backup; nonce = random 64-bit prefix + 32-bit counter.
 * No database replacement may happen until the complete stream has authenticated.
 */
object BackupCrypto {
    private val magic = "COFBAK01".toByteArray(Charsets.US_ASCII)
    private const val ITERATIONS = 210000
    private const val CHUNK = 65536
    const val MAX_BYTES = 500L * 1024 * 1024
    private fun key(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        return try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            try { SecretKeySpec(bytes, "AES") } finally { bytes.fill(0) }
        } finally { spec.clearPassword() }
    }
    private fun chunkCipher(mode: Int, key: SecretKeySpec, prefix: ByteArray, index: Int, length: Int, header: ByteArray): Cipher {
        val nonce = ByteBuffer.allocate(12).put(prefix).putInt(index).array()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(128, nonce))
            updateAAD(header); updateAAD(ByteBuffer.allocate(8).putInt(index).putInt(length).array())
        }
    }
    fun encrypt(input: InputStream, output: OutputStream, password: CharArray) {
        require(password.size >= 8) { "A jelszó legalább 8 karakter legyen." }
        val random = SecureRandom(); val salt = ByteArray(16).also(random::nextBytes); val prefix = ByteArray(8).also(random::nextBytes)
        val header = ByteArrayOutputStream().also { b -> DataOutputStream(b).apply { write(magic); writeInt(ITERATIONS); write(salt); write(prefix) } }.toByteArray()
        val secret = key(password, salt, ITERATIONS); val data = DataOutputStream(output)
        data.write(header)
        val buffer = ByteArray(CHUNK); var index = 0; var total = 0L
        while (true) {
            var count = 0
            while (count < CHUNK) { val n = input.read(buffer, count, CHUNK - count); if (n < 0) break; if (n == 0) continue; count += n }
            total += count; require(total <= MAX_BYTES) { "A mentés legfeljebb 500 MB lehet." }
            data.writeInt(count)
            data.write(chunkCipher(Cipher.ENCRYPT_MODE, secret, prefix, index++, count, header).doFinal(buffer, 0, count))
            if (count == 0) break
        }
        data.flush()
    }
    fun decrypt(input: InputStream, output: OutputStream, password: CharArray) {
        val data = DataInputStream(input); val header = ByteArray(36).also(data::readFully)
        val info = DataInputStream(ByteArrayInputStream(header)); val found = ByteArray(8).also(info::readFully)
        require(found.contentEquals(magic)) { "Ez nem az alkalmazás által támogatott mentés." }
        val iterations = info.readInt(); require(iterations in 100000..600000) { "Hibás mentési fejléc." }
        val salt = ByteArray(16).also(info::readFully); val prefix = ByteArray(8).also(info::readFully)
        val secret = key(password, salt, iterations); var total = 0L; var index = 0
        while (true) {
            val count = data.readInt(); require(count in 0..CHUNK) { "Sérült mentési blokk." }
            total += count; require(total <= MAX_BYTES) { "A mentés legfeljebb 500 MB lehet." }
            val ciphertext = ByteArray(count + 16).also(data::readFully)
            val plaintext = chunkCipher(Cipher.DECRYPT_MODE, secret, prefix, index++, count, header).doFinal(ciphertext)
            if (count == 0) { require(data.read() == -1) { "Ismeretlen adat a mentés végén." }; break }
            output.write(plaintext)
        }
        output.flush()
    }
}
