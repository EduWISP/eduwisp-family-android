// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val colori = lightColorScheme(
    primary = Color(0xFF1E3A8A),
    secondary = Color(0xFF14B8A6),
)

@Composable
fun Tema(contenuto: @Composable () -> Unit) = MaterialTheme(colorScheme = colori, content = contenuto)
