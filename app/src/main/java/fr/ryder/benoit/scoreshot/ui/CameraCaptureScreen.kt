package fr.ryder.benoit.scoreshot.ui

import android.Manifest
import android.content.pm.PackageManager
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.view.CameraController
import androidx.camera.view.CameraController.IMAGE_CAPTURE
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.camera.view.transform.CoordinateTransform
import androidx.camera.view.transform.ImageProxyTransformFactory
import androidx.camera.view.transform.OutputTransform
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFloatingActionButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import fr.ryder.benoit.scoreshot.findCorners
import fr.ryder.benoit.scoreshot.yuvImageProxyToYMat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.util.concurrent.Executors
import kotlin.math.absoluteValue
import kotlin.time.Clock


@Serializable
data class CameraCaptureRoute(val screenId: String, val playerIndex: Int) : AppRoute

private const val CAMERA_MAXIMUM_BORDER_TILT = 0.15  // tan(angle)


data class CameraCaptureUiState(
    val screen: GameScreen,
    var playerIndex: Int,
    val screenFeatures: ImageFeatures? = null,
)

@HiltViewModel(assistedFactory = CameraCaptureViewModel.Factory::class)
class CameraCaptureViewModel @AssistedInject constructor(
    @Assisted route: CameraCaptureRoute,
    val sharedStore: SharedStore,
) : ViewModel() {
    private val screen = GameManager.screens[route.screenId]!!

    private val _uiState = MutableStateFlow(CameraCaptureUiState(screen = screen, playerIndex = route.playerIndex))
    val uiState: StateFlow<CameraCaptureUiState> = _uiState.asStateFlow()

    @AssistedFactory
    interface Factory : AssistedViewModelFactory<CameraCaptureRoute, CameraCaptureViewModel>

    init {
        viewModelScope.launch {
            _uiState.update {
                val features = GameManager.loadScreenImageFeatures(it.screen.featuresId)
                it.copy(screenFeatures = features)
            }
        }
    }
}


@Composable
fun CameraCaptureScreen(
    setUiState: (AppUiState) -> Unit,
    navigator: Navigator,
    snackbar: SnackbarHostState,
    viewModel: CameraCaptureViewModel,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val sharedStore = viewModel.sharedStore
    val screen = uiState.screen

    setUiState(AppUiState("Capture ${uiState.screen.name}"))

    // Clear the last photo if not immediately consummed by the next screen
    DisposableEffect(Unit) {
        onDispose {
            sharedStore.lastPhoto.clear()
        }
    }


    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceEvenly,
        modifier = Modifier.padding(16.dp),
    ) {
        val context = LocalContext.current
        val lifecycleOwner = LocalLifecycleOwner.current
        val scope = rememberCoroutineScope()

        // Common method for capture errors
        fun onCaptureError(message: String, e: Throwable? = null) {
            Log.e(TAG, message, e)
            scope.launch { snackbar.showSnackbar(message) }
        }

        val previewView by remember { mutableStateOf(PreviewView(context)) }
        val executor = remember { Executors.newSingleThreadExecutor() }

        // Detected corners, in analyzed image coordinates
        //XXX It would be better
        // - to precompute the transformed points in analysis
        // - to cache the transformation
        // - to pause the image analysis more efficiently
        // But it's hard to get a correct previewView.outputTransform
        var detectedPoints by remember { mutableStateOf<Pair<FloatArray, OutputTransform>?>(null) }
        var takingPicture by remember { mutableStateOf(false) }

        //TODO Use cameraController.getCameraControl() to autofocus on the screen

        val cameraController = remember {
            // LifecycleCameraController is a simpler API.
            // The default OutputImageFormat is the one we need, and we don't really need other configuration points
            // If a custom ImageAnalysis.Builder is required, don't use LifecycleCameraController anymore
            LifecycleCameraController(context).apply {
                setEnabledUseCases(CameraController.IMAGE_ANALYSIS or IMAGE_CAPTURE)

                setImageAnalysisAnalyzer(executor) { image ->
                    image.use { image ->
                        if (takingPicture) {
                            return@use
                        }
                        val yPic = yuvImageProxyToYMat(image)
                        detectedPoints = uiState.screenFeatures?.let { features ->
                          findCorners(yPic, features)?.let { corners ->
                              assert(corners.size == 4)
                              val points = FloatArray(corners.size * 2)
                              for ((i, corner) in corners.withIndex()) {
                                  points[2 * i] = corner.x.toFloat()
                                  points[2 * i + 1] = corner.y.toFloat()
                              }
                              val imageTransform = ImageProxyTransformFactory().getOutputTransform(image)
                              points to imageTransform
                          }
                        }
                    }
                }
            }
        }

        //XXX onDispose() may not be needed
        // And/or use a LaunchedEffect(Unit)?
        DisposableEffect(lifecycleOwner) {
            cameraController.bindToLifecycle(lifecycleOwner)
            onDispose { cameraController.unbind() }
        }

        var previewActive by remember { mutableStateOf(false) }

        // Launch camera capture directly, or after permission is granted
        val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                previewActive = true
            } else {
                onCaptureError("Camera permission denied", null)
                //TODO Go back?
            }
        }

        LaunchedEffect(Unit) {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                Log.d(TAG, "Camera permission already granted")
                previewActive = true
            } else {
                Log.d(TAG, "Request camera permission")
                permissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }

        if (previewActive) {
            Box(
                modifier = Modifier.fillMaxSize()
            ) {
                //TODO Use a separate, dedicated screen(?)
                // - Add buttons to take the shot, etc.
                // - Don't display toolbars
                // Or maybe...
                // - Display camera preview by default? (if permission granted)
                // - Add a button to open a file instead
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { _ ->
                        previewView.apply {
                            //TODO Configure the preview
                            controller = cameraController
                        }
                    },
                )

                // Border of the detected screen
                Canvas(
                    modifier = Modifier.fillMaxSize()
                ) {
                    detectedPoints?.let { (points, imageTransform) ->
                        val previewTransform = previewView.outputTransform ?: return@let
                        val coordinateTransform = CoordinateTransform(imageTransform, previewTransform)
                        coordinateTransform.mapPoints(points)

                        // Detect if detected screen is tilted
                        var tilted = false
                        val path = Path()
                        path.moveTo(points[0], points[1])
                        for (i in 1..3) {
                            val j = 2 * i
                            if (!tilted) {
                                // Compute tan of the angle toward the closest axis
                                val dx = (points[j] - points[j - 2]).absoluteValue
                                val dy = (points[j + 1] - points[j - 1]).absoluteValue
                                tilted = dx != 0f && dy != 0f && minOf(dx, dy) / maxOf(dx, dy) > CAMERA_MAXIMUM_BORDER_TILT
                            }
                            path.lineTo(points[j], points[j + 1])
                        }
                        path.close()

                        drawPath(path, if (tilted) Color.Red else Color.Green, style = Stroke(width = 5f))
                    }
                }

                // "Take photo" button
                LargeFloatingActionButton(
                    modifier = Modifier.align(Alignment.BottomCenter),
                    shape = CircleShape,
                    onClick = {
                        //TODO Change the button visuals too
                        if (takingPicture) {
                            return@LargeFloatingActionButton
                        }
                        Log.i(TAG, "Take picture using camera controller")
                        detectedPoints = null  // Don't display points as they are not updated
                        takingPicture = true
                        cameraController.takePicture(
                            ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageCapturedCallback() {
                                override fun onCaptureSuccess(image: ImageProxy) {
                                    Log.d(TAG, "Camera capture success")
                                    //TODO Optimize capture/detection
                                    // - Use the Y plane to compute homography
                                    // - Do the full processing if the homography is found
                                    // - Use the previously detected corners to crop the image?
                                    //TODO Use ImageAnalysis (or lower level API?) to get a YUV image
                                    // This would avoid JPEG decompression
                                    val bitmap = image.use { image.toBitmap() }
                                    scope.launch {
                                        val playedAt = Clock.System.now()
                                        ScoreManager.insertPendingScoreFromImage(bitmap, screen, uiState.playerIndex, playedAt)
                                            .onSuccess {
                                                sharedStore.lastPhoto.put(it, bitmap, playedAt)
                                                navigator.navigate(sharedStore.editScoreSequence.single(it))
                                            }
                                            .onFailure {
                                                onCaptureError("Processing failed", it)
                                                //TODO Go back?
                                            }
                                    }
                                }

                                override fun onError(e: ImageCaptureException) {
                                    onCaptureError("Camera capture failed", e)
                                    takingPicture = false
                                }
                            }
                        )
                    },
                ) {
                    Icon(
                        Icons.Filled.PhotoCamera,
                        contentDescription = "Capture",
                        modifier = Modifier.size(FloatingActionButtonDefaults.LargeIconSize),
                    )
                }

                // "Close" button
                FloatingActionButton(
                    modifier = Modifier.align(Alignment.BottomEnd),
                    onClick = { navigator.goBack() },
                ) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Close",
                        modifier = Modifier.size(FloatingActionButtonDefaults.MediumIconSize),
                    )
                }
            }
        }
    }
}

