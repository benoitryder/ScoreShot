package fr.ryder.benoit.scoreshot.ui

import android.graphics.Bitmap
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import fr.ryder.benoit.scoreshot.ui.theme.ScoreShotTheme
import fr.ryder.benoit.scoreshot.writeExternalStorageSupported
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.time.Instant

internal const val TAG = "ScoreShot.ui"


private class NavBarItem(
    val route: AppRoute,
    val text: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val NAV_BAR_ITEMS = listOf(
    NavBarItem(HomeRoute, "Home", Icons.Filled.Home, Icons.Outlined.Home),
    NavBarItem(ScoreListRoute, "Scores", Icons.AutoMirrored.Filled.List, Icons.AutoMirrored.Outlined.List),
    NavBarItem(PrepareCaptureRoute, "Shot", Icons.Filled.AddAPhoto, Icons.Outlined.AddAPhoto),
)


@Composable
fun appBarColors() = TopAppBarDefaults.topAppBarColors(
    containerColor = MaterialTheme.colorScheme.primaryContainer,
    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    actionIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    navigationIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
)


/**
 * Configure common UI elements of the Scaffold
 */
data class AppUiState(
    val title: String,
    val topActions: @Composable RowScope.() -> Unit = {},
    val bottomBar: (@Composable () -> Unit)? = null,  // NavBar if none
    val onBack: (() -> Unit)? = null,  // goBack() if none
)


@Composable
fun rememberMainNavigator(): Navigator = rememberNavigator(
    startRoute = HomeRoute,
    topLevelRoutes = NAV_BAR_ITEMS.map { it.route }.toSet(),
)

@VisibleForTesting
fun testMainNavigator(): Navigator = testNavigator(
    startRoute = HomeRoute,
    topLevelRoutes = NAV_BAR_ITEMS.map { it.route }.toSet(),
)


@Composable
fun MainContent(
    navigator: Navigator = rememberMainNavigator(),
) {
    val context = LocalContext.current
    var uiState by remember { mutableStateOf(AppUiState("")) }
    val setUiState = { it: AppUiState -> uiState = it }
    val snackbarHostState = remember { SnackbarHostState() }

    val navigatorEntries = navigator.toEntries { key ->
        when (key) {
            is HomeRoute -> NavEntry(key) {
                HomeScreen(
                    setUiState,
                    navigator,
                    snackbarHostState,
                )
            }
            is ScoreListRoute -> NavEntry(key) {
                ScoreListScreen(
                    setUiState,
                    navigator,
                )
            }
            is PrepareCaptureRoute -> NavEntry(key) {
                PrepareCaptureScreen(
                    setUiState,
                    navigator,
                )
            }
            is CameraCaptureRoute -> NavEntry(key) {
                CameraCaptureScreen(
                    setUiState,
                    navigator,
                    snackbarHostState,
                    viewModel = assistedHiltViewModel(key),
                )
            }
            is FileCaptureRoute -> NavEntry(key) {
                FileCaptureScreen(
                    setUiState,
                    navigator,
                    snackbarHostState,
                    viewModel = assistedHiltViewModel(key),
                )
            }
            is EditScoreRoute -> NavEntry(key) {
                EditScoreScreen(
                    setUiState,
                    navigator,
                    snackbarHostState,
                    viewModel = assistedHiltViewModel(key),
                )
            }
            is SettingsRoute -> NavEntry(key) {
                SettingsScreen(
                    setUiState,
                )
            }
            is ExportBackupRoute -> NavEntry(key) {
                ExportScoresScreen(
                    setUiState,
                    snackbarHostState,
                    backup = true,
                )
            }
            is ExportGameScoresRoute -> NavEntry(key) {
                ExportScoresScreen(
                    setUiState,
                    snackbarHostState,
                    backup = false,
                )
            }
            is ImportBackupRoute -> NavEntry(key) {
                ImportScoresScreen(
                    setUiState,
                    navigator,
                )
            }
        }
    }

    @Composable
    fun defaultBottomBar() {
        MainNavBar(navigator)
    }

    val onBack = uiState.onBack ?: { navigator.goBack() }

    ScoreShotTheme {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    modifier = Modifier.testTag("TopAppBar"),
                    colors = appBarColors(),
                    title = { Text(uiState.title) },
                    navigationIcon = {
                        IconButton(
                          onClick = onBack,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back"
                            )
                        }
                    },
                    actions = uiState.topActions,
                )
            },
            bottomBar = uiState.bottomBar ?: { defaultBottomBar() },
        ) { innerPadding ->
            NavDisplay(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding),
                onBack = onBack,
                entries = navigatorEntries,
            )
        }
    }
}


@Composable
fun MainNavBar(navigator: Navigator) {
    NavigationBar {
        for (item in NAV_BAR_ITEMS) {
            val selected = navigator.topLevelRoute == item.route
            NavigationBarItem(
                label = { Text(item.text) },
                icon = {
                    Icon(
                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                        contentDescription = item.text,
                    )
                },
                selected = selected,
                onClick = dropUnlessResumed { navigator.navigate(item.route) },
            )
        }
    }
}


interface AssistedViewModelFactory<Key, VM : ViewModel> {
    fun create(key: Key): VM
}

// Helper to factorize glue and keep navigatorEntries clean
@Composable
inline fun <Key, reified VM : ViewModel, reified F : AssistedViewModelFactory<Key, VM>> assistedHiltViewModel(
    key: Key
): VM = hiltViewModel(creationCallback = { factory: F -> factory.create(key) })


/**
 * Combine data shared between screens
 */
@Singleton
class SharedStore @Inject constructor() {
    var lastPhoto: LastPhoto = LastPhoto()
    var editScoreSequence: EditScoreSequence = EditScoreSequence()

    /**
     * Retain last captured photo, to be retrieved by EditScreen
     *
     * Entry is cleared when leaving `CameraCaptureScreen`, if not already consumed.
     */
    class LastPhoto {
        data class Entry(
            val scoreId: Long,
            val bitmap: Bitmap,
            val instant: Instant,
        )
        private var entry: Entry? = null

        fun put(scoreId: Long, bitmap: Bitmap, instant: Instant) {
            // If saving photo is not supported, don't store the photo at all
            if (writeExternalStorageSupported) {
                this.entry = Entry(scoreId, bitmap, instant)
            }
        }

        fun consume(scoreId: Long): Entry? {
            val current = entry
            return if (current?.scoreId == scoreId) {
                entry = null
                current
            } else {
                null
            }
        }

        fun clear() {
            entry = null
        }
    }

    /**
     * Keep a sequence of scores to edit one after the other
     */
    class EditScoreSequence {
        // Methods are provided to edit a list of scores.
        // The list of stored globally to avoid putting it in the route.
        // This assumes the created route will be pushed immediately.

        private var idIterator: Iterator<Long>? = null

        fun single(scoreId: Long): EditScoreRoute {
            idIterator = null
            return EditScoreRoute(scoreId)
        }

        fun multiple(scoreIds: Iterable<Long>): EditScoreRoute? {
            idIterator = scoreIds.iterator()
            return nextRoute()
        }

        /**
         * Handle navigation between successive scores to edit
         *
         * Only the last edited score route is kept on the stack.
         */
        fun navigateToNext(navigator: Navigator) {
            // Remove current
            navigator.goBack()
            // Push next score to edit, if any (otherwise, equivalent to back)
            nextRoute()?.let {
                Log.i(TAG, "Navigate to edit next score: ${it.scoreId}")
                navigator.navigate(it)
            }
        }

        private fun nextRoute(): EditScoreRoute? {
            return idIterator?.let {
                if (it.hasNext()) {
                    EditScoreRoute(it.next())
                } else {
                    null
                }
            }
        }
    }
}

