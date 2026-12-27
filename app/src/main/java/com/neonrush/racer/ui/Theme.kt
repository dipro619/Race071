package com.neonrush.racer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Palette taken from the car: racing yellow on near-black, with neon accents. */
object Palette {
    val Yellow = Color(0xFFFFC400)
    val Cyan = Color(0xFF19E3FF)
    val Pink = Color(0xFFFF2E88)
    val Red = Color(0xFFFF3B4E)
    val Ink = Color(0xFF07080F)
    val Panel = Color(0xD910121C)
    val Line = Color(0x55FFFFFF)
    val Dim = Color(0xB3FFFFFF)
}

/** The single text primitive of the UI (system font, so nothing is downloaded). */
@Composable
fun Label(
    text: String,
    size: TextUnit,
    modifier: Modifier = Modifier,
    color: Color = Color.White,
    weight: FontWeight = FontWeight.Black,
    italic: Boolean = true,
    spacing: TextUnit = 0.sp,
    align: TextAlign = TextAlign.Start
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(
            color = color,
            fontSize = size,
            fontWeight = weight,
            fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
            letterSpacing = spacing,
            textAlign = align,
            shadow = Shadow(Color(0xAA000000), Offset(0f, 2f), 6f)
        )
    )
}

/**
 * Reports true while at least one finger is down on the element. Each element
 * tracks its own pointers, so steering, brake and nitro work simultaneously.
 * The element also reports false when it leaves the composition (pause, crash).
 */
fun Modifier.pressHold(onChange: (Boolean) -> Unit): Modifier = composed {
    val callback by rememberUpdatedState(onChange)
    DisposableEffect(Unit) {
        onDispose { callback(false) }
    }
    pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            callback(true)
            do {
                val event = awaitPointerEvent()
            } while (event.changes.any { it.pressed })
            callback(false)
        }
    }
}

/** Click without the default indication. */
@Composable
fun Modifier.tap(onClick: () -> Unit): Modifier =
    clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)

@Composable
fun NeonButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false
) {
    val shape = CutCornerShape(topStart = 14.dp, bottomEnd = 14.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (primary) Palette.Yellow else Palette.Panel)
            .border(1.5.dp, if (primary) Palette.Yellow else Palette.Line, shape)
            .tap(onClick)
            .padding(horizontal = 24.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Label(
            text = text,
            size = if (primary) 24.sp else 17.sp,
            color = if (primary) Palette.Ink else Color.White,
            spacing = 2.sp
        )
    }
}
