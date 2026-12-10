package org.gzook.child

/** The link in a setup QR code: `<server URL>/#/join/<token>`. */
data class SetupCode(val server: String, val token: String) {
    companion object {
        private val pattern = Regex("""(https?://[^/#?\s]+)/#/join/([A-Za-z0-9_-]+)""")

        fun parse(link: String): SetupCode? =
            pattern.matchEntire(link.trim())?.destructured?.let { (server, token) -> SetupCode(server, token) }
    }
}
