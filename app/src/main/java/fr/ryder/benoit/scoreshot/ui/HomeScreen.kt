package fr.ryder.benoit.scoreshot.ui

import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.ryder.benoit.scoreshot.ScoreManager
import fr.ryder.benoit.scoreshot.UserPreferences
import fr.ryder.benoit.scoreshot.UserPreferencesRepository
import jakarta.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days


@Serializable
data object HomeRoute : AppRoute


@HiltViewModel
class HomeViewModel @Inject constructor(
    prefsRepo: UserPreferencesRepository,
    sharedStore: SharedStore,
) : ViewModel() {
    val prefs = prefsRepo.flow
    val editScoreSequence = sharedStore.editScoreSequence
}


@Composable
fun HomeScreen(
    setUiState: (AppUiState) -> Unit,
    navigator: Navigator,
    snackbar: SnackbarHostState,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    LaunchedEffect(Unit) {
        setUiState(AppUiState(
            title = "Home",
            topActions = {
                IconButton(onClick = dropUnlessResumed { navigator.navigate(SettingsRoute) }) {
                    Icon(Icons.Default.Settings, contentDescription = "Settings")
                }
            },
        ))

        ScoreManager.autoRemoveImages()
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by viewModel.prefs.collectAsStateWithLifecycle()
    val pendingCount by produceState(0) { value = ScoreManager.pendingCount() }
    var isNavigating by remember { mutableStateOf(false) }

    val pickExportFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) {
            // Picker closed/aborted
            Log.i(TAG, "Empty URI (export aborted)")
            return@rememberLauncherForActivityResult
        }

        fun onExportError(message: String, e: Throwable? = null) {
            Log.e(TAG, message, e)
            scope.launch { snackbar.showSnackbar(message) }
        }

        Log.d(TAG, "Export scores to ${uri}")
        scope.launch(Dispatchers.IO) {
            val outputStream = context.contentResolver.openOutputStream(uri)
            outputStream.use {
                if (it == null) {
                    onExportError("Failed to open file")
                    return@launch
                } else {
                    ScoreManager.exportScoresToJson(it)
                }
            }
            Log.e(TAG, "Export complete")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.heightIn(60.dp),
            verticalAlignment = Alignment.CenterVertically,
        ){
            val text = when (pendingCount) {
                0 -> "All scores are validated"
                1 -> "1 score to validate"
                else -> "${pendingCount} scores to validate"
            }
            Text(text)

            if (pendingCount > 0) {
                Spacer(Modifier.size(12.dp))

                FilledTonalButton(
                    modifier = Modifier.testTag("EditPending"),
                    enabled = !isNavigating,
                    onClick = dropUnlessResumed {
                        scope.launch {
                            val ids = ScoreManager.pendingIds()
                            viewModel.editScoreSequence.multiple(ids)?.let {
                                navigator.navigate(it)
                            }
                        }
                    },
                ) {
                    Text("Edit")
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        FilledTonalButton(
            onClick = {
                pickExportFileLauncher.launch("scoreshot-export.json")
            },
        ) {
            Text("Export scores as JSON")
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        val minAge = settings.screenshotCleanupMinAgeDays
        FilledTonalButton(
            onClick = {
                scope.launch {
                    val n = ScoreManager.removeOldValidatedImages(Clock.System.now() - minAge.days)
                    if (n == 0) {
                        snackbar.showSnackbar("No screenshot removed")
                    } else {
                        snackbar.showSnackbar("{n} screenshot(s) removed")
                    }
                }
            },
        ) {
            val delay = UserPreferences.formatScreenshotCleanupMinAgeDays(minAge)
            Text("Cleanup screenshots older than ${delay}")
        }
    }
}




