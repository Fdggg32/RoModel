package com.logosforgestudios.romodel.ui.hub

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import com.logosforgestudios.romodel.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.logosforgestudios.romodel.engine.io.ProjectStorage
import com.logosforgestudios.romodel.engine.scene.ProjectMetadata
import com.logosforgestudios.romodel.engine.scene.StudioSettings
import com.logosforgestudios.romodel.engine.scene.ThemePreset
import com.logosforgestudios.romodel.engine.scene.UnitSystem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

private enum class HubFilter(val label: String) {
    ALL("كل المشاريع"),
    RECENT("الأخيرة")
}

private data class ProjectTemplateSpec(
    val id: String,
    val title: String,
    val subtitle: String,
    val badge: String,
    val icon: ImageVector
)

private val HUB_TEMPLATES: List<ProjectTemplateSpec> = listOf(
    ProjectTemplateSpec(
        id = "Blank",
        title = "فارغ",
        subtitle = "أرضية فارغة مع إضاءة",
        badge = "فارغ",
        icon = Icons.Rounded.CropSquare
    ),
    ProjectTemplateSpec(
        id = "Studio Turntable",
        title = "منصة عرض",
        subtitle = "منصة مع ثلاث إضاءات",
        badge = "عرض",
        icon = Icons.Rounded.ViewInAr
    ),
    ProjectTemplateSpec(
        id = "R6 Character Stage",
        title = "شخصية R6",
        subtitle = "شخصية من 6 أجزاء متحركة",
        badge = "بهيكل",
        icon = Icons.Rounded.AccessibilityNew
    ),
    ProjectTemplateSpec(
        id = "Low-Poly Terrain",
        title = "تضاريس بسيطة",
        subtitle = "أرض قابلة للنحت",
        badge = "نحت",
        icon = Icons.Rounded.Landscape
    )
)

@Composable
fun ProjectHubScreen(
    settings: StudioSettings,
    onOpenProject: (String) -> Unit,
    onSettingsChanged: (StudioSettings) -> Unit,
    onOpenSettings: () -> Unit = {},
    onImportFile: suspend (String, List<android.net.Uri>) -> String
) {
    val context = LocalContext.current
    val compactHub = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 760
    val sidebarWidth = if (compactHub) 152.dp else 176.dp
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var projects by remember { mutableStateOf<List<ProjectMetadata>>(emptyList()) }
    var refreshTrigger by remember { mutableIntStateOf(0) }
    var activeFilter by remember { mutableStateOf(HubFilter.RECENT) }
    var searchQuery by remember { mutableStateOf("") }

    var createDialogTemplate by remember { mutableStateOf<String?>(null) }
    var pendingDeleteProject by remember { mutableStateOf<ProjectMetadata?>(null) }

    LaunchedEffect(refreshTrigger) {
        projects = withContext(Dispatchers.IO) {
            ProjectStorage.listProjects(context)
                .sortedByDescending { it.modifiedAtEpochMs }
        }
    }

    val recentThresholdMs = remember(refreshTrigger) {
        System.currentTimeMillis() - 7L * 24L * 60L * 60L * 1000L
    }

    val recentCount = remember(projects, recentThresholdMs) {
        projects.count { it.modifiedAtEpochMs >= recentThresholdMs }
    }

    val filteredProjects = remember(projects, activeFilter, searchQuery, recentThresholdMs) {
        val base = when (activeFilter) {
            HubFilter.ALL -> projects
            HubFilter.RECENT -> {
                val withinWeek = projects.filter { it.modifiedAtEpochMs >= recentThresholdMs }
                if (withinWeek.isNotEmpty()) withinWeek else projects.take(8)
            }
        }
        val query = searchQuery.trim()
        if (query.isEmpty()) {
            base
        } else {
            base.filter { summary ->
                summary.name.contains(query, ignoreCase = true) ||
                    summary.unitSystem.name.contains(query, ignoreCase = true)
            }
        }
    }

    var showTemplates by remember { mutableStateOf(false) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                try {
                    val id = onImportFile("ملف مستورد " + (projects.size + 1), uris)
                    refreshTrigger++
                    onOpenProject(id)
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    snackbarHostState.showSnackbar("فشل الاستيراد: ${error.message.orEmpty()}")
                }
            }
        }
    }

    Scaffold(
        containerColor = Color(0xFF0C111C),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .background(Color(0xFF121B2A))
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.width(sidebarWidth - 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_romodel_launcher),
                            contentDescription = null,
                            modifier = Modifier.size(34.dp).clip(RoundedCornerShape(9.dp))
                        )
                        Text("VORIX Studio", color = Color.White, fontWeight = FontWeight.Bold,
                            maxLines = 1, fontSize = if (compactHub) 14.sp else 16.sp)
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = {
                            searchQuery = it
                            showTemplates = false
                        },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 13.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Right),
                        cursorBrush = SolidColor(Color(0xFF325BE5)),
                        modifier = Modifier.weight(1f),
                        decorationBox = { field ->
                            Row(
                                modifier = Modifier
                                    .height(44.dp)
                                    .background(Color(0xFF0C111C), RoundedCornerShape(10.dp))
                                    .border(1.dp, Color(0xFF2B3950), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Rounded.Search, contentDescription = null, tint = Color(0xFFB7C6DB), modifier = Modifier.size(17.dp))
                                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                                    if (searchQuery.isEmpty()) {
                                        Text("ابحث عن مشروع...", color = Color(0xFFA1B1C6), fontSize = 13.sp)
                                    }
                                    field()
                                }
                                if (searchQuery.isNotEmpty()) {
                                    RuRoundButton(Icons.Rounded.Close, "مسح البحث") { searchQuery = "" }
                                }
                            }
                        }
                    )
                    RuRoundButton(Icons.Rounded.Refresh, "تحديث") { refreshTrigger++ }
                    RuRoundButton(Icons.Rounded.Settings, "الإعدادات", onOpenSettings)
                    GoogleAccountChip(
                        onMessage = { message -> scope.launch { snackbarHostState.showSnackbar(message) } },
                        onRestored = { refreshTrigger++ }
                    )
                }
                HorizontalDivider(color = Color(0xFF2B3950))

                Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    Column(
                        modifier = Modifier
                            .width(sidebarWidth)
                            .fillMaxHeight()
                            .background(Color(0xFF121B2A))
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        RuSideButton("مشروع جديد", Icons.Rounded.Add, Color(0xFF325BE5)) { createDialogTemplate = "Blank" }
                        Spacer(modifier = Modifier.height(2.dp))
                        RuSideButton("فتح ملف", Icons.Rounded.FileUpload, Color(0xFF233146)) {
                            filePicker.launch(arrayOf("*/*"))
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        RuNavItem("الأخيرة", Icons.Rounded.Schedule, !showTemplates && activeFilter == HubFilter.RECENT) {
                            showTemplates = false
                            activeFilter = HubFilter.RECENT
                        }
                        RuNavItem("القوالب", Icons.Rounded.GridView, showTemplates) { searchQuery = ""; showTemplates = true }
                        RuNavItem("كل المشاريع", Icons.Rounded.FolderOpen, !showTemplates && activeFilter == HubFilter.ALL) {
                            showTemplates = false
                            activeFilter = HubFilter.ALL
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        HorizontalDivider(color = Color(0xFF2B3950))
                        Spacer(modifier = Modifier.height(4.dp))
                        RuSideButton(
                            if (settings.unitSystem == UnitSystem.METERS) "الوحدة: أمتار" else "الوحدة: Studs",
                            Icons.Rounded.Straighten,
                            Color(0xFF233146)
                        ) {
                            val nextUnit = if (settings.unitSystem == UnitSystem.METERS) UnitSystem.STUDS else UnitSystem.METERS
                            onSettingsChanged(settings.copy(unitSystem = nextUnit))
                        }
                    }

                    VerticalDivider(color = Color(0xFF2B3950))

                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = if (compactHub) 144.dp else 160.dp),
                        modifier = Modifier.weight(1f).fillMaxHeight().padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(top = 12.dp, bottom = 20.dp)
                    ) {
                        item(key = "title", span = { GridItemSpan(maxLineSpan) }) {
                            val title = if (showTemplates) "القوالب" else if (activeFilter == HubFilter.RECENT) "المشاريع الأخيرة" else "كل المشاريع"
                            val count = if (showTemplates) HUB_TEMPLATES.size else filteredProjects.size
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = count.toString(),
                                    color = Color(0xFFB7C6DB),
                                    fontSize = 11.sp,
                                    modifier = Modifier
                                        .background(Color(0xFF233146), RoundedCornerShape(20.dp))
                                        .padding(horizontal = 9.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (showTemplates) {
                            items(items = HUB_TEMPLATES, key = { "template_" + it.id }) { spec ->
                                RuCard(title = spec.title, subtitle = spec.subtitle, onClick = { createDialogTemplate = spec.id }) {
                                    ProjectCover(spec.id.hashCode(), emblem = spec.icon)
                                }
                            }
                        } else if (filteredProjects.isEmpty()) {
                            item(key = "hub_empty_state", span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    text = if (projects.isEmpty()) "ما في مشاريع لسا. اضغط \"مشروع جديد\"." else "ما في نتائج للبحث.",
                                    color = Color(0xFFB7C6DB),
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(vertical = 24.dp)
                                )
                            }
                        } else {
                            items(items = filteredProjects, key = { it.id }) { project ->
                                var menuOpen by remember { mutableStateOf(false) }
                                RuCard(
                                    title = project.name,
                                    subtitle = "آخر تعديل " + formatRelativeTime(project.modifiedAtEpochMs),
                                    onClick = { onOpenProject(project.id) },
                                    corner = {
                                        Box {
                                            RuRoundButton(Icons.Rounded.MoreVert, "خيارات") { menuOpen = true }
                                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                                DropdownMenuItem(
                                                    text = { Text("نسخ") },
                                                    onClick = {
                                                        menuOpen = false
                                                        scope.launch {
                                                            val duplicatedName = withContext(Dispatchers.IO) {
                                                                val source = ProjectStorage.loadProject(context, project.id)
                                                                    ?: return@withContext null
                                                                val now = System.currentTimeMillis()
                                                                val copyName = "${source.metadata.name} Copy"
                                                                val duplicated = source.deepCopy().copy(
                                                                    metadata = source.metadata.copy(
                                                                        id = UUID.randomUUID().toString(),
                                                                        name = copyName,
                                                                        createdAtEpochMs = now,
                                                                        modifiedAtEpochMs = now
                                                                    )
                                                                )
                                                                ProjectStorage.saveProject(context, duplicated)
                                                                copyName
                                                            }
                                                            if (duplicatedName != null) {
                                                                refreshTrigger++
                                                                snackbarHostState.showSnackbar("تم النسخ باسم \"$duplicatedName\"")
                                                            }
                                                        }
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("حذف") },
                                                    onClick = {
                                                        menuOpen = false
                                                        pendingDeleteProject = project
                                                    }
                                                )
                                            }
                                        }
                                    }
                                ) {
                                    ProjectCover(project.id.hashCode())
                                    Text(
                                        "العناصر " + project.objectCount + "  ·  " + formatUnitBadge(project.unitSystem),
                                        fontSize = 11.sp, color = Color(0xFFD8E7FF), maxLines = 1,
                                        modifier = Modifier.align(Alignment.BottomStart).padding(7.dp)
                                            .background(Color(0xEB0B1526), RoundedCornerShape(7.dp))
                                            .padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    createDialogTemplate?.let { initialTemplate ->
        CreateProjectDialog(
            initialTemplate = initialTemplate,
            defaultUnitSystem = settings.unitSystem,
            existingCount = projects.size,
            onDismiss = { createDialogTemplate = null },
            onConfirmCreate = { projectName, templateName, unitSystem ->
                createDialogTemplate = null
                scope.launch {
                    val createdId = withContext(Dispatchers.IO) {
                        val scene = ProjectStorage.createProjectFromTemplate(
                            context = context,
                            name = projectName,
                            template = templateName,
                            unitSystem = unitSystem
                        )
                        scene.metadata.id
                    }
                    refreshTrigger++
                    onOpenProject(createdId)
                }
            }
        )
    }

    pendingDeleteProject?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteProject = null },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = {
                Text(
                    text = "حذف المشروع؟",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    text = "سيتم حذف \"${target.name}\" وملف .romodel نهائيًا من هذا الجهاز.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val toDelete = target
                        pendingDeleteProject = null
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                ProjectStorage.deleteProject(context, toDelete.id)
                            }
                            refreshTrigger++
                            snackbarHostState.showSnackbar("تم حذف \"${toDelete.name}\"")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("حذف")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteProject = null }) {
                    Text("إلغاء")
                }
            }
        )
    }

}

@Composable
private fun StudioBrandSidebar(
    projectCount: Int,
    recentCount: Int,
    activeFilter: HubFilter,
    settings: StudioSettings,
    onFilterSelected: (HubFilter) -> Unit,
    onNewProjectClick: () -> Unit,
    onCycleTheme: () -> Unit,
    onToggleUnitSystem: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .width(240.dp)
            .fillMaxHeight()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            // Studio Brand Header with compact Settings button
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 4.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shadowElevation = 2.dp,
                    modifier = Modifier.size(40.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_romodel_launcher),
                        contentDescription = "VORIX Studio",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "VORIX Studio",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                    Text(
                        text = if (projectCount == 1) "مشهد محفوظ: 1" else "المشاهد المحفوظة: $projectCount",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onOpenSettings)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "الإعدادات",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            ExtendedFloatingActionButton(
                onClick = onNewProjectClick,
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                },
                text = {
                    Text(
                        text = "مشروع جديد",
                        fontWeight = FontWeight.SemiBold
                    )
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "مساحة العمل",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )

            NavigationDrawerItem(
                label = {
                    Text(
                        text = "الكل",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (activeFilter == HubFilter.ALL) FontWeight.SemiBold else FontWeight.Medium
                    )
                },
                selected = activeFilter == HubFilter.ALL,
                onClick = { onFilterSelected(HubFilter.ALL) },
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.Folder,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                },
                badge = {
                    Text(
                        text = projectCount.toString(),
                        style = MaterialTheme.typography.labelSmall
                    )
                },
                colors = NavigationDrawerItemDefaults.colors(
                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    unselectedContainerColor = Color.Transparent
                ),
                modifier = Modifier.height(40.dp)
            )

            Spacer(modifier = Modifier.height(4.dp))

            NavigationDrawerItem(
                label = {
                    Text(
                        text = "الأخيرة",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (activeFilter == HubFilter.RECENT) FontWeight.SemiBold else FontWeight.Medium
                    )
                },
                selected = activeFilter == HubFilter.RECENT,
                onClick = { onFilterSelected(HubFilter.RECENT) },
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                },
                badge = {
                    Text(
                        text = recentCount.toString(),
                        style = MaterialTheme.typography.labelSmall
                    )
                },
                colors = NavigationDrawerItemDefaults.colors(
                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    unselectedContainerColor = Color.Transparent
                ),
                modifier = Modifier.height(40.dp)
            )

            Spacer(modifier = Modifier.height(8.dp))

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                modifier = Modifier.padding(vertical = 6.dp)
            )

            // Quick Unit Toggle
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onToggleUnitSystem)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Straighten,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "وحدة القياس",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = formatUnitLabel(settings.unitSystem),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Theme Quick-Toggle
            val (themeIcon, themeLabel) = when (settings.themePreset) {
                ThemePreset.DYNAMIC_MATERIAL_YOU -> Icons.Rounded.Palette to "Material You"
                ThemePreset.STUDIO_DARK -> Icons.Rounded.DarkMode to "داكن"
                ThemePreset.AMOLED_DARK -> Icons.Rounded.Contrast to "AMOLED Dark"
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onCycleTheme)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = themeIcon,
                                contentDescription = "تغيير المظهر",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "المظهر",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = themeLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Compact Settings Button
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onOpenSettings)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "إعدادات الاستوديو",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "إعدادات الاستوديو",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun HubTopHeader(
    activeFilter: HubFilter,
    visibleCount: Int,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = activeFilter.label,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Text(
                text = if (visibleCount == 1) {
                    "مشهد واحد جاهز للفتح"
                } else {
                    "المشاهد الجاهزة: $visibleCount"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            singleLine = true,
            placeholder = {
                Text(
                    text = "ابحث عن مشروع...",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "بحث",
                    modifier = Modifier.size(20.dp)
                )
            },
            trailingIcon = {
                AnimatedVisibility(
                    visible = searchQuery.isNotEmpty(),
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    IconButton(onClick = { onSearchQueryChange("") }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "مسح البحث",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            },
            shape = RoundedCornerShape(24.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            ),
            modifier = Modifier.width(300.dp)
        )
    }
}

@Composable
private fun TemplateCarousel(
    templates: List<ProjectTemplateSpec>,
    onTemplateClick: (ProjectTemplateSpec) -> Unit
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(
            items = templates,
            key = { it.id }
        ) { spec ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier
                    .width(216.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { onTemplateClick(spec) }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = spec.icon,
                                contentDescription = spec.title,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(21.dp)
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
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = spec.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectCard(
    project: ProjectMetadata,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val surfaceHigh = MaterialTheme.colorScheme.surfaceContainerHigh

    val accentColor = remember(project.id, primaryColor, secondaryColor, tertiaryColor) {
        when (abs(project.id.hashCode()) % 3) {
            0 -> primaryColor
            1 -> secondaryColor
            else -> tertiaryColor
        }
    }

    Card(
        onClick = onOpen,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Procedural 3D grid preview banner
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(82.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.24f),
                                surfaceHigh
                            ),
                            start = Offset.Zero,
                            end = Offset(size.width, size.height)
                        )
                    )
                    val step = 22.dp.toPx()
                    val gridColor = accentColor.copy(alpha = 0.14f)
                    var x = step
                    while (x < size.width) {
                        drawLine(
                            color = gridColor,
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = 1f
                        )
                        x += step
                    }
                    var y = step
                    while (y < size.height) {
                        drawLine(
                            color = gridColor,
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 1f
                        )
                        y += step
                    }
                }

                // Center 3D emblem
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 14.dp)
                        .size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.ViewInAr,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                // Unit System Badge
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                ) {
                    Text(
                        text = formatUnitBadge(project.unitSystem),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Text(
                    text = project.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Category,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (project.objectCount == 1) "مجسم واحد" else "المجسمات: ${project.objectCount}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = formatRelativeTime(project.modifiedAtEpochMs),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                )

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = ".romodel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        IconButton(
                            onClick = onDuplicate,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "نسخ ${project.name}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "حذف ${project.name}",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HubEmptyState(
    hasAnyProjects: Boolean,
    searchQuery: String,
    onClearSearch: () -> Unit,
    onCreateProject: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.size(56.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (hasAnyProjects) Icons.Rounded.Search else Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = if (hasAnyProjects) {
                    "لا توجد نتائج"
                } else {
                    "أنشئ أول مشهد"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = if (hasAnyProjects && searchQuery.isNotBlank()) {
                    "لا يوجد مشروع يطابق \"$searchQuery\"."
                } else if (hasAnyProjects) {
                    "لا توجد مشاهد معدلة مؤخرًا."
                } else {
                    "اختر قالبًا من الأعلى أو أنشئ مشهدًا جديدًا لتبدأ التصميم والنحت والتحريك."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(16.dp))

            if (hasAnyProjects) {
                FilledTonalButton(onClick = onClearSearch) {
                    Text("عرض كل المشاريع")
                }
            } else {
                Button(onClick = onCreateProject) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("مشروع جديد")
                }
            }
        }
    }
}

@Composable
private fun CreateProjectDialog(
    initialTemplate: String,
    defaultUnitSystem: UnitSystem,
    existingCount: Int,
    onDismiss: () -> Unit,
    onConfirmCreate: (projectName: String, templateName: String, unitSystem: UnitSystem) -> Unit
) {
    var selectedTemplate by remember(initialTemplate) { mutableStateOf(initialTemplate) }
    var projectName by remember(initialTemplate, existingCount) {
        mutableStateOf("$initialTemplate ${existingCount + 1}")
    }
    var selectedUnitSystem by remember(defaultUnitSystem) { mutableStateOf(defaultUnitSystem) }

    val trimmedName = projectName.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.ViewInAr,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = "مشروع ثلاثي الأبعاد جديد",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = projectName,
                    onValueChange = { projectName = it },
                    label = { Text("اسم المشروع") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "القالب",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HUB_TEMPLATES.chunked(2).forEach { rowSpecs ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            rowSpecs.forEach { spec ->
                                val selected = selectedTemplate == spec.id
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        val previousDefault = "$selectedTemplate ${existingCount + 1}"
                                        selectedTemplate = spec.id
                                        if (projectName == previousDefault || projectName.isBlank()) {
                                            projectName = "${spec.id} ${existingCount + 1}"
                                        }
                                    },
                                    label = {
                                        Text(
                                            text = spec.title,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = spec.icon,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "نظام القياس",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    UnitSystem.entries.forEach { unit ->
                        FilterChip(
                            selected = selectedUnitSystem == unit,
                            onClick = { selectedUnitSystem = unit },
                            label = { Text(formatUnitLabel(unit)) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (trimmedName.isNotEmpty()) {
                        onConfirmCreate(trimmedName, selectedTemplate, selectedUnitSystem)
                    }
                },
                enabled = trimmedName.isNotEmpty()
            ) {
                Text("إنشاء وفتح")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("إلغاء")
            }
        }
    )
}

private fun formatUnitLabel(unitSystem: UnitSystem): String = when (unitSystem) {
    UnitSystem.METERS -> "أمتار (m)"
    UnitSystem.STUDS -> "ستَدز (st)"
}

private fun formatUnitBadge(unitSystem: UnitSystem): String = when (unitSystem) {
    UnitSystem.METERS -> "أمتار"
    UnitSystem.STUDS -> "ستَدز"
}

private fun formatRelativeTime(epochMs: Long): String {
    if (epochMs <= 0L) return "غير معروف"
    val diffMs = (System.currentTimeMillis() - epochMs).coerceAtLeast(0L)
    val minutes = diffMs / 60_000L
    val hours = minutes / 60L
    val days = hours / 24L
    return when {
        minutes < 1L -> "الآن"
        minutes < 60L -> "قبل ${minutes} دقيقة"
        hours < 24L -> "قبل ${hours} ساعة"
        days < 7L -> "قبل ${days} يوم"
        else -> SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(epochMs))
    }
}

@Composable
private fun RuRoundButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp).clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF233146), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(21.dp))
    }
}

@Composable
private fun RuSideButton(label: String, icon: ImageVector, color: Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp).clip(RoundedCornerShape(10.dp))
            .background(color, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(label, color = Color.White, fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
private fun RuNavItem(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp).clip(RoundedCornerShape(10.dp))
            .background(if (selected) Color(0xFF21385D) else Color.Transparent, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(20.dp)
                .background(if (selected) Color(0xFFA6C5FF) else Color.Transparent, RoundedCornerShape(2.dp))
        )
        Spacer(modifier = Modifier.width(9.dp))
        Icon(icon, contentDescription = null, tint = if (selected) Color(0xFFA6C5FF) else Color(0xFFB7C6DB), modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.width(11.dp))
        Text(label, color = Color.White, fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
private fun RuCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    corner: @Composable () -> Unit = {},
    thumbnail: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF121B2A))
            .border(1.dp, Color(0xFF2B3950), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.36f)
                .background(Brush.verticalGradient(listOf(Color(0xFF1D1E24), Color(0xFF262B36))))
        ) {
            thumbnail()
            Box(modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)) { corner() }
        }
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = Color(0xFFB7C6DB), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// A stable cover for each id, without opening project meshes or textures in the grid.
@Composable
private fun ProjectCover(seed: Int, emblem: ImageVector? = null) {
    val accent = when (seed and 3) {
        0 -> Color(0xFF75ABFF)
        1 -> Color(0xFF58DAD2)
        2 -> Color(0xFFAF9DFF)
        else -> Color(0xFF68C7F5)
    }
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(0.dp)), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.minDimension * 0.245f
            val origin = Offset(center.x, center.y - if (emblem == null) radius * 0.22f else 0f)
            drawRect(Brush.radialGradient(listOf(accent.copy(alpha = 0.28f), Color(0xFF101C30)), origin, size.width * 0.72f))
            val step = radius * 0.54f
            for (index in -9..9) {
                val y = origin.y + index * step
                val dy = size.width * 0.24f
                for (sign in listOf(-1, 1)) {
                    drawLine(accent.copy(alpha = 0.12f), Offset(0f, y - sign * dy),
                        Offset(size.width, y + sign * dy), 0.7.dp.toPx())
                }
            }
            if (emblem == null) {
                fun point(x: Float, y: Float) = origin + Offset(x * radius, y * radius)
                fun face(color: Color, vararg points: Pair<Float, Float>) {
                    val path = androidx.compose.ui.graphics.Path()
                    points.forEachIndexed { index, (x, y) ->
                        val p = point(x, y)
                        if (index == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                    }
                    path.close()
                    drawPath(path, color)
                    drawPath(path, Color.White.copy(alpha = 0.48f), style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                }
                val left = -0.90f to -0.50f
                val right = 0.90f to -0.50f
                val bottom = 0f to 1.02f
                val joint = 0f to -0.06f
                face(accent.copy(alpha = 0.92f), left, joint, bottom, -0.90f to 0.58f)
                face(accent.copy(alpha = 0.43f), joint, right, 0.90f to 0.58f, bottom)
                face(androidx.compose.ui.graphics.lerp(accent, Color.White, 0.5f), left, 0f to -0.94f, right, joint)
            }
        }
        if (emblem != null) Icon(emblem, null, Modifier.size(50.dp), tint = accent)
    }
}
