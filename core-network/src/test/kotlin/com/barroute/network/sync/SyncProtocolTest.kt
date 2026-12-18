package com.barroute.network.sync

import com.barroute.engine.model.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

import com.barroute.network.sync.SyncCryptoEnvelope as C
import org.junit.Assert.*
import org.junit.Test

class SyncProtocolTest {
    @Test fun strictLocalOnly() {
        listOf("127.0.0.1","10.9.8.7","100.64.0.1","100.127.255.254","172.31.0.1","192.168.1.2","fc00::1","fe80::1","::1","::ffff:192.168.1.10","fe80::1%wlan0").forEach{assertTrue(it,C.privateIp(it))}
        listOf("8.8.8.8","169.254.1.1","172.32.0.1","100.128.0.1","host.local","1.2.3.4@127.0.0.1","2001:db8::1","999.1.1.1","::ffff:8.8.8.8").forEach{assertFalse(it,C.privateIp(it))}
    }
    @Test fun mutualPairAndAuthenticatedJson() {
        val a=C.ephemeral();val b=C.ephemeral();val salt=C.random(16)
        val key=C.agree(a,C.pub(b),salt,"000023")
        val remote=C.agree(b,C.pub(a),salt,"000023")
        assertArrayEquals(key,remote)
        val text="confirm:android:123"
        C.verify(key,text,C.proof(remote,text))
        val body=buildJsonObject{put("field","跨端数据")}
        val envelope=C.wrap(key,"aad",body)
        assertFalse(envelope.decodeToString().contains("跨端数据"))
        assertEquals(body,C.unwrap(remote,"aad",envelope))
        assertTrue(runCatching{C.unwrap(remote,"different",envelope)}.isFailure)
        val raw=C.cipher(key,"file",C.random(3000),true)
        raw[27]=(raw[27].toInt() xor 1).toByte()
        assertTrue(runCatching{C.cipher(remote,"file",raw,false)}.isFailure)
    }
    @Test fun deterministicMergeAndSparseRequest(){
        val a=Stamp("one",10,0,"a");val b=a.copy(hash="b")
        assertTrue(b.wins(a));assertTrue(a.copy(deletedAt=15).wins(b))
        val x=buildJsonObject{put("tables",elem(mapOf("characters" to listOf(a))))}
        val y=buildJsonObject{put("tables",elem(mapOf("characters" to listOf(a,b.copy(id="two")))))}
        val q=deltaRequest(x,y,true,false,false)
        assertEquals(listOf("two"),q.mapAt("entities").strings("characters"))
        assertFalse(q.bool("includeKeys"));assertFalse(q.bool("includePrefs"))
        // P1-4: enabling keys=true requests existing connection_profiles even when stamps match
        val sameProf = buildJsonObject { put("tables", elem(mapOf("connection_profiles" to listOf(a)))) }
        val qKeys = deltaRequest(sameProf, sameProf, prefs = true, keys = true, full = false)
        assertEquals(listOf("one"), qKeys.mapAt("entities").strings("connection_profiles"))
        // P0-1: executePublicRedirects blocks loopback / cleartext
        val reqLocal = okhttp3.Request.Builder().url("http://127.0.0.1:47292/sync/v1/hello").build()
        assertTrue(runCatching { com.barroute.network.security.PrivateNetworkSecurityInterceptor.executePublicRedirects(com.barroute.network.security.safeClient(), reqLocal) }.isFailure)
    }
    @Test fun rateLimitNonceReplayAndSkew() = runBlocking {
        val hostId = newId()
        val peerId = newId()
        val sharedKey = C.random(32)
        val storage = object : SyncStorage {
            override fun hello() = buildJsonObject { put("deviceId", hostId); put("deviceName", "Host"); put("httpPort", 47292); put("platform", "android") }
            override fun generating() = false
            override suspend fun paired(id: String) = PeerKey(Peer(peerId, "Peer", "windows", "127.0.0.1", 47292), sharedKey)
            override suspend fun add(peer: PeerKey) {}
            override suspend fun manifest(peer: Peer, since: Long) = JsonObject(emptyMap())
            override suspend fun packet(peer: Peer, req: JsonObject) = JsonObject(emptyMap())
            override suspend fun apply(peer: Peer, packet: JsonObject) = 0
            override suspend fun file(peer: Peer, rel: String) = byteArrayOf()
            override suspend fun write(peer: Peer, rel: String, data: ByteArray) {}
            override val changes = emptyFlow<JsonObject>()
            override suspend fun synced(peer: Peer, ts: Long) {}
        }
        val gate = Handshake(storage)
        gate.issue()
        val k = C.ephemeral()
        // Reject invalid UUID without consuming rate-limit budget
        assertTrue(runCatching { gate.init("192.168.1.9", buildJsonObject { put("deviceId", "bad-uuid"); put("clientPubKeyB64", C.pub(k)) }) }.isFailure)
        val client = buildJsonObject { put("deviceId", peerId); put("httpPort", 47292); put("clientPubKeyB64", C.pub(k)) }
        repeat(5) { gate.init("192.168.1.9", client) }
        // 6th attempt in 60s must fail
        assertTrue(runCatching { gate.init("192.168.1.9", client) }.isFailure)

        // Auth nonce replay & timestamp skew
        val ts = now()
        val nonce = C.hex(C.random(16))
        val sig = C.proof(sharedKey, C.signature("GET", "/sync/v1/manifest", ts, nonce, byteArrayOf()))
        val headers = mapOf("X-BarRoute-Device" to peerId, "X-BarRoute-Timestamp" to ts.toString(), "X-BarRoute-Nonce" to nonce, "X-BarRoute-Sig" to sig)
        gate.auth("GET", "/sync/v1/manifest", byteArrayOf()) { headers[it].orEmpty() }
        // Replay must fail
        assertTrue(runCatching { gate.auth("GET", "/sync/v1/manifest", byteArrayOf()) { headers[it].orEmpty() } }.isFailure)
        // Skew > 120s must fail
        val oldTs = ts - 180000
        val nonce2 = C.hex(C.random(16))
        val sig2 = C.proof(sharedKey, C.signature("GET", "/sync/v1/manifest", oldTs, nonce2, byteArrayOf()))
        val oldHeaders = mapOf("X-BarRoute-Device" to peerId, "X-BarRoute-Timestamp" to oldTs.toString(), "X-BarRoute-Nonce" to nonce2, "X-BarRoute-Sig" to sig2)
        assertTrue(runCatching { gate.auth("GET", "/sync/v1/manifest", byteArrayOf()) { oldHeaders[it].orEmpty() } }.isFailure)
    }
}
