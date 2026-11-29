package fr.ryder.benoit.scoreshot.ui

import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import fr.ryder.benoit.scoreshot.GameManager
import fr.ryder.benoit.scoreshot.ScoreManager
import fr.ryder.benoit.scoreshot.TAG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days


@Serializable
data object ExportBackupRoute : AppRoute

@Serializable
data object ExportGameScoresRoute : AppRoute


@Composable
fun ExportScoresScreen(
    setUiState: (AppUiState) -> Unit,
    snackbar: SnackbarHostState,
    backup: Boolean,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val title = if (backup) { "Export backup" } else { "Export scores" }
    setUiState(AppUiState(title))

    val exportDurationSteps = listOf<Pair<Duration?, String>>(
        1.days to "1 day",
        7.days to "1 week",
        14.days to "2 weeks",
        30.days to "1 month",
        60.days to "2 months",
        91.days to "3 months",
        182.days to "6 months",
        365.days to "1 year",
        null to "everything",
    )

    // Save the current date to avoid changing the filter result while the screen is active
    val now by remember { mutableStateOf(Clock.System.now()) }
    var selectedGame by rememberSaveable { mutableStateOf<String?>(null) }  // Not used for backup
    var selectedExporter by rememberSaveable { mutableStateOf<String?>(null) }  // null for the default exporter
    var selectedScreens = rememberSaveable { mutableStateListOf<String>() }  // Only used for backup
    var exportDurationIndex by remember { mutableIntStateOf(exportDurationSteps.size - 1) }
    var exportOnlyValidated by rememberSaveable { mutableStateOf(true) }
    var exportUpToPending by rememberSaveable { mutableStateOf(true) }

    val exportFilter by remember {
        derivedStateOf {
            ScoreManager.ExportFilter(
                game = selectedGame,
                screens = selectedScreens.toList(),
                begin = exportDurationSteps.getOrNull(exportDurationIndex)?.first?.let { now - it },
                validated = if (!exportOnlyValidated) {
                    null
                } else if (exportUpToPending) {
                    ScoreManager.ExportFilter.Validated.UP_TO_PENDING
                } else {
                    ScoreManager.ExportFilter.Validated.ALL
                },
            )
        }
    }

    var beginSliderState = rememberSliderState(
        value = exportDurationIndex.toFloat(),
        steps = exportDurationSteps.size - 2,
        trackRange = 0f..(exportDurationSteps.size - 1).toFloat(),
    )

    val filteredCount by produceState(initialValue = 0, exportFilter) {
        value = ScoreManager.filteredScoresCount(exportFilter)
    }

    val pickExportFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) {
            // Picker closed/aborted
            Log.i(TAG, "Empty URI (export aborted)")
            scope.launch { snackbar.showSnackbar("Export aborted") }
            return@rememberLauncherForActivityResult
        }

        fun onExportError(message: String, e: Throwable? = null) {
            Log.e(TAG, message, e)
            scope.launch(Dispatchers.Main) { snackbar.showSnackbar(message) }
        }

        Log.d(TAG, "Export scores to ${uri}")
        scope.launch(Dispatchers.IO) {
            val outputStream = context.contentResolver.openOutputStream(uri)
            outputStream.use { stream ->
                if (stream == null) {
                    onExportError("Failed to open file")
                    return@launch
                }
                val exporter = selectedExporter?.let { GameManager.exporters[it] }
                val count = ScoreManager.exportScores(stream, exportFilter, exporter)
                Log.i(TAG, "Exported ${count} scores")
                scope.launch(Dispatchers.Main) {
                    snackbar.showSnackbar("Exported ${count} scores")
                }
            }
        }
    }

    Column(
        modifier = Modifier
        .fillMaxSize()
        .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SelectionListItem(
            title = if (backup) { "Filter game" } else { "Exported game" },
            options = GameManager.games.values.map { it.id to it.shortName },
            isSelected = { it == selectedGame },
            onOptionSelected = { value ->
                selectedGame = if (selectedGame == value) { null } else { value }
                selectedExporter = null
                selectedScreens.clear()
            },
        )

        if (!backup && selectedGame != null) {
            val exporters = GameManager.gameExporters(selectedGame!!).map { it.id to it.name }
            if (exporters.isEmpty()) {
                Text("No exporter format for this game")
            } else {
                SelectionListItem(
                    title = "Export format",
                    options = exporters,
                    isSelected = { it == selectedExporter },
                    onOptionSelected = { value ->
                        if (selectedExporter != value) {
                            selectedExporter = value
                        }
                    },
                )
            }
        }

        if (backup) {
            HorizontalDivider()

            SelectionListItem(
                title = "Filter screens",
                options = selectedGame?.let { game -> GameManager.gameScreens(game).map { it.id to it.name } } ?: listOf(),
                isSelected = { it in selectedScreens },
                onOptionSelected = { value ->
                    if (!selectedScreens.remove(value)) {
                        selectedScreens.add(value)
                    }
                },
            )
        }

        if (backup || selectedExporter != null) {
            HorizontalDivider()

            if (backup) {
                ListItem(
                    onClick = { exportOnlyValidated = !exportOnlyValidated },
                    trailingContent = {
                        Switch(
                            checked = exportOnlyValidated,
                            enabled = selectedExporter == null,
                            onCheckedChange = { exportOnlyValidated = !exportOnlyValidated },
                        )
                    },
                ) {
                    Text("Export only validated scores")
                }
            } else {
                ListItem(
                    onClick = { exportUpToPending = !exportUpToPending },
                    trailingContent = {
                        Switch(
                            checked = exportUpToPending,
                            enabled = exportOnlyValidated,
                            onCheckedChange = { exportUpToPending = !exportUpToPending },
                        )
                    },
                ) {
                    Text("Export up to first non-validated score")
                }
            }

            ListItem(
                supportingContent = {
                    Slider(
                        state = beginSliderState,
                        onValueChange = {
                            beginSliderState.value = it
                            exportDurationIndex = it.toInt().coerceIn(0, exportDurationSteps.size - 1)
                        },
                    )
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Exported range")
                    Text(
                        text = exportDurationSteps.getOrNull(exportDurationIndex)?.second ?: "?",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            HorizontalDivider()

            Spacer(Modifier.size(12.dp))

            // Game exporters may apply additional filtering
            //TODO When using SQLite with JSON support, filter values in "count"
            val matchingPrefix = if (backup) "" else "≤"
            Text(when (filteredCount) {
                0 -> "No matching score"
                1 -> {
                    "${matchingPrefix}1 matching score"
                }
                else -> "${matchingPrefix}${filteredCount} matching scores"
            })

            Spacer(Modifier.size(12.dp))

            val buttonSize = ButtonDefaults.MediumContainerHeight

            FilledTonalButton(
                modifier = Modifier
                    .heightIn(buttonSize)
                    .padding(vertical = 12.dp),
                contentPadding = ButtonDefaults.contentPaddingFor(buttonSize),
                enabled = filteredCount > 0,
                onClick = {
                    val exporterSuffix = if (selectedExporter == null) {
                        val gameSuffix = selectedGame?.let { "-${selectedGame}" } ?: ""
                        "export${gameSuffix}"
                    } else {
                        selectedExporter
                    }
                    val dateSuffix = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
                    pickExportFileLauncher.launch("scoreshot-${exporterSuffix}-${dateSuffix}.json")
                },
            ) {
                Text("Export as JSON")
            }
        }
    }
}

