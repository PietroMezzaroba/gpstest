/*
 * Copyright (C) 2021 Sean J. Barbeau (sjbarbeau@gmail.com)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.gpstest.ui.theme

import androidx.compose.material.MaterialTheme
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.runtime.Composable

// Le tinte vengono dal design system condiviso Aviation OLED (CockpitTokens.kt).
// Il tema chiaro resta quello originale con la barra scura unificata; il tema scuro e'
// la palette OLED completa usata da Volo e Stato.

private val lightColors = lightColors(
    primary = CockpitTokens.CockpitBar,
    primaryVariant = CockpitTokens.BgDeep,
    secondary = CockpitTokens.AccentSky,
)

private val darkColors = darkColors(
    primary = CockpitTokens.AccentSky,
    primaryVariant = CockpitTokens.CockpitBar,
    secondary = CockpitTokens.AccentSky,
    secondaryVariant = CockpitTokens.AccentSky,
    background = CockpitTokens.BgDeep,
    surface = CockpitTokens.Surface1,
    error = CockpitTokens.AccentCrimson,
    onPrimary = CockpitTokens.BgDeep,
    onSecondary = CockpitTokens.BgDeep,
    onBackground = CockpitTokens.InkPrimary,
    onSurface = CockpitTokens.InkPrimary,
    onError = CockpitTokens.BgDeep,
)

@Composable
fun AppTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        // isSystemInDarkTheme()
        colors = if (darkTheme) darkColors else lightColors,
    ) {
        content()
    }
}