package org.gzook.ohanyan.data.model

import kotlinx.serialization.Serializable

/**
 * A student's portal account, under the name the portal gives. The portal credentials are kept so the app can
 * sign in again on its own when the stored token expires.
 */
@Serializable
data class Child(
    val id: String,
    val fullName: String,
    val userName: String,
    val password: String,
    val token: String? = null,
)
