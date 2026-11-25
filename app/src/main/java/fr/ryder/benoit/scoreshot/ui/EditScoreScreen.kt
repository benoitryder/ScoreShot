@file:OptIn(FlowPreview::class)

package fr.ryder.benoit.scoreshot.ui

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.RawOff
import androidx.compose.material.icons.filled.RawOn
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Unpublished
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.BottomAppBarDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TimePickerDialogDefaults
import androidx.compose.material3.TimePickerDisplayMode
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.isInputValid
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.ryder.benoit.scoreshot.BoolScoreValue
import fr.ryder.benoit.scoreshot.DatabaseTextSearchElement
import fr.ryder.benoit.scoreshot.FieldElement
import fr.ryder.benoit.scoreshot.Game
import fr.ryder.benoit.scoreshot.GameManager
import fr.ryder.benoit.scoreshot.GameProp
import fr.ryder.benoit.scoreshot.GameScreen
import fr.ryder.benoit.scoreshot.GameScreenMessage
import fr.ryder.benoit.scoreshot.IntScoreValue
import fr.ryder.benoit.scoreshot.PersistentPlayerScoreValues
import fr.ryder.benoit.scoreshot.PlayerScoreValues
import fr.ryder.benoit.scoreshot.Score
import fr.ryder.benoit.scoreshot.ScoreManager
import fr.ryder.benoit.scoreshot.ScoreValue
import fr.ryder.benoit.scoreshot.StringScoreValue
import fr.ryder.benoit.scoreshot.TAG
import fr.ryder.benoit.scoreshot.bitmapToMat
import fr.ryder.benoit.scoreshot.saveBitmapToGallery
import fr.ryder.benoit.scoreshot.use
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlin.time.toJavaInstant


@Serializable
data class EditScoreRoute(val scoreId: Long) : AppRoute


data class EditScoreUiState(
    val openDeleteDialog: Boolean = false,
    val photoSaved: Boolean = false,
    val rawMode: RawMode = RawMode.OFF,
) {
    enum class RawMode { ON, OFF, FORCED }
}


sealed interface EditScoreScoreState {
    data object Loading : EditScoreScoreState

    // Note: some values are "copied" from `score` which is constant.
    // The local state is assumed in sync with the database.
    data class Content(
        val score: Score,
        val scoreValues: PersistentPlayerScoreValues,
        val messages: List<GameScreenMessage>,
        val game: Game,
        val screen: GameScreen?,
        val playerIndex: Int?,
        val playedAt: Instant,
        val favorite: Boolean,
        val image: Bitmap?,
    ) : EditScoreScoreState

    data class Error(val cause: Throwable) : EditScoreScoreState
}

private typealias ScoreStateContent = EditScoreScoreState.Content

@HiltViewModel(assistedFactory = EditScoreViewModel.Factory::class)
class EditScoreViewModel @AssistedInject constructor(
    @Assisted route: EditScoreRoute,
    sharedStore: SharedStore,
) : ViewModel() {
    private val scoreId = route.scoreId
    val editScoreSequence: SharedStore.EditScoreSequence = sharedStore.editScoreSequence
    val photoEntry: SharedStore.LastPhoto.Entry? = sharedStore.lastPhoto.consume(scoreId)

    private var needSave = false

    /**
     * Job that calls updateScoreValuesJob and update messages
     */
    private var scoreValuesComputationJob: Job? = null

    private val _uiState = MutableStateFlow(EditScoreUiState())
    val uiState: StateFlow<EditScoreUiState> = _uiState.asStateFlow()

    private val _scoreState = MutableStateFlow<EditScoreScoreState>(EditScoreScoreState.Loading)
    val scoreState: StateFlow<EditScoreScoreState> = _scoreState.asStateFlow()

    @AssistedFactory
    interface Factory : AssistedViewModelFactory<EditScoreRoute, EditScoreViewModel>

    init {
        viewModelScope.launch {
            // Load required state values
            try {
                val score = ScoreManager.getScore(scoreId) ?: error("Score not found: ${scoreId}")
                assert(score.id == scoreId)

                val game = GameManager.games[score.game] ?: error("Game not found: ${score.game}")
                // Get the screen and run some sanity checks
                var screen: GameScreen? = null
                var playerIndex: Int? = null
                if (score.screen != null && score.playerIndex != null) {
                    screen = GameManager.screens[score.screen] ?: error("Screen not found: ${score.screen}")
                    require(screen.game.id == game.id) {
                        "Score game and screen mismatch: game is ${game.id}, screen's game is ${screen.game.id}"
                    }
                    require(score.playerIndex >= 0 && score.playerIndex < screen.playerCount) {
                        "Invalid player index ${score.playerIndex} for screen ${score.screen}"
                    }
                    playerIndex = score.playerIndex
                }

                // Update the state, without the image and score values for now
                _scoreState.value = ScoreStateContent(
                    score = score,
                    scoreValues = persistentMapOf(),
                    messages = listOf(),
                    game = game,
                    screen = screen,
                    playerIndex = playerIndex,
                    playedAt = score.playedAt,
                    favorite = score.favorite,
                    image = null,
                )
            } catch (e: Exception) {
                _scoreState.value = EditScoreScoreState.Error(e)
                return@launch
            }

            // Load image
            val image = ScoreManager.loadImage(scoreId)
            if (image != null) {
                _scoreState.update { (it as? ScoreStateContent)?.copy(image = image) ?: it }
            }

            // From here, state won't change, keep
            // Values could technically be updated, but it won't happen in practice
            var state = (_scoreState.value as? ScoreStateContent) ?: return@launch

            // Switch and stick to raw mode if there is no screen
            if (state.screen == null) {
                _uiState.update { it.copy(rawMode = EditScoreUiState.RawMode.FORCED) }
            }

            // Get initial score values from image if they are empty
            var newValues = ScoreManager.getInitializedScoreValues(state.score, image).toPersistentMap()

            if (state.screen != null) {
                // Compute score values, to always have screen values
                // Note: no need to save only for screen values
                val mergedValues = state.screen.getMergedGameProps()
                for (element in state.screen.elements) {
                    newValues = element.updateScoreValues(mergedValues, newValues, persistentMapOf())
                }
            }

            _scoreState.update { state.copy(scoreValues = newValues) }

            if (state.screen != null) {
                // Compute initial messages
                val newMessages = state.screen.computeMessages(state.scoreValues)
                if (newMessages.isNotEmpty()) {
                    _scoreState.update { state.copy(messages = newMessages) }
                }
            }
        }
    }

    private suspend fun doSaveScoreValues(state: ScoreStateContent) {
        scoreValuesComputationJob?.join() 
        Log.i(TAG, "Save score values for ${scoreId}")
        needSave = false
        ScoreManager.updateScoreValues(scoreId, state.scoreValues)
    }

    fun saveScore() {
        (_scoreState.value as? ScoreStateContent)?.let { state ->
            if (needSave) {
                viewModelScope.launch {
                    doSaveScoreValues(state)
                }
            }
        }
    }

    fun saveAndValidateScore() {
        (_scoreState.value as? ScoreStateContent)?.let { state ->
            // Note: forcibly save the score
            viewModelScope.launch {
                doSaveScoreValues(state)
                ScoreManager.validateScore(scoreId)
            }
        }
    }

    fun saveAndUnvalidateScore() {
        (_scoreState.value as? ScoreStateContent)?.let { state ->
            // Note: forcibly save the score
            viewModelScope.launch {
                doSaveScoreValues(state)
                ScoreManager.unvalidateScore(scoreId)
            }
        }
    }

    fun deleteScore() {
        // Note: no further action expected after deletion
        viewModelScope.launch {
            scoreValuesComputationJob?.cancel() 
            ScoreManager.deleteScore(scoreId)
        }
    }

    /**
     * Set new score values, update computed ones afterward
     *
     * Provided values are reflected to the state immediately, but computed
     * values are updated asynchronously. Only one computation can be active at a time.
     * If another one is running cancel it.
     * Technically, this may lead to a "thread timeout", but in practice it should not happen.
     *
     * "Current" score values are not refetched from `_scoreState` just before an update.
     * It should not be a problem since score updates should not happen in parallel.
     * Only one computation is active at a time, and user should not be fast enough for races.
     */
    fun setScoreValues(values: PlayerScoreValues) {
        viewModelScope.launch {
            (_scoreState.value as? ScoreStateContent)?.let { state ->
                val previousValues = state.scoreValues
                var newValues = previousValues.puttingAll(values)

                // If there is no actual change, stop there to avoid useless updates
                // In this case, don't cancel current computations
                if (newValues == previousValues) {
                    return@launch
                }

                // Apply "triggering" change immediately, so it will be remembered even if computation is canceled
                // Note that `needSave` is not set to true yet
                _scoreState.update { state.copy(scoreValues = newValues) }

                // Restart computations
                scoreValuesComputationJob?.cancel() 
                scoreValuesComputationJob = viewModelScope.launch {
                    // Run the "long" updates
                    //TODO Check for multiple/redundant update calls
                    // since computed values "refresh" the screen; and it makes the JS sandbox fail
                    if (state.screen != null) {
                        Log.i(TAG, "Update score values")
                        val mergedValues = state.screen.getMergedGameProps()
                        for (element in state.screen.elements) {
                            newValues = element.updateScoreValues(mergedValues, newValues, previousValues)
                        }
                    }
                    val newMessages = state.screen?.computeMessages(newValues) ?: listOf()

                    // Update the state with the computed values
                    _scoreState.update { state.copy(scoreValues = newValues, messages = newMessages) }
                    needSave = true
                }
            }
        }
    }

    fun recollectScoreValues(screen: GameScreen, playerIndex: Int) {
        (_scoreState.value as? ScoreStateContent)?.let { state ->
            state.image?.let { image ->
                viewModelScope.launch(Dispatchers.Default) {
                    scoreValuesComputationJob?.cancel()
                    // Don't use a background job here, it's definitely not needed
                    val detectedScoreValues = bitmapToMat(image).use {
                        screen.collectInitialPlayerScoreValues(it, playerIndex)
                    }
                    Log.i(TAG, "Score values recollected for player ${playerIndex}")
                    _scoreState.update { state.copy(
                        scoreValues = state.scoreValues.puttingAll(detectedScoreValues),
                        playerIndex = playerIndex,
                    ) }
                    ScoreManager.updateScoreScreenAndPlayer(scoreId, screen, playerIndex)
                    needSave = true
                }
            }
        }
    }

    fun setPlayedAt(playedAt: Instant) {
        (_scoreState.value as? ScoreStateContent)?.let { state ->
            viewModelScope.launch(Dispatchers.Default) {
                _scoreState.update { state.copy(playedAt = playedAt) }
                ScoreManager.updateScorePlayedAt(scoreId, playedAt)
            }
        }
    }

    fun toggleFavorite() {
        (_scoreState.value as? ScoreStateContent)?.let { state ->
            viewModelScope.launch(Dispatchers.Default) {
                val newFavorite = !state.favorite
                _scoreState.update { state.copy(favorite = newFavorite) }
                ScoreManager.updateScoreFavorite(scoreId, newFavorite)
            }
        }
    }

    fun showDeleteDialog() {
        // Note: it should be possible to delete a score not fully loaded
        // But it easier to implement this way, and safer (not risk to update/save after deletion)
        _uiState.update { it.copy(openDeleteDialog = true) }
    }

    fun hideDeleteDialog() {
        _uiState.update { it.copy(openDeleteDialog = false) }
    }

    fun toggleRawMode() {
        _uiState.update {
            val newRawMode = when (it.rawMode) {
                EditScoreUiState.RawMode.ON -> EditScoreUiState.RawMode.OFF
                EditScoreUiState.RawMode.OFF -> EditScoreUiState.RawMode.ON
                EditScoreUiState.RawMode.FORCED -> EditScoreUiState.RawMode.FORCED
            }
            it.copy(rawMode = newRawMode)
        }
    }

    suspend fun savePhotoToGallery(context: Context): Boolean {
        Log.i(TAG, "Save original score photo")
        // Note: `photoEntry != null` should be checked by the caller
        return photoEntry != null && try {
            saveBitmapToGallery(context, photoEntry.bitmap, photoEntry.instant)
            _uiState.update { it.copy(photoSaved = true) }
            true
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            false
        }
    }
}


@Composable
fun EditScoreScreen(
    setUiState: (AppUiState) -> Unit,
    navigator: Navigator,
    snackbar: SnackbarHostState,
    viewModel: EditScoreViewModel,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val scoreState by viewModel.scoreState.collectAsStateWithLifecycle()
    val scrollBehavior = BottomAppBarDefaults.exitAlwaysScrollBehavior()

    // Setup AppUiState
    LaunchedEffect(viewModel) {
        setUiState(AppUiState(
            title = "Edit score",
            bottomBar = {
                BottomAppBar(
                    scrollBehavior = scrollBehavior,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val state = scoreState as? ScoreStateContent
                        var rescanExpanded by remember { mutableStateOf(false) }
                        val validateIcon = if (state?.messages?.isEmpty() ?: false) Icons.Outlined.Check else Icons.Outlined.Warning

                        val validateEnabled = state?.let { state ->
                            val gameProps: Iterable<Map.Entry<String, GameProp>> = if (state.screen == null) {
                                state.game.props.entries
                            } else {
                                state.screen.getMergedGameProps()
                            }
                            gameProps.all { (key, value) -> value.optional || state.scoreValues[key] != null }
                        } ?: false

                        if (state?.score?.validated == true) {
                            // Save and continue
                            FilledIconButton(
                                enabled = validateEnabled,
                                onClick = dropUnlessResumed {
                                    viewModel.saveScore()
                                    viewModel.editScoreSequence.navigateToNext(navigator)
                                },
                            ) {
                                Icon(validateIcon, contentDescription = "Confirm")
                            }

                            // Unvalidate
                            IconButton(
                                onClick = dropUnlessResumed {
                                    viewModel.saveAndUnvalidateScore()
                                    viewModel.editScoreSequence.navigateToNext(navigator)
                                },
                            ) {
                                Icon(Icons.Outlined.Unpublished, contentDescription = "Unvalidate")
                            }
                        } else {
                            //XXX When using separate icons, use CheckAlert
                            // Validate the score, then go to next score
                            FilledIconButton(
                                enabled = validateEnabled,
                                onClick = dropUnlessResumed {
                                    viewModel.saveAndValidateScore()
                                    viewModel.editScoreSequence.navigateToNext(navigator)
                                },
                            ) {
                                Icon(validateIcon, contentDescription = "Validate")
                            }

                            // Fill later: go to next score
                            IconButton(
                                onClick = dropUnlessResumed {
                                    viewModel.saveScore()
                                    viewModel.editScoreSequence.navigateToNext(navigator)
                                },
                            ) {
                                Icon(Icons.Outlined.Schedule, contentDescription = "Fill later")
                            }
                        }

                        // Rescan text
                        ExposedDropdownMenuBox(
                            expanded = rescanExpanded,
                            onExpandedChange = { rescanExpanded = it },
                        ) {
                            IconButton(
                                onClick = { rescanExpanded = true },
                            ) {
                                Icon(Icons.Outlined.ImageSearch, contentDescription = "Change player and reset")
                            }
                            ExposedDropdownMenu(
                                expanded = rescanExpanded,
                                onDismissRequest = { rescanExpanded = false },
                                modifier = Modifier.width(IntrinsicSize.Max),
                            ) {
                                if (state?.screen != null) {
                                    for (playerIndex in 0..<state.screen.playerCount) {
                                        DropdownMenuItem(
                                            text = { Text("Reset for P${playerIndex + 1}") },
                                            onClick = {
                                                rescanExpanded = false
                                                viewModel.recollectScoreValues(state.screen, playerIndex)
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        // Toggle favorite
                        IconButton(onClick = { viewModel.toggleFavorite() }) {
                            val icon = if (state?.favorite == true) Icons.Default.Star else Icons.Outlined.StarBorder
                            Icon(icon, contentDescription = "Favorite")
                        }
                    }
                }
            },
            topActions = {
                // Save photo (if available)
                if (viewModel.photoEntry != null) {
                    IconButton(
                        enabled = !uiState.photoSaved,
                        onClick = {
                            scope.launch {
                                if (viewModel.savePhotoToGallery(context)) {
                                    scope.launch { snackbar.showSnackbar("Original photo saved") }
                                } else {
                                    scope.launch { snackbar.showSnackbar("Failed to save photo") }
                                }
                            }
                        }
                    ) {
                        Icon(Icons.Default.Save, contentDescription = "Save photo")
                    }
                }

                // Delete then go back
                IconButton(onClick = { viewModel.showDeleteDialog() }) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete")
                }

                // Switch raw mode
                IconButton(
                    enabled = uiState.rawMode != EditScoreUiState.RawMode.FORCED,
                    onClick = { viewModel.toggleRawMode() },
                ) {
                    val icon = if (uiState.rawMode == EditScoreUiState.RawMode.OFF) {
                        Icons.Default.RawOn
                    } else {
                        Icons.Default.RawOff
                    }
                    Icon(icon, contentDescription = "Toggle raw mode")
                }
            },
        ))
    }

    // Save data when composition is paused or stopped
    // Note: saving on STOP should be enough, no need to save on PAUSE too
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        viewModel.saveScore()
    }

    // Deletion popup
    if (uiState.openDeleteDialog) {
        AlertDialog(
            title = { Text("Delete") },
            text = { Text(text = "Are you sure you want to permanently delete this score?") },
            onDismissRequest = { viewModel.hideDeleteDialog() },
            confirmButton = {
                TextButton(
                    onClick = dropUnlessResumed {
                        viewModel.deleteScore()
                        viewModel.hideDeleteDialog()  // Not needed, just in case
                        viewModel.editScoreSequence.navigateToNext(navigator)
                    },
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.hideDeleteDialog() }) {
                    Text("Cancel")
                }
            },
        )
    }

    when (val state = scoreState) {
        is EditScoreScoreState.Loading -> {
            LoadingContent()
        }
        is EditScoreScoreState.Error -> {
            MessageContent("Error", state.cause.toString())
        }
        is EditScoreScoreState.Content -> {
            val focusManager = LocalFocusManager.current

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Score picture
                state.image?.let { bitmap ->
                    ScoreImage(bitmap)
                    HorizontalDivider()
                }

                // Score values table
                Column(
                    modifier = Modifier
                        .padding(horizontal = 8.dp)
                        .fillMaxWidth()
                        .imePadding()
                        .nestedScroll(scrollBehavior.nestedScrollConnection)
                        .verticalScroll(rememberScrollState())
                        .pointerInput(Unit) {
                            // Unfocus and show bottom bar when tapping outside text fields
                            detectTapGestures(
                                onTap = {
                                    focusManager.clearFocus()
                                    //TODO Use a cleaner approach, or reverse the scrollBehavior
                                    scrollBehavior.state.heightOffset = 0f
                                }
                            )
                        },
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (uiState.rawMode == EditScoreUiState.RawMode.OFF && state.screen != null) {
                        ScreenElementsTable(
                            screen = state.screen,
                            scoreValues = state.scoreValues,
                            messages = state.messages,
                            onChanges = { viewModel.setScoreValues(it) },
                        )
                    } else {
                        Spacer(Modifier.size(8.dp))

                        DateTimeField(
                            title = "Played at",
                            value = state.playedAt,
                            onChange = { viewModel.setPlayedAt(it) },
                        )

                        GameValuesTable(
                            game = state.game,
                            scoreValues = state.scoreValues,
                            onChanges = { viewModel.setScoreValues(it) },
                        )
                    }

                    CommentField(
                        value = state.scoreValues["comment"],
                        onChange = { viewModel.setScoreValues(mapOf("comment" to it)) },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (state.messages.isNotEmpty()) {
                        Spacer(Modifier.size(8.dp))

                        //TODO Use a separate container for messages
                        for (message in state.messages) {
                            Row(modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.Warning, contentDescription = "Warning")
                                Text(message.message)
                            }
                        }
                    }

                    // Show content behind system bar, but pad at the end
                    Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.systemBars))
                }
            }
        }
    }
}


@Composable
private fun ScoreImage(bitmap: Bitmap) {
    val bitmapSize = Size(bitmap.width.toFloat(), bitmap.height.toFloat())
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(Size.Zero) }

    fun applyTransformation(centroid: Offset, newScale: Float, offsetChange: Offset) {
        val oldScale = scale
        val effectiveCentroid = centroid - size.center
        val newOffset = offset + effectiveCentroid / oldScale - effectiveCentroid / newScale - offsetChange / oldScale
        scale = newScale
        val maxHalfOffset = size.center - bitmapSize.center * (size.width / bitmapSize.width) / scale
        offset = Offset(
            newOffset.x.coerceIn(-maxHalfOffset.x, maxHalfOffset.x),
            newOffset.y.coerceIn(-maxHalfOffset.y, maxHalfOffset.y),
        )
    }

    val state = rememberTransformableState { centroid, zoomChange, offsetChange, _ ->
        val newScale = (scale * zoomChange).coerceIn(1f, 5f)
        applyTransformation(centroid.takeIf { it.isSpecified } ?: size.center, newScale, offsetChange)
    }

    Box(
        modifier = Modifier
            .onSizeChanged { size = it.toSize() }
            .fillMaxWidth()
            .aspectRatio(bitmapSize.width / bitmapSize.height)
            .clip(RectangleShape),
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentScale = ContentScale.FillWidth,
            contentDescription = "Screen image",
            modifier = Modifier
                .transformable(state = state)
                .matchParentSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { tapOffset ->
                            val newScale = if (scale > 1.3) 1f else 2f
                            applyTransformation(tapOffset, newScale, Offset.Zero)
                        }
                    )
                }
                .graphicsLayer(
                    translationX = -offset.x * scale,
                    translationY = -offset.y * scale,
                    scaleX = scale,
                    scaleY = scale,
                ),
        )
    }
}


/**
 * Table of screen elements (fields, search bar, ...)
 */
@Composable
private fun ScreenElementsTable(
    screen: GameScreen,
    scoreValues: PlayerScoreValues,
    messages: List<GameScreenMessage>,
    onChanges: (PlayerScoreValues) -> Unit,
) {
    val mergedGameProps = screen.getMergedGameProps()

    for (element in screen.elements) {
        when (element) {
            is FieldElement -> {
                val gameValue = mergedGameProps[element.key] ?: run {
                    Log.e(TAG, "FieldElement '${element.key}': no matching game value")
                    continue
                }
                Row(
                    modifier = Modifier
                        .padding(horizontal = 8.dp)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = gameValue.displayName,
                        modifier = Modifier.weight(1f),
                    )
                    ScoreValueField(
                        gameProp = gameValue,
                        value = scoreValues[element.key],
                        choices = element.choices,
                        hasWarning = messages.any { it.key == element.key },
                        onChange = { onChanges(mapOf(element.key to it)) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            is DatabaseTextSearchElement -> {
                SearchField(
                    element = element,
                    onItemSelected = {
                        val values = mutableMapOf<String, ScoreValue?>()
                        element.setScoreValuesFromId(it, mergedGameProps, values)
                        onChanges(values)
                    }
                )
            }
            else -> {}
        }
    }
}


/**
 * Table of game elements
 */
@Composable
private fun GameValuesTable(
    game: Game,
    scoreValues: PlayerScoreValues,
    onChanges: (PlayerScoreValues) -> Unit,
) {
    for ((key, gameValue) in game.props) {
        Row(
            modifier = Modifier
                .padding(horizontal = 8.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = gameValue.displayName,
                modifier = Modifier.weight(1f),
            )
            ScoreValueField(
                gameProp = gameValue,
                value = scoreValues[key],
                choices = null,
                hasWarning = false,
                onChange = { onChanges(mapOf(key to it)) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}


@Composable
private fun ScoreValueField(
    gameProp: GameProp,
    value: ScoreValue?,
    choices: Map<String, String>?,
    hasWarning: Boolean,
    onChange: (ScoreValue?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isError = (!gameProp.optional && value == null) || hasWarning

    if (gameProp.format == "bool") {
        val boolValue: Boolean? = (value as? BoolScoreValue)?.value
        val state = when (boolValue) {
            null -> ToggleableState.Indeterminate
            true -> ToggleableState.On
            false -> ToggleableState.Off
        }
        val colors = if (isError) {
            CheckboxDefaults.colors(
                checkedBorderColor = MaterialTheme.colorScheme.error,
                uncheckedBorderColor = MaterialTheme.colorScheme.error,
            )
        } else {
            CheckboxDefaults.colors()
        }

        TriStateCheckbox(
            modifier = modifier,
            state = state,
            colors = colors,
            onClick = {
                onChange(when (boolValue) {
                    null -> BoolScoreValue(true)
                    true -> BoolScoreValue(false)
                    false -> null
                })
            },
        )
    } else if (choices == null) {
        val initialText = value?.toString() ?: ""
        val currentInitialText by rememberUpdatedState(initialText)

        // Shared code for "int" and "str"
        val isInt = gameProp.format == "int"
        var fieldValue by remember { mutableStateOf(TextFieldValue(initialText)) }
        val textAlign = if (isInt) TextAlign.Right else TextAlign.Left

        LaunchedEffect(initialText) {
            // Reset field content if value from the model changes
            if (initialText != fieldValue.text) {
                fieldValue = fieldValue.copy(text = initialText, selection = TextRange(initialText.length))
            }

        }

        LaunchedEffect(Unit) {
            // Parse text into a ScoreValue
            // Use debounce to not recompute state values at each update
            snapshotFlow { fieldValue.text }
                .filter { it != currentInitialText }
                .debounce(500.milliseconds)
                .collectLatest {
                    val scoreValue = if (isInt) {
                        val n = it.toIntOrNull()
                        if (n != null && n >= 0) IntScoreValue(n) else null
                    } else {
                        if (it.isEmpty()) null else StringScoreValue(it)
                    }
                    onChange(scoreValue)
                }
        }

        // Use LaunchedEffect to delay the selection after all tap processing
        // Otherwise, selection may be canceled by tap
        var isFocused by remember { mutableStateOf(false) }
        LaunchedEffect(isFocused) {
            if (isFocused) {
                fieldValue = fieldValue.copy(selection = TextRange(fieldValue.text.length, 0))
            }
        }

        TextField(
            modifier = modifier
                .onFocusChanged { isFocused = it.isFocused },
            value = fieldValue,
            isError = isError,
            singleLine = true,
            keyboardOptions = if (isInt) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
            textStyle = TextStyle(textAlign = textAlign),
            onValueChange = { fieldValue = it }
        )
    } else {
        val initialText = value?.toString() ?: ""
        var expanded by remember { mutableStateOf(false) }

        ExposedDropdownMenuBox(
            modifier = modifier,
            expanded = expanded,
            onExpandedChange = { expanded = it },
        ) {
            TextField(
                modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                value = initialText,
                isError = isError,
                readOnly = true,
                singleLine = true,
                onValueChange = {
                    onChange(if (it.isEmpty()) null else StringScoreValue(it))
                },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            )
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                DropdownMenuItem(
                    text = { Text("(unset)", fontStyle = FontStyle.Italic) },
                    onClick = {
                        expanded = false
                        onChange(null)
                    },
                )
                for ((key, text) in choices) {
                    DropdownMenuItem(
                        text = { Text(text) },
                        onClick = {
                            expanded = false
                            onChange(StringScoreValue(key))
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchField(
    element: DatabaseTextSearchElement,
    onItemSelected: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }

    var items by remember(element) { mutableStateOf<List<DatabaseTextSearchElement.SearchItem>?>(null) }
    if (expanded && items == null) {
        Log.i(TAG, "Loading search items")
        //TODO Check it's not called multiple times
        items = element.loadTextItems()
    }

    val suggestions = remember(query, items) {
        if (query.isBlank() || items == null) {
            emptyList()
        } else {
            items!!
                .filter { it.text.contains(query, ignoreCase = true) }
                .take(10)
        }
    }

    ExposedDropdownMenuBox(
        expanded = expanded && suggestions.isNotEmpty(),
        onExpandedChange = { expanded = !expanded },
        modifier = modifier,
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = {
                query = it
                expanded = true
            },
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable)
                .fillMaxWidth(),
            singleLine = true,
            label = { Text(element.textDisplay) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = "Search") },
        )

        ExposedDropdownMenu(
            expanded = expanded && suggestions.isNotEmpty(),
            onDismissRequest = { expanded = false }
        ) {
            suggestions.forEach { item ->
                DropdownMenuItem(
                    text = { Text(item.text) },
                    onClick = {
                        query = ""
                        expanded = false
                        onItemSelected(item.id)
                    }
                )
            }
        }
    }
}


@Composable
private fun CommentField(
    value: ScoreValue?,
    onChange: (ScoreValue?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val initialText = value?.toString() ?: ""
    val currentInitialText by rememberUpdatedState(initialText)
    var fieldValue by remember { mutableStateOf(TextFieldValue(initialText)) }

    // Note: code is copied from `ScoreValueField`

    LaunchedEffect(initialText) {
        // Reset field content if value from the model changes
        if (initialText != fieldValue.text) {
            fieldValue = fieldValue.copy(text = initialText, selection = TextRange(initialText.length))
        }
    }

    LaunchedEffect(Unit) {
        // Parse text into a ScoreValue
        // Use debounce to not recompute state values at each update
        snapshotFlow { fieldValue.text }
            .debounce(500.milliseconds)
            .filter { it != currentInitialText }
            .collectLatest {
                val scoreValue = if (it.isEmpty()) null else StringScoreValue(it)
                onChange(scoreValue)
            }
    }

    OutlinedTextField(
        modifier = modifier,
        label = { Text("Personal notes") },
        value = fieldValue,
        singleLine = false,
        onValueChange = { fieldValue = it },
    )
}


private val fullDateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd, HH:mm")

@Composable
private fun DateTimeField(
    title: String,
    value: Instant,
    onChange: (Instant) -> Unit,
) {
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    val javaValue = remember(value) { value.toJavaInstant().atZone(ZoneId.systemDefault()) }
    val formattedDateTime = remember(javaValue) { fullDateFormatter.format(javaValue) }

    Row(
        modifier = Modifier
            .padding(horizontal = 8.dp)
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(
            onClick = { showDatePicker = true },
            shape = ButtonDefaults.squareShape,
            modifier = Modifier.weight(1f),
        ) {
            Text(formattedDateTime)
        }
    }

    // It's fine to remember it here; datetime will not be updated from outside
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = value.toEpochMilliseconds())
    val timePickerState = rememberTimePickerState(initialHour = javaValue.hour, initialMinute = javaValue.minute)

    if (showDatePicker) {
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDatePicker = false
                        showTimePicker = true
                    },
                ) {
                    Text("OK")
                }
            },
        ) {
            DatePicker(
                state = datePickerState,
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        }
    } else if (showTimePicker) {
        TimePickerDialog(
            title = { TimePickerDialogDefaults.Title(displayMode = TimePickerDisplayMode.Picker) },
            onDismissRequest = { showTimePicker = false },
            confirmButton = {
                TextButton(
                    enabled = timePickerState.isInputValid,
                    onClick = {
                        showTimePicker = false
                        // Note: it is not possible to select the exact time during daylight saving switch
                        val timeOffset = timePickerState.hour * 3600 + timePickerState.minute * 60
                        datePickerState.selectedDateMillis?.let {
                            onChange(Instant.fromEpochMilliseconds(it + timeOffset * 1000))
                        }
                    },
                ) {
                    Text("OK")
                }
            }
        ) {
            TimePicker(state = timePickerState)
        }
    }
}
