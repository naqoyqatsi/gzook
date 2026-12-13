package org.gzook.child

import org.junit.Assert.assertEquals
import org.junit.Test

class AskLogTest {
    private fun ask(id: String, status: AskStatus) = Ask(
        id = id, memberId = "m", deviceId = "d", kind = AskKind.TIME, minutes = 30, packageName = null, label = null,
        text = null, note = null, status = status, reply = null, appMode = null, until = null, answeredBy = null,
        answeredByName = null, createdAt = 1, expiresAt = 2, answeredAt = null,
    )

    @Test
    fun `answers and expiry of open requests are news`() {
        val old = listOf(ask("a", AskStatus.OPEN), ask("b", AskStatus.OPEN), ask("c", AskStatus.OPEN), ask("d", AskStatus.OPEN))
        val new = listOf(ask("a", AskStatus.APPROVED), ask("b", AskStatus.DECLINED), ask("c", AskStatus.EXPIRED), ask("d", AskStatus.OPEN))
        assertEquals(listOf("a", "b", "c"), AskLog.ended(old, new).map { it.id })
    }

    @Test
    fun `withdrawn, known and unknown requests are not`() {
        val old = listOf(ask("a", AskStatus.OPEN), ask("b", AskStatus.APPROVED))
        val new = listOf(ask("a", AskStatus.CANCELLED), ask("b", AskStatus.APPROVED), ask("c", AskStatus.DECLINED))
        assertEquals(emptyList<Ask>(), AskLog.ended(old, new))
    }
}
