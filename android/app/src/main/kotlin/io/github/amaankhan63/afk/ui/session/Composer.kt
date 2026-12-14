package io.github.amaankhan63.afk.ui.session

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.amaankhan63.afk.R

/** Lines the field grows to before it scrolls. */
private const val MAX_LINES = 5

private val FIELD_SHAPE = RoundedCornerShape(22.dp)
private val SEND_SIZE = 40.dp

/**
 * The Chat tab's text field and its send button. Its text, [value], may span lines; [onSend]
 * sends it as one line. A focus requester in [modifier] focuses the field. Text set from outside
 * (a picked command, text carried in from the terminal) puts the cursor at its end. With
 * [onAttach], a paperclip before the field picks files to send.
 */
@Composable
fun Composer(
    value: String,
    onChange: (String) -> Unit,
    onSend: () -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onAttach: (() -> Unit)? = null,
    bottomPadding: Dp = 12.dp
) {
    val colors = MaterialTheme.colorScheme
    // The field as last typed, cursor and all; while [value] holds other text, that text shows.
    var typed by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    val shown = if (typed.text == value) typed else TextFieldValue(value, TextRange(value.length))
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = if (onAttach != null) 2.dp else 10.dp, end = 10.dp)
            .padding(top = 8.dp, bottom = bottomPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onAttach != null) {
            // The button's own touch room would widen the gap before the field: the field
            // starts where the icon ends, as far from it as from the send button.
            IconButton(onClick = onAttach, modifier = Modifier.trimEnd(ATTACH_TRIM)) {
                Icon(
                    painterResource(R.drawable.ic_attach),
                    contentDescription = "Attach files",
                    tint = colors.onSurfaceVariant
                )
            }
        }
        OutlinedTextField(
            value = shown,
            onValueChange = {
                typed = it
                if (it.text != value) onChange(it.text)
            },
            modifier = Modifier.weight(1f),
            placeholder = { Text(placeholder) },
            maxLines = MAX_LINES,
            shape = FIELD_SHAPE,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colors.surfaceContainerLow,
                unfocusedContainerColor = colors.surfaceContainerLow,
                unfocusedBorderColor = colors.outline
            )
        )
        FilledIconButton(onClick = onSend, modifier = Modifier.size(SEND_SIZE)) {
            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
        }
    }
}

/** The icon sits in the middle of a 48dp button: 12dp of it shows as empty space. */
private val ATTACH_TRIM = 12.dp

/** Lays this out [by] narrower at the end; the part cut off still draws and takes touches. */
private fun Modifier.trimEnd(by: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout((placeable.width - by.roundToPx()).coerceAtLeast(0), placeable.height) {
        placeable.place(0, 0)
    }
}
