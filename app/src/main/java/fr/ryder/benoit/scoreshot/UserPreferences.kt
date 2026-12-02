package fr.ryder.benoit.scoreshot

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import java.io.IOException


data class UserPreferences(
    val screenshotCleanupAuto: Boolean = false,
    val screenshotCleanupMinAgeDays: Int = 30,
    val fileCaptureParallelism: Int = 4,
) {
    companion object {
        val Default = UserPreferences()

        // Note: values must be sorted
        val screenshotCleanupMinAgeDaysChoices = listOf(
            7 to "1 week",
            30 to "1 month",
            180 to "6 month",
            365 to "1 year",
        )

        fun formatScreenshotCleanupMinAgeDays(value: Int): String {
            return screenshotCleanupMinAgeDaysChoices.find { value == it.first }?.second ?: "${value} days"
        }
    }

    fun closestScreenshotCleanupMinAgeDays(): Int {
        val item = screenshotCleanupMinAgeDaysChoices.find { screenshotCleanupMinAgeDays <= it.first }
            ?: screenshotCleanupMinAgeDaysChoices.last()
        return item.first
    }
}


val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "user_preferences")

@Module
@InstallIn(SingletonComponent::class)
object DataStoreModule {
    @Provides
    @Singleton
    fun providePreferencesDataStore(
        @ApplicationContext context: Context
    ): DataStore<Preferences> {
        return context.dataStore
    }
}

@Singleton
class UserPreferencesRepository @Inject constructor(private val dataStore: DataStore<Preferences>) {
    private object Keys {
        val SCREENSHOT_CLEANUP_AUTO = booleanPreferencesKey("screenshot_cleanup_auto")
        val SCREENSHOT_CLEANUP_MIN_AGE_DAYS = intPreferencesKey("screenshot_cleanup_min_age_days")
        val FILE_CAPTURE_PARALLELISM = intPreferencesKey("file_capture_parallelism")
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _isInitialized = MutableStateFlow(false)
    val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()

    val flow: StateFlow<UserPreferences> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                Log.e(TAG, "Error reading preferences.", exception)
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            UserPreferences.Default.run {
                copy(
                    screenshotCleanupAuto = prefs[Keys.SCREENSHOT_CLEANUP_AUTO] ?: screenshotCleanupAuto,
                    screenshotCleanupMinAgeDays = prefs[Keys.SCREENSHOT_CLEANUP_MIN_AGE_DAYS] ?: screenshotCleanupMinAgeDays,
                    fileCaptureParallelism = prefs[Keys.FILE_CAPTURE_PARALLELISM] ?: fileCaptureParallelism,
                )
            }
        }
        .onEach { _isInitialized.value = true }
        // Start the flow immediately, to load preferences as soon as possible
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = UserPreferences(),
        )

    fun getPrefs(): UserPreferences = flow.value

    private suspend fun <T> setPreference(key: Preferences.Key<T>, value: T?) {
        if (value != null) {
            dataStore.edit { prefs -> prefs[key] = value }
        }
    }

    suspend fun setScreenshotCleanupAuto(enabled: Boolean) = setPreference(Keys.SCREENSHOT_CLEANUP_AUTO, enabled)
    suspend fun setScreenshotCleanupMinAge(days: Int) = setPreference(Keys.SCREENSHOT_CLEANUP_MIN_AGE_DAYS, days.takeIf { it >= 0 })
    suspend fun setFileCaptureParallelism(value: Int) = setPreference(Keys.FILE_CAPTURE_PARALLELISM, value.takeIf { it in 1..16 })
}

