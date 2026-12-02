@file:OptIn(ExperimentalAtomicApi::class, ExperimentalSerializationApi::class)

package fr.ryder.benoit.scoreshot

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.room3.Room
import kotlinx.collections.immutable.PersistentMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.opencv.core.Mat
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.io.path.deleteIfExists
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.nameWithoutExtension
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant


typealias PlayerScoreValues = Map<String, ScoreValue?>
typealias MutablePlayerScoreValues = MutableMap<String, ScoreValue?>
typealias PersistentPlayerScoreValues = PersistentMap<String, ScoreValue?>


@Serializable(ScoreValueSerializer::class)
sealed interface ScoreValue

@Serializable
data class StringScoreValue(val value: String) : ScoreValue {
    override fun toString(): String = value
}

@Serializable
data class IntScoreValue(val value: Int) : ScoreValue {
    override fun toString(): String = value.toString()
}

@Serializable
data class BoolScoreValue(val value: Boolean) : ScoreValue {
    override fun toString(): String = value.toString()
}

object ScoreValueSerializer : KSerializer<ScoreValue> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("ScoreValue", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: ScoreValue) {
        require(encoder is JsonEncoder)

        val element = when (value) {
            is StringScoreValue -> JsonPrimitive(value.value)
            is IntScoreValue -> JsonPrimitive(value.value)
            is BoolScoreValue -> JsonPrimitive(value.value)
        }
        encoder.encodeJsonElement(element)
    }

    override fun deserialize(decoder: Decoder): ScoreValue {
        require(decoder is JsonDecoder)

        val primitive = decoder.decodeJsonElement().jsonPrimitive
        return when {
            primitive.isString -> StringScoreValue(primitive.content)
            primitive.intOrNull != null -> IntScoreValue(primitive.int)
            primitive.booleanOrNull != null -> BoolScoreValue(primitive.boolean)
            else -> throw SerializationException("Unexpected value type")
        }
    }
}


/**
 * Manage scores (database entries, warped image, ...)
 */
object ScoreManager {
    private lateinit var imagesDir: File
    private lateinit var db: ScoreDatabase
    private lateinit var prefsRepo: UserPreferencesRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val pendingInitialScoreJobs = ConcurrentHashMap<Long, Deferred<PlayerScoreValues>>()

    /**
     * Last time images have been removed automatically
     */
    private var lastAutoImagesRemoval = Instant.DISTANT_PAST
    /**
     * Delay between auto image removals
     *
     * The delay is big, but is not persisted if application restarts.
     */
    private val autoImagesRemovalDelay = 1.hours

    /**
     * Keep the last image, to avoid reloading it (1 is enough, no need for an LRU cache)
     */
    private var lastImage = AtomicReference<Pair<Long, Bitmap>?>(null)

    /**
     * Initialize the manager
     */
    fun initialize(context: Context, prefsRepo: UserPreferencesRepository) {
        imagesDir = context.getDir("score_images", Context.MODE_PRIVATE)
        db = Room.databaseBuilder<ScoreDatabase>(context, "scores.db").build()
        this.prefsRepo = prefsRepo
    }

    @VisibleForTesting
    fun testSetup(context: Context): ScoreDatabase {
        imagesDir = context.getDir("score_images", Context.MODE_PRIVATE)
        db = Room.inMemoryDatabaseBuilder<ScoreDatabase>(context)
            // Allows queries on the main thread for testing convenience
            .allowMainThreadQueries()
            .build()
        return db
    }

    @VisibleForTesting
    fun testTeardown() {
        db.close()
    }

    data class RecentFilter(
        val game: String? = null,
        val stages: List<String> = listOf(),  // Not filtered if empty
    ) {
        fun isEmpty(): Boolean {
            return game == null && stages.isEmpty()
        }
    }

    /**
     * Get recent validated scores, without detailed score values
     */
    fun listRecent(filter: RecentFilter): Flow<PagingData<RecentScoreInfo>> {
        return Pager(
            config = PagingConfig(
                pageSize = 20,
                initialLoadSize = 60,
                enablePlaceholders = false
            ),
            pagingSourceFactory = { db.dao.pagedRecentScores(filter.game, filter.stages) },
        ).flow
    }

    data class ExportFilter(
        val game: String?,
        val screens: List<String>,  // Not filtered if empty
        val begin: Instant?,
        val validated: Validated?,
    ) {
        enum class Validated { ALL, UP_TO_PENDING }

        suspend fun end(): Instant? {
            return if (validated == Validated.UP_TO_PENDING) db.dao.firstPendingDate() else null
        }
    }

    /**
     * Export scores to a JSON file using the default exporter or a game exporter
     */
    suspend fun exportScores(stream: OutputStream, filter: ExportFilter, exporter: GameExporter?): Int = withContext(Dispatchers.IO) {
        Log.i(TAG, "Export scores with ${exporter?.let { "exporter ${it.id}" } ?: "default exporter"} and filter ${filter}")

        var filter = filter
        if (exporter != null) {
            if (filter.game == null) {
              filter = filter.copy(game = exporter.gameId)
            } else {
              require(exporter.gameId == filter.game)
            }
        }

        //XXX values are not iterated on but collected all at once.
        // Alternative is to use pagination under the hood.
        // Current behavior should be fine for actual use cases.
        val scores = db.dao.filteredScores(filter.game, filter.screens, filter.validated != null, filter.begin, filter.end())
        Log.d(TAG, "Filtered ${scores.size} scores to export")
        val count = (exporter ?: DefaultExporter).export(stream, scores)
        Log.d(TAG, "Actually exported ${count} scores")
        count
    }

    data class ImportResult(
        var added: Int = 0,
        var skipped: Int = 0,
        var errors: Int = 0,
    )

    /**
     * Import scores from a JSON file.
     */
    suspend fun importScoresFromJson(stream: InputStream): ImportResult = withContext(Dispatchers.IO) {
        val entries = Json.decodeFromStream<List<ExportedScore>>(stream)
        Log.i(TAG, "Importing ${entries.size} scores")

        val result = ImportResult()
        for (@Suppress("DestructuringDeclaration") entry in entries) {
            try {
                if (ScoreManager.existsAtTime(entry.game, entry.playedAt)) {
                    Log.d(TAG, "Skip duplicate score for game ${entry.game} at time ${entry.playedAt}")
                    result.skipped += 1
                    continue
                }

                // Don't check if game, screen, etc. are valid
                // Application should be robust to unknown values in game they change
                val score = Score(
                    id = 0,
                    playedAt = entry.playedAt,
                    game = entry.game,
                    score = scoreFromValues(entry.values),
                    stage = stageFromValues(entry.values),
                    values = entry.values,
                    validated = entry.validated,
                    favorite = entry.favorite,
                    screen = entry.screen,
                    playerIndex = entry.playerIndex,
                )
                db.dao.insertScore(score)
                result.added += 1
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                Log.e(TAG, "Failed to import score: ${e}")
                Log.e(TAG, "    entry: ${e}")
                result.errors += 1
            }
        }
        result
    }

    /**
     * Get score data
     */
    suspend fun getScore(id: Long): Score? {
        return db.dao.getScore(id)
    }

    /**
     * Get score values, initialize and save them if needed
     *
     * Attempt to initialize score values if they are not yet available on `score`.
     * This method knows about score values being initialized in background.
     */
    suspend fun getInitializedScoreValues(score: Score, image: Bitmap?): PlayerScoreValues {
        if (image == null || score.values.isNotEmpty()) {
            return score.values
        }

        //TODO Use a proper mutex to avoid harmless race condition.
        // Race condition is possible, but unlikely in practice.
        // It may happen if multiple calls to getInitializedScoreValues for the same score are made in parallel.
        // If it happens, values will be computed twice, possibly overriding updated values, but state will not be corrupted.
        val job = pendingInitialScoreJobs[score.id] ?: run {
            if (score.screen != null && score.playerIndex != null) {
                val screen = GameManager.screens[score.screen] ?: error("Screen not found: ${score.screen}")
                startInitialScoreJob(score.id, bitmapToMat(image), screen, score.playerIndex)
            } else {
                null
            }
        }
        return job?.await() ?: score.values
    }

    /**
     * Initialize values of multiple scores, one by one, skip already collected ones.
     */
    suspend fun initializeScoreValuesSequentially(scoreIds: List<Long>) {
        Log.i(TAG, "Collect initial values of ${scoreIds.size} scores sequentially")
        for (scoreId in scoreIds) {
            Log.d(TAG, "Initialize values of score ${scoreId}")
            getScore(scoreId)?.let { score ->
                getInitializedScoreValues(score, loadImage(scoreId))
            }
        }
    }

    /**
     * Return true if a score matching the given game and instant already exists
     */
    suspend fun existsAtTime(game: String, playedAt: Instant): Boolean {
        return db.dao.existsAtTime(game, playedAt)
    }

    /**
     * Return the number of scores not yet validated
     */
    suspend fun pendingCount(): Int {
        return db.dao.pendingCount()
    }

    /**
     * Return IDs of scores not yet validated
     */
    suspend fun pendingIds(): List<Long> {
        return db.dao.pendingIds()
    }

    /**
     * Return validated scores matching filters
     */
    suspend fun filteredScoresCount(filter: ExportFilter): Int {
        return db.dao.filteredScoresCount(filter.game, filter.screens, filter.validated != null, filter.begin, filter.end())
    }

    /**
     * Insert a new pending score, save its image, return its ID
     */
    suspend fun insertPending(playedAt: Instant, screen: GameScreen, playerIndex: Int, scoreValues: PlayerScoreValues, image: Bitmap): Long {
        Log.i(TAG, "Insert new pending score")
        require(playerIndex >= 0 && playerIndex < screen.playerCount) { "Invalid player index ${playerIndex} for screen ${screen.id}" }
        val score = Score(
            id = 0,
            playedAt = playedAt,
            game = screen.game.id,
            score = scoreFromValues(scoreValues),
            stage = stageFromValues(scoreValues),
            values = scoreValues,
            validated = false,
            favorite = false,
            screen = screen.id,
            playerIndex = playerIndex,
        )
        val id = db.dao.insertScore(score)
        storeImageAsync(id, image)
        return id
    }

    /**
     * Update a score values, and values derived from it
     */
    suspend fun updateScoreValues(id: Long, scoreValues: PlayerScoreValues) {
        Log.i(TAG, "Update values of score ${id}")
        val data = UpdateScoreValuesData(
            id = id,
            score = scoreFromValues(scoreValues),
            stage = stageFromValues(scoreValues),
            values = scoreValues,
        )
        db.dao.updateScoreValues(data)
    }

    /**
     * Update screen and player index of a score (usually a pending one)
     */
    suspend fun updateScoreScreenAndPlayer(id: Long, screen: GameScreen?, playerIndex: Int?) {
        // Note: method assume that screen is correct
        Log.i(TAG, "Update screen and player of score ${id}")
        val data = UpdateScoreScreenAndPlayerData(
            id = id,
            screen = screen?.id,
            playerIndex = playerIndex,
        )
        db.dao.updateScoreScreenAndPlayer(data)
    }

    /**
     * Update date and time of a score
     */
    suspend fun updateScorePlayedAt(id: Long, playedAt: Instant) {
        Log.i(TAG, "Change played datetime of ${id} to ${playedAt}")
        db.dao.updateScorePlayedAt(id, playedAt)
    }

    /**
     * Update favorite status of a score
     */
    suspend fun updateScoreFavorite(id: Long, favorite: Boolean) {
        Log.i(TAG, "Change favorite state of ${id} to ${favorite}")
        db.dao.updateScoreFavorite(id, favorite)
    }

    /**
     * Validate a pending score, remove old images
     */
    suspend fun validateScore(id: Long) {
        Log.i(TAG, "Validate pending score ${id}")
        autoRemoveImages()
        db.dao.setValidated(id, true)
    }

    /**
     * Unvalidate a validated score
     */
    suspend fun unvalidateScore(id: Long) {
        Log.i(TAG, "Unvalidate score ${id}")
        db.dao.setValidated(id, false)
    }

    /**
     * Delete a score
     */
    suspend fun deleteScore(id: Long) {
        Log.i(TAG, "Delete score ${id}")
        imageFile(id).delete()
        db.dao.deleteScore(id)
    }

    /**
     * Get score image, use or update cache if relevant
     */
    suspend fun loadImage(id: Long): Bitmap? {
        // Check if already in cache
        lastImage.load()?.takeIf { it.first == id }?.let { return it.second }

        val bitmap = withContext(Dispatchers.IO) {
            try {
                FileInputStream(imageFile(id)).use {
                    return@withContext BitmapFactory.decodeStream(it)
                }
            } catch (e: FileNotFoundException) {
                Log.w(TAG, "Score image not found")
                return@withContext null
            }
        }
        if (bitmap != null) {
            lastImage.store(id to bitmap)
        }
        return bitmap
    }

    /**
     * Remove images of validated scores older than the given duration
     *
     * Return the number of removed files.
     */
    suspend fun removeOldValidatedImages(removeBefore: Instant): Int {
        Log.i(TAG, "Removing validated images older than ${removeBefore}")
        val limit = FileTime.fromMillis(removeBefore.toEpochMilliseconds())
        var removed = 0
        withContext(Dispatchers.IO) {
            // Note: this will also remove garbage files
            Files.newDirectoryStream(imagesDir.toPath()).asSequence()
                .filter { it.getLastModifiedTime() < limit }
                .asFlow()
                .filter { path ->
                    // If format is invalid, remove the file
                    path.nameWithoutExtension.toLongOrNull()?.let { db.dao.isValidated(it) } ?: true
                }
                .onEach {
                    if (it.deleteIfExists()) {
                        Log.d(TAG, "Removed image file ${it}")
                        removed += 1
                    }
                }
                .collect()
        }
        Log.i(TAG, "Removed images: ${removed}")
        return removed
    }

    /**
     * Call removeOldValidatedImages for automatic removal
     */
    suspend fun autoRemoveImages() {
        val now = Clock.System.now()
        if (now < lastAutoImagesRemoval + autoImagesRemovalDelay) {
            Log.i(TAG, "Start auto images removal")
            removeOldValidatedImages(now - prefsRepo.getPrefs().screenshotCleanupMinAgeDays.days)
            lastAutoImagesRemoval = now
        }
    }

    /**
     * Save score image in background, and keep it in cache
     *
     * The image is saved in background but is still available
     */
    private suspend fun storeImageAsync(id: Long, bitmap: Bitmap) {
        lastImage.store(id to bitmap)
        Log.i(TAG, "Save warped image to 'warped/${id}.png' in background")
        withContext(Dispatchers.IO) {
            FileOutputStream(imageFile(id)).use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 0, it)
            }
            Log.d(TAG, "Warped image 'warped/${id}.png' saved")
        }
    }

    private fun imageFile(id: Long): File {
        return File(imagesDir, "${id}.png")
    }

    /**
     * Return score from player score values
     */
    private fun scoreFromValues(scoreValues: PlayerScoreValues): Int? {
        return (scoreValues["score"] as? IntScoreValue)?.value
    }

    /**
     * Return stage from player score values
     */
    private fun stageFromValues(scoreValues: PlayerScoreValues): String? {
        return (scoreValues["stage"] as? StringScoreValue)?.value
    }

    /**
     * Process an image, insert a pending score on success and return its ID
     *
     * If `collectValues` is true, start job to collect initial job values.
     */
    suspend fun insertPendingScoreFromImage(bitmap: Bitmap, screen: GameScreen, playerIndex: Int, playedAt: Instant, features: ImageFeatures? = null, collectValues: Boolean = true): Result<Long> {
        return withContext(Dispatchers.Default) {
            val processingStartTime = System.currentTimeMillis()
            Log.i(TAG, "Processing picture ${bitmap.width}x${bitmap.height}")

            try {
                // Note: returned features are cached, they don't need to be remembered
                Log.d(TAG, "Loading picture features")
                val features = features ?: GameManager.loadScreenImageFeatures(screen.featuresId)
                val warped = bitmapToMat(bitmap).use { findAndWarp(it, features) }
                    ?: return@withContext Result.failure(Exception("Failed to find reference screen in picture"))

                val processingEndTime = System.currentTimeMillis()
                Log.i(TAG, "Processing picture completed in ${processingEndTime - processingStartTime}ms")

                // Insert empty `scoreValues` and collect initial values in background.
                // Note: this waits for the insertion to be complete before navigating
                val id = ScoreManager.insertPending(playedAt, screen, playerIndex, mapOf(), matToBitmap(warped))
                if (collectValues) {
                    @Suppress("DeferredResultUnused")
                    startInitialScoreJob(id, warped, screen, playerIndex)
                }

                return@withContext Result.success(id)

            } catch (e: Exception) {
                return@withContext Result.failure(e)
            }
        }
    }

    /**
     * Add job to collect initial score values in background.
     */
    private fun startInitialScoreJob(scoreId: Long, mat: Mat, screen: GameScreen, playerIndex: Int): Deferred<PlayerScoreValues> {
        Log.i(TAG, "Start background job to initialize values of score ${scoreId}")
        require(playerIndex >= 0 && playerIndex < screen.playerCount) {
            "Invalid player index ${playerIndex} for screen ${screen}"
        }
        val newJob = scope.async(Dispatchers.Default) {
            val scoreValues = screen.collectInitialPlayerScoreValues(mat, playerIndex)
            Log.d(TAG, "Initial values of score ${scoreId} collected, now save them")
            updateScoreValues(scoreId, scoreValues)
            Log.i(TAG, "Initial values of score ${scoreId} collected and saved")
            scoreValues
        }
        pendingInitialScoreJobs[scoreId] = newJob
        newJob.invokeOnCompletion {
            @Suppress("DeferredResultUnused")
            pendingInitialScoreJobs.remove(scoreId, newJob)
        }
        return newJob
    }
}
