package com.logosforgestudios.romodel.ui.studio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import com.logosforgestudios.romodel.engine.scene.GizmoTool
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Redo
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VerticalSplit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.logosforgestudios.romodel.engine.scene.EasingType
import kotlin.math.roundToInt

private val EASINGS = listOf(
    EasingType.LINEAR to "خطي",
    EasingType.EASE_IN_OUT to "ناعم",
    EasingType.EASE_IN to "تسارع",
    EasingType.EASE_OUT to "تباطؤ",
    EasingType.STEP to "ثابت"
)

@Composable
private fun TlButton(icon: ImageVector, label: String, onClick: () -> Unit, active: Boolean = false, color: Color = Ru.text) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) Ru.blue else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = color, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun TlChip(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(28.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Ru.line.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Ru.text, fontSize = 11.sp, maxLines = 1)
    }
}

private val TL_BG = Color(0xFF0F1218)
private val TL_BOX = Color(0xFF1C2029)
private val TL_ROW = 24.dp

@Composable
private fun TlDivider() {
    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.10f)))
}

@Composable
private fun TlMenu(label: String, items: List<Pair<String, () -> Unit>>) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TlChip(label, { expanded = true })
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for ((text, action) in items) {
                DropdownMenuItem(text = { Text(text) }, onClick = {
                    expanded = false
                    action()
                })
            }
        }
    }
}

@Composable
internal fun RuTimeline(
    state: StudioUiState,
    viewModel: StudioViewModel,
    mode: Int,
    onMode: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clip = state.scene.clips.firstOrNull { it.id == state.scene.activeClipId } ?: state.scene.clips.firstOrNull()
    val fps = (clip?.fps ?: state.fps).coerceIn(1, 120)
    val total = ((clip?.durationSec ?: 4f) * fps).roundToInt().coerceAtLeast(1)
    val frame = state.currentFrame.roundToInt().coerceIn(0, total)
    val tracks = clip?.tracks.orEmpty()
    val keyFrames = tracks.flatMap { t -> t.keyframes.map { (it.timeSec * fps).roundToInt() } }.distinct().sorted()
    val nodes = state.scene.nodes.filter { node -> node.id == state.selectedNodeId || tracks.any { it.nodeId == node.id } }
    val rows: List<Pair<String?, String>> = listOf<Pair<String?, String>>(null to "الملخص") + nodes.map { it.id to it.name }
    val keys = rows.map { (id, _) ->
        if (id == null) keyFrames
        else tracks.filter { it.nodeId == id }.flatMap { t -> t.keyframes.map { (it.timeSec * fps).roundToInt() } }.distinct()
    }
    var durationText by remember { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()

    RuLtr {
        Column(
            modifier = modifier
                .clip(RoundedCornerShape(14.dp))
                .background(TL_BG)
                .pointerInput(Unit) { detectTapGestures { } }
        ) {
            // Title bar
            Row(
                modifier = Modifier.fillMaxWidth().height(38.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("محرر التحريك", color = Ru.text, fontSize = 13.sp, maxLines = 1)
                Spacer(modifier = Modifier.weight(1f))
                TlButton(Icons.Rounded.RotateRight, "تدوير", { viewModel.setGizmoTool(GizmoTool.ROTATE) }, active = state.gizmoTool == GizmoTool.ROTATE)
                TlButton(Icons.Rounded.OpenWith, "تحريك", { viewModel.setGizmoTool(GizmoTool.MOVE) }, active = state.gizmoTool == GizmoTool.MOVE)
                TlButton(Icons.Rounded.Undo, "تراجع", { viewModel.undo() })
                TlButton(Icons.Rounded.Redo, "إعادة", { viewModel.redo() })
                TlButton(Icons.Rounded.VerticalSplit, "تقسيم", { onMode(if (mode == 1) 0 else 1) }, active = mode == 1)
                TlButton(if (mode == 2) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, "ملء الشاشة", { onMode(if (mode == 2) 0 else 2) }, active = mode == 2)
                TlButton(Icons.Rounded.Close, "إغلاق", onClose)
            }
            TlDivider()

            Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
                // Left: transport and animated parts
                Column(modifier = Modifier.weight(0.47f).fillMaxHeight()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(36.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TlMenu("⋯", listOf<Pair<String, () -> Unit>>(
                            "تغيير المدة" to { durationText = total.toString() },
                            "أسرع مرتين" to { viewModel.scaleClipTime(0.5f) },
                            "أبطأ مرتين" to { viewModel.scaleClipTime(2f) },
                            "عكس الحركة" to { viewModel.reverseClip() }
                        ))
                        TlButton(Icons.Rounded.SkipPrevious, "للبداية", { viewModel.setFrame(0f) })
                        TlButton(Icons.Rounded.FastRewind, "المفتاح السابق", { viewModel.setFrame((keyFrames.lastOrNull { it < frame } ?: 0).toFloat()) })
                        TlButton(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "تشغيل", { viewModel.togglePlay() }, active = state.isPlaying)
                        TlButton(Icons.Rounded.FastForward, "المفتاح التالي", { viewModel.setFrame((keyFrames.firstOrNull { it > frame } ?: total).toFloat()) })
                        TlButton(Icons.Rounded.SkipNext, "للنهاية", { viewModel.setFrame(total.toFloat()) })
                        TlButton(Icons.Rounded.Repeat, "تكرار", { viewModel.toggleClipLoop() }, active = clip?.loop != false)
                        TlChip(frame.toString() + " / " + total, { durationText = total.toString() })
                    }
                    Box(
                        modifier = Modifier.fillMaxWidth().height(24.dp).background(TL_BOX).padding(horizontal = 10.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text("العناصر (" + nodes.size + ")", color = Ru.text.copy(alpha = 0.6f), fontSize = 11.sp)
                    }
                    Column(modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll)) {
                        rows.forEachIndexed { index, (id, name) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(TL_ROW)
                                    .background(
                                        if (id != null && id == state.selectedNodeId) Ru.blue.copy(alpha = 0.28f)
                                        else if (index % 2 == 0) Color.White.copy(alpha = 0.04f) else Color.Transparent
                                    )
                                    .clickable(enabled = id != null) { if (id != null) viewModel.selectNode(id) }
                                    .padding(start = if (id == null) 8.dp else 20.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(name, color = Ru.text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                if (id == null) {
                                    TlButton(Icons.Rounded.Add, "إضافة مفتاح", { viewModel.insertKeyframe() })
                                } else {
                                    TlMenu("⋯", listOf<Pair<String, () -> Unit>>(
                                        "إضافة مفتاح" to { viewModel.selectNode(id); viewModel.insertKeyframe() },
                                        "حذف المفتاح الحالي" to { viewModel.selectNode(id); viewModel.deleteKeyframe() },
                                        "حذف كل مفاتيحه" to { viewModel.selectNode(id); viewModel.clearNodeKeys() }
                                    ))
                                }
                            }
                        }
                        if (tracks.isEmpty()) {
                            Text(
                                "حدد مجسم واضغط +، غيّر الوقت، حرّك المجسم، واضغط + مرة ثانية",
                                color = Ru.text.copy(alpha = 0.6f),
                                fontSize = 10.sp,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().height(36.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TlChip("+ مفتاح", { viewModel.insertKeyframe() })
                        TlChip(fps.toString() + " fps", { viewModel.setClipFps(if (fps == 24) 30 else if (fps == 30) 60 else 24) })
                        TlChip(if (state.autoKey) "● تسجيل تلقائي" else "○ تسجيل تلقائي", { viewModel.toggleAutoKey() })
                    }
                }

                Box(modifier = Modifier.width(2.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.14f)))

                // Right: dope sheet
                Column(modifier = Modifier.weight(0.53f).fillMaxHeight()) {
                    TimeSheet(
                        keys = keys,
                        current = state.currentFrame,
                        total = total,
                        fps = fps,
                        scroll = scroll,
                        onSeek = { viewModel.setFrame(it.toFloat()) },
                        modifier = Modifier.fillMaxWidth().weight(1f)
                    )
                    TlDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth().height(35.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        TlButton(Icons.Rounded.ChevronLeft, "إطار للخلف", { viewModel.setFrame((frame - 1).coerceAtLeast(0).toFloat()) })
                        TlButton(Icons.Rounded.ChevronRight, "إطار للأمام", { viewModel.setFrame((frame + 1).coerceAtMost(total).toFloat()) })
                        TlButton(Icons.Rounded.ContentCopy, "نسخ المفتاح", { viewModel.copyKeyframe() })
                        TlButton(Icons.Rounded.ContentPaste, "لصق المفتاح", { viewModel.pasteKeyframe() })
                        TlButton(Icons.Rounded.Delete, "حذف المفتاح", { viewModel.deleteKeyframe() })
                        TlMenu("نوع الحركة ▾", EASINGS.map { (easing, label) ->
                            label to { viewModel.setKeyEasing(easing) }
                        })
                    }
                }
            }
        }
    }

    val editing = durationText
    if (editing != null) {
        AlertDialog(
            onDismissRequest = { durationText = null },
            title = { Text("مدة التحريك") },
            text = {
                OutlinedTextField(
                    value = editing,
                    onValueChange = { durationText = it.filter { c -> c.isDigit() }.take(5) },
                    label = { Text("عدد الإطارات") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val frames = editing.toIntOrNull()
                    if (frames != null && frames > 0) viewModel.setClipDuration(frames.toFloat() / fps)
                    durationText = null
                }) { Text("تأكيد") }
            },
            dismissButton = { TextButton(onClick = { durationText = null }) { Text("إلغاء") } }
        )
    }
}

@Composable
private fun TimeSheet(
    keys: List<List<Int>>,
    current: Float,
    total: Int,
    fps: Int,
    scroll: ScrollState,
    onSeek: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val seek by rememberUpdatedState(onSeek)
    val scrub = Modifier
        .pointerInput(total) {
            detectTapGestures { p -> seek(frameAt(p.x, size.width, total, 10.dp.toPx())) }
        }
        .pointerInput(total) {
            detectHorizontalDragGestures { change, _ ->
                change.consume()
                seek(frameAt(change.position.x, size.width, total, 10.dp.toPx()))
            }
        }
    val paint = remember {
        android.graphics.Paint().apply {
            color = android.graphics.Color.rgb(190, 195, 205)
            textAlign = android.graphics.Paint.Align.LEFT
            isAntiAlias = true
        }
    }
    // Label every "nice" number of seconds, about eight labels across
    val seconds = total.toFloat() / fps
    val step = listOf(0.1f, 0.25f, 0.5f, 1f, 2f, 5f, 10f, 20f, 30f).firstOrNull { seconds / it <= 8f } ?: 60f
    val labels = (seconds / step + 0.001f).toInt()

    Column(modifier) {
        // The ruler lines up with the transport and header rows on the left
        Canvas(modifier = Modifier.fillMaxWidth().height(60.dp).then(scrub)) {
            val pad = 10.dp.toPx()
            val usable = (size.width - pad * 2f).coerceAtLeast(1f)
            paint.textSize = 11.sp.toPx()
            drawRect(Color(0xFF1C2029), Offset(0f, 36.dp.toPx()), Size(size.width, 24.dp.toPx()))
            for (i in 0..labels * 5) {
                val x = pad + usable * (i * step / 5f) / seconds
                val major = i % 5 == 0
                drawLine(Color.White.copy(alpha = 0.3f), Offset(x, size.height - (if (major) 12.dp else 5.dp).toPx()), Offset(x, size.height), 1f)
                if (major) {
                    val value = (i / 5) * step
                    val text = if (step < 1f) (Math.round(value * 100f) / 100f).toString() else value.toInt().toString()
                    drawIntoCanvas { it.nativeCanvas.drawText(text, x + 3.dp.toPx(), size.height - 8.dp.toPx(), paint) }
                }
            }
            val x = pad + usable * current.coerceIn(0f, total.toFloat()) / total
            drawCircle(Ru.blue, 5.dp.toPx(), Offset(x, 40.dp.toPx()))
            drawLine(Ru.blue, Offset(x, 40.dp.toPx()), Offset(x, size.height), 2.dp.toPx())
        }
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
            val sheetHeight = maxOf(maxHeight, TL_ROW * keys.size)
            Box(modifier = Modifier.fillMaxSize().verticalScroll(scroll)) {
                Canvas(modifier = Modifier.fillMaxWidth().height(sheetHeight).then(scrub)) {
                    val pad = 10.dp.toPx()
                    val usable = (size.width - pad * 2f).coerceAtLeast(1f)
                    val h = TL_ROW.toPx()
                    val r = 5.dp.toPx()
                    var row = 0
                    while (row * h < size.height) {
                        if (row % 2 == 0) drawRect(Color.White.copy(alpha = 0.04f), Offset(0f, row * h), Size(size.width, h))
                        row++
                    }
                    for (i in 0..labels * 5) {
                        val x = pad + usable * (i * step / 5f) / seconds
                        drawLine(Color.White.copy(alpha = if (i % 5 == 0) 0.16f else 0.07f), Offset(x, 0f), Offset(x, size.height), 1f)
                    }
                    keys.forEachIndexed { i, frames ->
                        for (f in frames) {
                            val x = pad + usable * f.coerceIn(0, total) / total
                            val y = i * h + h / 2f
                            val diamond = Path().apply {
                                moveTo(x, y - r)
                                lineTo(x + r, y)
                                lineTo(x, y + r)
                                lineTo(x - r, y)
                                close()
                            }
                            drawPath(diamond, if (f == current.roundToInt()) Color.White else Color(0xFF8D93A0))
                        }
                    }
                    val x = pad + usable * current.coerceIn(0f, total.toFloat()) / total
                    drawLine(Ru.blue, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
                }
            }
        }
    }
}

private fun frameAt(x: Float, width: Int, total: Int, pad: Float): Int {
    val usable = (width - pad * 2f).coerceAtLeast(1f)
    return (((x - pad) / usable).coerceIn(0f, 1f) * total).roundToInt()
}
