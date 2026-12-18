package org.gzook.child

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/** Checks the app's messages against contract/api.json. */
class ContractTest {
    private val contract = json.parseToJsonElement(File(System.getProperty("gzook.contract")!!).readText()).jsonObject

    private fun JsonObject.child(name: String) = getValue(name).jsonObject
    private fun example(method: String, part: String): JsonElement =
        contract.child("methods").child(method).child("example").getValue(part)

    /** Reading an example and writing it again must lose nothing. */
    private inline fun <reified T> check(example: JsonElement) {
        assertEquals(example, json.parseToJsonElement(json.encodeToString(json.decodeFromString<T>(example.toString()))))
    }

    @Test
    fun `every message matches its example`() {
        check<JoinParams>(example("enrollment.use", "params"))
        check<Joined>(example("enrollment.use", "result"))
        check<ChallengeParams>(example("auth.challenge", "params"))
        check<Challenge>(example("auth.challenge", "result"))
        check<LoginParams>(example("auth.login", "params"))
        check<Session>(example("auth.login", "result"))
        check<RulesParams>(example("rules.get", "params"))
        check<Rules>(example("rules.get", "result"))
        check<StatusParams>(example("report.status", "params"))
        check<AppsParams>(example("report.apps", "params"))
        check<AppListParams>(example("app.list", "params"))
        check<AppList>(example("app.list", "result"))
        check<ListenSignalParams>(example("listen.signal", "params"))
        check<ListenParams>(example("listen.check", "params"))
        check<ListenStopParams>(example("listen.stop", "params"))
        check<AskParams>(example("request.create", "params"))
        check<Ask>(example("request.create", "result"))
        check<AskIdParams>(example("request.cancel", "params"))
        check<AskList>(example("request.list", "result"))
        check<TaskListParams>(example("task.list", "params"))
        check<TaskList>(example("task.list", "result"))
        check<TaskDoneParams>(example("task.done", "params"))
        check<ListenRequested>(contract.child("events").child("listen.requested").getValue("example"))
        check<ListenSignal>(contract.child("events").child("listen.signal").getValue("example"))
        check<ListenEnded>(contract.child("events").child("listen.ended").getValue("example"))
    }

    @Test
    fun `the family is read without the parts a child doesn't get`() {
        val family = json.decodeFromString<Family>(example("family.get", "result").toString())
        assertTrue(family.members.isNotEmpty() && family.devices.isNotEmpty())
    }

    @Test
    fun `errors and events are read with fields the app doesn't know`() {
        assertEquals("version_conflict", json.decodeFromString<ErrorBody>(contract.getValue("error_example").toString()).error.code)
        val event = contract.child("events").child("rules.changed").getValue("example")
        assertEquals("rules.changed", json.decodeFromString<Event>(event.toString()).event)
    }

    @Test
    fun `the login text and signature match the contract`() {
        val example = contract.child("login_example").mapValues { it.value.jsonPrimitive.content }
        val text = loginText(example.getValue("server_url"), example.getValue("device_id"), example.getValue("challenge"))
        assertEquals(example["signed_text"], text)

        val raw = Base64.getDecoder().decode(example["signature"])
        val der = der(raw)
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(example["public_key"])))
        assertTrue(Signature.getInstance("SHA256withECDSA").run { initVerify(key); update(text.toByteArray()); verify(der) })
        assertArrayEquals(raw, rawSignature(der))
    }

    @Test
    fun `short numbers in a signature are padded`() {
        val raw = ByteArray(64).also { it[31] = 5; it[40] = -1 }
        assertArrayEquals(raw, rawSignature(der(raw)))
    }

    private fun der(raw: ByteArray): ByteArray {
        val numbers = listOf(raw.copyOfRange(0, 32), raw.copyOfRange(32, 64)).map { BigInteger(1, it).toByteArray() }
        val body = numbers.fold(byteArrayOf()) { all, n -> all + byteArrayOf(2, n.size.toByte()) + n }
        return byteArrayOf(0x30, body.size.toByte()) + body
    }

    @Test
    fun `setup codes`() {
        assertEquals(SetupCode("https://gzook.am", "q1-w_2"), SetupCode.parse("https://gzook.am/#/join/q1-w_2"))
        assertEquals(SetupCode("http://10.0.2.2:8080", "t"), SetupCode.parse("http://10.0.2.2:8080/#/join/t"))
        assertNull(SetupCode.parse("https://gzook.am/#/join/"))
        assertNull(SetupCode.parse("gzook.am/#/join/t"))
    }

    @Test
    fun `a candidate looks like the browser's`() {
        val browser = """{"candidate":{"candidate":"candidate:1 1 udp 1 10.0.0.2 5000 typ host","sdpMid":"0","sdpMLineIndex":0,"usernameFragment":"ab"}}"""
        val data = json.decodeFromString<SignalData>(browser)
        assertEquals(json.parseToJsonElement(browser), json.parseToJsonElement(json.encodeToString(data)))
        assertEquals("""{"description":{"type":"offer","sdp":"v=0"}}""", json.encodeToString(SignalData(description = SignalData.Description("offer", "v=0"))))
    }

    @Test
    fun `scanned codes`() {
        val link = "https://gzook.am/#/join/q1-w_2"
        assertEquals(link, SetupCode.fromScan(" $link\n"))
        val setup = """{"android.app.extra.PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME":"org.gzook.child/org.gzook.child.AdminReceiver",""" +
            """"android.app.extra.PROVISIONING_ADMIN_EXTRAS_BUNDLE":{"join":"$link"}}"""
        assertEquals(link, SetupCode.fromScan(setup))
        assertNull(SetupCode.fromScan("""{"android.app.extra.PROVISIONING_ADMIN_EXTRAS_BUNDLE":{"join":"nope"}}"""))
        assertNull(SetupCode.fromScan("WIFI:S:home;;"))
    }
}
