package com.logosforgestudios.romodel.ui.studio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AddBox
import androidx.compose.material.icons.rounded.Architecture
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.ChangeHistory
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.CropDin
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.DonutLarge
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Hexagon
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LinearScale
import androidx.compose.material.icons.rounded.Medication
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SignalCellular4Bar
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stairs
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.logosforgestudios.romodel.engine.scene.RenderEngine
import com.logosforgestudios.romodel.engine.scene.StudioSettings
import com.logosforgestudios.romodel.engine.scene.ThemePreset
import com.logosforgestudios.romodel.engine.scene.UnitSystem
import java.util.Locale
import kotlin.math.roundToInt

internal enum class ObjectCategory(val label: String) {
    ALL("الكل"),
    PRIMITIVES("أشكال أساسية"),
    CUSTOM_PARTS("أجزاء مخصصة"),
    LIGHTS("أضواء"),
    RIGS("هياكل")
}

internal data class AddableObjectSpec(
    val typeId: String,
    val displayName: String,
    val subtitle: String,
    val category: ObjectCategory,
    val icon: ImageVector
)

private val ADDABLE_OBJECTS: List<AddableObjectSpec> = listOf(
    // Primitives
    AddableObjectSpec("Cube", "مكعب", "مكعب بستة أوجه", ObjectCategory.PRIMITIVES, Icons.Rounded.ViewInAr),
    AddableObjectSpec("UVSphere", "كرة", "كرة رباعية", ObjectCategory.PRIMITIVES, Icons.Rounded.Public),
    AddableObjectSpec("IcoSphere", "كرة مثلثية", "كرة من مثلثات", ObjectCategory.PRIMITIVES, Icons.Rounded.Hexagon),
    AddableObjectSpec("Cylinder", "أسطوانة", "أسطوانة مغلقة", ObjectCategory.PRIMITIVES, Icons.Rounded.RadioButtonChecked),
    AddableObjectSpec("Cone", "مخروط", "شكل مخروطي", ObjectCategory.PRIMITIVES, Icons.Rounded.ChangeHistory),
    AddableObjectSpec("Torus", "حلقة", "مجسم حلقي", ObjectCategory.PRIMITIVES, Icons.Rounded.DonutLarge),
    AddableObjectSpec("Plane", "سطح", "أرضية مقسمة", ObjectCategory.PRIMITIVES, Icons.Rounded.CropSquare),
    AddableObjectSpec("Capsule", "كبسولة", "شكل حبة دواء", ObjectCategory.PRIMITIVES, Icons.Rounded.Medication),
    AddableObjectSpec("Pyramid", "هرم", "هرم رباعي", ObjectCategory.PRIMITIVES, Icons.Rounded.Category),
    AddableObjectSpec("Terrain", "تضاريس", "أرض بارتفاعات", ObjectCategory.PRIMITIVES, Icons.Rounded.Landscape),
    // Custom Parts
    AddableObjectSpec("Wedge", "إسفين", "منحدر", ObjectCategory.CUSTOM_PARTS, Icons.Rounded.SignalCellular4Bar),
    AddableObjectSpec("CornerWedge", "إسفين زاوية", "منحدر زاوية", ObjectCategory.CUSTOM_PARTS, Icons.Rounded.ChangeHistory),
    AddableObjectSpec("Arch", "قوس", "ممر مقوس", ObjectCategory.CUSTOM_PARTS, Icons.Rounded.Architecture),
    AddableObjectSpec("Stairs", "درج", "سلم بدرجات", ObjectCategory.CUSTOM_PARTS, Icons.Rounded.Stairs),
    AddableObjectSpec("Pipe", "أنبوب", "أنبوب مجوف", ObjectCategory.CUSTOM_PARTS, Icons.Rounded.DonutLarge),
    AddableObjectSpec("Gear", "ترس", "ترس مسنن", ObjectCategory.CUSTOM_PARTS, Icons.Rounded.Settings),
    AddableObjectSpec("HollowBox", "صندوق مجوف", "غرفة / إطار", ObjectCategory.CUSTOM_PARTS, Icons.Rounded.CropDin),
    AddableObjectSpec("EmptyGroup", "مجموعة فارغة", "مجلد عناصر", ObjectCategory.CUSTOM_PARTS, Icons.Rounded.FolderOpen),
    AddableObjectSpec("Camera", "الكاميرا", "كاميرا المشهد", ObjectCategory.CUSTOM_PARTS, Icons.Rounded.Videocam),
    // Lights
    AddableObjectSpec("DirectionalLight", "ضوء موجّه", "ضوء الشمس", ObjectCategory.LIGHTS, Icons.Rounded.WbSunny),
    AddableObjectSpec("PointLight", "ضوء نقطي", "مصباح", ObjectCategory.LIGHTS, Icons.Rounded.Lightbulb),
    AddableObjectSpec("SpotLight", "كشاف", "ضوء مخروطي", ObjectCategory.LIGHTS, Icons.Rounded.FlashlightOn),
    AddableObjectSpec("AreaLight", "ضوء مساحي", "إضاءة استوديو", ObjectCategory.LIGHTS, Icons.Rounded.LightMode),
    AddableObjectSpec("HemisphereLight", "ضوء قبة", "سماء وأرض", ObjectCategory.LIGHTS, Icons.Rounded.WbTwilight),
    // Rigs
    AddableObjectSpec("Bone", "عظمة", "مفصل واحد", ObjectCategory.RIGS, Icons.Rounded.LinearScale),
    AddableObjectSpec("R6Rig", "هيكل R6", "هيكل من 6 أجزاء", ObjectCategory.RIGS, Icons.Rounded.Person),
    AddableObjectSpec("R15Rig", "هيكل R15", "هيكل من 15 جزءًا", ObjectCategory.RIGS, Icons.Rounded.AccessibilityNew)
)

private val CUSTOM_BUILDER_SHAPES: List<String> = listOf(
    "Box",
    "إسفين",
    "CornerWedge",
    "قوس",
    "درج",
    "أنبوب",
    "ترس",
    "HollowBox",
    "أسطوانة",
    "Sphere"
)

internal fun matchingObjects(category: ObjectCategory, query: String): List<AddableObjectSpec> {
    val term = query.trim()
    return ADDABLE_OBJECTS.filter { item ->
        (category == ObjectCategory.ALL || item.category == category) &&
            (term.isEmpty() || item.displayName.contains(term, ignoreCase = true) ||
                item.typeId.contains(term, ignoreCase = true) || item.subtitle.contains(term, ignoreCase = true))
    }
}

@Composable
fun AddObjectDialog(
    onDismiss: () -> Unit,
    onAdd: (String) -> Unit,
    onAddCustomPart: (
        name: String,
        shape: String,
        width: Float,
        height: Float,
        depth: Float,
        segments: Int,
        wallThickness: Float
    ) -> Unit = { _, _, _, _, _, _, _ -> }
) {
    var selectedCategory by remember { mutableStateOf(ObjectCategory.ALL) }
    var isCustomBuilderMode by remember { mutableStateOf(false) }

    var query by remember { mutableStateOf("") }
    val filteredItems = remember(selectedCategory, query) { matchingObjects(selectedCategory, query) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 470.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (isCustomBuilderMode) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.primaryContainer
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isCustomBuilderMode) Icons.Rounded.Build else Icons.Rounded.AddBox,
                                    contentDescription = null,
                                    tint = if (isCustomBuilderMode) {
                                        MaterialTheme.colorScheme.onTertiaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Column {
                            Text(
                                text = if (isCustomBuilderMode) "صانع الأجزاء" else "إضافة مجسم",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (isCustomBuilderMode) {
                                    "حدد الأبعاد والأقسام والسماكة"
                                } else {
                                    "أضف أشكالًا أو أجزاء أو أضواء أو هياكل"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (!isCustomBuilderMode) {
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.secondary),
                            modifier = Modifier.weight(1f),
                            decorationBox = { field ->
                                Row(Modifier.height(44.dp).background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(12.dp))
                                    .padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(19.dp))
                                    Box(Modifier.weight(1f)) {
                                        if (query.isEmpty()) Text("بحث عن عنصر", style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                        field()
                                    }
                                    if (query.isNotEmpty()) IconButton({ query = "" }) {
                                        Icon(Icons.Rounded.Close, "مسح البحث", Modifier.size(18.dp))
                                    }
                                }
                            }
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "إغلاق",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Category filter chips + Custom Builder mode chip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ObjectCategory.entries.forEach { category ->
                        val selected = !isCustomBuilderMode && selectedCategory == category
                        FilterChip(
                            selected = selected,
                            onClick = {
                                isCustomBuilderMode = false
                                selectedCategory = category
                            },
                            label = {
                                Text(
                                    text = category.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.height(42.dp)
                        )
                    }

                    FilterChip(
                        selected = isCustomBuilderMode,
                        onClick = { isCustomBuilderMode = !isCustomBuilderMode },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Build,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                        },
                        label = {
                            Text(
                                text = "مجسم مخصص",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.onTertiaryContainer
                        ),
                        modifier = Modifier.height(42.dp)
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(6.dp))

                if (isCustomBuilderMode) {
                    CustomPartBuilderSection(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                        onCreatePart = { name, shape, width, height, depth, segments, wallThickness ->
                            onAddCustomPart(name, shape, width, height, depth, segments, wallThickness)
                            onDismiss()
                        }
                    )
                } else if (filteredItems.isEmpty()) {
                    Text("لا توجد نتائج في هذا القسم", color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 18.dp))
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 152.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 4.dp)
                    ) {
                        items(filteredItems, key = { it.typeId }) { item ->
                            AddObjectCard(
                                spec = item,
                                onClick = {
                                    onAdd(item.typeId)
                                    onDismiss()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomPartBuilderSection(
    modifier: Modifier = Modifier,
    onCreatePart: (
        name: String,
        shape: String,
        width: Float,
        height: Float,
        depth: Float,
        segments: Int,
        wallThickness: Float
    ) -> Unit
) {
    var selectedShape by remember { mutableStateOf("Box") }
    var partName by remember { mutableStateOf("Custom Box") }
    var width by remember { mutableFloatStateOf(1.5f) }
    var height by remember { mutableFloatStateOf(1.2f) }
    var depth by remember { mutableFloatStateOf(1.5f) }
    var segments by remember { mutableIntStateOf(16) }
    var wallThickness by remember { mutableFloatStateOf(0.15f) }

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Shape selector row
        Text(
            text = "الشكل الأساسي",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CUSTOM_BUILDER_SHAPES.forEach { shape ->
                val selected = selectedShape == shape
                FilterChip(
                    selected = selected,
                    onClick = {
                        val prevAutoName = "Custom $selectedShape"
                        selectedShape = shape
                        if (partName == prevAutoName || partName.isBlank()) {
                            partName = "Custom $shape"
                        }
                    },
                    label = {
                        Text(
                            text = shape,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                    ),
                    modifier = Modifier.height(30.dp)
                )
            }
        }

        // Name + Dimensions in landscape-friendly columns
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = partName,
                    onValueChange = { partName = it },
                    label = { Text("اسم الجزء") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                CompactSliderRow(
                    label = "العرض (X)",
                    valueText = String.format(Locale.US, "%.2f", width),
                    value = width,
                    valueRange = 0.2f..6.0f,
                    onValueChange = { width = it }
                )

                CompactSliderRow(
                    label = "الارتفاع (Y)",
                    valueText = String.format(Locale.US, "%.2f", height),
                    value = height,
                    valueRange = 0.2f..6.0f,
                    onValueChange = { height = it }
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CompactSliderRow(
                    label = "العمق (Z)",
                    valueText = String.format(Locale.US, "%.2f", depth),
                    value = depth,
                    valueRange = 0.2f..6.0f,
                    onValueChange = { depth = it }
                )

                CompactSliderRow(
                    label = "عدد الأقسام",
                    valueText = segments.toString(),
                    value = segments.toFloat(),
                    valueRange = 4f..36f,
                    onValueChange = { segments = it.roundToInt().coerceIn(4, 36) }
                )

                CompactSliderRow(
                    label = "سماكة الجدار",
                    valueText = String.format(Locale.US, "%.2f", wallThickness),
                    value = wallThickness,
                    valueRange = 0.05f..0.6f,
                    onValueChange = { wallThickness = it }
                )
            }
        }

        // Action row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = {
                    selectedShape = "Box"
                    partName = "Custom Box"
                    width = 1.5f
                    height = 1.2f
                    depth = 1.5f
                    segments = 16
                    wallThickness = 0.15f
                }
            ) {
                Text("إعادة ضبط")
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = {
                    val resolvedName = partName.trim().ifEmpty { "Custom $selectedShape" }
                    onCreatePart(
                        resolvedName,
                        selectedShape,
                        width,
                        height,
                        depth,
                        segments,
                        wallThickness
                    )
                },
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AddBox,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("إنشاء الجزء")
            }
        }
    }
}

@Composable
private fun CompactSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
        )
    }
}

@Composable
private fun AddObjectCard(
    spec: AddableObjectSpec,
    onClick: () -> Unit
) {
    val badgeColor = when (spec.category) {
        ObjectCategory.PRIMITIVES -> MaterialTheme.colorScheme.primaryContainer
        ObjectCategory.CUSTOM_PARTS -> MaterialTheme.colorScheme.tertiaryContainer
        ObjectCategory.LIGHTS -> Color(0xFF453321)
        ObjectCategory.RIGS -> Color(0xFF352952)
        ObjectCategory.ALL -> MaterialTheme.colorScheme.primaryContainer
    }
    val badgeTint = when (spec.category) {
        ObjectCategory.PRIMITIVES -> MaterialTheme.colorScheme.onPrimaryContainer
        ObjectCategory.CUSTOM_PARTS -> MaterialTheme.colorScheme.onTertiaryContainer
        ObjectCategory.LIGHTS -> Color(0xFFFFCD83)
        ObjectCategory.RIGS -> Color(0xFFCEB9FF)
        ObjectCategory.ALL -> MaterialTheme.colorScheme.onPrimaryContainer
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.9f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = badgeColor,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = spec.icon,
                        contentDescription = null,
                        tint = badgeTint,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = spec.displayName,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = spec.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private data class OutlineSwatchSpec(
    val hex: Long,
    val label: String
)

private val OUTLINE_SWATCHES: List<OutlineSwatchSpec> = listOf(
    OutlineSwatchSpec(0xFF4DA3FFL, "أزرق"),
    OutlineSwatchSpec(0xFF26C6DAL, "سماوي"),
    OutlineSwatchSpec(0xFF4ADE80L, "نعناعي"),
    OutlineSwatchSpec(0xFFA78BFAL, "بنفسجي"),
    OutlineSwatchSpec(0xFFF8FAFCL, "أبيض")
)

private val FPS_OPTIONS: List<Pair<Int, String>> = listOf(
    0 to "بلا حد",
    120 to "120 FPS",
    90 to "90 FPS",
    60 to "60 FPS"
)

@Composable
fun SettingsDialog(
    settings: StudioSettings,
    onSettingsChanged: (StudioSettings) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.84f)
                .heightIn(max = 390.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Column {
                            Text(
                                text = "إعدادات الاستوديو",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "إعداد الرسم والإطارات والتحكم ومساحة العمل",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "إغلاق",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(10.dp))

                // Scrollable Settings Body
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 1. Render Engine & Frame Rate Target
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SettingsSectionCard(
                            title = "محرك الرسم",
                            icon = Icons.Rounded.Memory,
                            modifier = Modifier.weight(1f)
                        ) {
                            val engineOptions = listOf(
                                RenderEngine.FILAMENT_AUTO to "Auto (Vulkan → GLES)",
                                RenderEngine.FILAMENT_VULKAN to "Vulkan",
                                RenderEngine.FILAMENT_OPENGL to "OpenGL ES 3.0"
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                engineOptions.forEach { (engine, label) ->
                                    FilterChip(
                                        selected = settings.renderEngine == engine,
                                        onClick = {
                                            onSettingsChanged(settings.copy(renderEngine = engine))
                                        },
                                        label = {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                        ),
                                        modifier = Modifier.height(32.dp)
                                    )
                                }
                            }
                        }

                        SettingsSectionCard(
                            title = "عدد الإطارات المطلوب",
                            icon = Icons.Rounded.Speed,
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FPS_OPTIONS.forEach { (fpsValue, label) ->
                                    val selected = settings.targetFps == fpsValue
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            onSettingsChanged(settings.copy(targetFps = fpsValue))
                                        },
                                        label = {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelMedium,
                                                maxLines = 1
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                                        ),
                                        modifier = Modifier.height(32.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 2. Controls Sensitivity & Selection Outline
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SettingsSectionCard(
                            title = "حساسية التحكم",
                            icon = Icons.Rounded.TouchApp,
                            modifier = Modifier.weight(1f)
                        ) {
                            CompactSliderRow(
                                label = "حساسية أدوات التحريك",
                                valueText = String.format(Locale.US, "%.2fx", settings.gizmoSensitivity),
                                value = settings.gizmoSensitivity,
                                valueRange = 0.25f..2.5f,
                                onValueChange = {
                                    onSettingsChanged(settings.copy(gizmoSensitivity = it))
                                }
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            CompactSliderRow(
                                label = "حساسية دوران الكاميرا",
                                valueText = String.format(Locale.US, "%.2fx", settings.orbitSensitivity),
                                value = settings.orbitSensitivity,
                                valueRange = 0.25f..2.5f,
                                onValueChange = {
                                    onSettingsChanged(settings.copy(orbitSensitivity = it))
                                }
                            )
                        }

                        SettingsSectionCard(
                            title = "إطار التحديد",
                            icon = Icons.Rounded.BorderColor,
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OUTLINE_SWATCHES.forEach { swatch ->
                                    val selected = settings.outlineColorHex == swatch.hex
                                    val swatchColor = Color(swatch.hex)
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .background(swatchColor)
                                            .border(
                                                width = if (selected) 2.5.dp else 1.dp,
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.onSurface
                                                } else {
                                                    MaterialTheme.colorScheme.outlineVariant
                                                },
                                                shape = CircleShape
                                            )
                                            .clickable {
                                                onSettingsChanged(settings.copy(outlineColorHex = swatch.hex))
                                            }
                                    ) {
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = swatch.label,
                                                tint = if (swatch.hex == 0xFFF8FAFCL) Color(0xFF111827) else Color.White,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            CompactSliderRow(
                                label = "سماكة الإطار",
                                valueText = String.format(Locale.US, "%.2fx", settings.outlineThickness),
                                value = settings.outlineThickness,
                                valueRange = 0.5f..2.5f,
                                onValueChange = {
                                    onSettingsChanged(settings.copy(outlineThickness = it))
                                }
                            )
                        }
                    }

                    // 3. Appearance & Units + Workspace Snapping & HUD
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SettingsSectionCard(
                            title = "المظهر والوحدات",
                            icon = Icons.Rounded.Palette,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = "المظهر",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val themes = listOf(
                                    ThemePreset.DYNAMIC_MATERIAL_YOU to "Material You",
                                    ThemePreset.STUDIO_DARK to "داكن",
                                    ThemePreset.AMOLED_DARK to "AMOLED Dark"
                                )
                                themes.forEach { (preset, label) ->
                                    FilterChip(
                                        selected = settings.themePreset == preset,
                                        onClick = {
                                            onSettingsChanged(settings.copy(themePreset = preset))
                                        },
                                        label = {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelMedium,
                                                maxLines = 1
                                            )
                                        },
                                        modifier = Modifier.height(30.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            Text(
                                text = "نظام القياس",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = settings.unitSystem == UnitSystem.METERS,
                                    onClick = {
                                        onSettingsChanged(settings.copy(unitSystem = UnitSystem.METERS))
                                    },
                                    label = { Text("أمتار", style = MaterialTheme.typography.labelMedium) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(30.dp)
                                )
                                FilterChip(
                                    selected = settings.unitSystem == UnitSystem.STUDS,
                                    onClick = {
                                        onSettingsChanged(settings.copy(unitSystem = UnitSystem.STUDS))
                                    },
                                    label = { Text("ستَدز", style = MaterialTheme.typography.labelMedium) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(30.dp)
                                )
                            }
                        }

                        SettingsSectionCard(
                            title = "المحاذاة والمعلومات",
                            icon = Icons.Rounded.GridOn,
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "محاذاة للشبكة",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Switch(
                                    checked = settings.snapToGrid,
                                    onCheckedChange = {
                                        onSettingsChanged(settings.copy(snapToGrid = it))
                                    }
                                )
                            }

                            CompactSliderRow(
                                label = "خطوة الشبكة",
                                valueText = String.format(Locale.US, "%.2f", settings.gridStep),
                                value = settings.gridStep,
                                valueRange = 0.1f..2.0f,
                                onValueChange = {
                                    onSettingsChanged(settings.copy(gridStep = it))
                                }
                            )

                            CompactSliderRow(
                                label = "خطوة الزاوية",
                                valueText = "${settings.angleSnapDeg.roundToInt()}°",
                                value = settings.angleSnapDeg,
                                valueRange = 5f..90f,
                                onValueChange = {
                                    onSettingsChanged(settings.copy(angleSnapDeg = it.roundToInt().toFloat()))
                                }
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "إظهار شبكة الأرضية",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Switch(
                                    checked = settings.showGrid,
                                    onCheckedChange = {
                                        onSettingsChanged(settings.copy(showGrid = it))
                                    }
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "عرض عدد الإطارات",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Switch(
                                    checked = settings.showStatsOverlay,
                                    onCheckedChange = {
                                        onSettingsChanged(settings.copy(showStatsOverlay = it))
                                    }
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Button(
                        onClick = onDismiss,
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)
                    ) {
                        Text("تم")
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            content()
        }
    }
}

private data class ExportFormatSpec(
    val formatId: String,
    val extension: String,
    val title: String,
    val description: String,
    val icon: ImageVector
)

private val EXPORT_FORMATS: List<ExportFormatSpec> = listOf(
    ExportFormatSpec(
        formatId = "obj",
        extension = ".OBJ",
        title = "Wavefront OBJ",
        description = "صيغة عامة للمجسمات",
        icon = Icons.Rounded.ViewInAr
    ),
    ExportFormatSpec(
        formatId = "stl",
        extension = ".STL",
        title = "Binary STL",
        description = "للطباعة ثلاثية الأبعاد",
        icon = Icons.Rounded.Print
    ),
    ExportFormatSpec(
        formatId = "glb",
        extension = ".GLB",
        title = "glTF Binary",
        description = "مع المواد وترتيب العناصر",
        icon = Icons.Rounded.AutoAwesomeMosaic
    ),
    ExportFormatSpec(
        formatId = "rbxmx",
        extension = ".RBXMX",
        title = "RuStudio / Roblox XML",
        description = "ملف موديل لـ RuStudio و Roblox",
        icon = Icons.Rounded.Code
    )
)

@Composable
fun ExportRenderDialog(
    onDismiss: () -> Unit,
    onExport: (String) -> Unit,
    onRenderPng: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.72f)
                .heightIn(max = 360.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 20.dp, vertical = 16.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.FileDownload,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Column {
                            Text(
                                text = "التصدير وحفظ الصورة",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "احفظ المجسم أو التقط صورة",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "إغلاق",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Viewport PNG Render hero card
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.CameraAlt,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Column {
                                Text(
                                    text = "حفظ المشهد كصورة PNG",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "يلتقط منظر الكاميرا كصورة",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Button(
                            onClick = {
                                onRenderPng()
                                onDismiss()
                            },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CameraAlt,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("حفظ صورة")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "صيغ تصدير المجسم",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(8.dp))

                // 2x2 grid of export formats
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EXPORT_FORMATS.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowItems.forEach { spec ->
                                ExportFormatCard(
                                    spec = spec,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        onExport(spec.formatId)
                                        onDismiss()
                                    }
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("إغلاق")
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportFormatCard(
    spec: ExportFormatSpec,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                modifier = Modifier.size(34.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = spec.icon,
                        contentDescription = spec.title,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = spec.title,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest
                    ) {
                        Text(
                            text = spec.extension,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                Text(
                    text = spec.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            FilledTonalButton(
                onClick = onClick,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.height(30.dp)
            ) {
                Text("تصدير", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
