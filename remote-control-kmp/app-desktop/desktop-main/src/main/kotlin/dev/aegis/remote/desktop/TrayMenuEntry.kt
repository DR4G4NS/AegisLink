package dev.aegis.remote.desktop

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Entries rendered by the custom tray menu. Heights are fixed so the popup window can be
 * sized before its content is composed.
 */
internal sealed interface TrayMenuEntry {
    val height: Dp

    data class Header(
        val title: String,
        val subtitle: String,
        val ready: Boolean,
    ) : TrayMenuEntry {
        override val height: Dp = 66.dp
    }

    data object Divider : TrayMenuEntry {
        override val height: Dp = 13.dp
    }

    sealed interface Control : TrayMenuEntry {
        val label: String
        override val height: Dp get() = 38.dp
    }

    data class Toggle(
        override val label: String,
        val checked: Boolean,
        val onToggle: (Boolean) -> Unit,
    ) : Control

    data class Action(
        override val label: String,
        val onClick: () -> Unit,
        val destructive: Boolean = false,
        val trailing: String? = null,
    ) : Control
}
