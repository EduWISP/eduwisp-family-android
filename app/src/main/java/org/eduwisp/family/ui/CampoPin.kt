// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import org.eduwisp.family.R
import org.eduwisp.family.regole.Pin

/** Coperto in partenza; «Mostra» per rileggere quello che si scrive. */
@Composable
fun CampoPin(valore: String, cambia: (String) -> Unit, etichetta: String) {
    var visibile by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = valore,
        onValueChange = { v -> cambia(v.filter { it.isDigit() }.take(Pin.MAX)) },
        label = { Text(etichetta) },
        singleLine = true,
        visualTransformation = if (visibile) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            TextButton(onClick = { visibile = !visibile }) { Text(stringResource(if (visibile) R.string.nascondi else R.string.mostra)) }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = Modifier.fillMaxWidth(),
    )
}
