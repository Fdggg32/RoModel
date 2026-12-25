package com.logosforgestudios.romodel.ui.studio

import androidx.compose.foundation.Canvas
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
    val blue = Color(0xFF315DFE)
    val panel = Color(0xF5151921)
    val text = Color(0xFFF2F3F5)
    val dim = Color(0x59F2F3F5)
    val line = Color(0x33FFFFFF)
}

@Composable
internal fun RuLtr(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)
}

@Composable
internal fun RuPanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(modifier = modifier, shape = RoundedCornerShape(14.dp), color = Ru.panel, contentColor = Ru.text) {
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
    color: Color = Ru.text
) {
    val tint = if (enabled) color else Ru.dim
    Column(
        modifier = Modifier
            .width(48.dp)
            .height(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) Ru.blue else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        Text(text = label, color = tint, fontSize = 10.5.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    RuPanel(modifier) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(3.dp),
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
internal fun RuPlayPill(isPlaying: Boolean, fps: Int, showFps: Boolean, onPlay: () -> Unit, modifier: Modifier = Modifier) {
    RuRow(modifier) {
        Row(
            modifier = Modifier
                .height(36.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(Ru.blue)
                .clickable(onClick = onPlay)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
            Text(text = if (isPlaying) "إيقاف" else "تشغيل", color = Color.White, fontSize = 13.sp)
        }
        if (showFps) {
            Text(
                text = fps.toString() + " fps",
                color = Ru.text.copy(alpha = 0.6f),
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 10.dp)
            )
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
        Box(modifier = Modifier.size(40.dp).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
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
        RuRow(modifier) {
            Text(
                text = title,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp).widthIn(max = 90.dp)
            )
            RuItem(Icons.Rounded.ContentCopy, "نسخ", onDuplicate)
            if (single) {
                RuItem(if (locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, "قفل", onLock, active = locked)
                RuItem(if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (visible) "إخفاء" else "إظهار", onVisibility)
            }
            RuItem(Icons.Rounded.Delete, "حذف", onDelete, color = Color(0xFFFF6B6B))
        }
    }
}
