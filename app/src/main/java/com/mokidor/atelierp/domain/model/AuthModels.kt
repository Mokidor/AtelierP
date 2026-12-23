package com.mokidor.atelierp.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class AuthType {
    NONE,
    BEARER,
    X_API_KEY,
    BASIC,
    CUSTOM_HEADER,
}

@Serializable
data class ServerSecret(
    val token: String = "",
    val username: String = "",
    val password: String = "",
    val headerName: String = "",
    val headerValue: String = "",
) {
    val isEmpty: Boolean
        get() = token.isBlank() &&
            username.isBlank() &&
            password.isBlank() &&
            headerName.isBlank() &&
            headerValue.isBlank()
}
