package dev.aegis.remote.relayclient

import io.ktor.http.Url

/** Allow unencrypted HTTP only on the local development listener. */
fun isAllowedRelayUrl(raw: String): Boolean {
    if (raw.any { it.isWhitespace() || it in "\\@?#" }) return false
    if (!raw.startsWith("https://") && !raw.startsWith("http://")) return false
    val authority = raw.substringAfter("://").substringBefore('/')
    if (!validAuthority(authority)) return false
    val url = runCatching { Url(raw) }.getOrNull() ?: return false
    if (url.host.isBlank() || url.port !in 1..65535) return false
    return raw.startsWith("https://") || url.host.lowercase() in setOf("localhost", "127.0.0.1", "[::1]", "::1")
}

private fun validAuthority(authority: String): Boolean {
    if (authority.isEmpty() || '%' in authority) return false
    val address = if (authority.startsWith('[')) authority.substringAfter(']', "invalid:") else authority
    if (':' !in address) return true
    val port = address.substringAfter(':')
    return port.length in 1..5 && port.all { it in '0'..'9' } && port.toInt() in 1..65535
}
