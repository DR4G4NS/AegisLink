package dev.aegis.remote.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Divider
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlin.math.sqrt

@Composable
internal fun AndroidControlScreen(control: AndroidControl) {
    LaunchedEffect(control) { if (!control.hasEmbeddedScreens) control.refresh() }
    val sessions = control.active
    val hasScreens = sessions.any { it.canvas != null }
    var picking by remember(hasScreens) { mutableStateOf(false) }
    val fullscreen = control.fullscreen
    val pick = {
        picking = true
        control.refresh()
    }
    when {
        fullscreen != null -> {
            MirrorTile(fullscreen, control, fullscreen = true)
        }

        !hasScreens || picking -> {
            AndroidPicker(control, hasScreens) { picking = false }
        }

        sessions.size == 1 -> {
            MirrorTile(sessions.single(), control, add = pick)
        }

        else -> {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(t("section.android.label") + " · " + sessions.size, style = MaterialTheme.typography.h6, modifier = Modifier.weight(1f))
                    PillButton(t("android.add"), pick, ButtonVariant.Secondary)
                }
                MirrorGrid(sessions, control)
            }
        }
    }
}

@Composable
private fun AndroidPicker(
    control: AndroidControl,
    canReturn: Boolean,
    onReturn: () -> Unit,
) {
    val connected = control.devices
    val missing = control.active.map { it.device.copy(status = "offline") }.filter { active -> connected.none { it.serial == active.serial } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(t("section.android.title"), style = MaterialTheme.typography.h5, modifier = Modifier.weight(1f))
            if (canReturn) PillButton(t("android.grid"), onReturn, ButtonVariant.Secondary)
            if (control.busy) {
                CircularProgressIndicator(Modifier.padding(10.dp).size(20.dp), strokeWidth = 2.dp)
            } else {
                MirrorButton(MirrorIcon.Refresh, control::refresh)
            }
        }
        val error = control.error
        if (error != null || (connected.isEmpty() && !control.busy)) {
            Text(t(error ?: "android.empty"), color = if (error == null) Onyx.OnSurfaceVariant else Onyx.Warning)
        }
        (connected + missing).forEach { device ->
            val notice = device.notice(control.failed(device))
            Row(
                Modifier.fillMaxWidth().background(Onyx.Sidebar, RoundedCornerShape(16.dp)).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(Modifier.size(44.dp).background(Onyx.ContainerLow, CircleShape), contentAlignment = Alignment.Center) {
                    AndroidGlyph(device.ready)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(device.model ?: "Android", color = Onyx.OnSurface, fontWeight = FontWeight.SemiBold)
                    if (notice == null) {
                        Text(device.connectionLabel(), style = MaterialTheme.typography.body2, color = Onyx.Primary)
                    } else {
                        Text(t(notice), color = Onyx.Warning, style = MaterialTheme.typography.body2)
                    }
                }
                if (control.running(device)) {
                    PillButton(t("android.stop"), { control.stop(device) }, ButtonVariant.Secondary)
                } else if (device.ready) {
                    PillButton(t("android.start"), {
                        onReturn()
                        control.start(device)
                    }, ButtonVariant.Primary, enabled = !control.busy)
                }
            }
        }
        if (error == null) {
            Text(t("android.connect"), color = Onyx.OnSurfaceVariant, style = MaterialTheme.typography.body2)
        }
        Text("scrcpy $SCRCPY_VERSION · " + t("android.privacy"), color = Onyx.Muted, style = MaterialTheme.typography.caption)
    }
}

private fun AdbDevice.connectionLabel(): String {
    val type =
        when {
            serial.startsWith("emulator-") -> "ADB"
            ':' in serial || "._adb-tls-connect." in serial -> "Wi-Fi"
            else -> "USB"
        }
    val identifier = if (':' in serial) serial else serial.takeLast(6)
    return "$type · $identifier"
}

private fun AdbDevice.notice(failed: Boolean): String? =
    when {
        status == "unauthorized" -> "android.authorize"
        !ready -> "android.offline"
        failed -> "android.start_error"
        else -> null
    }

internal fun mirrorColumns(
    count: Int,
    width: Float,
    height: Float,
): Int {
    val optimal = sqrt(count * width * 1.8f / height.coerceAtLeast(1f)).roundToInt()
    val columns = optimal.coerceIn(1, minOf(count, (width / 190).toInt()).coerceAtLeast(1))
    val rows = (count + columns - 1) / columns
    return (count + rows - 1) / rows.coerceAtLeast(1)
}

@Composable
private fun MirrorGrid(
    sessions: List<AndroidSession>,
    control: AndroidControl,
) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
        val columns = mirrorColumns(sessions.size, maxWidth.value, maxHeight.value)
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            sessions.chunked(columns).forEach { row ->
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { session ->
                        key(session.device.serial) {
                            Box(Modifier.weight(1f).border(1.dp, Onyx.OutlineVariant, RoundedCornerShape(12.dp)).padding(2.dp)) {
                                MirrorTile(session, control)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MirrorTile(
    session: AndroidSession,
    control: AndroidControl,
    fullscreen: Boolean = false,
    add: (() -> Unit)? = null,
) {
    val canvas = session.canvas ?: return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val narrow = maxWidth < 470.dp
        val compact = maxWidth < 600.dp
        Column(Modifier.fillMaxSize()) {
            if (!fullscreen) {
                MirrorHeader(session, control, narrow, compact, add)
                Divider(color = Onyx.ContainerHigh)
            }
            if (session.navigationFailed) {
                Text(t("android.input_error"), color = Onyx.Warning, style = MaterialTheme.typography.caption, modifier = Modifier.padding(6.dp))
            }
            Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (canvas.ready) {
                        SwingPanel(background = Onyx.Background, factory = canvas::createHost, modifier = Modifier.fillMaxSize())
                    } else {
                        Text(t("android.loading"), color = Onyx.Primary, style = MaterialTheme.typography.body2)
                    }
                }
                if (fullscreen) {
                    Column(Modifier.padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        MirrorButton(MirrorIcon.Restore, { control.showFullscreen(null) })
                        if (canvas.ready) NavigationKeys(session, control, vertical = true)
                    }
                }
            }
            if (narrow && !fullscreen && canvas.ready) {
                Box(Modifier.fillMaxWidth().padding(vertical = 5.dp), contentAlignment = Alignment.Center) {
                    NavigationKeys(session, control)
                }
            }
        }
    }
}

@Composable
private fun MirrorHeader(
    session: AndroidSession,
    control: AndroidControl,
    narrow: Boolean,
    compact: Boolean,
    add: (() -> Unit)?,
) {
    val ready = session.canvas?.ready == true
    Row(
        Modifier.fillMaxWidth().padding(horizontal = if (add == null) 6.dp else 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(if (ready) Onyx.Primary else Onyx.Warning, CircleShape))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(session.device.model ?: "Android", maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            Text(session.device.connectionLabel(), maxLines = 1, style = MaterialTheme.typography.caption, color = Onyx.Muted)
        }
        if (!narrow && ready) {
            NavigationKeys(session, control)
            Spacer(Modifier.width(16.dp))
        }
        if (add != null) {
            if (compact) {
                MirrorButton(MirrorIcon.Add, add)
            } else {
                PillButton(t("android.add"), add, ButtonVariant.Secondary)
            }
            Spacer(Modifier.width(6.dp))
        }
        MirrorButton(MirrorIcon.Expand, { control.showFullscreen(session) })
        MirrorButton(MirrorIcon.Close, { control.stop(session.device) })
    }
}

@Composable
private fun NavigationKeys(
    session: AndroidSession,
    control: AndroidControl,
    vertical: Boolean = false,
) {
    val buttons: @Composable () -> Unit = {
        MirrorButton(MirrorIcon.Back, { control.navigate(session, AndroidKey.Back) })
        MirrorButton(MirrorIcon.Home, { control.navigate(session, AndroidKey.Home) })
        MirrorButton(MirrorIcon.Recents, { control.navigate(session, AndroidKey.Recents) })
    }
    val background = Modifier.background(Onyx.ContainerLow, CircleShape)
    if (vertical) Column(background) { buttons() } else Row(background) { buttons() }
}

private enum class MirrorIcon(
    val label: String,
) {
    Back("android.back"),
    Home("android.home"),
    Recents("android.recents"),
    Expand("android.expand"),
    Restore("android.restore"),
    Close("android.stop"),
    Refresh("android.refresh"),
    Add("android.add"),
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MirrorButton(
    icon: MirrorIcon,
    onClick: () -> Unit,
) {
    val label = t(icon.label)
    val interaction = remember { MutableInteractionSource() }
    val highlighted by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val color =
        when {
            icon == MirrorIcon.Close -> Onyx.Error
            highlighted || focused -> Onyx.Primary
            else -> Onyx.OnSurface
        }
    TooltipArea(
        tooltip = {
            Text(
                label,
                modifier = Modifier.background(Onyx.ContainerHigh, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                color = Onyx.OnSurface,
                fontSize = 12.sp,
            )
        },
        delayMillis = 320,
        tooltipPlacement =
            TooltipPlacement.ComponentRect(
                anchor = Alignment.CenterStart,
                alignment = Alignment.CenterEnd,
                offset = DpOffset((-6).dp, 0.dp),
            ),
    ) {
        IconButton(
            onClick,
            modifier =
                Modifier
                    .size(40.dp)
                    .hoverable(interaction)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .background(if (highlighted || focused) Onyx.ContainerHigh else Color.Transparent, CircleShape)
                    .semantics { contentDescription = label },
            interactionSource = interaction,
        ) {
            MirrorGlyph(icon, color)
        }
    }
}

@Composable
private fun MirrorGlyph(
    icon: MirrorIcon,
    color: Color,
) {
    when (icon) {
        MirrorIcon.Refresh -> {
            Icon(Icons.Outlined.Refresh, null, tint = color)
        }

        MirrorIcon.Close -> {
            Icon(Icons.Outlined.Close, null, tint = color, modifier = Modifier.size(20.dp))
        }

        MirrorIcon.Add -> {
            Icon(Icons.Outlined.Add, null, tint = color)
        }

        else -> {
            Canvas(Modifier.size(16.dp)) {
                val stroke = 1.7.dp.toPx()
                when (icon) {
                    MirrorIcon.Home -> {
                        drawCircle(color, size.width * 0.4f, style = Stroke(stroke))
                    }

                    MirrorIcon.Recents -> {
                        repeat(3) {
                            val x = size.width * (0.17f + it * 0.33f)
                            drawLine(color, Offset(x, stroke), Offset(x, size.height - stroke), stroke, StrokeCap.Round)
                        }
                    }

                    MirrorIcon.Back -> {
                        repeat(2) {
                            val start = Offset(size.width * 0.3f, center.y)
                            drawLine(color, start, Offset(size.width * 0.68f, if (it == 0) stroke else size.height - stroke), stroke, StrokeCap.Round)
                        }
                    }

                    else -> {
                        repeat(4) { index ->
                            rotate(index * 90f) {
                                val side = size.width * 0.32f
                                val origin = if (icon == MirrorIcon.Expand) Offset.Zero else Offset(side, side)
                                drawLine(color, origin, Offset(side, 0f), stroke, StrokeCap.Round)
                                drawLine(color, origin, Offset(0f, side), stroke, StrokeCap.Round)
                            }
                        }
                    }
                }
            }
        }
    }
}
