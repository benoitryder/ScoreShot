@file:OptIn(FlowPreview::class)

package fr.ryder.benoit.scoreshot.ui

import android.graphics.BitmapFactory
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.ryder.benoit.scoreshot.GameManager
import fr.ryder.benoit.scoreshot.GameScreen
import fr.ryder.benoit.scoreshot.ImageFeatures
import fr.ryder.benoit.scoreshot.ScoreManager
import fr.ryder.benoit.scoreshot.TAG
import fr.ryder.benoit.scoreshot.getExifDate
import jakarta.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds


@Serializable
data object ExportScoresRoute : AppRoute


@HiltViewModel
class ExportScoresViewModel @Inject constructor(
    sharedStore: SharedStore,
) : ViewModel() {
    val editScoreSequence = sharedStore.editScoreSequence
}

@Composable
fun ExportScoresScreen(
    setUiState: (AppUiState) -> Unit,
    snackbar: SnackbarHostState,
    viewModel: ExportScoresViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    setUiState(AppUiState("Export scores"))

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
    var selectedGame by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedScreens = rememberSaveable { mutableStateListOf<String>() }
    var exportDurationIndex by remember { mutableStateOf<Int>(exportDurationSteps.size - 1) }
    var exportUpToPending by rememberSaveable { mutableStateOf(true) }

    val exportFilter by remember {
        derivedStateOf {
            ScoreManager.ExportFilter(
                game = selectedGame,
                screens = selectedScreens,
                begin = exportDurationSteps.getOrNull(exportDurationIndex)?.first?.let { now - it },
                upToPending = exportUpToPending,
            )
        }
    }

    var beginSliderState = rememberSliderState(
        value = exportDurationIndex.toFloat(),
        steps = exportDurationSteps.size - 2,
        trackRange = 0f..(exportDurationSteps.size - 1).toFloat(),
    )

    val filteredCount by produceState(initialValue = 0, exportFilter) {
        value = ScoreManager.filteredValidatedScoresCount(exportFilter)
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
            outputStream.use {
                if (it == null) {
                    onExportError("Failed to open file")
                    return@launch
                } else {
                    ScoreManager.exportScoresToJson(it, exportFilter)
                }
                Log.i(TAG, "Export complete")
                scope.launch(Dispatchers.Main) { snackbar.showSnackbar("Export complete") }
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
            title = "Filter game",
            options = GameManager.games.values.map { it.id to it.shortName },
            isSelected = { it == selectedGame },
            onOptionSelected = { value ->
                selectedGame = if (selectedGame == value) { null } else { value }
                selectedScreens.clear()
            },
        )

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

        HorizontalDivider()

        ListItem(
            onClick = { exportUpToPending = !exportUpToPending },
            trailingContent = {
                Switch(
                    checked = exportUpToPending,
                    onCheckedChange = { exportUpToPending = !exportUpToPending },
                )
            },
        ) {
            Text("Export up to non-validated scores")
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

        Text(when (filteredCount) {
            0 -> "No matching score"
            1 -> "1 matching score"
            else -> "${filteredCount} matching scores"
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
                pickExportFileLauncher.launch("scoreshot-export.json")
            },
        ) {
            Text("Export as JSON")
        }
    }
}

