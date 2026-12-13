package org.gzook.ohanyan.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Serializable
data class LoginRequest(
    @SerialName("user_name") val userName: String,
    val password: String,
)

private val TokenKeys = listOf("token", "access_token", "accessToken", "plainTextToken")
private val TokenContainers = listOf("data", "authorisation", "authorization", "user")

/**
 * Finds the bearer token in the body of POST /api/{lang}/login.
 *
 * Only the 401/422 bodies have been observed, so this accepts the token under
 * the usual Sanctum/JWT field names, either at the top level or one level down
 * inside a `data`/`authorisation` wrapper.
 */
fun JsonObject.findToken(): String? {
    TokenKeys.forEach { key ->
        val value = this[key] as? JsonPrimitive
        if (value != null && value.isString && value.content.isNotBlank()) return value.content
    }
    TokenContainers.forEach { key ->
        (this[key] as? JsonObject)?.findToken()?.let { return it }
    }
    return null
}
