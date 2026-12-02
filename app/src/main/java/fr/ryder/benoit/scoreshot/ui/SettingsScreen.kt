package fr.ryder.benoit.scoreshot.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.ryder.benoit.scoreshot.UserPreferences
import fr.ryder.benoit.scoreshot.UserPreferencesRepository
import jakarta.inject.Inject
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt


@Serializable
data object SettingsRoute : AppRoute


@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val prefsRepo: UserPreferencesRepository,
) : ViewModel() {
    val uiState: StateFlow<UserPreferences> = prefsRepo.flow

    fun updateRepository(action: suspend (UserPreferencesRepository) -> Unit) {
        viewModelScope.launch { action(prefsRepo) }
    }
}


@Composable
fun SettingsScreen(
    setUiState: (AppUiState) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val prefs by viewModel.uiState.collectAsStateWithLifecycle()

    // Setup AppUiState
    LaunchedEffect(Unit) {
        setUiState(AppUiState(title = "Settings"))
    }

    SettingsPanel(
        prefs = prefs,
        withRepository = { viewModel.updateRepository(it) },
    )
}


@Composable
private fun SettingsPanel(
    prefs: UserPreferences,
    withRepository: (suspend (UserPreferencesRepository) -> Unit) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        SettingsSectionHeader("Screenshot cleanup")

        SettingsHelpText("""
            How to remove score screenshots, to control storage usage.
            Screenshots of scores not yet validated are never deleted.
        """.trimIndent().replace("\n", " "))

        SettingsSwitchItem(
            title = "Automatic cleanup",
            checked = prefs.screenshotCleanupAuto,
            onCheckedChange = { withRepository { r -> r.setScreenshotCleanupAuto(it) } },
        )

        SettingsChoiceItem(
            title = "Remove only after",
            values = UserPreferences.screenshotCleanupMinAgeDaysChoices.map { it.first },
            selectedValue = prefs.closestScreenshotCleanupMinAgeDays(),
            onValueSelected = { value ->
                withRepository { r -> r.setScreenshotCleanupMinAge(value) }
            },
            formatValue = { UserPreferences.formatScreenshotCleanupMinAgeDays(it) },
        )

        SettingsSectionHeader("Advanced settings")

        SettingsIntSliderItem(
            title = "File capture parallelism",
            value = prefs.fileCaptureParallelism,
            valueRange = 1..16,
            onValueChange = { withRepository { r -> r.setFileCaptureParallelism(it) } },
        )
    }
}


@Composable
private fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
    )
}

@Composable
private fun SettingsHelpText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}


@Composable
private fun SettingsSwitchItem(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    ListItem(
        onClick = { onCheckedChange(!checked) },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
            )
        },
    ) {
        Text(title)
    }
}

@Composable
private fun SettingsTextItem(
    title: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
) {
    var showDialog by remember { mutableStateOf(false) }

    ListItem(
        modifier = Modifier.fillMaxWidth(),
        supportingContent = {
            Text(value.ifBlank { "Not set" })
        },
        trailingContent = {
            Icon(Icons.Default.Edit, contentDescription = "Edit")
        },
        onClick = { showDialog = true },
    ) {
        Text(title)
    }

    if (showDialog) {
        var tempText by remember { mutableStateOf(value) }

        AlertDialog(
            title = { Text(title) },
            text = {
                OutlinedTextField(
                    value = tempText,
                    onValueChange = { tempText = it },
                    placeholder = { Text(placeholder) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            onDismissRequest = { showDialog = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        onValueChange(tempText)
                        showDialog = false
                    },
                ) {
                    Text("OK")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
fun <T> SettingsChoiceItem(
    title: String,
    values: List<T>,
    selectedValue: T,
    formatValue: (T) -> String,
    onValueSelected: (T) -> Unit,
) {
    var showDialog by remember { mutableStateOf(false) }

    ListItem(
        modifier = Modifier.clickable { showDialog = true },
        trailingContent = {
            Text(
                text = formatValue(selectedValue),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    ) {
        Text(title)
    }

    if (showDialog) {
        AlertDialog(
            title = { Text(title) },
            text = {
                Column(modifier = Modifier.selectableGroup()) {
                    values.forEach { value ->
                        val isSelected = (value == selectedValue)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = isSelected,
                                    onClick = {
                                        onValueSelected(value)
                                        showDialog = false
                                    },
                                    role = Role.RadioButton
                                )
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = null // Handled by the Row's selectable modifier
                            )
                            Text(
                                text = formatValue(value),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(start = 16.dp)
                            )
                        }
                    }
                }
            },
            onDismissRequest = { showDialog = false },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
fun SettingsIntSliderItem(
    title: String,
    value: Int,
    valueRange: IntRange,
    onValueChange: (Int) -> Unit,
) {
    var showDialog by remember { mutableStateOf(false) }

    ListItem(
        modifier = Modifier.clickable { showDialog = true },
        trailingContent = {
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    ) {
        Text(title)
    }

    if (showDialog) {
        var sliderState = rememberSliderState(
            value = value.coerceIn(valueRange).toFloat(),
            steps = (valueRange.count() - 2).coerceAtLeast(0),
            trackRange = valueRange.first.toFloat()..valueRange.last.toFloat(),
        )

        AlertDialog(
            title = { Text(title) },
            onDismissRequest = { showDialog = false },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        IconButton(
                            onClick = { sliderState.value -= 1 },
                            enabled = sliderState.value > valueRange.first,
                        ) {
                            Icon(Icons.Rounded.Remove, contentDescription = "Decrease")
                        }

                        Text(
                            text = sliderState.value.toString(),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )

                        IconButton(
                            onClick = { sliderState.value += 1 },
                            enabled = sliderState.value < valueRange.last,
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Increase")
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Slider(
                        modifier = Modifier.fillMaxWidth(),
                        state = sliderState,
                        onValueChange = { floatValue ->
                            val offset = (floatValue - valueRange.first).roundToInt()
                            sliderState.value = (valueRange.first + offset).coerceIn(valueRange).toFloat()
                        },
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = valueRange.first.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = valueRange.last.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onValueChange(sliderState.value.roundToInt().coerceIn(valueRange))
                        showDialog = false
                    },
                ) {
                    Text("OK")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

