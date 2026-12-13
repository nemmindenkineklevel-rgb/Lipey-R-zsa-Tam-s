package hu.civilosszefogas.ugykezelo.sync

import hu.civilosszefogas.ugykezelo.data.Repository
import hu.civilosszefogas.ugykezelo.security.BackupCrypto
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.*
import java.net.*
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class Pairing(val address: String, val port: Int, val secret: ByteArray) {
    fun encode() = "SZU1|$address|$port|" + secret.joinToString("") { "%02x".format(it) }
    companion object {
        fun address(text: String, allowLoopback: Boolean = false): InetAddress {
            require(text.matches(Regex("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))) { "Csak helyi IPv4-cím használható." }
            val parts = text.split('.').map { it.toInt() }; require(parts.all { it in 0..255 })
            val ip = InetAddress.getByAddress(parts.map { it.toByte() }.toByteArray())
            require(ip.isSiteLocalAddress || ip.isLinkLocalAddress || (allowLoopback && ip.isLoopbackAddress)) { "Csak helyi Wi-Fi vagy hotspot használható." }
            require(!ip.isMulticastAddress && parts.last() != 255 && !ip.isAnyLocalAddress)
            return ip
        }
        fun parse(text: String, allowLoopback: Boolean = false): Pairing {
            require(text.length <= 128) { "Túl hosszú párosítókód." }
            val p = text.trim().split('|'); require(p.size == 4 && p[0] == "SZU1") { "Ez nem Szervezeti Ügykezelő párosítókód." }
            address(p[1], allowLoopback)
            val port = p[2].toIntOrNull(); require(port != null && port in 1024..65535)
            require(p[3].matches(Regex("[a-f0-9]{64}"))) { "Hibás titkos párosítókód." }
            return Pairing(p[1], port, p[3].chunked(2).map { it.toInt(16).toByte() }.toByteArray())
        }
    }
}

data class SyncUiState(val active: Boolean = false, val message: String = "", val pairing: String? = null,
    val code: String? = null, val approval: Boolean = false, val success: Boolean = false)

/** Foreground-only, one-use pairing. Full snapshots are transferred but merged by causal
 * version, never restored over one another. No discovery, DNS, cloud or background socket.
 * QR secret (256 random bits) authenticates a fresh two-nonce challenge. Direction-specific
 * keys bind encrypted archives and acknowledgements to this connection, preventing replay.
 */
class LocalSync(private val repository: Repository, private val cache: File, private val scope: CoroutineScope,
    private val allowLoopback: Boolean = false) {
    private val mutable = MutableStateFlow(SyncUiState())
    val state: StateFlow<SyncUiState> = mutable
    private class Session {
        @Volatile private var closed = false
        @Volatile var stopping = false
        @Volatile var server: ServerSocket? = null
        @Volatile var socket: Socket? = null
        val decision = CompletableDeferred<Boolean>()
        var job: Job? = null
        @Synchronized fun listener(value: ServerSocket) { if(closed) { value.close(); throw InterruptedIOException() }; server = value }
        @Synchronized fun connection(value: Socket) { if(closed) { value.close(); throw InterruptedIOException() }; socket = value }
        @Synchronized fun close() { closed = true; runCatching { socket?.close() }; runCatching { server?.close() }; decision.cancel() }
    }
    @Volatile private var current: Session? = null
    private val stateLock = Any()
    fun stop() {
        val old = synchronized(stateLock) {
            val session = current ?: return
            session.stopping = true
            mutable.value = SyncUiState(active = true, message = "Kapcsolat leállítása, a folyamatban lévő helyi művelet lezárása…")
            session
        }
        old.close(); old.job?.cancel()
    }
    suspend fun stopAndWait() { val old = current; stop(); old?.job?.join() }
    fun approve(accepted: Boolean) { current?.decision?.complete(accepted) }
    private fun update(s: Session, value: SyncUiState) = synchronized(stateLock) { if(current === s && !s.stopping) mutable.value = value }
    private fun progress(s: Session, message: String) = synchronized(stateLock) { if(current === s && !s.stopping) mutable.value = mutable.value.copy(message = message, pairing = null, approval = false) }
    private fun finished(s: Session) {
        s.close()
        synchronized(stateLock) {
            if(current === s) {
                current = null
                mutable.value = if(s.stopping) SyncUiState(message = "A kapcsolat leállt. Ha az átvitel félbeszakadt, párosíts újra: az ismétlés biztonságos.")
                    else mutable.value.copy(active = false, pairing = null, approval = false)
            }
        }
    }
    private fun run(block: suspend (Session) -> Unit) {
        stop(); val s = Session()
        val job = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            val deadline = launch { delay(10 * 60 * 1000L); s.close() }
            try { block(s) }
            catch (e: Exception) { if(isActive) update(s, SyncUiState(message = when(e) {
                is SocketTimeoutException -> "Lejárt a várakozási idő. Ellenőrizd a közös Wi-Fi-t, majd párosíts újra."
                is SecurityException -> "A kapcsolódás hitelesítése nem sikerült. Indíts új párosítást."
                else -> "Nem fejeződött be a szinkronizálás. " + (e.localizedMessage?.take(200) ?: "Ellenőrizd a helyi hálózatot.") + " A már átvett adatok megmaradnak; párosíts újra."
            })) }
            finally { deadline.cancel(); s.close() }
        }
        s.job = job
        job.invokeOnCompletion { finished(s) } // Also runs if cancelled before the coroutine starts.
        synchronized(stateLock) { current = s; mutable.value = SyncUiState(active = true, message = "Kapcsolat előkészítése…") }
        if(!job.start()) finished(s)
    }
    fun host(address: String) = run { s ->
        val ip = Pairing.address(address, allowLoopback)
        val server = ServerSocket().also { s.listener(it); it.reuseAddress = false; it.bind(InetSocketAddress(ip, 0), 1); it.soTimeout = 10 * 60 * 1000 }
        val pairing = Pairing(address, server.localPort, random())
        try {
            update(s, SyncUiState(active = true, message = "A másik telefon olvassa be a QR-kódot. Egyszer használható, legfeljebb 10 percig.", pairing = pairing.encode()))
            val socket = server.accept().also { s.connection(it); it.soTimeout = 60000 }; server.close()
            val input = DataInputStream(BufferedInputStream(socket.getInputStream())); val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
            val serverNonce = random(); output.writeUTF("SZU-SYNC-1"); output.write(serverNonce); output.flush()
            val clientNonce = ByteArray(32).also(input::readFully)
            verify(input, mac(pairing.secret, "client", serverNonce, clientNonce))
            output.write(mac(pairing.secret, "server", serverNonce, clientNonce)); output.flush()
            val key = mac(pairing.secret, "session", serverNonce, clientNonce)
            try {
                update(s, SyncUiState(active = true, message = "Egyezik az ellenőrzőkód a másik telefonon? Csak ismert, jogosult személynek engedélyezd a teljes adatcserét.", code = code(key), approval = true))
                require(withTimeout(60000) { s.decision.await() }) { "Az adatcsere elutasítva." }
                output.write(mac(key, "approved")); output.flush()
                socket.soTimeout = 60000
                progress(s, "Adatok fogadása…")
                val received = receive(s, input, password(key, "to-host"))
                try { repository.importSync(received) } finally { received.delete() }
                progress(s, "Összefésült adatok visszaküldése…")
                send(s, output, password(key, "to-guest"))
                verify(input, mac(key, "committed"))
                val snapshot = repository.snapshot.value
                update(s, SyncUiState(success = true, message = "Kész: ${snapshot.members.size} tag, ${snapshot.records.size} ügy/program. Mindkét telefon átvette az adatokat. Az ütközéseket lent rendezheted."))
            } finally { key.fill(0) }
        } finally { pairing.secret.fill(0) }
    }
    fun join(text: String) = run { s ->
        val pairing = Pairing.parse(text, allowLoopback)
        try {
            val socket = Socket().also { s.connection(it); it.connect(InetSocketAddress(Pairing.address(pairing.address, allowLoopback), pairing.port), 10000); it.soTimeout = 60000 }
            val input = DataInputStream(BufferedInputStream(socket.getInputStream())); val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
            require(input.readUTF() == "SZU-SYNC-1") { "Eltérő protokollverzió." }
            val serverNonce = ByteArray(32).also(input::readFully); val clientNonce = random()
            output.write(clientNonce); output.write(mac(pairing.secret, "client", serverNonce, clientNonce)); output.flush()
            verify(input, mac(pairing.secret, "server", serverNonce, clientNonce))
            val key = mac(pairing.secret, "session", serverNonce, clientNonce)
            try {
                update(s, SyncUiState(active = true, message = "Mutasd meg ezt az ellenőrzőkódot a találkozó indítójának, és várd meg a jóváhagyását.", code = code(key)))
                verify(input, mac(key, "approved"))
                progress(s, "Saját adatok küldése…"); send(s, output, password(key, "to-host"))
                progress(s, "Összefésült adatok fogadása…")
                val received = receive(s, input, password(key, "to-guest"))
                val result = try { repository.importSync(received) } finally { received.delete() }
                output.write(mac(key, "committed")); output.flush()
                update(s, SyncUiState(success = true, message = "Kész: ${result.members} tag, ${result.records} ügy/program. ${result.conflicts} ütközés vár döntésre. A saját megjelenítési és értesítési beállításaid megmaradtak."))
            } finally { key.fill(0) }
        } finally { pairing.secret.fill(0) }
    }
    private fun temp(extension: String) = File.createTempFile("local-sync-", extension, cache)
    private suspend fun send(s: Session, output: DataOutputStream, password: CharArray) {
        val plain = temp(".zip"); val encrypted = temp(".enc")
        try {
            repository.exportSync(plain)
            plain.inputStream().buffered().use { source -> encrypted.outputStream().buffered().use { BackupCrypto.encrypt(source, it, password) } }
            plain.delete()
            require(encrypted.length() <= MAX_WIRE)
            output.writeLong(encrypted.length())
            encrypted.inputStream().buffered().use { transfer(s, it, output, encrypted.length(), "Küldés") }; output.flush()
        } finally { plain.delete(); encrypted.delete(); password.fill('\u0000') }
    }
    private fun receive(s: Session, input: DataInputStream, password: CharArray): File {
        val encrypted = temp(".enc"); val plain = temp(".zip")
        try {
            val length = input.readLong(); require(length in 56..MAX_WIRE) { "Túl nagy vagy hibás adatcsomag." }
            encrypted.outputStream().buffered().use { transfer(s, input, it, length, "Fogadás") }
            encrypted.inputStream().buffered().use { source -> plain.outputStream().buffered().use { BackupCrypto.decrypt(source, it, password) } }
            return plain
        } catch(e: Exception) { plain.delete(); throw e }
        finally { encrypted.delete(); password.fill('\u0000') }
    }
    private fun transfer(s: Session, input: InputStream, output: OutputStream, size: Long, label: String) {
        var remaining = size; var last = -1L; val buffer = ByteArray(65536)
        while(remaining > 0) {
            if(current !== s) throw InterruptedIOException("A kapcsolat leállítva.")
            val n = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt()); if(n < 0) throw EOFException("Megszakadt az átvitel.")
            output.write(buffer, 0, n); remaining -= n
            val megabytes = (size - remaining) / (1024 * 1024)
            if(megabytes != last) { last = megabytes; progress(s, "$label: $megabytes / ${maxOf(1, (size + 1048575) / 1048576)} MB") }
        }
    }
    companion object {
        private const val MAX_WIRE = BackupCrypto.MAX_BYTES + 1024 * 1024
        private fun random() = ByteArray(32).also(SecureRandom()::nextBytes)
        internal fun mac(key: ByteArray, label: String, vararg parts: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256")); update(label.toByteArray(Charsets.US_ASCII)); update(0.toByte()); parts.forEach(::update); doFinal()
        }
        private fun verify(input: DataInputStream, expected: ByteArray) {
            val actual = ByteArray(32).also(input::readFully)
            if(!MessageDigest.isEqual(expected, actual)) throw SecurityException("Hibás hitelesítés.")
        }
        private fun password(key: ByteArray, direction: String) = mac(key, direction).joinToString("") { "%02x".format(it) }.toCharArray()
        private fun code(key: ByteArray) = "%06d".format((ByteBuffer.wrap(mac(key, "display")).int.toLong() and 0xffffffffL) % 1000000)
        fun addresses(): List<String> = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback && !it.name.startsWith("tun") && !it.name.startsWith("rmnet") && !it.name.startsWith("ppp") }
            .flatMap { it.inetAddresses.toList() }.filter { it is Inet4Address && (it.isSiteLocalAddress || it.isLinkLocalAddress) }
            .mapNotNull { it.hostAddress }.distinct().sorted()
    }
}
