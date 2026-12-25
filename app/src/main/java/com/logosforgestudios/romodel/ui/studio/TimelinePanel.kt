package com.logosforgestudios.romodel.ui.studio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.logosforgestudios.romodel.engine.scene.AnimationClip
import kotlin.math.roundToInt

private val SUPPORTED_FPS_OPTIONS = listOf(24, 30, 60)

private data class TimelineMarker(
    val frame: Int,
    val isSelectedNode: Boolean,
    val laneIndex: Int
)

@Composable
fun TimelinePanel(
    state: StudioUiState,
    viewModel: StudioViewModel,
    modifier: Modifier = Modifier
) {
    val activeClip: AnimationClip? = remember(state.scene.clips, state.scene.activeClipId) {
        state.scene.clips.firstOrNull { it.id == state.scene.activeClipId }
            ?: state.scene.clips.firstOrNull()
    }

    val activeFps = (activeClip?.fps ?: state.fps).coerceIn(1, 120)
    val totalFrames = remember(activeClip, activeFps) {
        val clipFrames = activeClip?.let { (it.durationSec * activeFps).roundToInt() }
        (clipFrames ?: (activeFps * 2)).coerceAtLeast(1)
    }
    val clampedFrameFloat = state.currentFrame.coerceIn(0f, totalFrames.toFloat())
    val currentFrameInt = clampedFrameFloat.roundToInt().coerceIn(0, totalFrames)

    val markers: List<TimelineMarker> = remember(activeClip, activeFps, totalFrames, state.selectedNodeId) {
        if (activeClip == null) {
            emptyList()
        } else {
            val distinctNodeIds = activeClip.tracks.map { it.nodeId }.distinct()
            val laneByNode = distinctNodeIds.withIndex().associate { (idx, id) -> id to idx }
            val result = ArrayList<TimelineMarker>()
            for (track in activeClip.tracks) {
                val lane = laneByNode[track.nodeId] ?: 0
                val isSelected = track.nodeId == state.selectedNodeId
                for (kf in track.keyframes) {
                    val frameIdx = (kf.timeSec * activeFps).roundToInt().coerceIn(0, totalFrames)
                    result.add(
                        TimelineMarker(
                            frame = frameIdx,
                            isSelectedNode = isSelected,
                            laneIndex = lane
                        )
                    )
                }
            }
            result.distinctBy { Triple(it.frame, it.laneIndex, it.isSelectedNode) }
        }
    }

    val laneCount = remember(markers) {
        ((markers.maxOfOrNull { it.laneIndex } ?: 0) + 1).coerceIn(1, 4)
    }

    var fpsMenuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            // Transport & Keyframe controls strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Jump to Start
                IconButton(
                    onClick = { viewModel.setFrame(0f) },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "للبداية",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                }

                // Play / Pause
                FilledIconButton(
                    onClick = { viewModel.togglePlay() },
                    modifier = Modifier.size(32.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (state.isPlaying) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        contentColor = if (state.isPlaying) {
                            MaterialTheme.colorScheme.onTertiary
                        } else {
                            MaterialTheme.colorScheme.onPrimary
                        }
                    )
                ) {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.isPlaying) "إيقاف مؤقت" else "تشغيل",
                        modifier = Modifier.size(18.dp)
                    )
                }

                // Jump to End
                IconButton(
                    onClick = { viewModel.setFrame(totalFrames.toFloat()) },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "للنهاية",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                }

                // Frame counter pill
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                ) {
                    Text(
                        text = "F %03d / %03d".format(currentFrameInt, totalFrames),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }

                // FPS selector dropdown (24, 30, 60)
                Box {
                    Surface(
                        onClick = { fpsMenuExpanded = true },
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "$activeFps FPS",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Icon(
                                imageVector = Icons.Rounded.ArrowDropDown,
                                contentDescription = "عدد الإطارات",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = fpsMenuExpanded,
                        onDismissRequest = { fpsMenuExpanded = false }
                    ) {
                        SUPPORTED_FPS_OPTIONS.forEach { fpsOption ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "$fpsOption FPS",
                                        fontWeight = if (fpsOption == activeFps) FontWeight.Bold else FontWeight.Normal,
                                        color = if (fpsOption == activeFps) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        }
                                    )
                                },
                                onClick = {
                                    fpsMenuExpanded = false
                                    viewModel.setClipFps(fpsOption)
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                // + Keyframe
                FilledTonalButton(
                    onClick = { viewModel.insertKeyframe() },
                    enabled = state.selectedNodeId != null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "إطار مفتاحي",
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                // - Keyframe
                OutlinedButton(
                    onClick = { viewModel.deleteKeyframe() },
                    enabled = state.selectedNodeId != null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "إطار مفتاحي",
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                // Auto-Key toggle chip
                FilterChip(
                    selected = state.autoKey,
                    onClick = { viewModel.toggleAutoKey() },
                    label = {
                        Text(
                            text = "تسجيل تلقائي",
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.FiberManualRecord,
                            contentDescription = null,
                            tint = if (state.autoKey) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(10.dp)
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f),
                        selectedLabelColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    modifier = Modifier.height(28.dp)
                )

                // Active clip name badge
                if (activeClip != null) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest
                    ) {
                        Text(
                            text = activeClip.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Dope-Sheet Canvas with keyframe diamond markers & direct touch scrubbing
            val trackBg = MaterialTheme.colorScheme.surfaceContainerLowest
            val laneAltBg = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.55f)
            val tickMinorColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            val tickMajorColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.75f)
            val selectedDiamondColor = MaterialTheme.colorScheme.primary
            val otherDiamondColor = MaterialTheme.colorScheme.secondary
            val diamondStrokeColor = MaterialTheme.colorScheme.surface
            val playheadColor = MaterialTheme.colorScheme.tertiary

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(trackBg)
                    .pointerInput(totalFrames) {
                        detectTapGestures { offset ->
                            val padX = 12.dp.toPx()
                            val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
                            val frac = ((offset.x - padX) / usableW).coerceIn(0f, 1f)
                            viewModel.setFrame((frac * totalFrames).roundToInt().toFloat())
                        }
                    }
                    .pointerInput(totalFrames) {
                        detectHorizontalDragGestures { change, _ ->
                            change.consume()
                            val padX = 12.dp.toPx()
                            val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
                            val frac = ((change.position.x - padX) / usableW).coerceIn(0f, 1f)
                            viewModel.setFrame(frac * totalFrames)
                        }
                    }
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val padX = 12.dp.toPx()
                    val usableWidth = (size.width - padX * 2f).coerceAtLeast(1f)
                    val rulerHeight = 12.dp.toPx()
                    val sheetTop = rulerHeight
                    val sheetHeight = (size.height - sheetTop).coerceAtLeast(1f)

                    // Alternating dope-sheet lane bands
                    val laneHeight = sheetHeight / laneCount.toFloat()
                    for (lane in 0 until laneCount) {
                        if (lane % 2 == 1) {
                            drawRect(
                                color = laneAltBg,
                                topLeft = Offset(0f, sheetTop + lane * laneHeight),
                                size = Size(size.width, laneHeight)
                            )
                        }
                    }

                    // Divider between ruler and tracks
                    drawLine(
                        color = tickMajorColor,
                        start = Offset(0f, sheetTop),
                        end = Offset(size.width, sheetTop),
                        strokeWidth = 1.dp.toPx()
                    )

                    // Ruler ticks
                    val majorStep = when {
                        totalFrames <= 30 -> 5
                        totalFrames <= 120 -> 10
                        else -> 30
                    }
                    val minorStep = (majorStep / 5).coerceAtLeast(1)

                    for (f in 0..totalFrames step minorStep) {
                        val x = padX + (f.toFloat() / totalFrames.toFloat()) * usableWidth
                        val isMajor = f % majorStep == 0
                        drawLine(
                            color = if (isMajor) tickMajorColor else tickMinorColor,
                            start = Offset(x, if (isMajor) 2.dp.toPx() else 6.dp.toPx()),
                            end = Offset(x, sheetTop),
                            strokeWidth = if (isMajor) 1.5.dp.toPx() else 1.dp.toPx()
                        )
                        if (isMajor) {
                            drawLine(
                                color = tickMinorColor.copy(alpha = 0.25f),
                                start = Offset(x, sheetTop),
                                end = Offset(x, size.height),
                                strokeWidth = 1.dp.toPx()
                            )
                        }
                    }

                    // Keyframe diamond markers
                    val diamondRadius = 5.dp.toPx()
                    for (marker in markers) {
                        val x = padX + (marker.frame.toFloat() / totalFrames.toFloat()) * usableWidth
                        val clampedLane = marker.laneIndex.coerceIn(0, laneCount - 1)
                        val y = sheetTop + (clampedLane + 0.5f) * laneHeight
                        val fillColor = if (marker.isSelectedNode) selectedDiamondColor else otherDiamondColor
                        val isOnPlayhead = marker.frame == currentFrameInt

                        drawKeyframeDiamond(
                            center = Offset(x, y),
                            radius = if (isOnPlayhead) diamondRadius * 1.18f else diamondRadius,
                            fillColor = fillColor,
                            strokeColor = if (isOnPlayhead) playheadColor else diamondStrokeColor,
                            strokeWidthPx = if (isOnPlayhead) 2.dp.toPx() else 1.dp.toPx()
                        )
                    }

                    // Playhead line + top handle triangle
                    val playheadX = padX + (clampedFrameFloat / totalFrames.toFloat()) * usableWidth
                    drawLine(
                        color = playheadColor,
                        start = Offset(playheadX, 0f),
                        end = Offset(playheadX, size.height),
                        strokeWidth = 2.dp.toPx()
                    )

                    val triHalf = 5.dp.toPx()
                    val triHeight = 8.dp.toPx()
                    val handlePath = Path().apply {
                        moveTo(playheadX - triHalf, 0f)
                        lineTo(playheadX + triHalf, 0f)
                        lineTo(playheadX, triHeight)
                        close()
                    }
                    drawPath(path = handlePath, color = playheadColor)
                }
            }

            // Interactive frame scrubber slider
            Slider(
                value = clampedFrameFloat,
                onValueChange = { newFrame ->
                    viewModel.setFrame(newFrame.coerceIn(0f, totalFrames.toFloat()))
                },
                valueRange = 0f..totalFrames.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp)
            )
        }
    }
}

private fun DrawScope.drawKeyframeDiamond(
    center: Offset,
    radius: Float,
    fillColor: Color,
    strokeColor: Color,
    strokeWidthPx: Float
) {
    val diamond = Path().apply {
        moveTo(center.x, center.y - radius)
        lineTo(center.x + radius, center.y)
        lineTo(center.x, center.y + radius)
        lineTo(center.x - radius, center.y)
        close()
    }
    drawPath(path = diamond, color = fillColor)
    drawPath(
        path = diamond,
        color = strokeColor,
        style = Stroke(width = strokeWidthPx)
    )
}
