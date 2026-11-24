package fr.ryder.benoit.scoreshot

import android.app.Application
import android.util.Log
import dagger.hilt.android.HiltAndroidApp
import jakarta.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.opencv.android.OpenCVLoader


@HiltAndroidApp
class App : Application() {
    @Inject
    lateinit var prefsRepo: UserPreferencesRepository

    val applicationScope = CoroutineScope(Dispatchers.Default)

    lateinit var appInitJob: Deferred<Unit>
        private set

    override fun onCreate() {
        super.onCreate()

        val context = this
        appInitJob = applicationScope.async {
            Log.i(TAG, "Global initializations: start")
            try {
              awaitAll(
                  async { check(OpenCVLoader.initLocal()) { "Failed to initialized OpenCV" } },
                  async { JavaScriptProvider.initialize(context) },
                  async { TextRecognizer.initialize(context) },
                  async { prefsRepo.isInitialized.first { it } },
              )
              Log.i(TAG, "Global initializations: middle")
              awaitAll(
                  async { GameManager.initialize(context) },
                  async { ScoreManager.initialize(context, prefsRepo) },
              )
            } catch (e: Exception) {
              Log.e(TAG, "Global initialization failed", e)
            }
            Log.i(TAG, "Global initializations: end")
        }
    }
}
