package com.logosforgestudios.romodel

import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.lifecycle.ViewModelProvider
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.logosforgestudios.romodel.engine.io.ProjectStorage
import com.logosforgestudios.romodel.engine.scene.StudioSettings
import com.logosforgestudios.romodel.ui.hub.ProjectHubScreen
import com.logosforgestudios.romodel.ui.settings.SettingsScreen
import com.logosforgestudios.romodel.ui.setup.SetupScreen
import com.logosforgestudios.romodel.ui.studio.StudioScreen
import com.logosforgestudios.romodel.ui.studio.StudioViewModel
import com.logosforgestudios.romodel.ui.theme.RoModelTheme
import java.io.File

private const val CRASH_FILE = "last_crash.txt"

private sealed interface AppDestination {
    data object Setup : AppDestination
    data object ProjectHub : AppDestination
    data class Studio(val projectId: String) : AppDestination
}

private fun installCrashLogger(context: Context) {
    val previous = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
        runCatching {
            File(context.filesDir, CRASH_FILE)
                .writeText(Log.getStackTraceString(throwable))
        }
        previous?.uncaughtException(thread, throwable)
    }
}

private fun readLastCrash(context: Context): String? = runCatching {
    File(context.filesDir, CRASH_FILE)
        .takeIf { it.exists() }
        ?.readText()
        ?.take(1200)
}.getOrNull()

private fun clearLastCrash(context: Context) {
    runCatching { File(context.filesDir, CRASH_FILE).delete() }
}

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        val config = android.content.res.Configuration(newBase.resources.configuration)
        config.densityDpi = (config.densityDpi * 0.77f).toInt()
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        installCrashLogger(applicationContext)

        // Lock landscape orientation for the 3D studio workspace
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

        enableEdgeToEdge()
        configureImmersiveFullscreen()
        unlockMaxDisplayRefreshRate()

        setContent {
            RoModelRoot()
        }
    }

    /** Leaving the app (home button, app switch, screen off) saves the open project. */
    override fun onStop() {
        ViewModelProvider(this)[StudioViewModel::class.java].saveProject(silent = true)
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            configureImmersiveFullscreen()
        }
    }

    private fun configureImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    @Suppress("DEPRECATION")
    private fun unlockMaxDisplayRefreshRate() {
        runCatching {
            val activeDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display
            } else {
                windowManager.defaultDisplay
            } ?: return
            val currentMode = activeDisplay.mode
            val bestMode = activeDisplay.supportedModes
                .filter { it.physicalWidth == currentMode.physicalWidth && it.physicalHeight == currentMode.physicalHeight }
                .maxByOrNull { it.refreshRate }
            val lp = window.attributes
            if (bestMode != null) {
                lp.preferredDisplayModeId = bestMode.modeId
                lp.preferredRefreshRate = bestMode.refreshRate
            } else {
                lp.preferredRefreshRate = 120f
            }
            window.attributes = lp
        }
    }
}

@Composable
private fun RoModelRoot() {
    val context = LocalContext.current
    val studioViewModel: StudioViewModel = viewModel()

    var settings by remember {
        mutableStateOf(ProjectStorage.loadSettings(context))
    }
    var activeProjectId by remember { mutableStateOf<String?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var crashText by remember { mutableStateOf(readLastCrash(context)) }

    BackHandler(enabled = showSettings) {
        showSettings = false
    }

    BackHandler(enabled = !showSettings && activeProjectId != null) {
        studioViewModel.saveProject()
        activeProjectId = null
    }

    val destination: AppDestination = when {
        !settings.setupComplete -> AppDestination.Setup
        activeProjectId == null -> AppDestination.ProjectHub
        else -> AppDestination.Studio(activeProjectId!!)
    }

    RoModelTheme(preset = settings.themePreset) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                AnimatedContent(
                    targetState = destination,
                    transitionSpec = {
                        (fadeIn(animationSpec = tween(220)) +
                            scaleIn(initialScale = 0.98f, animationSpec = tween(220))) togetherWith
                            (fadeOut(animationSpec = tween(180)) +
                                scaleOut(targetScale = 1.01f, animationSpec = tween(180)))
                    },
                    label = "RoModelRootNavigation"
                ) { target ->
                    when (target) {
                        is AppDestination.Setup -> {
                            SetupScreen(
                                initialSettings = settings,
                                onSetupCompleted = { completedSettings ->
                                    ProjectStorage.saveSettings(context, completedSettings)
                                    settings = completedSettings
                                }
                            )
                        }

                        is AppDestination.ProjectHub -> {
                            ProjectHubScreen(
                                settings = settings,
                                onImportFile = { projectId, uris ->
                                    studioViewModel.pendingImport = uris
                                    studioViewModel.loadProject(projectId)
                                    activeProjectId = projectId
                                },
                                onOpenProject = { projectId ->
                                    studioViewModel.loadProject(projectId)
                                    activeProjectId = projectId
                                },
                                onSettingsChanged = { updatedSettings: StudioSettings ->
                                    ProjectStorage.saveSettings(context, updatedSettings)
                                    settings = updatedSettings
                                },
                                onOpenSettings = { showSettings = true }
                            )
                        }

                        is AppDestination.Studio -> {
                            StudioScreen(
                                viewModel = studioViewModel,
                                settings = settings,
                                onSettingsChanged = { updatedSettings: StudioSettings ->
                                    ProjectStorage.saveSettings(context, updatedSettings)
                                    settings = updatedSettings
                                    studioViewModel.applySettings(updatedSettings)
                                },
                                onOpenSettings = { showSettings = true },
                                onBackToHub = {
                                    studioViewModel.saveProject()
                                    activeProjectId = null
                                }
                            )
                        }
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = showSettings,
                    enter = slideInHorizontally(
                        initialOffsetX = { it },
                        animationSpec = tween(220)
                    ) + fadeIn(animationSpec = tween(180)),
                    exit = slideOutHorizontally(
                        targetOffsetX = { it },
                        animationSpec = tween(200)
                    ) + fadeOut(animationSpec = tween(150))
                ) {
                    SettingsScreen(
                        settings = settings,
                        onSettingsChanged = { updatedSettings: StudioSettings ->
                            ProjectStorage.saveSettings(context, updatedSettings)
                            settings = updatedSettings
                            studioViewModel.applySettings(updatedSettings)
                        },
                        onBack = { showSettings = false }
                    )
                }
            }
        }

        crashText?.let { text ->
            AlertDialog(
                onDismissRequest = {
                    clearLastCrash(context)
                    crashText = null
                },
                title = { Text("تقرير العطل السابق") },
                text = {
                    Text(
                        text = text,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            clearLastCrash(context)
                            crashText = null
                        }
                    ) {
                        Text("إغلاق")
                    }
                }
            )
        }
    }
}
