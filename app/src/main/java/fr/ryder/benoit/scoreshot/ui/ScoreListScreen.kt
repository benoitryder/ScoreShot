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
import androidx.lifecycle.compose.dropUnlessResumed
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
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlin.time.Instant


@Serializable
data object ScoreListRoute : AppRoute


@HiltViewModel
class ScoreListViewModel @Inject constructor(
    val sharedStore: SharedStore,
) : ViewModel()


private sealed interface ScoreListItemModel {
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
    val scoreModels = remember {
        ScoreManager.listRecent()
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
            .cachedIn(scope)
        }
    val scores = scoreModels.collectAsLazyPagingItems()
    val now = remember { Clock.System.now() }
    var expandedValues by remember { mutableStateOf<PersistentMap<Long, PlayerScoreValues>>(persistentMapOf()) }
    var selectedScores = remember { mutableStateListOf<Long>() }
    var openDeleteDialog by remember { mutableStateOf(false) }

    LaunchedEffect(selectedScores, openDeleteDialog) {
        setUiState(AppUiState(
            title = "Scores",
            topActions = {
                if (selectedScores.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            if (selectedScores.isNotEmpty()) {
                                navigator.navigate(viewModel.sharedStore.editScoreSequence.multiple(selectedScores)!!)
                            }
                        },
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit")
                    }
                    IconButton(onClick = { openDeleteDialog = true }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete")
                    }
                }
            },
            onBack = {
                // Empty selection if active, otherwise go back
                if (selectedScores.isEmpty()) {
                    navigator.goBack()
                } else {
                    selectedScores.clear()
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
                        val values = expandedValues[entry.value.id]
                        fun toggleExpand() {
                            if (values == null) {
                                // Values not expanded: expand them
                                expandedValues = expandedValues.putting(entry.value.id, mapOf())
                                scope.launch {
                                    ScoreManager.getScore(entry.value.id)?.let {
                                        expandedValues = expandedValues.putting(entry.value.id, it.values)
                                    }
                                }
                            } else {
                                expandedValues = expandedValues.removing(entry.value.id)
                            }
                        }

                        ScoreListItem(
                            entry = entry.value,
                            expandedValues = values,
                            selected = entry.value.id in selectedScores,
                            onClick = {
                                if (selectedScores.isNotEmpty()) {
                                    // Selection in progress: toggle current item
                                    if (!selectedScores.remove(entry.value.id)) {
                                        selectedScores.add(entry.value.id)
                                    }
                                } else {
                                    toggleExpand()
                                }
                            },
                            onLongClick = {
                                if (selectedScores.isEmpty()) {
                                    Log.d(TAG, "Start selection with score ${entry.value.id}")
                                    selectedScores.add(entry.value.id)
                                }
                            },
                            trailingContent = {
                                if (selectedScores.isEmpty()) {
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
                                                if (selectedScores.contains(entry.value.id)) {
                                                    navigator.navigate(editScoreSequence.multiple(selectedScores)!!)
                                                } else {
                                                    navigator.navigate(editScoreSequence.single(entry.value.id))
                                                }
                                            },
                                        ) {
                                            Icon(Icons.Default.Edit, contentDescription = "Edit")
                                        }
                                    }
                                } else {
                                    // Selection: display expand/fold buttons
                                    IconButton(
                                        onClick = { toggleExpand() },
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
    if (openDeleteDialog) {
        AlertDialog(
            title = { Text("Delete scores") },
            text = {
                if (selectedScores.size == 1) {
                    Text(text = "Permanently delete this score?")
                } else {
                    Text(text = "Permanently delete ${selectedScores.size} scores?")
                }
            },
            onDismissRequest = { openDeleteDialog = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val deletedScores = selectedScores.toList()
                        selectedScores.clear()
                        scope.launch {
                            Log.i(TAG, "Delete ${deletedScores.size} scores")
                            deletedScores.forEach { ScoreManager.deleteScore(it) }
                            // Note: the PagingSource for scores will be updated
                            openDeleteDialog = false
                        }
                    },
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { openDeleteDialog = false }) { Text("Cancel") }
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
