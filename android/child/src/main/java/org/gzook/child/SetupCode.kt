package org.gzook.child

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The link in a setup QR code: `<server URL>/#/join/<token>`. */
data class SetupCode(val server: String, val token: String) {
    companion object {
        private val pattern = Regex("""(https?://[^/#?\s]+)/#/join/([A-Za-z0-9_-]+)""")

        fun parse(link: String): SetupCode? =
            pattern.matchEntire(link.trim())?.destructured?.let { (server, token) -> SetupCode(server, token) }

        /**
         * The setup link in a scanned code: either the link itself, or Android's setup QR code from the
         * parent app, which carries it under `join` in its admin extras. Null for anything else.
         */
        fun fromScan(text: String): String? {
            val link = runCatching {
                json.parseToJsonElement(text).jsonObject[ADMIN_EXTRAS]?.jsonObject?.get("join")?.jsonPrimitive?.content
            }.getOrNull() ?: text.trim()
            return link.takeIf { parse(it) != null }
        }

        private const val ADMIN_EXTRAS = "android.app.extra.PROVISIONING_ADMIN_EXTRAS_BUNDLE"
    }
}
