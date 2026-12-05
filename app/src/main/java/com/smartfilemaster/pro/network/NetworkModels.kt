package com.smartfilemaster.pro.network

import java.util.UUID

enum class NetworkProtocol(val defaultPort: Int) {
    SMB(445),
    FTP(21),
    FTPS(21),
}

/** A saved network location. [password] is held in memory only; it is stored encrypted at rest. */
data class NetworkConnection(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val protocol: NetworkProtocol,
    val host: String,
    val port: Int = protocol.defaultPort,
    val share: String = "",
    val username: String = "",
    val password: String = "",
    val anonymous: Boolean = false,
) {
    val displayName: String get() = name.ifBlank { host }
    val summary: String
        get() = buildString {
            append(protocol.name.lowercase()).append("://")
            if (!anonymous && username.isNotBlank()) append(username).append('@')
            append(host)
            if (port != protocol.defaultPort) append(':').append(port)
            if (protocol == NetworkProtocol.SMB && share.isNotBlank()) append('/').append(share)
        }
}

data class RemoteEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val modified: Long,
)

/** Remote paths are always '/'-separated and absolute within the connection ("/" = root). */
object RemotePaths {
    fun normalize(path: String): String {
        val parts = path.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
        val stack = ArrayList<String>()
        for (p in parts) if (p == "..") { if (stack.isNotEmpty()) stack.removeAt(stack.size - 1) } else stack.add(p)
        return "/" + stack.joinToString("/")
    }

    fun child(parent: String, name: String): String = normalize(if (parent.endsWith("/")) parent + name else "$parent/$name")

    fun parent(path: String): String? {
        val n = normalize(path)
        if (n == "/") return null
        return normalize(n.substringBeforeLast('/', "/").ifEmpty { "/" })
    }

    fun name(path: String): String = normalize(path).substringAfterLast('/')

    /** Rejects names that would escape the current folder or are invalid on common servers. */
    fun isValidName(name: String): Boolean =
        name.isNotBlank() && name != "." && name != ".." && name.none { it == '/' || it == '\\' || it.code < 32 }
}
