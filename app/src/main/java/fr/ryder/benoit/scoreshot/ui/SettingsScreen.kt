package fr.ryder.benoit.scoreshot.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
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
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("Cancel")
                }
            }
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

