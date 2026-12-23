package dev.aegis.remote.android.routing

/** Parse four decimal octets locally, without DNS or abbreviated and octal forms. */
internal fun String.ipv4BytesOrNull(): ByteArray? {
    val octets = split('.')
    if (octets.size != 4) return null
    return ByteArray(4) { index ->
        val octet = octets[index]
        val value = octet.toIntOrNull() ?: return null
        if (value !in 0..255 || value.toString() != octet) return null
        value.toByte()
    }
}
