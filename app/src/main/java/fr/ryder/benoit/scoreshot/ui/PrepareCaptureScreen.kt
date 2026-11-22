package fr.ryder.benoit.scoreshot.ui

import android.util.Log
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import fr.ryder.benoit.scoreshot.GameManager
import fr.ryder.benoit.scoreshot.TAG
import kotlinx.serialization.Serializable


@Serializable
data object PrepareCaptureRoute : AppRoute


@Composable
fun PrepareCaptureScreen(
    setUiState: (AppUiState) -> Unit,
    navigator: Navigator,
) {
    LaunchedEffect(Unit) {
        setUiState(AppUiState("Prepare capture"))
    }

    var selectedGame by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedScreen by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedPlayerIndex by rememberSaveable { mutableStateOf<Int?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        fun resetPlayerIndex() {
            selectedPlayerIndex = if (selectedScreen == null) {
                null
            } else if (GameManager.screens[selectedScreen]?.playerCount == 1) {
                0
            } else {
                null
            }
        }

        fun resetScreen() {
            selectedScreen = if (selectedGame == null) {
                null
            } else {
                val screens = GameManager.gameScreens(selectedGame!!)
                if (screens.size == 1) {
                    screens[0].id
                } else {
                    null
                }
            }
            resetPlayerIndex()
        }

        SelectionListItem(
            title = "Game",
            options = GameManager.games.values.map { it.id to it.shortName },
            isSelected = { it == selectedGame },
            onOptionSelected = { value ->
                if (selectedGame != value) {
                    selectedGame = value
                    resetScreen()
                }
            },
        )
        HorizontalDivider()

        if (selectedGame != null) {
            SelectionListItem(
                title = "Screen",
                options = GameManager.gameScreens(selectedGame!!).map { it.id to it.name },
                isSelected = { it == selectedScreen },
                onOptionSelected = { value ->
                    if (selectedScreen != value) {
                        selectedScreen = value
                        resetPlayerIndex()
                    }
                },
            )
            HorizontalDivider()
        }

        if (selectedScreen != null) {
            val playerCount = GameManager.screens[selectedScreen]?.playerCount
            if (playerCount != null && (selectedPlayerIndex == null || playerCount != 1)) {
                SelectionListItem(
                    title = "Player",
                    options = (0..<playerCount).map { it to "${it + 1}" },
                    isSelected = { it == selectedPlayerIndex },
                    onOptionSelected = { value ->
                        if (selectedPlayerIndex != value) {
                            selectedPlayerIndex = value
                        }
                    },
                )
                HorizontalDivider()
            }
        }

        if (selectedScreen != null && selectedPlayerIndex != null) {
            Spacer(Modifier.size(12.dp))

            val buttonSize = ButtonDefaults.MediumContainerHeight

            // "Take a picture" button
            Button(
                modifier = Modifier
                    .heightIn(buttonSize)
                    .padding(vertical = 12.dp),
                contentPadding = ButtonDefaults.contentPaddingFor(buttonSize, hasStartIcon = true),
                onClick = dropUnlessResumed {
                    Log.i(TAG, "Go to camera screen to take a picture")
                    navigator.navigate(CameraCaptureRoute(selectedScreen!!, selectedPlayerIndex!!))
                },
            ) {
                Icon(
                    Icons.Filled.PhotoCamera,
                    contentDescription = "Take a picture",
                    modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonSize)),
                )
                Spacer(Modifier.size(ButtonDefaults.iconSpacingFor(buttonSize)))
                Text("Take a picture")
            }

            // "Open a file" button
            FilledTonalButton(
                modifier = Modifier
                    .heightIn(buttonSize)
                    .padding(vertical = 12.dp),
                onClick = {
                    Log.i(TAG, "Select files to capture")
                    navigator.navigate(FileCaptureRoute(selectedScreen!!, selectedPlayerIndex!!))
                },
                contentPadding = ButtonDefaults.contentPaddingFor(buttonSize, hasStartIcon = true),
            ) {
                Icon(
                    Icons.Filled.Photo,
                    contentDescription = "Open files",
                    modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonSize)),
                )
                Spacer(Modifier.size(ButtonDefaults.iconSpacingFor(buttonSize)))
                Text("Open files")
            }

        }
    }
}

