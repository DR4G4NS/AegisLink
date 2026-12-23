package dev.aegis.remote.android.ui.remote

internal enum class RemoteActionNotice {
    Sent,
    StartSession,
    Permission,
    Blocked,
    Confirmation,
    Empty,
    Completed,
    Unavailable,
}

// The coordinator still supplies diagnostics, including session IDs. Only return known outcomes.
internal fun remoteActionNotice(message: String): RemoteActionNotice =
    when {
        "sync blocked:" in message -> RemoteActionNotice.Blocked
        "sync requires confirmation:" in message -> RemoteActionNotice.Confirmation
        "not permitted" in message || "does not permit" in message -> RemoteActionNotice.Permission
        "preview payload." in message || message.startsWith("Automatic clipboard sync is waiting") -> RemoteActionNotice.StartSession
        message.startsWith("Sent ") || message.startsWith("Automatically synced ") -> RemoteActionNotice.Sent
        message.startsWith("Enter text") || message == "Android clipboard has no readable text." -> RemoteActionNotice.Empty
        message.startsWith("Text copied to Android clipboard.") || message in clipboardSuccesses -> RemoteActionNotice.Completed
        else -> RemoteActionNotice.Unavailable
    }

private val clipboardSuccesses =
    setOf(
        "Loaded Android clipboard text.",
        "Automatic clipboard sync is already enabled.",
        "Automatic Android-to-PC clipboard sync enabled for safe text.",
        "Automatic clipboard sync disabled.",
    )
