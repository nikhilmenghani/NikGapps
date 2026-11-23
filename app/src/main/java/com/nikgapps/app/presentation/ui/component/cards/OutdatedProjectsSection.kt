package com.nikgapps.app.presentation.ui.component.cards

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.nikgapps.app.presentation.ui.component.ProjectGlassSurface
import kotlin.math.roundToInt

@Composable
internal fun OutdatedProjectsSection(
    count: Int,
    projectCard: @Composable (index: Int, modifier: Modifier, interactive: Boolean) -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var reveal by remember { mutableFloatStateOf(if (expanded) 1f else 0f) }
    var dragging by remember { mutableStateOf(false) }
    val dragDistance = with(LocalDensity.current) { 96.dp.toPx() }
    val spread by remember { derivedStateOf { expanded || reveal > 0f } }
    LaunchedEffect(expanded, dragging) {
        if (!dragging) {
            val target = if (expanded) 1f else 0f
            animate(reveal, target, animationSpec = tween(240)) { value, _ ->
                if (!dragging) reveal = value
            }
        }
    }

    fun drag(delta: Float) {
        dragging = true
        reveal = (reveal + delta / dragDistance).coerceIn(0f, 1f)
    }

    fun finishDrag(open: Boolean, completed: Boolean) {
        if (completed) expanded = open
        dragging = false
    }

    val cornerRadius = 18.dp
    val shape = RoundedCornerShape(cornerRadius)
    val colors = MaterialTheme.colorScheme
    val layerCount = count.coerceAtMost(2)

    Layout(
        modifier = Modifier.fillMaxWidth().clipToBounds(),
        content = {
            ProjectGlassSurface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(shape)
                    .onVerticalSwipe(towardsDown = !expanded, onDrag = ::drag) { completed ->
                        finishDrag(open = !expanded, completed = completed)
                    }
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
            repeat(if (spread) count else layerCount) { index ->
                val modifier = when {
                    !spread -> Modifier.clearAndSetSemantics { hideFromAccessibility() }
                    index == 0 && expanded -> Modifier.onVerticalSwipe(towardsDown = false, onDrag = ::drag) { completed ->
                        finishDrag(open = false, completed = completed)
                    }
                    else -> Modifier
                }
                projectCard(index, modifier, expanded)
            }
        }
    ) { measurables, constraints ->
        val rowConstraints = constraints.copy(minHeight = 0)
        val header = measurables.first().measure(rowConstraints)
        val cards = measurables.drop(1).map { it.measure(rowConstraints) }
        val gap = 12.dp.roundToPx()
        val layerStep = 5.dp.roundToPx()
        val headerCornerDepth = cornerRadius.roundToPx()
        val progress = reveal
        var nextRowY = header.height + gap
        var height = header.height
        val positions = cards.mapIndexed { index, card ->
            // Keep the bottom edges aligned in the deck, even when a card has open details.
            val stackedY = header.height + (index + 1).coerceAtMost(layerCount) * layerStep - card.height
            val y = (stackedY + (nextRowY - stackedY) * progress).roundToInt()
            nextRowY += card.height + gap
            height = maxOf(height, y + card.height)
            y
        }
        layout(header.width, height) {
            cards.forEachIndexed { index, card ->
                val y = positions[index]
                val z = (cards.size - index).toFloat()
                if (y < headerCornerDepth) {
                    // Taller cards in the deck can extend into the header's rounded corners.
                    card.placeRelativeWithLayer(0, y, zIndex = z) {
                        clip = true
                        this.shape = DeckCardClip((headerCornerDepth - y).toFloat())
                    }
                } else {
                    card.placeRelative(0, y, zIndex = z)
                }
            }
            header.placeRelative(0, 0, zIndex = cards.size + 1f)
        }
    }
}

private data class DeckCardClip(val top: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rectangle(Rect(0f, top.coerceAtMost(size.height), size.width, size.height))
}

private fun Modifier.onVerticalSwipe(
    towardsDown: Boolean,
    onDrag: (Float) -> Unit,
    onFinished: (Boolean) -> Unit
) = pointerInput(towardsDown) {
    val direction = if (towardsDown) 1 else -1
    val minDistance = 32.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var distance = 0f
        val start = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
            // Leave movement in the other direction available to the Projects list.
            if (overSlop * direction > 0) {
                distance = overSlop * direction
                change.consume()
            }
        } ?: return@awaitEachGesture
        var completed = false
        try {
            onDrag(distance * direction)
            val released = verticalDrag(start.id) { change ->
                val delta = change.positionChange().y
                distance += delta * direction
                onDrag(delta)
                change.consume()
            }
            completed = released && distance >= minDistance
        } finally {
            onFinished(completed)
        }
    }
}
