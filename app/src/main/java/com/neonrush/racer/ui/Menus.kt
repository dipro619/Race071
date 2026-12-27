package com.neonrush.racer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neonrush.racer.engine.QualityPreset

@Composable
fun MainMenu(ui: GameUiState, actions: GameActions) {
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to Color(0xE605060C), 0.30f to Color(0x3305060C),
                    0.52f to Color.Transparent, 0.70f to Color(0x8005060C), 1f to Color(0xF205060C)
                )
            )
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 26.dp, vertical = 22.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .clip(CutCornerShape(topStart = 8.dp, bottomEnd = 8.dp))
                        .background(Palette.Yellow)
                        .padding(horizontal = 10.dp, vertical = 2.dp)
                ) { Label("07", 22.sp, color = Palette.Ink) }
                Spacer(Modifier.width(10.dp))
                Label("NIGHT CITY ENDLESS", 11.sp, color = Palette.Dim, weight = FontWeight.Bold, italic = false, spacing = 3.sp)
            }
            Spacer(Modifier.height(6.dp))
            Label("NEON", 68.sp, spacing = (-1).sp)
            Label("RUSH", 68.sp, Modifier.padding(start = 28.dp), color = Palette.Yellow, spacing = (-1).sp)

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                Stat("BEST", formatScore(ui.bestScore), Color.White)
                Stat("COINS", formatScore(ui.totalCoins), Palette.Yellow)
            }

            Spacer(Modifier.weight(1f))

            NeonButton("PLAY", actions::play, Modifier.fillMaxWidth(), primary = true)
            Spacer(Modifier.height(18.dp))

            Label("GRAPHICS QUALITY", 11.sp, color = Palette.Dim, weight = FontWeight.Bold, italic = false, spacing = 3.sp)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (q in QualityPreset.entries) {
                    val selected = q == ui.quality
                    val shape = CutCornerShape(topStart = 9.dp, bottomEnd = 9.dp)
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(shape)
                            .background(if (selected) Palette.Cyan else Palette.Panel)
                            .border(1.5.dp, if (selected) Palette.Cyan else Palette.Line, shape)
                            .tap { actions.setQuality(q) }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Label(q.label, 14.sp, color = if (selected) Palette.Ink else Color.White, spacing = 1.sp)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Label(
                when (ui.quality) {
                    QualityPreset.LOW -> "Half-res scaling, IBL reflections, no bloom"
                    QualityPreset.MEDIUM -> "FXAA, bloom, lamp lights, dynamic resolution"
                    QualityPreset.HIGH -> "4x MSAA, half-res planar reflections, shadows"
                },
                11.sp, color = Palette.Dim, weight = FontWeight.Medium, italic = false
            )

            Spacer(Modifier.height(16.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(CutCornerShape(topStart = 9.dp, bottomEnd = 9.dp))
                    .background(Palette.Panel)
                    .border(1.5.dp, Palette.Line, CutCornerShape(topStart = 9.dp, bottomEnd = 9.dp))
                    .tap { actions.setSound(!ui.soundOn) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Label("SOUND", 14.sp, Modifier.weight(1f), spacing = 1.sp)
                Label(if (ui.soundOn) "ON" else "OFF", 14.sp, color = if (ui.soundOn) Palette.Cyan else Palette.Dim)
                Spacer(Modifier.width(10.dp))
                // switch
                Box(
                    Modifier
                        .size(42.dp, 22.dp)
                        .clip(CircleShape)
                        .background(if (ui.soundOn) Palette.Cyan else Color(0x44FFFFFF))
                        .padding(3.dp),
                    contentAlignment = if (ui.soundOn) Alignment.CenterEnd else Alignment.CenterStart
                ) {
                    Box(Modifier.size(16.dp).clip(CircleShape).background(if (ui.soundOn) Palette.Ink else Color.White))
                }
            }

            Spacer(Modifier.height(14.dp))
            Label(
                "100% OFFLINE  \u00B7  " + (if (ui.usingGlbCar) "CAR.GLB" else "PROCEDURAL CAR") + "  \u00B7  V1.0",
                10.sp, Modifier.fillMaxWidth(), color = Color(0x80FFFFFF), weight = FontWeight.Bold,
                italic = false, spacing = 2.sp, align = TextAlign.Center
            )
        }
    }
}

@Composable
private fun Stat(label: String, value: String, color: Color) {
    Column {
        Label(label, 11.sp, color = Palette.Dim, weight = FontWeight.Bold, italic = false, spacing = 3.sp)
        Label(value, 26.sp, color = color)
    }
}

@Composable
fun PauseOverlay(ui: GameUiState, actions: GameActions) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xCC05060C))
            .tap { },   // swallow touches so nothing underneath reacts
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.safeDrawingPadding().padding(horizontal = 34.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Label("PAUSED", 46.sp, color = Palette.Yellow)
            Spacer(Modifier.height(6.dp))
            Label(
                "SCORE  " + formatScore(ui.score), 14.sp, color = Palette.Dim,
                weight = FontWeight.Bold, italic = false, spacing = 3.sp
            )
            Spacer(Modifier.height(30.dp))
            NeonButton("RESUME", actions::resume, Modifier.fillMaxWidth(), primary = true)
            Spacer(Modifier.height(12.dp))
            NeonButton("RESTART", actions::restart, Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            NeonButton("MAIN MENU", actions::toMenu, Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun GameOverOverlay(ui: GameUiState, actions: GameActions) {
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(Color(0xB30A0206), Color(0xE605060C)))
            )
            .tap { },
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.safeDrawingPadding().padding(horizontal = 34.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Label("WRECKED", 50.sp, color = Palette.Red)
            if (ui.newBest) {
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .clip(CutCornerShape(topStart = 7.dp, bottomEnd = 7.dp))
                        .background(Palette.Yellow)
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) { Label("NEW BEST", 14.sp, color = Palette.Ink, spacing = 2.sp) }
            }
            Spacer(Modifier.height(22.dp))

            Label("FINAL SCORE", 11.sp, color = Palette.Dim, weight = FontWeight.Bold, italic = false, spacing = 3.sp)
            Label(formatScore(ui.score), 58.sp)

            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(34.dp)) {
                Stat("COINS", ui.coins.toString(), Palette.Yellow)
                Stat("BEST", formatScore(ui.bestScore), Palette.Cyan)
            }

            Spacer(Modifier.height(34.dp))
            NeonButton("RESTART", actions::restart, Modifier.fillMaxWidth(), primary = true)
            Spacer(Modifier.height(12.dp))
            NeonButton("MAIN MENU", actions::toMenu, Modifier.fillMaxWidth())
        }
    }
}
