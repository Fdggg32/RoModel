package com.logosforgestudios.romodel.ui.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val RuCell = Color(0xFF32373F)

@Composable
internal fun RuPanelHeader(title: String, onClose: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = Ru.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Box(
            modifier = Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onClose),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Close, contentDescription = "إغلاق", tint = Ru.text, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
internal fun RuCellButton(label: String, modifier: Modifier = Modifier, selected: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .height(32.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) Ru.blue else RuCell)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Ru.text, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
internal fun RuSection(title: String) {
    Text(title, color = Ru.text.copy(alpha = 0.55f), fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
}

@Composable
internal fun RuToggle(label: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(RuCell)
            .clickable(onClick = onToggle)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Ru.text, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Box(
            modifier = Modifier
                .width(34.dp)
                .height(18.dp)
                .background(if (checked) Color(0xFF3FBF6A) else Color(0xFF5A5F68), RoundedCornerShape(9.dp))
                .padding(2.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
        ) {
            Box(Modifier.size(14.dp).background(Color.White, CircleShape))
        }
    }
}

@Composable
internal fun RuChips(options: List<Pair<String, Boolean>>, onPick: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            RuCellButton(option.first, Modifier.weight(1f), option.second) { onPick(index) }
        }
    }
}

/** The menu with three tabs, each tab is a list of sections. */
@Composable
internal fun RuMenuPanel(
    title: String,
    tabs: List<String>,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (Int) -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    RuPanel(modifier.width(270.dp)) {
        Column {
            RuPanelHeader(title, onClose)
            Box(Modifier.padding(horizontal = 8.dp)) {
                RuChips(tabs.mapIndexed { index, name -> name to (index == tab) }) { tab = it }
            }
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                content(tab)
            }
        }
    }
}

@Composable
internal fun RuPair(first: String, onFirst: () -> Unit, second: String, onSecond: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        RuCellButton(first, Modifier.weight(1f), onClick = onFirst)
        RuCellButton(second, Modifier.weight(1f), onClick = onSecond)
    }
}

private val RU_COLORS = listOf(
    Color(0xFFF2F3F3), Color(0xFFA3A2A5), Color(0xFF4A4D52), Color(0xFF111215),
    Color(0xFFC4281C), Color(0xFFDA8541), Color(0xFFF5CD30), Color(0xFF4B974B),
    Color(0xFF0D69AC), Color(0xFF6E99CA), Color(0xFF8C5FBF), Color(0xFF7C5C46)
)

@Composable
internal fun RuColorPanel(onPick: (Color) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    RuPanel(modifier.width(220.dp)) {
        Column(modifier = Modifier.padding(bottom = 10.dp)) {
            RuPanelHeader("اللون", onClose)
            for (row in RU_COLORS.chunked(4)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    for (color in row) {
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(color)
                                .border(1.dp, Color(0x55FFFFFF), RoundedCornerShape(10.dp))
                                .clickable { onPick(color) }
                        )
                    }
                }
            }
        }
    }
}
