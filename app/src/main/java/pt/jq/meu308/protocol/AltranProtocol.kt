package pt.jq.meu308.protocol

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Protocolo Bluetooth "Altran"/SmartApp usado pelos rádios PSA SMEG/NAC/RCC
 * para enviar viagens ao telemóvel. Ver PROTOCOLO.md.
 */
object Altran {
    val SERVICE_UUID: UUID = UUID.fromString("f7cc5d80-61eb-11e1-b86c-0800200c9a66")
    const val SERVICE_NAME = "SmartApp"

    const val ENCRYPTED_SOF = 0x5341 // "SA"
    const val CLEAR_SOF = 0x7361     // "sa"

    private val AUTHENTICATION_SECRET = byteArrayOf(
        101, -51, 86, 121, -5, 77, 126, -104, 109, -20, 65, 34, -39, -75, 88, 52
    )
    private val MESSAGE_SECRET = byteArrayOf(
        -107, -115, -64, 125, -38, 10, 118, 3, -84, -45, -82, -54, 40, 92, -112, 112
    )

    fun deriveKey(secret: ByteArray, vin: String): ByteArray {
        require(vin.length == 17) { "O VIN tem de ter 17 caracteres" }
        val rv = vin.reversed().toByteArray(Charsets.US_ASCII)
        return ByteArray(16) { i ->
            (secret[i].toInt() xor ((rv[(i + 1) % 8] % 10) + rv[i % 8])).toByte()
        }
    }

    fun authKey(vin: String) = deriveKey(AUTHENTICATION_SECRET, vin)
    fun messageKey(vin: String) = deriveKey(MESSAGE_SECRET, vin)

    fun aesEncrypt(data: ByteArray, key: ByteArray): ByteArray {
        val padded = data.copyOf(data.size + (16 - data.size % 16) % 16)
        val c = Cipher.getInstance("AES/ECB/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        return c.doFinal(padded)
    }

    fun aesDecrypt(data: ByteArray, key: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/ECB/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
        return c.doFinal(data)
    }

    fun checksum(bytes: ByteArray): Byte {
        val s = bytes.sumOf { it.toInt() and 0xff } % 256
        return (if (s != 0) 256 - s else 0).toByte()
    }

    fun sumIsZero(bytes: ByteArray, n: Int): Boolean =
        n <= bytes.size && bytes.take(n).sumOf { it.toInt() and 0xff } % 256 == 0
}

enum class MsgType { ERROR_RESPONSE, ACTIVATION, ACTIVATION_ACK, AUTH_REQUEST, AUTH_RESPONSE, TRIP, TRIP_ACK, UNKNOWN;
    companion object { fun of(v: Int): MsgType = entries.getOrNull(v) ?: UNKNOWN }
}

/** Mensagem em claro. */
data class AltranMessage(
    val version: Int,
    val type: MsgType,
    val sequence: Int,
    val payload: ByteArray,
) {
    fun toClearBytes(rawType: Int = type.ordinal): ByteArray {
        val o = ByteArrayOutputStream()
        o.writeU16(Altran.CLEAR_SOF)
        o.writeU16(payload.size)
        o.writeU16(version)
        o.writeU16(rawType)
        o.writeU16(sequence)
        o.write(payload)
        val b = o.toByteArray()
        return b + Altran.checksum(b)
    }

    /** Trama pronta a enviar ("SA" + len + AES + checksum). */
    fun encrypt(messageKey: ByteArray): ByteArray {
        val enc = Altran.aesEncrypt(toClearBytes(), messageKey)
        val o = ByteArrayOutputStream()
        o.writeU16(Altran.ENCRYPTED_SOF)
        o.writeU16(enc.size)
        o.write(enc)
        val b = o.toByteArray()
        return b + Altran.checksum(b)
    }

    override fun equals(other: Any?) = other is AltranMessage && version == other.version &&
        type == other.type && sequence == other.sequence && payload.contentEquals(other.payload)

    override fun hashCode() = payload.contentHashCode()

    companion object {
        /** Decifra uma trama completa. Lança IllegalArgumentException se inválida. */
        fun decrypt(frame: ByteArray, messageKey: ByteArray): AltranMessage {
            require(frame.size > 5) { "trama curta" }
            require(frame.u16(0) == Altran.ENCRYPTED_SOF) { "SOF cifrado inválido" }
            val n = frame.u16(2)
            require(Altran.sumIsZero(frame, n + 5)) { "checksum exterior inválido" }
            val clear = Altran.aesDecrypt(frame.copyOfRange(4, 4 + n), messageKey)
            require(clear.size > 11 && clear.u16(0) == Altran.CLEAR_SOF) { "SOF em claro inválido (VIN errado?)" }
            val len = clear.u16(2)
            require(Altran.sumIsZero(clear, len + 11)) { "checksum interior inválido" }
            return AltranMessage(
                version = clear.u16(4),
                type = MsgType.of(clear.u16(6)),
                sequence = clear.u16(8),
                payload = clear.copyOfRange(10, 10 + len),
            )
        }

        fun authResponse(req: AltranMessage, vin: String): AltranMessage {
            val challenge = req.payload.copyOfRange(0, 32)
            val signed = Altran.aesEncrypt(challenge, Altran.authKey(vin))
            return AltranMessage(req.version, MsgType.AUTH_RESPONSE, req.sequence,
                signed + vin.toByteArray(Charsets.US_ASCII))
        }

        fun activation(version: Int, activate: Boolean, recordPosition: Boolean, clearTrips: Boolean): AltranMessage {
            var flags = 0
            if (activate) flags = flags or 1
            if (clearTrips) flags = flags or 2
            if (recordPosition) flags = flags or 4
            return AltranMessage(version, MsgType.ACTIVATION, 1, byteArrayOf(0, flags.toByte()))
        }

        fun tripAck(trip: AltranMessage, code: Int = 0): AltranMessage =
            AltranMessage(trip.version, MsgType.TRIP_ACK, trip.sequence, byteArrayOf((code shr 8).toByte(), code.toByte()))
    }
}

data class AuthRequest(val headUnit: String, val activated: Boolean, val pendingTrips: Boolean, val recordingPosition: Boolean) {
    companion object {
        fun parse(p: ByteArray): AuthRequest {
            val hu = when (if (p.size >= 34) p.u16(32) else -1) {
                16 -> "SMEG"; 32 -> "NAC"; 48 -> "RCC"; 64 -> "AIO_NAC"; 80 -> "AIO_RCC"; else -> "?"
            }
            val f = if (p.size >= 36) p[35].toInt() else 0
            return AuthRequest(hu, f and 1 != 0, f and 2 != 0, f and 4 != 0)
        }
    }
}

data class ActivationAck(val activated: Boolean, val tripCount: Int) {
    companion object {
        fun parse(p: ByteArray) = ActivationAck(p.size >= 2 && p[1].toInt() and 1 == 1, if (p.size >= 4) p.u16(2) else 0)
    }
}

/** Viagem enviada pelo carro. Datas em segundos (epoch), km em décimas. */
data class Trip(
    val number: Int,
    val startDate: Long,
    val startKm: Double,
    val startLat: Double?, val startLon: Double?,
    val endDate: Long,
    val endKm: Double,
    val endLat: Double?, val endLon: Double?,
    val destLat: Double?, val destLon: Double?,
    val consumption: Long,
    val maintenanceKm: Long,
    val maintenanceDays: Int,
    val maintenancePassed: Boolean,
    val fuelLevel: Int,
    val fuelAutonomy: Int,
    val otherEnergyType: Int,
    val otherEnergyLevel: Int,
    val otherEnergyAutonomy: Int,
    val endAddress: String?,
    val destAddress: String?,
    val rawHex: String,
) {
    val distanceKm get() = endKm - startKm
    val durationSec get() = endDate - startDate

    companion object {
        private fun coord(v: Int): Double? = if (v == -1) null else v / 100000.0

        fun parse(p: ByteArray): Trip {
            val b = ByteBuffer.wrap(p)
            fun i(o: Int) = b.getInt(o)
            fun s(o: Int) = b.getShort(o).toInt()
            fun u8(o: Int) = p[o].toInt() and 0xff
            var off = 111
            val endLen = if (p.size >= off + 2) s(109).coerceAtLeast(0) else 0
            val endAddr = if (endLen > 0 && p.size >= off + endLen) String(p, off, endLen).trim() else null
            off += endLen
            val destLen = if (p.size >= off + 2) s(off).coerceAtLeast(0) else 0
            val destAddr = if (destLen > 0 && p.size >= off + 2 + destLen) String(p, off + 2, destLen).trim() else null
            return Trip(
                number = i(0),
                startDate = b.getLong(4),
                startKm = i(12) / 10.0,
                startLat = coord(i(17)), startLon = coord(i(21)),
                endDate = b.getLong(27),
                endKm = i(35) / 10.0,
                endLat = coord(i(40)), endLon = coord(i(44)),
                destLat = coord(i(50)), destLon = coord(i(54)),
                consumption = i(58).toLong() and 0xffffffffL,
                maintenanceKm = i(62).toLong(),
                maintenanceDays = s(66),
                maintenancePassed = u8(68) == 1,
                fuelLevel = p[69].toInt(),
                fuelAutonomy = s(70),
                otherEnergyType = u8(72),
                otherEnergyLevel = s(73),
                otherEnergyAutonomy = s(75),
                endAddress = endAddr?.ifBlank { null },
                destAddress = destAddr?.ifBlank { null },
                rawHex = p.toHex(),
            )
        }
    }
}

/** Junta bytes recebidos do socket e devolve tramas completas "SA…". */
class FrameAssembler {
    private val buf = ByteArrayOutputStream()

    fun feed(data: ByteArray, n: Int = data.size): List<ByteArray> {
        buf.write(data, 0, n)
        val out = mutableListOf<ByteArray>()
        var b = buf.toByteArray()
        while (true) {
            // procura início "SA"
            var start = -1
            for (k in 0 until b.size - 1) if (b[k] == 0x53.toByte() && b[k + 1] == 0x41.toByte()) { start = k; break }
            if (start < 0) { b = if (b.isNotEmpty() && b.last() == 0x53.toByte()) byteArrayOf(0x53) else ByteArray(0); break }
            if (start > 0) b = b.copyOfRange(start, b.size)
            if (b.size < 4) break
            val total = b.u16(2) + 5
            if (b.size < total) break
            out += b.copyOfRange(0, total)
            b = b.copyOfRange(total, b.size)
        }
        buf.reset(); buf.write(b)
        return out
    }
}

internal fun ByteArray.u16(o: Int) = ((this[o].toInt() and 0xff) shl 8) or (this[o + 1].toInt() and 0xff)
internal fun ByteArrayOutputStream.writeU16(v: Int) { write((v shr 8) and 0xff); write(v and 0xff) }
fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
fun String.hexToBytes() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
