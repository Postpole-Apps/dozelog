package com.postpole.dozelog.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext

@Composable
fun DozelogTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DozelogDarkColors
        else -> DozelogLightColors
    }
    val extended = if (darkTheme) DozelogDarkExtendedColors else DozelogLightExtendedColors
    CompositionLocalProvider(LocalDozelogColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = DozelogTypography,
            shapes = DozelogShapes,
            content = content,
        )
    }
}
