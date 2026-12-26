package com.bonux.yihome.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.NorthEast
import androidx.compose.material.icons.filled.NorthWest
import androidx.compose.material.icons.filled.SouthEast
import androidx.compose.material.icons.filled.SouthWest
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bonux.yihome.R
import com.bonux.yihome.p2p.PtzDirection

@Composable
fun PtzControlPanel(
    presets: List<Int>,
    motionTracking: Boolean,
    onMoveStart: (PtzDirection) -> Unit,
    onMoveStop: () -> Unit,
    onHome: () -> Unit,
    onAddPreset: () -> Unit,
    onCallPreset: (Int) -> Unit,
    onDeletePreset: (Int) -> Unit,
    onToggleMotionTracking: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = YiColors.Surface,
        border = BorderStroke(1.dp, YiColors.Border),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.ptz_title),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = YiColors.TextPrimary
                    )
                    Text(
                        text = stringResource(R.string.ptz_subtitle),
                        fontSize = 11.sp,
                        color = YiColors.TextSecondary
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.ptz_tracking),
                        fontSize = 12.sp,
                        color = YiColors.TextSecondary
                    )
                    Switch(
                        checked = motionTracking,
                        onCheckedChange = onToggleMotionTracking,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = YiColors.TextPrimary,
                            checkedTrackColor = YiColors.Accent
                        )
                    )
                }
            }

            // 8-way D-pad + Home center
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PtzHoldButton(Icons.Filled.NorthWest, stringResource(R.string.ptz_left_up), PtzDirection.LEFT_UP, onMoveStart, onMoveStop, small = true)
                        PtzHoldButton(Icons.Filled.KeyboardArrowUp, stringResource(R.string.ptz_up), PtzDirection.UP, onMoveStart, onMoveStop)
                        PtzHoldButton(Icons.Filled.NorthEast, stringResource(R.string.ptz_right_up), PtzDirection.RIGHT_UP, onMoveStart, onMoveStop, small = true)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PtzHoldButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.ptz_left), PtzDirection.LEFT, onMoveStart, onMoveStop)
                        Surface(
                            shape = CircleShape,
                            color = YiColors.AccentDim,
                            border = BorderStroke(1.dp, YiColors.Accent),
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onHome)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.Home,
                                    contentDescription = stringResource(R.string.ptz_home),
                                    tint = YiColors.Accent,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        PtzHoldButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.ptz_right), PtzDirection.RIGHT, onMoveStart, onMoveStop)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PtzHoldButton(Icons.Filled.SouthWest, stringResource(R.string.ptz_left_down), PtzDirection.LEFT_DOWN, onMoveStart, onMoveStop, small = true)
                        PtzHoldButton(Icons.Filled.KeyboardArrowDown, stringResource(R.string.ptz_down), PtzDirection.DOWN, onMoveStart, onMoveStop)
                        PtzHoldButton(Icons.Filled.SouthEast, stringResource(R.string.ptz_right_down), PtzDirection.RIGHT_DOWN, onMoveStart, onMoveStop, small = true)
                    }
                }
            }

            // Presets row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = YiColors.AccentDim,
                    border = BorderStroke(1.dp, YiColors.Accent),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onAddPreset)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = stringResource(R.string.ptz_add_preset_cd),
                            tint = YiColors.Accent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.ptz_add_preset),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = YiColors.Accent
                        )
                    }
                }

                if (presets.isEmpty()) {
                    Text(
                        text = stringResource(R.string.ptz_no_presets),
                        fontSize = 12.sp,
                        color = YiColors.TextSecondary
                    )
                } else {
                    presets.forEach { presetIdx ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = YiColors.SurfaceElevated,
                            border = BorderStroke(1.dp, YiColors.Border)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.ptz_preset_item_fmt, presetIdx),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = YiColors.TextPrimary,
                                    modifier = Modifier
                                        .clickable { onCallPreset(presetIdx) }
                                        .padding(end = 4.dp, top = 2.dp, bottom = 2.dp)
                                )
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(YiColors.Background.copy(alpha = 0.7f))
                                        .clickable { onDeletePreset(presetIdx) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = stringResource(R.string.ptz_delete_preset_cd, presetIdx),
                                        tint = YiColors.TextSecondary,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PtzHoldButton(
    icon: ImageVector,
    contentDescription: String,
    direction: PtzDirection,
    onMoveStart: (PtzDirection) -> Unit,
    onMoveStop: () -> Unit,
    small: Boolean = false
) {
    var pressed by remember { mutableStateOf(false) }
    val sizeDp = if (small) 42.dp else 50.dp
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (pressed) YiColors.AccentDim else YiColors.SurfaceElevated,
        border = BorderStroke(1.dp, if (pressed) YiColors.Accent else YiColors.Border),
        modifier = Modifier
            .size(sizeDp)
            .clip(RoundedCornerShape(12.dp))
            .pointerInput(direction) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        onMoveStart(direction)
                        try {
                            tryAwaitRelease()
                        } finally {
                            pressed = false
                            onMoveStop()
                        }
                    }
                )
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (pressed) YiColors.Accent else YiColors.TextPrimary,
                modifier = Modifier.size(if (small) 18.dp else 24.dp)
            )
        }
    }
}
