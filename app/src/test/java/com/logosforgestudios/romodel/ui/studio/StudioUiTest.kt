package com.logosforgestudios.romodel.ui.studio

import android.app.Application
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import com.logosforgestudios.romodel.engine.scene.StudioSettings
import com.logosforgestudios.romodel.ui.hub.ProjectHubScreen
import com.logosforgestudios.romodel.ui.settings.SettingsScreen
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.logosforgestudios.romodel.ui.theme.RoModelTheme
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "ar-land-mdpi")
class StudioUiTest {
    @Test fun searchHandlesArabicEnglishAndCategory() {
        val shapes = matchingObjects(ObjectCategory.PRIMITIVES, "  مكعب ")
        assertTrue(shapes.any { it.typeId == "Cube" })
        assertEquals(listOf("Cube"), matchingObjects(ObjectCategory.ALL, "cuBe").map { it.typeId })
        assertTrue(matchingObjects(ObjectCategory.LIGHTS, "مكعب").isEmpty())
        assertTrue(matchingObjects(ObjectCategory.ALL, "  ").size > shapes.size)
    }

    @Test fun rulerAdaptsToNarrowAndLongClips() {
        assertTrue(rulerInterval(4f, 210f) > rulerInterval(4f, 740f))
        for (width in listOf(130f, 210f, 360f, 620f, 1100f)) {
            for (seconds in listOf(0.1f, 1f, 4f, 240f, 3600f)) {
                val step = rulerInterval(seconds, width)
                assertTrue((width - 20f) * step / seconds >= 55.99f)
            }
        }
    }

    @Test fun propertiesAndMaterialsExitEffectsWithoutChangingSelection() {
        val vm = newViewModel()
        vm.addPrimitive("Cube")
        val selected = vm.uiState.value.selectedNodeId
        assertNotNull(selected)
        for (tab in listOf(InspectorTab.MATERIAL, InspectorTab.TRANSFORM)) {
            vm.selectPostProcess()
            assertTrue(vm.uiState.value.postProcessSelected)
            vm.setInspectorTab(tab)
            val state = vm.uiState.value
            assertTrue(state.inspectorExpanded)
            assertFalse(state.postProcessSelected)
            assertEquals(tab, state.activeTab)
            assertEquals(selected, state.selectedNodeId)
        }
    }

    @Test fun timelineCanMeasureAndResizeInAnArabicLandscapeWindow() {
        val vm = newViewModel()
        vm.addPrimitive("Cube")
        measureArabicWindow(listOf(IntSize(312, 256), IntSize(768, 194), IntSize(850, 386))) { modifier ->
            RuTimeline(vm.uiState.value, vm, 1, {}, {}, modifier)
        }
    }

    @Test fun sidePanelsFitInLandscapeDocks() {
        val vm = newViewModel()
        vm.addPrimitive("Cube")
        val sizes = listOf(IntSize(258, 244), IntSize(272, 318))
        measureArabicWindow(sizes) { HierarchyExplorerPanel(vm.uiState.value, vm, it) {} }
        measureArabicWindow(sizes) { InspectorPanel(vm.uiState.value, vm, it) {} }
        vm.selectPostProcess()
        measureArabicWindow(sizes) { InspectorPanel(vm.uiState.value, vm, it) {} }
    }

    @Test fun hubAndSettingsMeasureAtPhoneAndTabletWidths() {
        val sizes = listOf(IntSize(640, 320), IntSize(850, 386), IntSize(1080, 600))
        measureArabicWindow(sizes) { modifier ->
            Box(modifier) {
                ProjectHubScreen(StudioSettings(), {}, {}, onImportFile = { _, _ -> error("Unexpected import") })
            }
        }
        measureArabicWindow(sizes) { modifier ->
            Box(modifier) { SettingsScreen(StudioSettings(), {}, {}) }
        }
    }

    private fun measureArabicWindow(sizes: List<IntSize>, render: @Composable (Modifier) -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            var measured = IntSize.Zero
            activity.setContent {
                RoModelTheme {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        render(Modifier.fillMaxSize().onSizeChanged { measured = it })
                    }
                }
            }
            shadowOf(Looper.getMainLooper()).idle()
            val content = activity.findViewById<View>(android.R.id.content)
            for (size in sizes) {
                content.measure(View.MeasureSpec.makeMeasureSpec(size.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(size.height, View.MeasureSpec.EXACTLY))
                content.layout(0, 0, size.width, size.height)
                assertEquals(size, measured)
            }
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
