package com.postpole.dozelog.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

val DozelogShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

object DozelogShape {
    val sheetTop = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val floatingToolbar = RoundedCornerShape(28.dp)
    val toolbarItemActive = RoundedCornerShape(24.dp)
    val fab = RoundedCornerShape(16.dp)
    val quickTile = RoundedCornerShape(20.dp)
    val timerControl = RoundedCornerShape(28.dp)
    val sinceChip = RoundedCornerShape(14.dp)
    val timerSide = CircleShape
}
