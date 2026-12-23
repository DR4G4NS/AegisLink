package dev.aegis.remote.desktop

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import java.awt.GraphicsEnvironment
import java.awt.Image
import java.awt.MouseInfo
import java.awt.Point
import java.awt.Rectangle
import java.awt.SystemTray
import java.awt.Toolkit
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.awt.image.BufferedImage
import javax.swing.SwingUtilities
import kotlin.math.roundToInt

internal const val TRAY_MENU_WIDTH_DP = 304
private const val TRAY_MENU_VERTICAL_PADDING_DP = 8

internal fun trayMenuHeightDp(entries: List<TrayMenuEntry>): Int = entries.sumOf { it.height.value.toInt() } + TRAY_MENU_VERTICAL_PADDING_DP * 2

/**
 * Registers an AWT tray icon with Onyx-styled behaviour: left click opens the app, right click
 * opens a Compose popup menu. Returns whether the icon could actually be added so callers can
 * fall back to "closing the window exits" when no tray host is available (common on Wayland).
 */
@Composable
internal fun rememberAegisTrayIcon(
    icon: BufferedImage,
    tooltip: String,
    onPrimaryClick: () -> Unit,
    onOpenMenu: (Point) -> Unit,
): Boolean {
    val primaryClick by rememberUpdatedState(onPrimaryClick)
    val openMenu by rememberUpdatedState(onOpenMenu)
    val trayIcon =
        remember(icon) {
            runCatching { TrayIcon(scaleTrayImage(icon), tooltip).apply { isImageAutoSize = true } }.getOrNull()
        } ?: return false
    var available by remember(trayIcon) { mutableStateOf(false) }
    SideEffect { if (trayIcon.toolTip != tooltip) trayIcon.toolTip = tooltip }

    DisposableEffect(trayIcon) {
        val listener =
            object : MouseAdapter() {
                override fun mouseReleased(e: MouseEvent) {
                    if (SwingUtilities.isRightMouseButton(e) || e.isPopupTrigger) {
                        openMenu(currentPointerLocation(e))
                    }
                }

                override fun mouseClicked(e: MouseEvent) {
                    if (SwingUtilities.isLeftMouseButton(e) && !e.isPopupTrigger) primaryClick()
                }
            }
        trayIcon.addMouseListener(listener)
        val tray = runCatching { SystemTray.getSystemTray() }.getOrNull()
        available = tray != null && runCatching { tray.add(trayIcon) }.isSuccess
        onDispose {
            trayIcon.removeMouseListener(listener)
            if (available) runCatching { tray?.remove(trayIcon) }
        }
    }
    return available
}

private fun currentPointerLocation(event: MouseEvent): Point = runCatching { MouseInfo.getPointerInfo()?.location }.getOrNull() ?: Point(event.x, event.y)

private fun scaleTrayImage(source: BufferedImage): Image {
    val target = runCatching { SystemTray.getSystemTray().trayIconSize }.getOrNull() ?: return source
    if (target.width <= 0 || target.height <= 0) return source
    return source.getScaledInstance(target.width, target.height, Image.SCALE_SMOOTH)
}

/**
 * Places a [TRAY_MENU_WIDTH_DP] x [heightDp] popup next to [anchor], flipping it so it stays inside
 * the usable area of the monitor that contains the pointer (above a bottom taskbar, below a top bar).
 */
internal fun trayMenuPosition(
    anchor: Point,
    widthDp: Int,
    heightDp: Int,
    screen: Rectangle,
): Point {
    val x = if (anchor.x + widthDp > screen.x + screen.width) anchor.x - widthDp else anchor.x
    val y = if (anchor.y + heightDp > screen.y + screen.height) anchor.y - heightDp else anchor.y
    return Point(
        x.coerceIn(screen.x, maxOf(screen.x, screen.x + screen.width - widthDp)),
        y.coerceIn(screen.y, maxOf(screen.y, screen.y + screen.height - heightDp)),
    )
}

internal fun trayMenuBounds(
    anchor: Point,
    contentHeightDp: Int,
    zoomPercent: Int,
    screen: Rectangle,
): Rectangle {
    val scale = clampZoomPercent(zoomPercent) / 100f
    val width = (TRAY_MENU_WIDTH_DP * scale).roundToInt().coerceAtMost(screen.width)
    val height = (contentHeightDp * scale).roundToInt().coerceAtMost(screen.height)
    val position = trayMenuPosition(anchor, width, height, screen)
    return Rectangle(position.x, position.y, width, height)
}

private fun usableScreenBounds(anchor: Point): Rectangle {
    val environment = GraphicsEnvironment.getLocalGraphicsEnvironment()
    val device =
        environment.screenDevices.firstOrNull { it.defaultConfiguration.bounds.contains(anchor) }
            ?: environment.defaultScreenDevice
    val configuration = device.defaultConfiguration
    val bounds = Rectangle(configuration.bounds)
    val insets = runCatching { Toolkit.getDefaultToolkit().getScreenInsets(configuration) }.getOrNull()
    val hasInsets = insets != null && (insets.left or insets.top or insets.right or insets.bottom) != 0
    if (hasInsets) {
        bounds.x += insets.left
        bounds.y += insets.top
        bounds.width -= insets.left + insets.right
        bounds.height -= insets.top + insets.bottom
    } else if (device == environment.defaultScreenDevice) {
        // Some toolkits (Windows with per-monitor DPI, several Wayland setups) report zero insets;
        // the maximum window bounds still exclude the taskbar/panel on the primary screen.
        runCatching { environment.maximumWindowBounds }.getOrNull()?.let { return Rectangle(it) }
    }
    return bounds
}

@Composable
internal fun TrayMenuWindow(
    anchor: Point,
    entries: List<TrayMenuEntry>,
    zoomPercent: Int,
    onDismiss: () -> Unit,
) {
    val height = trayMenuHeightDp(entries)
    val bounds =
        remember(anchor, height, zoomPercent) {
            trayMenuBounds(anchor, height, zoomPercent, usableScreenBounds(anchor))
        }
    val position = WindowPosition.Absolute(bounds.x.dp, bounds.y.dp)
    val size = DpSize(bounds.width.dp, bounds.height.dp)
    val windowState = rememberWindowState(position = position, size = size)
    LaunchedEffect(bounds) {
        windowState.size = size
        windowState.position = position
    }

    Window(
        onCloseRequest = onDismiss,
        state = windowState,
        title = "Aegis",
        undecorated = true,
        transparent = true,
        resizable = false,
        alwaysOnTop = true,
        onPreviewKeyEvent = { event ->
            if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                onDismiss()
                true
            } else {
                false
            }
        },
    ) {
        val dismiss by rememberUpdatedState(onDismiss)
        LaunchedEffect(Unit) {
            window.toFront()
            window.requestFocus()
        }
        DisposableEffect(window) {
            val listener =
                object : WindowAdapter() {
                    override fun windowLostFocus(e: WindowEvent) = dismiss()
                }
            window.addWindowFocusListener(listener)
            onDispose { window.removeWindowFocusListener(listener) }
        }

        CompositionLocalProvider(
            LocalDensity provides DesktopZoomPreferences.effectiveDensity(LocalDensity.current, zoomPercent),
        ) {
            OnyxTheme { TrayMenuSurface(entries, onDismiss) }
        }
    }
}

@Composable
private fun TrayMenuSurface(
    entries: List<TrayMenuEntry>,
    onDismiss: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val scroll = rememberScrollState()
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.moveFocus(FocusDirection.Next) }
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .clip(shape)
                .background(Onyx.ContainerLow)
                .border(1.dp, Onyx.OutlineVariant, shape)
                .padding(vertical = TRAY_MENU_VERTICAL_PADDING_DP.dp)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionDown -> focus.moveFocus(FocusDirection.Next)
                        Key.DirectionUp -> focus.moveFocus(FocusDirection.Previous)
                        else -> false
                    }
                },
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll)) {
            entries.forEach { entry ->
                when (entry) {
                    is TrayMenuEntry.Header -> {
                        TrayHeader(entry)
                    }

                    is TrayMenuEntry.Control -> {
                        key(entry.label) { TrayControlRow(entry, onDismiss) }
                    }

                    TrayMenuEntry.Divider -> {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(entry.height)
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                                .background(Onyx.OutlineVariant.copy(alpha = 0.65f)),
                        )
                    }
                }
            }
        }
        VerticalScrollbar(
            adapter = rememberScrollbarAdapter(scroll),
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 2.dp),
            style = LocalScrollbarStyle.current.copy(thickness = 5.dp, unhoverColor = Onyx.OutlineVariant, hoverColor = Onyx.Muted),
        )
    }
}

@Composable
private fun TrayHeader(entry: TrayMenuEntry.Header) {
    val status = if (entry.ready) Onyx.Primary else Onyx.Warning
    Row(
        modifier = Modifier.fillMaxWidth().height(entry.height).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AegisMark(active = entry.ready)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(entry.title, color = Onyx.OnSurface, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(Modifier.size(7.dp).background(status, CircleShape))
                Text(entry.subtitle, color = status, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun TrayControlRow(
    entry: TrayMenuEntry.Control,
    onDismiss: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val destructive = entry is TrayMenuEntry.Action && entry.destructive
    val highlight = if (destructive) Onyx.ErrorContainer.copy(alpha = 0.55f) else Onyx.ContainerHigh
    val background by animateColorAsState(if (hovered || focused) highlight else Color.Transparent, tween(120))
    val shape = RoundedCornerShape(10.dp)
    val control =
        when (entry) {
            is TrayMenuEntry.Action -> {
                Modifier.clickable(interaction, LocalIndication.current, role = Role.Button) {
                    entry.onClick()
                    onDismiss()
                }
            }

            is TrayMenuEntry.Toggle -> {
                Modifier.toggleable(entry.checked, interaction, LocalIndication.current, role = Role.Switch, onValueChange = entry.onToggle)
            }
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(entry.height)
                .padding(horizontal = 8.dp)
                .clip(shape)
                .background(background)
                .border(1.dp, if (focused) Onyx.Primary else Color.Transparent, shape)
                .pointerHoverIcon(PointerIcon.Hand)
                .then(control)
                .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            entry.label,
            color = if (destructive) Onyx.Error else Onyx.OnSurface,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        when (entry) {
            is TrayMenuEntry.Action -> {
                entry.trailing?.let {
                    Text(
                        it,
                        color = Onyx.Primary,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.background(Onyx.PrimaryContainer.copy(alpha = 0.3f), CircleShape).padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            is TrayMenuEntry.Toggle -> {
                MiniSwitch(entry.checked)
            }
        }
    }
}

@Composable
private fun MiniSwitch(checked: Boolean) {
    val track by animateColorAsState(if (checked) Onyx.PrimaryContainer else Onyx.ContainerHigh, tween(160))
    val knob by animateColorAsState(if (checked) Onyx.Primary else Onyx.Muted, tween(160))
    val offset by animateDpAsState(if (checked) 14.dp else 2.dp, tween(160))
    Box(
        Modifier
            .width(30.dp)
            .height(18.dp)
            .background(track, CircleShape)
            .border(1.dp, Onyx.OutlineVariant.copy(alpha = 0.6f), CircleShape),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .offset(x = offset)
                .size(14.dp)
                .background(knob, CircleShape),
        )
    }
}
