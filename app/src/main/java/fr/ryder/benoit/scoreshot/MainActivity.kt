package fr.ryder.benoit.scoreshot

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import fr.ryder.benoit.scoreshot.ui.MainContent
import jakarta.inject.Inject
import kotlinx.coroutines.launch

internal const val TAG = "ScoreShot"


@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private var isAppReady by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        val app = application as App
        isAppReady = app.appInitJob.isCompleted

        if (!isAppReady) {
            lifecycleScope.launch {
                app.appInitJob.join()
                Log.i(TAG, "App is ready")
                isAppReady = true
            }
        }

        splashScreen.setKeepOnScreenCondition { !isAppReady }

        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        setContent {
            if (isAppReady) {
                MainContent()
            }
        }
    }
}

