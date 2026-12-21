package pt.jq.meu308.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tramas reais capturadas do 308 (rádio SMEG) em 2026-12-21. */
class AltranProtocolTest {
    private val vin = "VF3LCBHZHFS158959"
    private val key = Altran.messageKey(vin)

    private val authReq = "534100309f781a6c0ba5bce49b247a44a11de36820627eb84a087cdf438b710d155ea6f61a58212110cd7a4e176cab23f3994c1473"
    private val authResp = "5341004038b597b774d442af72cc0f7b733f8df744818495e8dc02ec0af5b46c074c8918e96288497e6afd30b6094a027288cf1f134382749d23917c0da37a7d477e57c651"
    private val activation = "53410010f6661a01182b2bc6972605afd18e5a6720"
    private val activationAck = "534100102695ba119f5c70ce3bf508f4e04ad72749"

    @Test fun decryptAuthRequest() {
        val m = AltranMessage.decrypt(authReq.hexToBytes(), key)
        assertEquals(MsgType.AUTH_REQUEST, m.type)
        assertEquals(256, m.version)
        val r = AuthRequest.parse(m.payload)
        assertEquals("SMEG", r.headUnit)
        assertTrue(r.activated)
        assertFalse(r.pendingTrips)
        assertTrue(r.recordingPosition)
    }

    @Test fun buildsSameAuthResponseAsOfficialApp() {
        val req = AltranMessage.decrypt(authReq.hexToBytes(), key)
        val ours = AltranMessage.authResponse(req, vin).encrypt(key)
        assertArrayEquals(authResp.hexToBytes(), ours)
    }

    @Test fun activationRoundTrip() {
        val m = AltranMessage.decrypt(activation.hexToBytes(), key)
        assertEquals(MsgType.ACTIVATION, m.type)
        // a app oficial pediu: ativar + apagar viagens + gravar posição
        assertArrayEquals(byteArrayOf(0, 7), m.payload)
        assertArrayEquals(activation.hexToBytes(), AltranMessage.activation(256, true, true, true).encrypt(key))
    }

    @Test fun activationAck() {
        val m = AltranMessage.decrypt(activationAck.hexToBytes(), key)
        assertEquals(MsgType.ACTIVATION_ACK, m.type)
        assertEquals(ActivationAck(true, 0), ActivationAck.parse(m.payload))
    }

    @Test fun assemblerSplitsAndJoins() {
        val all = (authReq + activationAck).hexToBytes()
        val a = FrameAssembler()
        val first = a.feed(all.copyOfRange(0, 20))
        assertTrue(first.isEmpty())
        val rest = a.feed(all.copyOfRange(20, all.size))
        assertEquals(2, rest.size)
        assertArrayEquals(authReq.hexToBytes(), rest[0])
    }

    @Test fun tripParse() {
        val p = ByteArray(115)
        java.nio.ByteBuffer.wrap(p).apply {
            putInt(0, 42); putLong(4, 1_700_000_000L); putInt(12, 1_234_567)
            putInt(17, 3_872_000); putInt(21, -913_000)
            putLong(27, 1_700_001_800L); putInt(35, 1_234_817)
            putInt(40, -1); putInt(44, -1); putInt(50, -1); putInt(54, -1)
            putShort(109, 0); putShort(111, 0)
        }
        p[69] = 55
        val t = Trip.parse(p)
        assertEquals(42, t.number)
        assertEquals(25.0, t.distanceKm, 0.01)
        assertEquals(1800L, t.durationSec)
        assertEquals(38.72, t.startLat!!, 1e-6)
        assertEquals(null, t.endLat)
        assertEquals(55, t.fuelLevel)
    }
}
