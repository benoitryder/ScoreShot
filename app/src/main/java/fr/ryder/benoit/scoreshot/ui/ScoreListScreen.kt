@file:OptIn(ExperimentalCoroutinesApi::class)

package fr.ryder.benoit.scoreshot.ui

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.minus
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.FilterAltOff
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.insertSeparators
import androidx.paging.map
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.ryder.benoit.scoreshot.GameManager
import fr.ryder.benoit.scoreshot.PlayerScoreValues
import fr.ryder.benoit.scoreshot.RecentScoreInfo
import fr.ryder.benoit.scoreshot.ScoreManager
import fr.ryder.benoit.scoreshot.ScoreValue
import fr.ryder.benoit.scoreshot.SessionTools
import jakarta.inject.Inject
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlin.time.Instant


@Serializable
data object ScoreListRoute : AppRoute


data class ScoreListUiState(
    val openDeleteDialog: Boolean = false,
    val expandedValues: PersistentMap<Long, PlayerScoreValues> = persistentMapOf(),
    val selectedScores: PersistentList<RecentScoreInfo> = persistentListOf(),
) {
    val hasSelection: Boolean get() = selectedScores.isNotEmpty()
}


@HiltViewModel
class ScoreListViewModel @Inject constructor(
    val sharedStore: SharedStore,
) : ViewModel() {
    private val _uiState = MutableStateFlow(ScoreListUiState())
    val uiState: StateFlow<ScoreListUiState> = _uiState.asStateFlow()

    private val _searchFilter = MutableStateFlow(ScoreManager.RecentFilter())
    val searchFilter = _searchFilter.asStateFlow()

    val scoresPagingFlow: Flow<PagingData<ScoreListItemModel>> = _searchFilter
        // Note: .debounce().distinctUntilChanged() not needed for current filter fields
        .flatMapLatest { filter ->
            ScoreManager.listRecent(filter)
                .map { pagingData ->
                    pagingData
                        .map { ScoreListItemModel.Score(it) }
                        .insertSeparators<ScoreListItemModel.Score, ScoreListItemModel> { before, after ->
                            val split = if (after == null) {
                                null
                            } else if (before == null) {
                                after.value
                            } else if (before.value.game != after.value.game) {
                                after.value
                            } else if (before.value.playedAt - after.value.playedAt >= SessionTools.SESSION_GAP) {
                                after.value
                            } else {
                                null
                            }
                            split?.let { ScoreListItemModel.Session(it.playedAt, it.game) }
                        }
                }
        }
        .cachedIn(viewModelScope)

    fun clearSearchFilter() {
        _searchFilter.value = ScoreManager.RecentFilter()
    }

    fun filterSelectionStages() {
        if (_uiState.value.hasSelection) {
            _searchFilter.update {
                it.copy(stages = _uiState.value.selectedScores.mapNotNull { score -> score.stage })
            }
            // Clear both selection and expanded values
            _uiState.update {
                it.copy(
                    selectedScores = persistentListOf(),
                    expandedValues = persistentMapOf(),
                )
            }
        }
    }

    fun showDeleteDialog() {
        _uiState.update { it.copy(openDeleteDialog = true) }
    }

    /**
     * Confirm deletion of selected items.
     */
    fun confirmDeleteDialog() {
        val deletedScores = _uiState.value.selectedScores.toList()
        _uiState.update {
            it.copy(
                selectedScores = persistentListOf(),
                openDeleteDialog = false,
            )

        }
        viewModelScope.launch {
            Log.i(TAG, "Delete ${deletedScores.size} scores")
            deletedScores.forEach { ScoreManager.deleteScore(it.id) }
            // Note: the PagingSource for scores will be updated
        }
    }

    /**
     * Cancel deletion of items.
     */
    fun cancelDeleteDialog() {
        _uiState.update { it.copy(openDeleteDialog = false) }
    }

    fun toggleSelection(score: RecentScoreInfo) {
        _uiState.update { state ->
            var selected = state.selectedScores
            val found = selected.find { it.id == score.id }
            selected = if (found == null) {
                selected.adding(score)
            } else {
                selected.removing(found)
            }
            state.copy(selectedScores = selected)
        }
    }

    fun clearSelection() {
        _uiState.update {
            it.copy(selectedScores = persistentListOf())
        }
    }

    fun toggleExpand(scoreId: Long) {
        val values = _uiState.value.expandedValues[scoreId]
        if (values == null) {
            // Values not expanded: expand them
            _uiState.update { it.copy(expandedValues = it.expandedValues.putting(scoreId, mapOf())) }
            viewModelScope.launch {
                ScoreManager.getScore(scoreId)?.let { score ->
                    _uiState.update { it.copy(expandedValues = it.expandedValues.putting(scoreId, score.values)) }
                }
            }
        } else {
            _uiState.update { it.copy(expandedValues = it.expandedValues.removing(scoreId)) }
        }
    }
}


sealed interface ScoreListItemModel {
    data class Score(val value: RecentScoreInfo) : ScoreListItemModel
    data class Session(val end: Instant, val game: String) : ScoreListItemModel
}


@Composable
fun ScoreListScreen(
    setUiState: (AppUiState) -> Unit,
    navigator: Navigator,
    viewModel: ScoreListViewModel = hiltViewModel(),
) {
    val scope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val searchFilter by viewModel.searchFilter.collectAsStateWithLifecycle()
    val scores = viewModel.scoresPagingFlow.collectAsLazyPagingItems()
    val now = remember { Clock.System.now() }

    LaunchedEffect(uiState.selectedScores, uiState.openDeleteDialog) {
        setUiState(AppUiState(
            title = "Scores",
            topActions = {
                if (uiState.hasSelection) {
                    IconButton(
                        onClick = {
                            if (uiState.hasSelection) {
                                val ids = uiState.selectedScores.map { it.id }
                                navigator.navigate(viewModel.sharedStore.editScoreSequence.multiple(ids)!!)
                            }
                        },
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit")
                    }
                    IconButton(onClick = { viewModel.showDeleteDialog() }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete")
                    }
                }
                if (!searchFilter.isEmpty()) {
                    IconButton(onClick = { viewModel.clearSearchFilter() }) {
                        Icon(Icons.Default.FilterAltOff, contentDescription = "Clear filter")
                    }
                } else if (uiState.hasSelection) {
                    IconButton(onClick = { viewModel.filterSelectionStages() }) {
                        Icon(Icons.Default.FilterAlt, contentDescription = "Filter selection")
                    }
                } else {
                    IconButton(enabled = false, onClick = {}) {
                        Icon(Icons.Default.FilterAlt, contentDescription = "Filter")
                    }
                }
            },
            onBack = {
                // Empty selection if active, otherwise go back
                if (uiState.hasSelection) {
                    viewModel.clearSelection()
                } else if (!searchFilter.isEmpty()) {
                    viewModel.clearSearchFilter()
                } else {
                    navigator.goBack()
                }

            }
        ))
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(scores.itemCount) { index ->
            scores[index]?.let { entry ->
                when (entry) {
                    is ScoreListItemModel.Score -> {
                        val values = uiState.expandedValues[entry.value.id]
                        ScoreListItem(
                            entry = entry.value,
                            expandedValues = values,
                            selected = uiState.selectedScores.any { it.id == entry.value.id },
                            onClick = {
                                if (uiState.hasSelection) {
                                    // Selection in progress: toggle current item
                                    viewModel.toggleSelection(entry.value)
                                } else {
                                    viewModel.toggleExpand(entry.value.id)
                                }
                            },
                            onLongClick = {
                                if (!uiState.hasSelection) {
                                    Log.d(TAG, "Start selection with score ${entry.value.id}")
                                    viewModel.toggleSelection(entry.value)
                                }
                            },
                            trailingContent = {
                                if (!uiState.hasSelection) {
                                    // No selection: display favorite or edit button
                                    if (entry.value.validated) {
                                        IconButton(
                                            onClick = {
                                                scope.launch { ScoreManager.updateScoreFavorite(entry.value.id, !entry.value.favorite) }
                                            }
                                        ) {
                                            val icon = if (entry.value.favorite) Icons.Default.Star else Icons.Outlined.StarBorder
                                            Icon(icon, contentDescription = "Favorite")
                                        }
                                    } else {
                                        IconButton(
                                            onClick = dropUnlessResumed {
                                                val editScoreSequence = viewModel.sharedStore.editScoreSequence
                                                navigator.navigate(editScoreSequence.single(entry.value.id))
                                            },
                                        ) {
                                            Icon(Icons.Default.Edit, contentDescription = "Edit")
                                        }
                                    }
                                } else {
                                    // Selection: display expand/fold buttons
                                    IconButton(
                                        onClick = { viewModel.toggleExpand(entry.value.id) },
                                    ) {
                                        if (values == null) {
                                            Icon(Icons.Default.UnfoldMore, contentDescription = "Unfold")
                                        } else {
                                            Icon(Icons.Default.UnfoldLess, contentDescription = "Fold")
                                        }
                                    }
                                }
                            },
                        )
                    }
                    is ScoreListItemModel.Session -> HorizontalSessionDivider(entry.end, GameManager.gameShortName(entry.game), now)
                }
            }
        }
    }

    // Deletion popup
    if (uiState.openDeleteDialog) {
        AlertDialog(
            title = { Text("Delete scores") },
            text = {
                if (uiState.selectedScores.size == 1) {
                    Text(text = "Permanently delete this score?")
                } else {
                    Text(text = "Permanently delete ${uiState.selectedScores.size} scores?")
                }
            },
            onDismissRequest = { viewModel.cancelDeleteDialog() },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.confirmDeleteDialog() }
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelDeleteDialog() }) { Text("Cancel") }
            },
        )
    }

}


// Reduce padding around score list items
val scoreListItemHeaderPadding = ListItemDefaults.ContentPadding - PaddingValues(top = 2.dp, bottom = 2.dp)
// Reduce even more inner padding between header and details
// Change only the details padding because the header padding has to be symmetrical to avoid a shift due to vertical alignment
val scoreListItemDetailsPadding = ListItemDefaults.ContentPadding - PaddingValues(top = 16.dp, bottom = 2.dp)

@Composable
private fun ScoreListItem(
    entry: RecentScoreInfo,
    expandedValues: PlayerScoreValues?,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    trailingContent: @Composable () -> Unit,
) {
    val expanded = expandedValues != null
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else if (!entry.validated) {
        MaterialTheme.colorScheme.surfaceContainer
    } else if (expanded) {
        MaterialTheme.colorScheme.surfaceContainerLow
    } else {
        MaterialTheme.colorScheme.surface
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            contentPadding = scoreListItemHeaderPadding,
            onClick = onClick,
            onLongClick = onLongClick,
            trailingContent = trailingContent,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = entry.score?.toString() ?: "?",
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(2f),
                )
                Text(
                    text = entry.values["stage_display"]?.toString() ?: entry.stage ?: "?",
                    textAlign = TextAlign.Start,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(7f),
                )
            }
        }

        expandedValues?.let {
            // Skip values of unknown/invalid games
            val game = GameManager.games[entry.game] ?: return@let
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                contentPadding = scoreListItemDetailsPadding,
            ){
                val scoreValues = game.details
                val leftCount = (scoreValues.size + 1) / 2
                Row(
                    modifier = Modifier
                        //.padding(horizontal = 16.dp)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        scoreValues.take(leftCount).forEach { key -> DetailsValue(game.valueDisplayName(key), expandedValues[key]) }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        scoreValues.drop(leftCount).forEach { key -> DetailsValue(game.valueDisplayName(key), expandedValues[key]) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailsValue(text: String, scoreValue: ScoreValue?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        //XXX Currently, layout is decent only for integer values
        Text(
            text = text,
            modifier = Modifier.weight(3f),
        )
        Text(
            text = scoreValue?.toString() ?: "?",
            textAlign = TextAlign.Right,
            modifier = Modifier.weight(2f),
        )
    }
}
