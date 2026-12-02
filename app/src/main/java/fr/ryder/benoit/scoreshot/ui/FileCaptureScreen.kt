package fr.ryder.benoit.scoreshot.ui

import android.graphics.BitmapFactory
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.ryder.benoit.scoreshot.GameManager
import fr.ryder.benoit.scoreshot.GameScreen
import fr.ryder.benoit.scoreshot.ScoreManager
import fr.ryder.benoit.scoreshot.TAG
import fr.ryder.benoit.scoreshot.UserPreferencesRepository
import fr.ryder.benoit.scoreshot.getExifDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlin.time.Clock


@Serializable
data class FileCaptureRoute(val screenId: String, val playerIndex: Int) : AppRoute {
    override val isTransient: Boolean get() = true
}


data class FileCaptureUiState(
    val screen: GameScreen,
    var playerIndex: Int,
)

@HiltViewModel(assistedFactory = FileCaptureViewModel.Factory::class)
class FileCaptureViewModel @AssistedInject constructor(
    @Assisted route: FileCaptureRoute,
    private val prefsRepo: UserPreferencesRepository,
    sharedStore: SharedStore,
) : ViewModel() {
    val editScoreSequence = sharedStore.editScoreSequence
    private val screen = GameManager.screens[route.screenId]!!

    private val _uiState = MutableStateFlow(FileCaptureUiState(screen = screen, playerIndex = route.playerIndex))
    val uiState: StateFlow<FileCaptureUiState> = _uiState.asStateFlow()

    @AssistedFactory
    interface Factory : AssistedViewModelFactory<FileCaptureRoute, FileCaptureViewModel>

    fun processingParallelism(): Int = prefsRepo.getPrefs().fileCaptureParallelism
}

enum class FileCaptureResult { ADDED, SKIPPED, ERROR }


@Composable
fun FileCaptureScreen(
    setUiState: (AppUiState) -> Unit,
    navigator: Navigator,
    snackbar: SnackbarHostState,
    viewModel: FileCaptureViewModel,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    setUiState(AppUiState("Capture ${uiState.screen.name}"))

    var entryCount by rememberSaveable { mutableIntStateOf(0) }  // 0 if not yet initialized
    var processed by rememberSaveable { mutableIntStateOf(0) }
    var skipped by rememberSaveable { mutableIntStateOf(0) }
    var errors by rememberSaveable { mutableIntStateOf(0) }
    var addedScoreIds = rememberSaveable { mutableStateListOf<Long>() }

    val pickFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) {
            // Picker closed/aborted: go back
            Log.i(TAG, "No URI (picking image aborted)")
            navigator.goBack()
            return@rememberLauncherForActivityResult
        }

        Log.i(TAG, "Processing ${uris.size} URIs")
        entryCount = uris.size
        val singleScore = uris.size == 1

        fun onError(message: String, e: Throwable?) {
            Log.e(TAG, message, e)
            if (singleScore) {
                scope.launch { snackbar.showSnackbar(message) }
            }
        }

        scope.launch {
            coroutineScope {
                // Limit parallelism
                // - Don't load too many images in memory at once
                // - Processing is limited by the I/O thread anyway
                val semaphore = Semaphore(viewModel.processingParallelism())
                // Load features once here, because features caching is not protected against cache stampede
                val features = GameManager.loadScreenImageFeatures(uiState.screen.featuresId)
                uris.map { uri ->
                    async {
                        semaphore.withPermit {
                            // Don't run in Defaults to avoid parsing multiple score values in parallel. This may cause timeouts
                            // (Methods change the context as needed anyway.)
                            // We could update UI values directly in `run`, but it's cleaner to return a state and process it afterwards.
                            val (status, addedId) = run {
                                val bitmap = withContext(Dispatchers.IO) {
                                    try {
                                        Log.d(TAG, "Opening picture ${uri}")
                                        context.contentResolver.openInputStream(uri).use {
                                            BitmapFactory.decodeStream(it)
                                        }
                                    } catch (e: Exception) {
                                        currentCoroutineContext().ensureActive()
                                        onError("Failed to load picture ${uri}", e)
                                        null
                                    }
                                } ?: return@run FileCaptureResult.ERROR to null

                                val playedAt = withContext(Dispatchers.IO) {
                                    context.contentResolver.openInputStream(uri)?.use {
                                        getExifDate(it)
                                    }
                                }

                                val gameId = uiState.screen.game.id
                                if (!singleScore && playedAt != null && ScoreManager.existsAtTime(gameId, playedAt)) {
                                    Log.i(TAG, "Skip duplicate score for game ${gameId} at ${playedAt}")
                                    return@run FileCaptureResult.SKIPPED to null
                                }

                                // Don't collect values yet, it will slow down initial processing
                                ScoreManager.insertPendingScoreFromImage(bitmap, uiState.screen, uiState.playerIndex, playedAt ?: Clock.System.now(), features = features, collectValues = false).fold(
                                    onSuccess = {
                                        Log.d(TAG, "Image successfully added: ${uri}")
                                        FileCaptureResult.ADDED to it
                                    },
                                    onFailure = {
                                        onError("Failed to process image ${uri}", it)
                                        FileCaptureResult.ERROR to null
                                    },
                                )
                            }

                            // Update UI values from processing result
                            processed += 1
                            when (status) {
                                FileCaptureResult.ADDED -> {
                                    require(addedId != null)
                                    addedScoreIds.add(addedId)
                                }
                                FileCaptureResult.SKIPPED -> { skipped += 1 }
                                FileCaptureResult.ERROR -> { errors += 1 }
                            }
                        }
                    }
                }.awaitAll()
            }

            Log.i(TAG, "All URIs processed: ${addedScoreIds.size} added, ${skipped} skipped, ${errors} errors")

            Log.i(TAG, "Initialize score values in background, sequentially")
            CoroutineScope(Job() + Dispatchers.Default).launch {
                ScoreManager.initializeScoreValuesSequentially(addedScoreIds)
            }

            // If there is only one URI: edit it immediately
            if (singleScore) {
                if (addedScoreIds.size == 1) {
                  navigator.navigate(viewModel.editScoreSequence.single(addedScoreIds[0]))
                } else {
                    // Error: go back (error has already been displayed)
                    navigator.goBack()
                }
            }
        }
    }

    // Display file picker when screen starts
    LaunchedEffect(Unit) {
        pickFileLauncher.launch(arrayOf("image/*"))
    }

    // Don't display the "import" summary if there is only one image
    if (entryCount > 1) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LinearProgressIndicator(progress = { processed.toFloat() / entryCount.toFloat() })

            Spacer(Modifier.size(18.dp))

            LabelAndValue("Processed", "${processed} / ${entryCount}")
            LabelAndValue("Added", "${addedScoreIds.size}", colorOrDimmed(addedScoreIds.size, MaterialTheme.colorScheme.onSurface))
            LabelAndValue("Skipped", "${skipped}", colorOrDimmed(skipped, MaterialTheme.colorScheme.onSurface))
            LabelAndValue("Errors", "${errors}", colorOrDimmed(errors, MaterialTheme.colorScheme.error))

            Spacer(Modifier.size(18.dp))

            //XXX Add a "revert" button, in case of errors?
            val complete = processed == entryCount

            Button(
                enabled = complete && addedScoreIds.isNotEmpty(),
                onClick = dropUnlessResumed {
                    Log.i(TAG, "Edit ${addedScoreIds.size} added scores")
                    val route = viewModel.editScoreSequence.multiple(addedScoreIds)
                    if (route == null) {
                      navigator.goBack()  // Should not happen
                    } else {
                      navigator.navigate(route)
                    }
                },
            ) {
                Icon(
                    imageVector = Icons.Filled.Edit,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize)
                )
                Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                Text("Edit added scores")
            }

            Spacer(Modifier.size(12.dp))

            FilledTonalButton(
                enabled = complete,
                onClick = dropUnlessResumed {
                    navigator.goBack()
                },
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize)
                )
                Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                Text("Back to capture")
            }
        }
    }
}

