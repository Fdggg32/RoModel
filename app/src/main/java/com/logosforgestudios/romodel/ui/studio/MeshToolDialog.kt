package com.logosforgestudios.romodel.ui.studio

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlin.math.roundToInt

internal enum class MeshTool(val title: String, val maximum: Int) {
    LOOP("قطع حلقي", 8),
    BEVEL("شطف الحواف", 12),
    BRIDGE("جسر", 8),
    SUBDIVIDE("تنعيم السطح", 3)
}

@Composable
internal fun MeshToolDialog(
    tool: MeshTool, segments: Int, hasSelection: Boolean, onDismiss: () -> Unit,
    onPreview: (Int, Float) -> Unit
) {
    var count by remember(tool) { mutableIntStateOf(if (tool == MeshTool.BEVEL) segments else 1) }
    var percent by remember(tool) { mutableIntStateOf(if (tool == MeshTool.BEVEL) 15 else 50) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.widthIn(max = 420.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tool.title, style = MaterialTheme.typography.titleLarge)
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    Text(when (tool) {
                        MeshTool.LOOP -> "اختر حافة واحدة. يحرّك الموضع مجموعة القطوع معًا."
                        MeshTool.BEVEL -> if (hasSelection) "الشطف على الحواف المحددة" else "الشطف على جميع الحواف الحادة"
                        MeshTool.BRIDGE -> "اختر وجهين منفصلين أو حافة من كل فتحة في المجسم نفسه."
                        MeshTool.SUBDIVIDE -> "تنعيم المجسم بالكامل باستخدام Catmull–Clark حتى 200 ألف مثلث."
                    }, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(when (tool) {
                            MeshTool.SUBDIVIDE -> "المستويات"
                            MeshTool.LOOP -> "عدد القطوع"
                            else -> "المقاطع"
                        }, Modifier.weight(1f))
                        OutlinedButton({ count-- }, enabled = count > 1) { Text("−") }
                        Text(count.toString(), Modifier.padding(horizontal = 14.dp))
                        OutlinedButton({ count++ }, enabled = count < tool.maximum) { Text("+") }
                    }
                    if (tool == MeshTool.BEVEL || tool == MeshTool.LOOP) {
                        val bevel = tool == MeshTool.BEVEL
                        Text((if (bevel) "العرض من أقصر حافة" else "الموضع") + "  " + percent + "%")
                        Slider(value = percent.toFloat(), onValueChange = { percent = it.roundToInt() },
                            valueRange = if (bevel) 1f..40f else 5f..95f, steps = if (bevel) 38 else 17)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ onPreview(count, percent / 100f) }, Modifier.weight(1f)) { Text("معاينة") }
                    TextButton(onDismiss) { Text("إلغاء") }
                }
            }
        }
    }
}

@Composable
internal fun MeshPreviewBar(
    preview: StudioViewModel.MeshPreview, original: Boolean, wire: Boolean,
    compare: () -> Unit, toggleWire: () -> Unit, cancel: () -> Unit, apply: () -> Unit,
    modifier: Modifier
) {
    RuPanel(modifier) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(if (original) "المجسم الأصلي" else preview.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("مثلثات الناتج " + preview.triangles, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(compare) { Text(if (original) "النتيجة" else "الأصل") }
            TextButton(toggleWire) { Text(if (wire) "تظليل" else "شبكة") }
            OutlinedButton(cancel) { Text("إلغاء") }
            Button(apply, enabled = !original) { Text("تطبيق") }
        }
    }
}
