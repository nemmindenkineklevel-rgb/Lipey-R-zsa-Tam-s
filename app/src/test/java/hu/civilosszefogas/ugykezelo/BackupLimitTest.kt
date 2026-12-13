package hu.civilosszefogas.ugykezelo

import hu.civilosszefogas.ugykezelo.security.BackupCrypto
import org.junit.Test
import org.junit.Assert.*
import java.io.*

class BackupLimitTest {
    private fun zeros(size: Long) = object : InputStream() {
        var remaining = size
        override fun read(): Int = if (remaining-- > 0) 0 else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val count = minOf(remaining, len.toLong()).toInt(); b.fill(0, off, off + count); remaining -= count; return count
        }
    }
    private fun sink() = object : OutputStream() { override fun write(b: Int) {}; override fun write(b: ByteArray, off: Int, len: Int) {} }
    @Test fun full500MiBEncryptsAndOneByteOverIsRejected() {
        assertEquals(500L * 1024 * 1024, BackupCrypto.MAX_BYTES)
        BackupCrypto.encrypt(zeros(BackupCrypto.MAX_BYTES), sink(), "nagy-mentes-123".toCharArray())
        assertTrue(runCatching { BackupCrypto.encrypt(zeros(BackupCrypto.MAX_BYTES + 1), sink(), "nagy-mentes-123".toCharArray()) }.isFailure)
    }
}
