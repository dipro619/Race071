package com.neonrush.racer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.neonrush.racer.game.GameController
import java.util.Locale

/** Root composable: the Filament surface with the Compose overlays on top. */
@Composable
fun GameScreen(controller: GameController) {
    val ui = controller.ui
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { controller.render.surfaceView }, modifier = Modifier.fillMaxSize())
        when (ui.screen) {
            Screen.MENU -> MainMenu(ui, controller)
            Screen.PLAYING -> Hud(ui, controller)
            Screen.PAUSED -> PauseOverlay(ui, controller)
            Screen.GAME_OVER -> GameOverOverlay(ui, controller)
        }
    }
    BackHandler(enabled = ui.screen != Screen.MENU) {
        when (ui.screen) {
            Screen.PLAYING -> controller.pause()
            Screen.PAUSED -> controller.resume()
            Screen.GAME_OVER -> controller.toMenu()
            Screen.MENU -> Unit
        }
    }
}

fun formatScore(value: Int): String = String.format(Locale.US, "%,d", value)

@Composable
fun Hud(ui: GameUiState, actions: GameActions) {
    Box(Modifier.fillMaxSize()) {
        // Steering zones: the two halves of the screen. Declared first so the
        // buttons drawn above them take priority where they overlap.
        Row(Modifier.fillMaxSize()) {
            SteerZone("\u25C0", Alignment.CenterStart, Modifier.weight(1f).fillMaxHeight()) { actions.steerLeft(it) }
            SteerZone("\u25B6", Alignment.CenterEnd, Modifier.weight(1f).fillMaxHeight()) { actions.steerRight(it) }
        }

        // top scrim keeps the read-outs legible over bright signs
        Box(
            Modifier
                .fillMaxWidth()
                .height(150.dp)
                .background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent)))
        )

        Row(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(Modifier.weight(1f)) {
                Label("SCORE", 11.sp, color = Palette.Dim, weight = FontWeight.Bold, italic = false, spacing = 3.sp)
                Label(formatScore(ui.score), 34.sp)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(14.dp).clip(CircleShape).background(Palette.Yellow))
                    Spacer(Modifier.width(8.dp))
                    Label(ui.coins.toString(), 20.sp, color = Palette.Yellow)
                }
            }
            // pause
            Box(
                Modifier
                    .size(52.dp)
                    .clip(CutCornerShape(topStart = 10.dp, bottomEnd = 10.dp))
                    .background(Palette.Panel)
                    .border(1.5.dp, Palette.Line, CutCornerShape(topStart = 10.dp, bottomEnd = 10.dp))
                    .tap { actions.pause() },
                contentAlignment = Alignment.Center
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(5.dp, 18.dp).background(Color.White))
                    Box(Modifier.size(5.dp, 18.dp).background(Color.White))
                }
            }
        }

        // speedometer + nitro bar
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .safeDrawingPadding()
                .padding(bottom = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Label(ui.speedKmh.toString(), 54.sp, color = if (ui.nitroActive) Palette.Cyan else Color.White)
                Spacer(Modifier.width(6.dp))
                Label("KM/H", 13.sp, Modifier.padding(bottom = 11.dp), color = Palette.Dim, weight = FontWeight.Bold, spacing = 2.sp)
            }
            Spacer(Modifier.height(6.dp))
            NitroBar(ui.nitro, ui.nitroActive)
        }

        HoldButton(
            "BRAKE", Palette.Red,
            Modifier.align(Alignment.BottomStart).safeDrawingPadding().padding(start = 18.dp, bottom = 30.dp)
        ) { actions.brake(it) }
        HoldButton(
            "NITRO", Palette.Cyan,
            Modifier.align(Alignment.BottomEnd).safeDrawingPadding().padding(end = 18.dp, bottom = 30.dp)
        ) { actions.nitro(it) }
    }
}

@Composable
private fun SteerZone(arrow: String, alignment: Alignment, modifier: Modifier, onChange: (Boolean) -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier
            .pressHold {
                pressed = it
                onChange(it)
            }
            .background(
                if (pressed) Brush.horizontalGradient(
                    if (alignment == Alignment.CenterStart) listOf(Color(0x33FFC400), Color.Transparent)
                    else listOf(Color.Transparent, Color(0x33FFC400))
                ) else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
            )
    ) {
        Label(
            arrow, 30.sp,
            Modifier.align(alignment).padding(horizontal = 14.dp),
            color = if (pressed) Palette.Yellow else Color(0x66FFFFFF),
            italic = false
        )
    }
}

@Composable
private fun HoldButton(text: String, accent: Color, modifier: Modifier, onChange: (Boolean) -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier
            .size(92.dp)
            .clip(CircleShape)
            .background(if (pressed) accent.copy(alpha = 0.85f) else Palette.Panel)
            .border(2.dp, accent, CircleShape)
            .pressHold {
                pressed = it
                onChange(it)
            },
        contentAlignment = Alignment.Center
    ) {
        Label(text, 15.sp, color = if (pressed) Palette.Ink else accent, spacing = 1.sp)
    }
}

@Composable
private fun NitroBar(level: Float, active: Boolean) {
    val shape = CutCornerShape(topStart = 5.dp, bottomEnd = 5.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .width(132.dp)
                .height(10.dp)
                .clip(shape)
                .background(Color(0x99000000))
                .border(1.dp, Palette.Line, shape)
        ) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(level.coerceIn(0f, 1f))
                    .background(
                        Brush.horizontalGradient(
                            if (active) listOf(Palette.Cyan, Color.White) else listOf(Color(0xFF0E8FA6), Palette.Cyan)
                        )
                    )
            )
        }
        Spacer(Modifier.height(4.dp))
        Label("NITRO", 10.sp, color = Palette.Dim, weight = FontWeight.Bold, italic = false, spacing = 3.sp)
    }
}
