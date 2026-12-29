package com.logosforgestudios.romodel.ui.studio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.render.OrbitCamera
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal object Ru {
    val blue = Color(0xFF325BE5)
    val panel = Color(0xFA101A2B)
    val text = Color(0xFFF2F3F5)
    val dim = Color(0xFF8492A8)
    val line = Color(0xFF354760)
}

@Composable
internal fun RuLtr(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)
}

@Composable
internal fun RuPanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(modifier = modifier, shape = RoundedCornerShape(14.dp), color = Ru.panel, contentColor = Ru.text, border = BorderStroke(1.dp, Ru.line), shadowElevation = 3.dp) {
        content()
    }
}

@Composable
internal fun RuItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    active: Boolean = false,
    enabled: Boolean = true,
    color: Color = Ru.text,
    compact: Boolean = false,
    primary: Boolean = false
) {
    val tint = when {
        !enabled -> Ru.dim
        primary -> Color.White
        active -> Color(0xFFBFDCFF)
        else -> color
    }
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .widthIn(min = 48.dp, max = if (compact) 48.dp else 76.dp)
            .height(48.dp)
            .clip(shape)
            .background(when {
                primary -> Ru.blue
                active -> Color(0xFF203C68)
                else -> Color.Transparent
            })
            .then(if (active) Modifier.border(1.dp, Color(0xFF679DFF), shape) else Modifier)
            .semantics { selected = active }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = if (compact) label else null, tint = tint,
            modifier = Modifier.size(if (compact) 22.dp else 20.dp))
        if (!compact) Text(label, color = tint, fontSize = 11.sp, lineHeight = 16.sp,
            fontWeight = if (active || primary) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun RuDivider() {
    Box(Modifier.padding(horizontal = 3.dp).width(1.dp).height(28.dp).background(Ru.line))
}

@Composable
internal fun RuRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    RuPanel(modifier) {
        Row(
            modifier = Modifier.padding(3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) { content() }
    }
}

@Composable
internal fun RuScrollRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    RuPanel(modifier) {
        Row(
            modifier = Modifier.drawWithContent {
                drawContent()
                if (scroll.maxValue > 0 && scroll.maxValue < Int.MAX_VALUE) {
                    val scale = size.width / (size.width + scroll.maxValue)
                    drawRect(Color(0xFF8DBBFF), Offset(scroll.value * scale, size.height - 2.dp.toPx()),
                        androidx.compose.ui.geometry.Size(size.width * scale, 2.dp.toPx()))
                }
            }.horizontalScroll(scroll).padding(3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) { content() }
    }
}

@Composable
internal fun RuRail(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    RuPanel(modifier) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(3.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) { content() }
    }
}

@Composable
internal fun RuPlayback(
    playing: Boolean, showPlay: Boolean, fps: Int?, expanded: Boolean,
    onPlay: () -> Unit, onStats: () -> Unit, modifier: Modifier = Modifier
) {
    if (!showPlay && fps == null) return
    RuRow(modifier) {
        if (showPlay) Row(
            Modifier.height(42.dp).clip(RoundedCornerShape(10.dp)).background(Ru.blue)
                .clickable(role = Role.Button, onClick = onPlay).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
            Text(if (playing) "إيقاف مؤقت" else "تشغيل", fontSize = 13.sp)
        }
        if (fps != null) Row(
            Modifier.height(42.dp).clip(RoundedCornerShape(10.dp))
                .clickable(role = Role.Button, onClickLabel = if (expanded) "إخفاء الأداء" else "تفاصيل الأداء", onClick = onStats)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(fps.toString() + " FPS", color = Color(0xFF88E6DD), fontSize = 12.sp)
            Icon(if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, Modifier.size(18.dp))
        }
    }
}

private class CubeFace(val name: String, val normal: Vec3, val corners: List<Vec3>)

private val CUBE_FACES = listOf(
    CubeFace("فوق", Vec3(0f, 1f, 0f), listOf(Vec3(-1f, 1f, -1f), Vec3(1f, 1f, -1f), Vec3(1f, 1f, 1f), Vec3(-1f, 1f, 1f))),
    CubeFace("تحت", Vec3(0f, -1f, 0f), listOf(Vec3(-1f, -1f, -1f), Vec3(1f, -1f, -1f), Vec3(1f, -1f, 1f), Vec3(-1f, -1f, 1f))),
    CubeFace("أمام", Vec3(0f, 0f, 1f), listOf(Vec3(-1f, -1f, 1f), Vec3(1f, -1f, 1f), Vec3(1f, 1f, 1f), Vec3(-1f, 1f, 1f))),
    CubeFace("خلف", Vec3(0f, 0f, -1f), listOf(Vec3(-1f, -1f, -1f), Vec3(1f, -1f, -1f), Vec3(1f, 1f, -1f), Vec3(-1f, 1f, -1f))),
    CubeFace("يمين", Vec3(1f, 0f, 0f), listOf(Vec3(1f, -1f, -1f), Vec3(1f, -1f, 1f), Vec3(1f, 1f, 1f), Vec3(1f, 1f, -1f))),
    CubeFace("يسار", Vec3(-1f, 0f, 0f), listOf(Vec3(-1f, -1f, -1f), Vec3(-1f, -1f, 1f), Vec3(-1f, 1f, 1f), Vec3(-1f, 1f, -1f)))
)

/** Small cube that shows where the camera looks from. Tap it to jump between views. */
@Composable
internal fun RuViewCube(camera: OrbitCamera, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var yaw by remember { mutableStateOf(camera.yawDeg) }
    var pitch by remember { mutableStateOf(camera.pitchDeg) }
    LaunchedEffect(camera) {
        while (true) {
            yaw = camera.yawDeg
            pitch = camera.pitchDeg
            delay(50L)
        }
    }
    val tap by rememberUpdatedState(onClick)
    val labelPaint = remember {
        android.graphics.Paint().apply {
            color = android.graphics.Color.rgb(40, 44, 52)
            textAlign = android.graphics.Paint.Align.CENTER
            isAntiAlias = true
        }
    }
    Canvas(modifier = modifier.size(68.dp).pointerInput(Unit) { detectTapGestures(onTap = { tap() }) }) {
        val y = yaw * 0.017453292f
        val p = pitch * 0.017453292f
        val eye = Vec3(cos(p) * sin(y), sin(p), cos(p) * cos(y))
        val right = Vec3(cos(y), 0f, -sin(y))
        val up = Vec3(-sin(p) * sin(y), cos(p), -sin(p) * cos(y))
        val half = size.minDimension * 0.27f
        val mid = Offset(size.width / 2f, size.height / 2f)
        fun dot(a: Vec3, b: Vec3) = a.x * b.x + a.y * b.y + a.z * b.z
        fun project(v: Vec3) = Offset(mid.x + dot(v, right) * half, mid.y - dot(v, up) * half)

        for (face in CUBE_FACES) {
            val facing = dot(face.normal, eye)
            if (facing <= 0.02f) continue
            val points = face.corners.map { project(it) }
            val path = Path()
            path.moveTo(points[0].x, points[0].y)
            for (i in 1 until points.size) path.lineTo(points[i].x, points[i].y)
            path.close()
            val shade = 0.70f + 0.25f * facing
            drawPath(path, Color(shade, shade, shade, 0.93f), style = Fill)
            drawPath(path, Color(0x66333A44), style = Stroke(width = 1.dp.toPx()))
            if (facing > 0.45f) {
                val c = project(face.normal)
                labelPaint.textSize = 10.sp.toPx()
                drawIntoCanvas { it.nativeCanvas.drawText(face.name, c.x, c.y + labelPaint.textSize * 0.35f, labelPaint) }
            }
        }
    }
}

@Composable
internal fun RuEyeButton(hidden: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    RuPanel(modifier) {
        Box(modifier = Modifier.size(48.dp).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = if (hidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                contentDescription = if (hidden) "إظهار الواجهة" else "إخفاء الواجهة",
                tint = Ru.text,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
internal fun RuSelectionBar(
    title: String,
    single: Boolean,
    locked: Boolean,
    visible: Boolean,
    onDuplicate: () -> Unit,
    onLock: () -> Unit,
    onVisibility: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    RuLtr {
        RuScrollRow(modifier) {
            Text(
                text = title,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp).widthIn(max = 90.dp)
            )
            RuItem(Icons.Rounded.ContentCopy, "نسخ", onDuplicate)
            if (single) {
                RuItem(if (locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, if (locked) "فتح" else "قفل", onLock, active = locked)
                RuItem(if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (visible) "إخفاء" else "إظهار", onVisibility)
            }
            RuItem(Icons.Rounded.Delete, "حذف", onDelete, color = Color(0xFFFF6B6B))
        }
    }
}
