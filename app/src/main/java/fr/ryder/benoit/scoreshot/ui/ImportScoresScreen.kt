package fr.ryder.benoit.scoreshot.ui

import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import fr.ryder.benoit.scoreshot.ScoreManager
import fr.ryder.benoit.scoreshot.TAG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable


@Serializable
data object ImportBackupRoute : AppRoute {
    override val isTransient: Boolean get() = true
}


@Composable
fun ImportScoresScreen(
    setUiState: (AppUiState) -> Unit,
    navigator: Navigator,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    setUiState(AppUiState("Import backup"))

    var result by remember { mutableStateOf<ScoreManager.ImportResult?>(null) }

    val pickFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) {
            // Picker closed/aborted
            Log.i(TAG, "Empty URI (import aborted)")
            navigator.goBack()
            return@rememberLauncherForActivityResult
        }

        fun onImportError(message: String, e: Throwable? = null) {
        }

        Log.i(TAG, "Import scores from ${uri}")
        scope.launch(Dispatchers.IO) {
            val outputStream = context.contentResolver.openInputStream(uri)
            outputStream.use {
                if (it == null) {
                    Log.e(TAG, "Failed to open file")
                    navigator.goBack()
                    return@launch
                }
                result = ScoreManager.importScoresFromJson(it)
                Log.i(TAG, "Import complete: ${result}")
            }
        }
    }

    LaunchedEffect(Unit) {
        pickFileLauncher.launch(arrayOf("application/json"))
    }

    result?.let { result ->
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LabelAndValue("Added", "${result.added}", colorOrDimmed(result.added, MaterialTheme.colorScheme.onSurface))
            LabelAndValue("Skipped", "${result.skipped}", colorOrDimmed(result.skipped, MaterialTheme.colorScheme.onSurface))
            LabelAndValue("Errors", "${result.errors}", colorOrDimmed(result.errors, MaterialTheme.colorScheme.error))
        }
    }
}

