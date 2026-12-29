package com.logosforgestudios.romodel.ui.settings

import android.app.ActivityManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DisplaySettings
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.logosforgestudios.romodel.engine.scene.FilamentQuality
import com.logosforgestudios.romodel.engine.scene.FilamentShadowType
import com.logosforgestudios.romodel.engine.scene.RenderEngine
import com.logosforgestudios.romodel.engine.scene.StudioSettings
import com.logosforgestudios.romodel.engine.scene.ThemePreset
import com.logosforgestudios.romodel.engine.scene.UnitSystem
import com.logosforgestudios.romodel.nativebridge.NativeMeshEngine
import com.logosforgestudios.romodel.ui.theme.RoModelIcons
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class SettingsCategory(
    val title: String,
    val subtitle: String,
    val icon: ImageVector
) {
    VIDEO_GRAPHICS(
        title = "الفيديو والرسومات",
        subtitle = "المحرك والدقة والإطارات والظلال",
        icon = Icons.Rounded.DisplaySettings
    ),
    VIEWPORT_CONTROLS(
        title = "العرض والتحكم",
        subtitle = "أدوات التحريك والكاميرا والتحديد والمحاذاة",
        icon = Icons.Rounded.Tune
    ),
    APPEARANCE_WORKSPACE(
        title = "المظهر ومساحة العمل",
        subtitle = "المظهر والوحدات والحفظ التلقائي والتراجع",
        icon = Icons.Rounded.Palette
    ),
    SYSTEM_MEMORY(
        title = "النظام والذاكرة",
        subtitle = "الذاكرة والمعالج والشاشة",
        icon = RoModelIcons.RamChip
    )
}

private data class OutlineColorPreset(
    val label: String,
    val hex: Long
)

private val OUTLINE_COLOR_SWATCHES = listOf(
    OutlineColorPreset("أزرق", 0xFF4DA3FFL),
    OutlineColorPreset("سماوي", 0xFF22D3EEL),
    OutlineColorPreset("نعناعي", 0xFF34D399L),
    OutlineColorPreset("بنفسجي", 0xFFA78BFAL),
    OutlineColorPreset("أبيض", 0xFFFFFFFFL)
)

@Composable
fun SettingsScreen(
    settings: StudioSettings,
    onSettingsChanged: (StudioSettings) -> Unit,
    onBack: () -> Unit
) {
    var selectedCategory by remember { mutableStateOf(SettingsCategory.VIDEO_GRAPHICS) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Full-Screen Top Bar
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "رجوع",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Text(
                            text = "إعدادات VORIX Studio",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                        ) {
                            Text(
                                text = selectedCategory.title,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                }
            }

            // Landscape Split: Left Category Navigation Rail (210.dp) | Right Scrollable Detail Pane
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                SettingsCategoryRail(
                    selected = selectedCategory,
                    onSelect = { selectedCategory = it },
                    modifier = Modifier
                        .width(if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 760) 174.dp else 210.dp)
                        .fillMaxHeight()
                )

                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))

                AnimatedContent(
                    targetState = selectedCategory,
                    transitionSpec = {
                        fadeIn(animationSpec = tween(160)) togetherWith fadeOut(animationSpec = tween(120))
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    label = "settingsCategoryDetail"
                ) { category ->
                    when (category) {
                        SettingsCategory.VIDEO_GRAPHICS -> VideoGraphicsPane(
                            settings = settings,
                            onSettingsChanged = onSettingsChanged
                        )

                        SettingsCategory.VIEWPORT_CONTROLS -> ViewportControlsPane(
                            settings = settings,
                            onSettingsChanged = onSettingsChanged
                        )

                        SettingsCategory.APPEARANCE_WORKSPACE -> AppearanceWorkspacePane(
                            settings = settings,
                            onSettingsChanged = onSettingsChanged
                        )

                        SettingsCategory.SYSTEM_MEMORY -> SystemMemoryPane()
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCategoryRail(
    selected: SettingsCategory,
    onSelect: (SettingsCategory) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "الأقسام",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )

            SettingsCategory.entries.forEach { category ->
                val isSelected = category == selected
                val containerColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        Color.Transparent
                    },
                    label = "catRailBg"
                )
                val contentColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    label = "catRailFg"
                )

                Surface(
                    onClick = { onSelect(category) },
                    shape = RoundedCornerShape(14.dp),
                    color = containerColor,
                    border = if (isSelected) {
                        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = category.icon,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = category.title,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = category.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = contentColor.copy(alpha = 0.9f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
// 1. VIDEO & GRAPHICS
// ============================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VideoGraphicsPane(
    settings: StudioSettings,
    onSettingsChanged: (StudioSettings) -> Unit
) {
    val context = LocalContext.current
    val dm = context.resources.displayMetrics
    val scaledW = (dm.widthPixels * settings.renderScale).roundToInt().coerceAtLeast(1)
    val scaledH = (dm.heightPixels * settings.renderScale).roundToInt().coerceAtLeast(1)

    val backendOptions = remember {
        listOf(
            RenderEngine.FILAMENT_AUTO to "Auto (Vulkan → GLES)",
            RenderEngine.FILAMENT_VULKAN to "Vulkan",
            RenderEngine.FILAMENT_OPENGL to "OpenGL ES 3.0"
        )
    }
    val resolutionOptions = remember {
        listOf(
            0.50f to "50%",
            0.75f to "75%",
            1.00f to "100% Native"
        )
    }
    val fpsOptions = remember {
        listOf(
            0 to "بلا حد",
            120 to "120 FPS",
            90 to "90 FPS",
            60 to "60 FPS"
        )
    }
    val qualityOptions = remember {
        listOf(
            FilamentQuality.LOW to "منخفض",
            FilamentQuality.MEDIUM to "متوسط",
            FilamentQuality.HIGH to "عالي",
            FilamentQuality.ULTRA to "فائق"
        )
    }
    val shadowTypeOptions = remember {
        listOf(
            FilamentShadowType.PCF to "PCF",
            FilamentShadowType.VSM to "VSM",
            FilamentShadowType.DPCF to "DPCF",
            FilamentShadowType.PCSS to "PCSS"
        )
    }
    val shadowMapOptions = remember {
        listOf(
            512 to "512",
            1024 to "1024",
            2048 to "2048",
            4096 to "4096 Ultra"
        )
    }
    val msaaOptions = remember {
        listOf(
            0 to "متوقف",
            2 to "2x",
            4 to "4x"
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SettingsPaneHeader(
            title = "الفيديو والرسومات",
            subtitle = "إعداد محرك الرسم ودقة العرض وعدد الإطارات."
        )

        // Live Engine Status Banner + 1-Tap Studio Quality Presets
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Google Filament",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${scaledW}×${scaledH} • ${settings.shadowMapSize}px ${settings.shadowType.name} • ${if (settings.targetFps == 0) "Max Hz" else "${settings.targetFps} FPS"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primary
                    ) {
                        Text(
                            text = when (settings.renderEngine) {
                                RenderEngine.FILAMENT_VULKAN -> "VULKAN"
                                RenderEngine.FILAMENT_OPENGL -> "GLES 3.0"
                                RenderEngine.FILAMENT_AUTO -> "AUTO GPU"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val quickPresets = listOf(
                        "الأداء" to { s: StudioSettings ->
                            s.copy(renderScale = 0.75f, shadowMapSize = 1024, shadowType = FilamentShadowType.PCF, aoQuality = FilamentQuality.LOW, hdrQuality = FilamentQuality.MEDIUM, msaaSamples = 0, fxaaEnabled = true, ssrEnabled = false)
                        },
                        "متوازن" to { s: StudioSettings ->
                            s.copy(renderScale = 1.0f, shadowMapSize = 2048, shadowType = FilamentShadowType.DPCF, aoQuality = FilamentQuality.MEDIUM, hdrQuality = FilamentQuality.HIGH, msaaSamples = 0, fxaaEnabled = true, ssrEnabled = false)
                        },
                        "جودة عالية" to { s: StudioSettings ->
                            s.copy(renderScale = 1.0f, shadowMapSize = 2048, shadowType = FilamentShadowType.PCSS, aoQuality = FilamentQuality.HIGH, hdrQuality = FilamentQuality.HIGH, msaaSamples = 2, fxaaEnabled = true, ssrEnabled = true)
                        },
                        "Ultra 4K" to { s: StudioSettings ->
                            s.copy(renderScale = 1.0f, shadowMapSize = 4096, shadowType = FilamentShadowType.PCSS, aoQuality = FilamentQuality.ULTRA, hdrQuality = FilamentQuality.ULTRA, msaaSamples = 4, fxaaEnabled = true, ssrEnabled = true)
                        }
                    )
                    quickPresets.forEach { (presetName, applier) ->
                        val active = applier(settings) == settings
                        Surface(
                            onClick = { onSettingsChanged(applier(settings)) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, if (active) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.height(46.dp).padding(horizontal = 4.dp)
                            ) {
                                Text(
                                    text = if (active) "✓ " + presetName else presetName,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        // Graphics Backend
        SettingsCard(
            title = "محرك الرسومات",
            subtitle = "اختر طريقة تشغيل معالج الرسومات."
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                backendOptions.forEach { (engine, label) ->
                    val apiIcon = when (engine) {
                        RenderEngine.FILAMENT_VULKAN -> RoModelIcons.Vulkan
                        RenderEngine.FILAMENT_OPENGL -> RoModelIcons.OpenGlEs
                        RenderEngine.FILAMENT_AUTO -> RoModelIcons.AutoGpu
                    }
                    SettingsChoiceChip(
                        label = label,
                        selected = settings.renderEngine == engine,
                        onClick = { onSettingsChanged(settings.copy(renderEngine = engine)) },
                        icon = apiIcon
                    )
                }
            }
        }

        // Render Resolution Scale
        SettingsCard(
            title = "مقياس دقة العرض",
            subtitle = "دقة العرض: $scaledW × $scaledH (الأصلية: ${dm.widthPixels} × ${dm.heightPixels})"
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                resolutionOptions.forEach { (scale, label) ->
                    val isSelected = abs(settings.renderScale - scale) < 0.05f
                    val previewW = (dm.widthPixels * scale).roundToInt()
                    val previewH = (dm.heightPixels * scale).roundToInt()
                    SettingsChoiceChip(
                        label = "$label ($previewW × $previewH)",
                        selected = isSelected,
                        onClick = { onSettingsChanged(settings.copy(renderScale = scale)) },
                        icon = RoModelIcons.Resolution
                    )
                }
            }
        }

        // Frame Rate Target
        SettingsCard(
            title = "عدد الإطارات المطلوب",
            subtitle = "حدد عدد الإطارات أو اتركه بأقصى سرعة للشاشة."
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                fpsOptions.forEach { (fps, label) ->
                    SettingsChoiceChip(
                        label = label,
                        selected = settings.targetFps == fps,
                        onClick = { onSettingsChanged(settings.copy(targetFps = fps)) }
                    )
                }
            }
        }

        // HDR Color Buffer Quality
        SettingsCard(
            title = "جودة ألوان HDR",
            subtitle = "دقة الألوان المستخدمة في الإضاءة والمؤثرات."
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                qualityOptions.forEach { (quality, label) ->
                    SettingsChoiceChip(
                        label = label,
                        selected = settings.hdrQuality == quality,
                        onClick = { onSettingsChanged(settings.copy(hdrQuality = quality)) }
                    )
                }
            }
        }

        // Shadows
        SettingsCard(
            title = "الظلال",
            subtitle = "إعداد نوع الظلال ودقتها."
        ) {
            Text(
                text = "نوع الظل",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                shadowTypeOptions.forEach { (type, label) ->
                    SettingsChoiceChip(
                        label = label,
                        selected = settings.shadowType == type,
                        onClick = { onSettingsChanged(settings.copy(shadowType = type)) }
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            Text(
                text = "دقة خريطة الظل",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                shadowMapOptions.forEach { (size, label) ->
                    SettingsChoiceChip(
                        label = label,
                        selected = settings.shadowMapSize == size,
                        onClick = { onSettingsChanged(settings.copy(shadowMapSize = size)) },
                        icon = RoModelIcons.ShadowMap
                    )
                }
            }
        }

        // Anti-Aliasing & Post-Pipeline
        SettingsCard(
            title = "تنعيم الحواف",
            subtitle = "التحكم بطرق تنعيم الحواف."
        ) {
            Text(
                text = "MSAA",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                msaaOptions.forEach { (samples, label) ->
                    SettingsChoiceChip(
                        label = label,
                        selected = settings.msaaSamples == samples,
                        onClick = { onSettingsChanged(settings.copy(msaaSamples = samples)) }
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            SettingsInlineToggleRow(
                title = "FXAA",
                subtitle = "تنعيم سريع للحواف الحادة",
                checked = settings.fxaaEnabled,
                onCheckedChange = { checked -> onSettingsChanged(settings.copy(fxaaEnabled = checked)) }
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            SettingsInlineToggleRow(
                title = "تنعيم زمني (TAA)",
                subtitle = "تنعيم الحواف بالاعتماد على الإطارات السابقة",
                checked = settings.taaEnabled,
                onCheckedChange = { checked -> onSettingsChanged(settings.copy(taaEnabled = checked)) }
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            SettingsInlineToggleRow(
                title = "التمويه الزمني",
                subtitle = "تقليل خطوط التدرج في الخلفيات",
                checked = settings.ditheringEnabled,
                onCheckedChange = { checked -> onSettingsChanged(settings.copy(ditheringEnabled = checked)) }
            )
        }

        // Ambient Occlusion & Reflections
        SettingsCard(
            title = "ظلال الزوايا والانعكاسات",
            subtitle = "جودة ظلال الزوايا والانعكاسات وتحسين الأداء."
        ) {
            Text(
                text = "جودة ظلال الزوايا",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                qualityOptions.forEach { (quality, label) ->
                    SettingsChoiceChip(
                        label = label,
                        selected = settings.aoQuality == quality,
                        onClick = { onSettingsChanged(settings.copy(aoQuality = quality)) }
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            SettingsInlineToggleRow(
                title = "الانعكاسات (SSR)",
                subtitle = "تفعيل الانعكاسات اللامعة على المواد",
                checked = settings.ssrEnabled,
                onCheckedChange = { checked -> onSettingsChanged(settings.copy(ssrEnabled = checked)) }
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            SettingsInlineToggleRow(
                title = "هامش الحواف",
                subtitle = "رسم هامش إضافي لتقليل عيوب أطراف الشاشة",
                checked = settings.guardBandEnabled,
                onCheckedChange = { checked -> onSettingsChanged(settings.copy(guardBandEnabled = checked)) }
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            SettingsInlineToggleRow(
                title = "إخفاء ما خارج الكاميرا",
                subtitle = "عدم رسم المجسمات خارج مجال الكاميرا",
                checked = settings.frustumCullingEnabled,
                onCheckedChange = { checked -> onSettingsChanged(settings.copy(frustumCullingEnabled = checked)) }
            )
        }

        // Show Live FPS & Stats Overlay
        SettingsToggleCard(
            title = "عرض الإطارات والإحصائيات",
            subtitle = "عرض عدد الإطارات والنقاط والمثلثات فوق المشهد.",
            checked = settings.showStatsOverlay,
            onCheckedChange = { checked ->
                onSettingsChanged(settings.copy(showStatsOverlay = checked))
            }
        )
    }
}

// ============================================================================
// 2. VIEWPORT & CONTROLS
// ============================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ViewportControlsPane(
    settings: StudioSettings,
    onSettingsChanged: (StudioSettings) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SettingsPaneHeader(
            title = "العرض والتحكم",
            subtitle = "ضبط حساسية اللمس وشكل التحديد والمحاذاة."
        )

        // Sensitivity Card
        SettingsCard(
            title = "حساسية اللمس والكاميرا",
            subtitle = "ضبط سرعة أدوات التحريك ودوران الكاميرا."
        ) {
            SettingsSliderRow(
                label = "حساسية أدوات التحريك",
                value = settings.gizmoSensitivity.coerceIn(0.25f, 2.5f),
                valueRange = 0.25f..2.5f,
                valueText = String.format(Locale.US, "%.2fx", settings.gizmoSensitivity),
                onValueChange = { v -> onSettingsChanged(settings.copy(gizmoSensitivity = v)) }
            )
            SettingsSliderRow(
                label = "حساسية دوران الكاميرا",
                value = settings.orbitSensitivity.coerceIn(0.25f, 2.5f),
                valueRange = 0.25f..2.5f,
                valueText = String.format(Locale.US, "%.2fx", settings.orbitSensitivity),
                onValueChange = { v -> onSettingsChanged(settings.copy(orbitSensitivity = v)) }
            )
        }

        // Selection Outline Card
        SettingsCard(
            title = "إطار التحديد",
            subtitle = "لون وسماكة الإطار حول المجسم المحدد."
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OUTLINE_COLOR_SWATCHES.forEach { swatch ->
                    val selected = settings.outlineColorHex == swatch.hex
                    val swatchColor = Color(swatch.hex)
                    Surface(
                        onClick = { onSettingsChanged(settings.copy(outlineColorHex = swatch.hex)) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        border = BorderStroke(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor)
                                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = if (swatch.hex == 0xFFFFFFFFL) Color.Black else Color.White,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                            Text(
                                text = swatch.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            SettingsSliderRow(
                label = "سماكة الإطار",
                value = settings.outlineThickness.coerceIn(0.5f, 2.5f),
                valueRange = 0.5f..2.5f,
                valueText = String.format(Locale.US, "%.2fx", settings.outlineThickness),
                onValueChange = { v -> onSettingsChanged(settings.copy(outlineThickness = v)) }
            )
        }

        // Grid & Snapping Card
        SettingsCard(
            title = "الشبكة والمحاذاة",
            subtitle = "إظهار شبكة الأرضية ودقة المحاذاة."
        ) {
            SettingsInlineToggleRow(
                title = "إظهار شبكة الأرضية",
                subtitle = "رسم شبكة مرجعية على الأرض",
                checked = settings.showGrid,
                onCheckedChange = { checked -> onSettingsChanged(settings.copy(showGrid = checked)) }
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            SettingsInlineToggleRow(
                title = "المحاذاة للشبكة",
                subtitle = "التحريك والتدوير بخطوات ثابتة",
                checked = settings.snapToGrid,
                onCheckedChange = { checked -> onSettingsChanged(settings.copy(snapToGrid = checked)) }
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            SettingsSliderRow(
                label = "خطوة الشبكة",
                value = settings.gridStep.coerceIn(0.1f, 2.0f),
                valueRange = 0.1f..2.0f,
                valueText = String.format(Locale.US, "%.2f", settings.gridStep),
                onValueChange = { v ->
                    val quantized = (v * 20f).roundToInt() / 20f
                    onSettingsChanged(settings.copy(gridStep = quantized.coerceIn(0.1f, 2.0f)))
                }
            )
            SettingsSliderRow(
                label = "خطوة الزاوية",
                value = settings.angleSnapDeg.coerceIn(5f, 45f),
                valueRange = 5f..45f,
                valueText = "${settings.angleSnapDeg.roundToInt()}°",
                onValueChange = { v ->
                    val snapped = ((v / 5f).roundToInt() * 5).coerceIn(5, 45).toFloat()
                    onSettingsChanged(settings.copy(angleSnapDeg = snapped))
                }
            )
        }
    }
}

// ============================================================================
// 3. APPEARANCE & WORKSPACE
// ============================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceWorkspacePane(
    settings: StudioSettings,
    onSettingsChanged: (StudioSettings) -> Unit
) {
    val themeOptions = remember {
        listOf(
            ThemePreset.DYNAMIC_MATERIAL_YOU to "Material You",
            ThemePreset.STUDIO_DARK to "داكن",
            ThemePreset.AMOLED_DARK to "AMOLED Dark"
        )
    }
    val unitOptions = remember {
        listOf(
            UnitSystem.METERS to "أمتار",
            UnitSystem.STUDS to "ستَدز"
        )
    }
    val autosaveOptions = remember {
        listOf(
            0 to "متوقف",
            30 to "30s",
            60 to "دقيقة",
            120 to "دقيقتان",
            300 to "5 دقائق"
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SettingsPaneHeader(
            title = "المظهر ومساحة العمل",
            subtitle = "تخصيص الألوان والوحدات والحفظ التلقائي والتراجع."
        )

        // Visual 3-Card Theme Selector
        SettingsCard(
            title = "المظهر والألوان",
            subtitle = "اختر ألوان التطبيق."
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val themeCards = listOf(
                    Triple(ThemePreset.DYNAMIC_MATERIAL_YOU, "Material You", "ألوان خلفية الهاتف (الافتراضي)"),
                    Triple(ThemePreset.STUDIO_DARK, "داكن", "مساحة عمل رمادية"),
                    Triple(ThemePreset.AMOLED_DARK, "أسود AMOLED", "أسود تام")
                )
                val swatches = listOf(
                    listOf(Color(0xFF8AB4F8), Color(0xFF1F2430), Color(0xFFA8C7FA)),
                    listOf(Color(0xFF5C8DF6), Color(0xFF17191E), Color(0xFF90A4AE)),
                    listOf(Color(0xFF64B5F6), Color(0xFF000000), Color(0xFF121212))
                )
                themeCards.forEachIndexed { idx, (preset, label, desc) ->
                    val selected = settings.themePreset == preset
                    Surface(
                        onClick = { onSettingsChanged(settings.copy(themePreset = preset)) },
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            if (selected) 2.dp else 1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                swatches[idx].forEach { c ->
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(CircleShape)
                                            .background(c)
                                    )
                                }
                            }
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = desc,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2
                            )
                        }
                    }
                }
            }
        }

        // Default Units
        SettingsCard(
            title = "وحدة القياس",
            subtitle = "وحدة القياس للمشاهد الجديدة."
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                unitOptions.forEach { (unit, label) ->
                    SettingsChoiceChip(
                        label = label,
                        selected = settings.unitSystem == unit,
                        onClick = { onSettingsChanged(settings.copy(unitSystem = unit)) }
                    )
                }
            }
        }

        // Autosave Interval
        SettingsCard(
            title = "فترة الحفظ التلقائي",
            subtitle = "حفظ التعديلات تلقائيًا في الخلفية."
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                autosaveOptions.forEach { (sec, label) ->
                    SettingsChoiceChip(
                        label = label,
                        selected = settings.autosaveIntervalSec == sec,
                        onClick = { onSettingsChanged(settings.copy(autosaveIntervalSec = sec)) }
                    )
                }
            }
        }

        // Undo History Limit
        SettingsCard(
            title = "حد التراجع",
            subtitle = "أقصى عدد خطوات يمكن التراجع عنها."
        ) {
            SettingsSliderRow(
                label = "أقصى خطوات التراجع",
                value = settings.undoHistoryLimit.coerceIn(10, 200).toFloat(),
                valueRange = 10f..200f,
                valueText = "الخطوات: ${settings.undoHistoryLimit}",
                onValueChange = { v ->
                    val rounded = ((v / 10f).roundToInt() * 10).coerceIn(10, 200)
                    onSettingsChanged(settings.copy(undoHistoryLimit = rounded))
                }
            )
        }
    }
}

// ============================================================================
// 4. SYSTEM & MEMORY
// ============================================================================

private data class MemorySnapshot(
    val appHeapUsedMb: Float,
    val appHeapMaxMb: Float,
    val deviceRamUsedGb: Float,
    val deviceRamTotalGb: Float,
    val lowMemory: Boolean
)

private fun readMemorySnapshot(context: Context): MemorySnapshot {
    val runtime = Runtime.getRuntime()
    val usedBytes = (runtime.totalMemory() - runtime.freeMemory()).coerceAtLeast(0L)
    val maxBytes = runtime.maxMemory().coerceAtLeast(1L)
    val appHeapUsedMb = usedBytes / (1024f * 1024f)
    val appHeapMaxMb = maxBytes / (1024f * 1024f)

    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val memInfo = ActivityManager.MemoryInfo()
    am?.getMemoryInfo(memInfo)
    val totalGb = memInfo.totalMem / (1024f * 1024f * 1024f)
    val availGb = memInfo.availMem / (1024f * 1024f * 1024f)
    val usedGb = (totalGb - availGb).coerceAtLeast(0f)

    return MemorySnapshot(
        appHeapUsedMb = appHeapUsedMb,
        appHeapMaxMb = appHeapMaxMb,
        deviceRamUsedGb = usedGb,
        deviceRamTotalGb = totalGb,
        lowMemory = memInfo.lowMemory
    )
}

@Composable
private fun SystemMemoryPane() {
    val context = LocalContext.current
    val dm = context.resources.displayMetrics
    var refreshTick by remember { mutableIntStateOf(0) }
    var snapshot by remember { mutableStateOf(readMemorySnapshot(context)) }
    val engineInfo = remember { NativeMeshEngine.getEngineInfo() }

    LaunchedEffect(refreshTick) {
        snapshot = readMemorySnapshot(context)
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(2000L)
            snapshot = readMemorySnapshot(context)
        }
    }

    val heapProgress = (snapshot.appHeapUsedMb / snapshot.appHeapMaxMb.coerceAtLeast(1f)).coerceIn(0f, 1f)
    val ramProgress = if (snapshot.deviceRamTotalGb > 0f) {
        (snapshot.deviceRamUsedGb / snapshot.deviceRamTotalGb).coerceIn(0f, 1f)
    } else {
        0f
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SettingsPaneHeader(
            title = "النظام والذاكرة",
            subtitle = "استهلاك الذاكرة وحالة المحرك ومعلومات الشاشة."
        )

        // Memory Consumption Monitor
        SettingsCard(
            title = "مراقب الذاكرة",
            subtitle = if (snapshot.lowMemory) {
                "الذاكرة المتاحة قليلة، يُفضّل تفريغها."
            } else {
                "استهلاك الذاكرة (يتحدث كل ثانيتين)."
            }
        ) {
            // App Heap Bar
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ذاكرة التطبيق",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "%.1f MB / %.0f MB (%d%%)",
                            snapshot.appHeapUsedMb,
                            snapshot.appHeapMaxMb,
                            (heapProgress * 100f).roundToInt()
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                LinearProgressIndicator(
                    progress = { heapProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = if (heapProgress > 0.85f) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    strokeCap = StrokeCap.Round
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Device RAM Bar
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ذاكرة الجهاز",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "%.2f GB / %.2f GB (%d%%)",
                            snapshot.deviceRamUsedGb,
                            snapshot.deviceRamTotalGb,
                            (ramProgress * 100f).roundToInt()
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
                LinearProgressIndicator(
                    progress = { ramProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = if (ramProgress > 0.88f) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.tertiary
                    },
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    strokeCap = StrokeCap.Round
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = {
                        System.gc()
                        refreshTick++
                    },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CleaningServices,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "تحديث / تفريغ الذاكرة",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                IconButton(
                    onClick = { refreshTick++ },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "تحديث الإحصائيات",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Native C++17 Core Info
        SettingsCard(
            title = "النواة C++17",
            subtitle = if (NativeMeshEngine.isNativeLoaded) {
                "مكتبة المجسمات محملة وتعمل."
            } else {
                "يعمل المحرك البديل."
            }
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = engineInfo,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        // Screen Display Metrics
        SettingsCard(
            title = "معلومات الشاشة",
            subtitle = "أبعاد الشاشة وكثافة البكسل."
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "الدقة والكثافة",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${dm.widthPixels} × ${dm.heightPixels} px @ ${dm.densityDpi} dpi",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "معامل الكثافة",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = String.format(Locale.US, "%.2fx", dm.density),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

// ============================================================================
// SHARED MATERIAL YOU SETTINGS COMPONENTS
// ============================================================================

@Composable
private fun SettingsPaneHeader(
    title: String,
    subtitle: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            content()
        }
    }
}

@Composable
private fun SettingsChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    icon: ImageVector? = null
) {
    val leadIcon = icon ?: if (selected) Icons.Rounded.Check else null
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        },
        leadingIcon = if (leadIcon != null) {
            {
                Icon(
                    imageVector = leadIcon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            }
        } else {
            null
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
        )
    )
}

@Composable
private fun SettingsToggleCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable { onCheckedChange(!checked) }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange
            )
        }
    }
}

@Composable
private fun SettingsInlineToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun SettingsSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueText: String,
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
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}
