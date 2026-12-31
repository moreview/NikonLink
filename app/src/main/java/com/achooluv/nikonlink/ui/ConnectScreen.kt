package com.achooluv.nikonlink.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.BatteryUnknown
import androidx.compose.material.icons.rounded.Battery1Bar
import androidx.compose.material.icons.rounded.Battery3Bar
import androidx.compose.material.icons.rounded.Battery5Bar
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.achooluv.nikonlink.CameraExtras
import com.achooluv.nikonlink.ConnState
import com.achooluv.nikonlink.NikonLinkRepository
import com.achooluv.nikonlink.camera.CameraIdentity
import com.achooluv.nikonlink.camera.formatBytes
import com.achooluv.nikonlink.data.ConnectMode
import com.achooluv.nikonlink.data.SettingsStore

@Composable
fun ConnectScreen(
    repo: NikonLinkRepository,
    onTutorial: () -> Unit,
    onRemote: () -> Unit,
) {
    val state by repo.state.collectAsStateWithLifecycle()
    val identity by repo.identity.collectAsStateWithLifecycle()
    val profile by repo.profile.collectAsStateWithLifecycle()
    val settings = repo.settings
    val chunkSize by settings.chunkSize.collectAsStateWithLifecycle()
    val extras by repo.extras.collectAsStateWithLifecycle()
    val mode by settings.mode.collectAsStateWithLifecycle()

    var manualDialog by remember { mutableStateOf(false) }
    val connected = state as? ConnState.Connected
    val action = connectionAction(state, mode)
    val busy = action == ConnectionAction.CANCEL || action == ConnectionAction.STOP_RECONNECT
    val context = LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current

    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height(6.dp))
        ScreenHeader(
            title = "连接",
            trailing = {
                IconButton(
                    onClick = onTutorial,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.HelpOutline,
                        contentDescription = "连接教程",
                        tint = PaperDim,
                        modifier = Modifier.size(24.dp),
                    )
                }
            },
        )

        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            // Center the ring in the space above the bottom panel. Scroll only when
            // the content exceeds the viewport (large fonts, landscape, long errors).
            val diameter = (maxHeight * if (connected != null) .34f else .4f)
                .coerceIn(148.dp, 218.dp).coerceAtMost(maxWidth - 40.dp)
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .heightIn(min = maxHeight).padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Spacer(Modifier.height(0.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    key(action) {
                        StatusEmblem(state, action, diameter) {
                            // A press spanning a state change must not trigger a different action.
                            if (connectionAction(repo.state.value, settings.mode.value) == action) {
                                when (action) {
                                    ConnectionAction.DISCONNECT -> repo.disconnect()
                                    ConnectionAction.CANCEL, ConnectionAction.STOP_RECONNECT -> repo.cancelConnect()
                                    ConnectionAction.CONNECT, ConnectionAction.SCAN -> repo.connect(mode = mode)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (connected != null) "已连接 · " + mode.shortLabel else statusTitle(state),
                        color = when {
                            connected != null -> Mint
                            state is ConnState.Error -> Ember
                            else -> PaperDim
                        },
                        fontSize = 14.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(12.dp))
                }
                if (connected != null) {
                    CameraInfoCard(
                        model = connected.model,
                        id = identity,
                        chunkSize = chunkSize,
                        supportsPartialObject = profile?.supportsPartialObject,
                        extras = extras,
                        onRemote = onRemote,
                    )
                } else {
                    Column {
                        if (state is ConnState.Error) {
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(
                                        androidx.compose.ui.text.AnnotatedString(
                                            com.achooluv.nikonlink.Diagnostics.dump(context),
                                        ),
                                    )
                                    android.widget.Toast.makeText(
                                        context,
                                        "诊断信息已复制",
                                        android.widget.Toast.LENGTH_SHORT,
                                    ).show()
                                },
                                modifier = Modifier.fillMaxWidth().height(44.dp),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, NikonLinkTheme.colors.line),
                            ) {
                                Text("复制诊断信息", color = Paper, fontSize = 12.sp)
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                        NikonCard(contentPadding = 12) {
                            Row(
                                Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text("连接方式", color = Paper, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                ModeSelectorRow(
                                    mode = mode,
                                    onChange = {
                                        settings.setMode(it)
                                        if (state is ConnState.Error) repo.cancelConnect()
                                    },
                                    modifier = Modifier.weight(1f),
                                    enabled = !busy,
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                statusSubtitle(state, mode),
                                color = if (state is ConnState.Error) Ember else PaperDim,
                                fontSize = 12.sp, lineHeight = 17.sp,
                            )
                            Spacer(Modifier.height(10.dp))
                            StepRow(
                                if (mode == ConnectMode.STA) {
                                    listOf(
                                        ConnectStep(Icons.Rounded.Settings, "相机连 Wi-Fi"),
                                        ConnectStep(Icons.Rounded.Wifi, "手机连同一网络"),
                                        ConnectStep(Icons.Rounded.Link, "点「扫描并连接」"),
                                    )
                                } else {
                                    listOf(
                                        ConnectStep(Icons.Rounded.Settings, "相机开启 Wi-Fi"),
                                        ConnectStep(Icons.Rounded.Wifi, "手机连相机热点"),
                                        ConnectStep(Icons.Rounded.Link, "点「连接相机」"),
                                    )
                                },
                            )
                            Spacer(Modifier.height(8.dp))
                            HorizontalDivider(color = NikonLinkTheme.colors.line)
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "找不到相机？",
                                    color = NikonLinkTheme.colors.dim,
                                    fontSize = 12.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { manualDialog = true }, enabled = !busy) {
                                    Text(
                                        if (mode == ConnectMode.STA) "手动 IP" else "手动 SSID",
                                        color = if (busy) PaperDim else NikonYellow,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (manualDialog) {
        ManualConnectDialog(
            mode = mode,
            initialSsid = settings.lastSsid,
            initialPass = settings.lastPassphrase,
            // AP mode discovers the body automatically. Keeping a stale or
            // default IP here used to bypass discovery and cause a timeout.
            initialHost = if (mode == ConnectMode.STA) settings.hostFor(mode) else "",
            onDismiss = { manualDialog = false },
            onConnect = { ssid, pass, host ->
                manualDialog = false
                repo.connect(ssid = ssid, passphrase = pass, host = host, mode = mode)
            },
        )
    }
}

@Composable
private fun CameraInfoCard(
    model: String,
    id: CameraIdentity?,
    chunkSize: Int,
    supportsPartialObject: Boolean?,
    extras: CameraExtras?,
    onRemote: () -> Unit,
) {
    NikonCard(contentPadding = 14) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                model, modifier = Modifier.weight(1f), color = Paper, fontSize = 18.sp,
                fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Button(
                onClick = onRemote,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NikonYellow, contentColor = Ink),
            ) {
                Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text("拍照", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(10.dp))
        val battery = id?.battery
        val batteryIcon = when (battery) {
            null -> Icons.Rounded.BatteryUnknown
            in 0..20 -> Icons.Rounded.Battery1Bar
            in 21..50 -> Icons.Rounded.Battery3Bar
            in 51..80 -> Icons.Rounded.Battery5Bar
            else -> Icons.Rounded.BatteryFull
        }
        val batteryColor = when {
            battery == null -> PaperDim
            battery <= 20 -> Ember
            else -> Mint
        }
        CameraMetricRow {
            CameraInfoMetric("电量", battery?.let { it.toString() + "%" }, batteryIcon, batteryColor)
            CameraInfoMetric(
                id?.storageTotal?.let { "剩余 / " + formatBytes(it) } ?: "存储卡剩余",
                id?.storageFree?.let(::formatBytes),
            )
            CameraInfoMetric("固件", id?.firmware)
        }
        CameraMetricRow {
            CameraInfoMetric("序列号", id?.serial?.let(::serialLabel))
            CameraInfoMetric("传输分块", SettingsStore.chunkLabel(chunkSize))
            CameraInfoMetric("断点续传", supportsPartialObject?.let { if (it) "支持" else "不支持" })
        }
        // This row comes from the latest photo, not the live shooting controls.
        if (extras != null) {
            CameraMetricRow {
                CameraInfoMetric("镜头", extras.lens)
                CameraInfoMetric("光圈 / 焦距", extras.exposure)
                CameraInfoMetric("快门数", extras.shutterCount?.let { "%,d".format(it) })
            }
        }
    }
}

@Composable
private fun CameraMetricRow(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp).height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
    )
}

@Composable
private fun RowScope.CameraInfoMetric(
    label: String,
    value: String?,
    icon: ImageVector? = null,
    tint: Color = Paper,
) {
    Column(
        Modifier.weight(1f).fillMaxHeight().background(Ink, RoundedCornerShape(12.dp))
            .padding(horizontal = 4.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            if (icon != null) Icon(icon, null, Modifier.size(16.dp), tint = tint)
            Text(
                value?.takeIf { it.isNotBlank() } ?: "—", color = tint,
                fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = PaperDim, fontSize = 10.5.sp, lineHeight = 14.sp, textAlign = TextAlign.Center)
    }
}

/**
 * Nikon pads the serial with a long run of zeros over PTP; only the tail is the
 * actual number, so drop the padding instead of showing 26 characters.
 */
internal fun serialLabel(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return "—"
    val stripped = trimmed.trimStart('0')
    return stripped.ifEmpty { "—" }
}

private data class ConnectStep(val icon: ImageVector, val text: String)

@Composable
private fun StepRow(steps: List<ConnectStep>) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        steps.forEachIndexed { index, step ->
            Column(
                Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .size(44.dp)
                        .background(NikonYellow.copy(alpha = 0.12f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        step.icon,
                        contentDescription = null,
                        tint = NikonYellow,
                        modifier = Modifier.size(21.dp),
                    )
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .size(16.dp)
                            .background(NikonYellow, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "${index + 1}",
                            style = androidx.compose.ui.text.TextStyle(
                                color = Color(0xFF161200),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 9.sp,
                                textAlign = TextAlign.Center,
                                platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
                            ),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    step.text,
                    color = Paper,
                    fontSize = 10.5.sp,
                    lineHeight = 14.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                )
            }
        }
    }
}

@Composable
private fun StatusEmblem(state: ConnState, action: ConnectionAction, diameter: Dp, onAction: () -> Unit) {
    val connected = state is ConnState.Connected
    val busy = state is ConnState.Connecting || state is ConnState.Reconnecting
    val failed = state is ConnState.Error

    // Keep animation values as State and read them inside draw/graphicsLayer, so
    // the emblem subtree does not recompose on every frame.
    val flow: androidx.compose.runtime.State<Float>
    val beat: androidx.compose.runtime.State<Float>
    if (connected) {
        val ripple = rememberInfiniteTransition(label = "ripple")
        flow = ripple.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(3000, easing = LinearEasing), RepeatMode.Restart),
            label = "focus",
        )
        beat = ripple.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                keyframes {
                    durationMillis = 1600
                    0f at 0
                    1f at 110
                    0f at 260
                    0.8f at 360
                    0f at 560
                    0f at 1600
                },
                RepeatMode.Restart,
            ),
            label = "heartbeat",
        )
    } else {
        flow = remember { mutableStateOf(0f) }
        beat = remember { mutableStateOf(0f) }
    }

    // Only animate while a connection is actually in flight.
    val spin: androidx.compose.runtime.State<Float>
    val pulse: androidx.compose.runtime.State<Float>
    if (busy) {
        val transition = rememberInfiniteTransition(label = "emblem")
        spin = transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
            label = "spin",
        )
        pulse = transition.animateFloat(
            initialValue = 0.10f,
            targetValue = 0.26f,
            animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Reverse),
            label = "pulse",
        )
    } else {
        spin = remember { mutableStateOf(0f) }
        pulse = remember { mutableStateOf(0f) }
    }

    val ringColor = when {
        connected -> NikonYellow
        failed -> Ember
        busy -> NikonYellow.copy(alpha = 0.85f)
        else -> InkLine
    }

    Box(
        Modifier
            .size(diameter)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onAction),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 7.dp.toPx()
            val d = size.minDimension - stroke
            val topLeft = Offset(stroke / 2f, stroke / 2f)
            val arcSize = Size(d, d)

            if (connected || busy) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ringColor.copy(alpha = if (busy) pulse.value else 0.30f + 0.34f * beat.value),
                            ringColor.copy(alpha = if (busy) 0f else 0.10f + 0.10f * beat.value),
                            Color.Transparent,
                        ),
                        center = center,
                        radius = size.minDimension / 2f,
                    ),
                    radius = size.minDimension / 2f,
                )
            }

            drawArc(
                color = InkLine,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(stroke),
            )

            when {
                connected -> {
                    // Heartbeat: the yellow ring swells slightly on each beat.
                    val scale = 1f + 0.03f * beat.value
                    val ringSize = (size.minDimension - stroke) * scale
                    val ringTopLeft = Offset((size.width - ringSize) / 2f, (size.height - ringSize) / 2f)
                    drawArc(
                        brush = Brush.sweepGradient(
                            listOf(NikonYellow, Color(0xFFFFE45C), NikonYellow),
                        ),
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = ringTopLeft,
                        size = Size(ringSize, ringSize),
                        style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                }
                busy -> {
                    drawArc(
                        color = NikonYellow,
                        startAngle = spin.value - 90f,
                        sweepAngle = 110f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                }
                failed -> drawArc(
                    color = Ember.copy(alpha = 0.7f),
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
        }

        Surface(
            modifier = Modifier.size(diameter * .74f).graphicsLayer { val s = 1f + 0.02f * beat.value; scaleX = s; scaleY = s },
            shape = CircleShape,
            color = if (connected || busy) InkRaised else NikonYellow,
            border = BorderStroke(1.dp, NikonLinkTheme.colors.line),
        ) {
            Box(Modifier.fillMaxSize().clip(CircleShape), contentAlignment = Alignment.Center) {
                // Water surface: a drop lands in the centre each cycle, sending two
                // soft-edged rings outward; they decelerate and fade before the rim.
                if (connected) {
                    Canvas(Modifier.fillMaxSize()) {
                        val maxR = size.minDimension / 2f
                        for (i in 0..1) {
                            val p = (flow.value + i * 0.5f) % 1f
                            val eased = 1f - (1f - p) * (1f - p) // decelerating swell
                            val radius = maxR * eased * 0.92f
                            val alpha = 0.26f * (1f - eased)
                            if (radius > 4f && alpha > 0.01f) {
                                // Three offset strokes fake a soft, blurred crest.
                                for (offset in listOf(-2f, 0f, 2f)) {
                                    drawCircle(
                                        color = NikonYellow.copy(
                                            alpha = if (offset == 0f) alpha else alpha * 0.45f,
                                        ),
                                        radius = radius + offset.dp.toPx(),
                                        style = Stroke(2.4.dp.toPx()),
                                    )
                                }
                            }
                        }
                        // Impact bloom right after the drop.
                        val bloom = (1f - flow.value * 2.4f).coerceIn(0f, 1f)
                        if (bloom > 0f) {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(NikonYellow.copy(alpha = 0.18f * bloom), Color.Transparent),
                                    center = center,
                                    radius = maxR * 0.6f,
                                ),
                                radius = maxR * 0.6f,
                            )
                        }
                    }
                }
                val foreground = if (connected || busy) Paper else Ink
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        when {
                            connected -> Icons.Rounded.LinkOff
                            busy -> Icons.Rounded.Close
                            else -> Icons.Rounded.Link
                        },
                        contentDescription = null,
                        tint = foreground,
                        modifier = Modifier.size(if (diameter < 170.dp) 26.dp else 32.dp),
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        action.label,
                        color = foreground, fontSize = 14.sp, lineHeight = 18.sp,
                        fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun ManualConnectDialog(
    mode: ConnectMode,
    initialSsid: String,
    initialPass: String,
    initialHost: String,
    onDismiss: () -> Unit,
    onConnect: (String, String, String?) -> Unit,
) {
    var ssid by remember { mutableStateOf(initialSsid) }
    var pass by remember { mutableStateOf(initialPass) }
    var host by remember { mutableStateOf(initialHost) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = InkRaised,
        title = {
            Text(
                if (mode == ConnectMode.STA) "手动 IP" else "手动连接",
                color = Paper,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column {
                Text(
                    if (mode == ConnectMode.STA) {
                        "填相机在局域网里的地址。可以在相机的 STA 连接设置里看到它分配到（或手动设置）的 IP。"
                    } else {
                        "相机屏幕上的网络名与密码。留空密码会直接连接已保存的网络。"
                    },
                    color = PaperDim,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
                Spacer(Modifier.height(14.dp))
                if (mode == ConnectMode.AP) {
                    OutlinedTextField(
                        value = ssid,
                        onValueChange = { ssid = it },
                        label = { Text("SSID", fontSize = 12.sp) },
                        placeholder = { Text("NIKON_Z50II_12345678", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = pass,
                        onValueChange = { pass = it },
                        label = { Text("密码", fontSize = 12.sp) },
                        placeholder = { Text("8 位数字", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                }
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = {
                        Text(if (mode == ConnectMode.STA) "相机 IP" else "相机 IP（可选）", fontSize = 12.sp)
                    },
                    placeholder = { Text("192.168.1.50", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    if (mode == ConnectMode.STA) {
                        "STA 模式下相机通常由路由器分配地址，形如 192.168.1.x。"
                    } else {
                        "通常留空即可自动查找；相机不在 192.168.1.x 网段时，再填实际地址。"
                    },
                    color = PaperDim.copy(alpha = 0.8f),
                    fontSize = 10.5.sp,
                    lineHeight = 15.sp,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConnect(ssid.trim(), pass, host.trim().takeIf { it.isNotBlank() }) }) {
                Text("连接", color = NikonYellow)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = PaperDim) }
        },
    )
}

internal enum class ConnectionAction(val label: String) {
    CONNECT("连接相机"), SCAN("扫描并连接"), CANCEL("取消连接"), STOP_RECONNECT("停止重连"), DISCONNECT("断开连接"),
}

internal fun connectionAction(state: ConnState, mode: ConnectMode): ConnectionAction = when (state) {
    is ConnState.Connected -> ConnectionAction.DISCONNECT
    is ConnState.Connecting -> ConnectionAction.CANCEL
    is ConnState.Reconnecting -> ConnectionAction.STOP_RECONNECT
    ConnState.Idle, is ConnState.Error -> if (mode == ConnectMode.STA) ConnectionAction.SCAN else ConnectionAction.CONNECT
}

private fun statusTitle(state: ConnState): String = when (state) {
    is ConnState.Idle -> "未连接"
    is ConnState.Connecting -> "正在连接"
    is ConnState.Connected -> state.model
    is ConnState.Reconnecting -> "连接中断，正在恢复"
    is ConnState.Error -> "连接失败"
}

private fun statusSubtitle(state: ConnState, mode: ConnectMode): String = when (state) {
    is ConnState.Idle -> if (mode == ConnectMode.STA) {
        "让相机和手机连上同一 Wi-Fi，再点上方圆环扫描。"
    } else {
        "打开相机 Wi-Fi，手机连上相机热点后点上方圆环。"
    }
    is ConnState.Connecting -> state.step
    is ConnState.Connected -> state.model
    is ConnState.Reconnecting ->
        "第 ${state.attempt} 次重试，${state.waitSeconds} 秒后开始 · 点圆环可停止"
    is ConnState.Error -> state.message
}
