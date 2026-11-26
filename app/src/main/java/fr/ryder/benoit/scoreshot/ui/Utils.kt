@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package fr.ryder.benoit.scoreshot.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DividerDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.ryder.benoit.scoreshot.SessionTools
import kotlin.time.Instant


/**
 * Single message with a title, centered
 */
@Composable
fun MessageContent(
    title: String,
    text: String,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text = title, fontSize = 16.sp)
        HorizontalDivider()
        Text(text = text, fontSize = 12.sp)
    }
}

/**
 * Loading indicator, with no progress, filling the space
 */
@Composable
fun LoadingContent() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        LoadingIndicator()
    }
}

/**
 * Horizontal divider with a text
 */
@Composable
fun HorizontalTextDivider(
    text: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        HorizontalDivider(modifier = Modifier.weight(1f))

        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp),
            style = MaterialTheme.typography.labelMedium,
            color = DividerDefaults.color,
        )

        HorizontalDivider(modifier = Modifier.weight(1f))
    }
}

/**
 * Horizontal divider with a session datetime
 */
@Composable
fun HorizontalSessionDivider(
    at: Instant,
    label: String,
    now: Instant,
) {
    Row(
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HorizontalDivider(modifier = Modifier.weight(1f))

        val date = SessionTools.formatSessionDateTime(at, now)
        Text(
            text = "${date} - ${label}",
            modifier = Modifier.padding(horizontal = 8.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.outline,
        )

        HorizontalDivider(modifier = Modifier.weight(1f))
    }
}


/**
 * List of selectable chips
 */
@Composable
fun <T> SelectionListItem(
    title: String,
    options: List<Pair<T, String>>,
    isSelected: (T) -> Boolean,
    onOptionSelected: (T) -> Unit,
) {
    ListItem(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = title)

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                options.forEach { (value, label) ->
                    FilterChip(
                        selected = isSelected(value),
                        onClick = { onOptionSelected(value) },
                        label = { Text(label) },
                    )
                }
            }
        }
    }
}

/**
 * Small text with a label and a value with a possibly dimmed color.
 */
@Composable
fun LabelAndValue(label: String, value: String, color: Color? = null) {
    Text(text = buildAnnotatedString {
        withStyle(style = SpanStyle(fontWeight = FontWeight.Bold)) { append("${label}: ") }
        if (color == null) {
            append(value)
        } else {
            withStyle(style = SpanStyle(color = color)) { append(value) }
        }
    })
}


/**
 * Return a color, or a dimmed gray if value is 0
 */
@Composable
fun colorOrDimmed(value: Int, color: Color): Color {
    return if (value > 0) {
        color
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
}

