package com.nikgapps.app.presentation.ui.component.cards

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.nikgapps.app.presentation.ui.component.ProjectGlassSurface

@Composable
internal fun OutdatedProjectsSection(count: Int, content: @Composable () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val shape = RoundedCornerShape(18.dp)
    val colors = MaterialTheme.colorScheme
    val layerCount = (count - 1).coerceIn(0, 2)
    val stackDepth by animateDpAsState(
        targetValue = if (expanded) 0.dp else (layerCount * 5).dp,
        animationSpec = tween(240),
        label = "Outdated project stack depth"
    )

    Column {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            if (layerCount > 0 && stackDepth > 0.dp) {
                val layerStep = stackDepth / layerCount.toFloat()
                for (layer in layerCount downTo 1) {
                    Surface(
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .padding(horizontal = (layer * 7).dp)
                            .padding(bottom = layerStep * (layerCount - layer).toFloat())
                            .height(24.dp),
                        shape = shape,
                        color = colors.surfaceContainerHigh,
                        border = BorderStroke(1.dp, colors.outlineVariant)
                    ) {}
                }
            }
            ProjectGlassSurface(
                modifier = Modifier.fillMaxWidth().padding(bottom = stackDepth).clip(shape)
                    .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                    .clickable(
                        role = Role.Button,
                        onClickLabel = if (expanded) "Collapse outdated projects" else "Expand outdated projects"
                    ) { expanded = !expanded },
                shape = shape
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(Modifier.size(40.dp), shape = MaterialTheme.shapes.medium, color = colors.errorContainer) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.FolderOff, contentDescription = null, tint = colors.onErrorContainer)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Outdated projects", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (count == 1) "1 project" else "$count projects",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant
                        )
                    }
                    Icon(
                        if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant
                    )
                }
            }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(240), expandFrom = Alignment.Top),
            exit = shrinkVertically(tween(240), shrinkTowards = Alignment.Top)
        ) {
            Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                content()
            }
        }
    }
}
