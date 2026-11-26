@file:OptIn(ExperimentalSerializationApi::class, ExperimentalAtomicApi::class)

package fr.ryder.benoit.scoreshot

import android.content.Context
import android.content.res.AssetManager
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.graphics.PointF
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.javascriptengine.EvaluationFailedException
import androidx.javascriptengine.JavaScriptIsolate
import androidx.javascriptengine.SandboxDeadException
import com.paddle.ocr.model.OCRBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import org.opencv.core.CvType
import org.opencv.core.Mat
import java.io.File
import java.io.FileOutputStream
import java.util.NavigableMap
import java.util.TreeMap
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds


/**
 * A game description
 */
@Serializable
data class Game(
    val id: String,
    val fullName: String,
    val shortName: String,
    val props: Map<String, GameProp>,
    val details: List<String>,
    val screens: List<String>,
) {
    fun valueDisplayName(key: String): String = props[key]?.displayName ?: key
}

/**
 * A property used by game
 */
@Serializable
class GameProp(
    val displayName: String,
    val format: String = "int",  // `str` or `int`
    val optional: Boolean = false,
)

/**
 * Position on a game screen (offset in [0..1])
 */
@Serializable
class ScreenOffset(
    val x: Float,
    val y: Float,
) {
    fun distanceSquared(): Float {
        return x * x + y * y
    }

    fun withinMargin(margin: ScreenOffset): Boolean {
        return abs(x) <= margin.x && abs(y) <= margin.y
    }

    fun sub(other: ScreenOffset): ScreenOffset {
        return ScreenOffset(x - other.x, y - other.y)
    }

    override fun toString(): String = "(${x},${y})"
}

/**
 * Rectangle on a game screen (offset in [0..1])
 */
@Serializable
class ScreenRect(
    val x0: Float,
    val y0: Float,
    val x1: Float,
    val y1: Float,
) {
    fun toOCRBox(image: Mat): OCRBox {
        val width = image.width()
        val height = image.height()
        return OCRBox(listOf(
            PointF(x0 * width, y0 * height),
            PointF(x1 * width, y0 * height),
            PointF(x1 * width, y1 * height),
            PointF(x0 * width, y1 * height),
        ))
    }
}

/**
 * Information used to collect player score values
 *
 * Note: `image` is not owned by the instance. It must be released by the caller.
 */
class CollectInitialValuesData(
    val image: Mat,
    val playerIndex: Int,
) {
    val boxes = TextRecognizer.detect(image)
    val boxOffsets = run {
        // Pre-compute box offsets
        val width = image.width()
        val height = image.height()
        boxes.map {
            val center = it.center()
            ScreenOffset(center.x / width, center.y / height)
        }
    }

    /**
     * Find box closest to given position and within margin
     */
    fun findClosestBox(pos: ScreenOffset, margin: ScreenOffset): OCRBox? {
        val (i, offset) = boxOffsets.withIndex()
            .map { (i, offset) -> i to offset.sub(pos) }
            .minByOrNull { (_, offset) -> offset.distanceSquared() }
            ?: return null
        if (offset.withinMargin(margin)) {
            return boxes[i]
        }
        return null
    }
}


/**
 * Action or element for a game screen
 */
@Serializable
sealed interface ScreenElement {
    // Note: UI elements will be implemented on a per-screen basis, using a `when` 

    /**
     * Called when collecting initial score values
     */
    suspend fun collectInitialValues(data: CollectInitialValuesData, gameProps: MergedGameProps, scoreValues: MutablePlayerScoreValues) {}

    /**
     * Update score values if needed after an update
     *
     * Return the new map of values, possibly unchanged.
     * Previous values are provided, for elements to be able to update only if dependent values changed.
     */
    suspend fun updateScoreValues(gameProps: MergedGameProps, scoreValues: PersistentPlayerScoreValues, previousValues: PersistentPlayerScoreValues): PersistentPlayerScoreValues = scoreValues
}

/**
 * Field to edit a value
 */
@Serializable
@SerialName("field")
class FieldElement(
    val key: String,
    val choices: Map<String, String>? = null,  // Only relevant for format `str`
) : ScreenElement {
    init {
        assert(choices == null || choices.isNotEmpty())
    }
}

/**
 * Get value from a detected text on screen
 */
@Serializable
@SerialName("textRecognition")
class TextRecognitionElement(
    val key: String,
    val pos: List<ScreenOffset>,  // 1 element if common, otherwise 1 per player
    val margin: ScreenOffset,
    val choices: Map<String, String>? = null,  // Only relevant for format `str`
) : ScreenElement {
    init {
        assert(pos.isNotEmpty())
        assert(choices == null || choices.isNotEmpty())
    }

    override suspend fun collectInitialValues(data: CollectInitialValuesData, gameProps: MergedGameProps, scoreValues: MutablePlayerScoreValues) {
        // Do nothing if value is already known
        if (scoreValues.contains(key)) return

        val gameProp = gameProps[key] ?: run {
            Log.e(TAG, "TextRecognitionElement '${key}': no matching game prop")
            return
        }

        val posIndex = minOf(data.playerIndex, pos.size - 1)
        val box = data.findClosestBox(pos[posIndex], margin) ?: run {
            Log.d(TAG, "TextRecognitionElement '${key}': no text near position")
            return
        }

        //XXX Use or at least report confidence?
        val (text, confidence) = TextRecognizer.recognize(data.image, box) ?: run {
            Log.d(TAG, "TextRecognitionElement '${key}': text not recognized")
            return
        }

        val scoreValue = parseScoreValueText(text, gameProp.format, choices)
        Log.d(TAG, "TextRecognitionElement '${key}': ${scoreValue ?: '-'} ← '${text}' (${(confidence * 100).toInt()}%)")
        scoreValues[key] = scoreValue
    }
}

/**
 * Get value from a text on screen at a fixed position
 *
 * This element can be used as fallback if automated detection does not work.
 * Text is not made editable automatically.
 */
@Serializable
@SerialName("textBox")
class TextBoxElement(
    val key: String,
    val rect: List<ScreenRect>,  // 1 element if common, otherwise 1 per player
    val choices: Map<String, String>? = null,  // Only relevant for format `str`
) : ScreenElement {
    init {
        assert(rect.isNotEmpty())
        assert(choices == null || choices.isNotEmpty())
    }

    override suspend fun collectInitialValues(data: CollectInitialValuesData, gameProps: MergedGameProps, scoreValues: MutablePlayerScoreValues) {
        // Do nothing if value is already known
        if (scoreValues.contains(key)) return

        val gameProp = gameProps[key] ?: run {
            Log.e(TAG, "TextBoxElement '${key}': no matching game prop")
            return
        }

        val rectIndex = minOf(data.playerIndex, rect.size - 1)
        val box = rect[rectIndex].toOCRBox(data.image)

        //XXX Use or at least report confidence?
        val (text, confidence) = TextRecognizer.recognize(data.image, box) ?: run {
            Log.d(TAG, "TextBoxElement '${key}': text not recognized")
            return
        }

        val scoreValue = parseScoreValueText(text, gameProp.format, choices)
        Log.d(TAG, "TextBoxElement '${key}': ${scoreValue ?: '-'} ← '${text}' (${(confidence * 100).toInt()}%)")
        scoreValues[key] = scoreValue
    }
}

/**
 * Set a constant value
 */
@Serializable
@SerialName("constantValue")
class ConstantValueElement(
    val key: String,
    val value: ScoreValue,
) : ScreenElement {
    override suspend fun collectInitialValues(data: CollectInitialValuesData, gameProps: MergedGameProps, scoreValues: MutablePlayerScoreValues) {
        scoreValues[key] = value
    }
}

/**
 * Set a string value built from other values
 */
@Serializable
@SerialName("formattedValue")
class FormattedValueElement(
    val key: String,
    val format: String,
) : ScreenElement {
    override suspend fun collectInitialValues(data: CollectInitialValuesData, gameProps: MergedGameProps, scoreValues: MutablePlayerScoreValues) {
        formatTemplate(format, scoreValues)?.let {
            scoreValues[key] = StringScoreValue(it)
        }
    }

    override suspend fun updateScoreValues(gameProps: MergedGameProps, scoreValues: PersistentPlayerScoreValues, previousValues: PersistentPlayerScoreValues): PersistentPlayerScoreValues {
        val newValue = formatTemplate(format, scoreValues)?.let { StringScoreValue(it) }
        return scoreValues.putting(key, newValue)
    }
}

/**
 * Set a value computed from JavaScript code
 */
@Serializable
@SerialName("computedValue")
class ComputedValueElement(
    val key: String,
    val code: String,
) : ScreenElement {
    override suspend fun collectInitialValues(data: CollectInitialValuesData, gameProps: MergedGameProps, scoreValues: MutablePlayerScoreValues) {
        computeScoreValue(gameProps, scoreValues)?.let {
            scoreValues[key] = it
        }
    }

    override suspend fun updateScoreValues(gameProps: MergedGameProps, scoreValues: PersistentPlayerScoreValues, previousValues: PersistentPlayerScoreValues): PersistentPlayerScoreValues {
        val newValue = computeScoreValue(gameProps, scoreValues)
        return scoreValues.putting(key, newValue)
    }

    private suspend fun computeScoreValue(gameProps: MergedGameProps, scoreValues: PlayerScoreValues): ScoreValue? {
        // Notes:
        // - A new JS environment is created each time, because it needs to be updated after every score value update.
        //   Since there should be only few computed values, it's easier to create a new environment for each of them.
        // - This makes dedicated `ConstantValueElement` and `FormattedValueElement` more relevant.
        val gameProp = gameProps[key] ?: run {
            Log.e(TAG, "ComputedValueElement '${key}': no matching game prop")
            return null
        }
        return JavaScriptProvider.createIsolate().use {
            it.setScoreValues(scoreValues)
            it.computeScoreValue(code, gameProp.format)
        }
    }
}

/**
 * Map an integer value to a string, using step values
 *
 * Return the string associated to the lowest key less than or equal to the value.
 * If all steps are higher than the value, the result is null.
 */
@Serializable
@SerialName("steppedValue")
class SteppedValueElement(
    val key: String,
    val source: String,
    @Serializable(with = StepsMapSerializer::class)
    val steps: NavigableMap<Int, String>,
) : ScreenElement {
    override suspend fun collectInitialValues(data: CollectInitialValuesData, gameProps: MergedGameProps, scoreValues: MutablePlayerScoreValues) {
        computeValue(gameProps, scoreValues)?.let {
            scoreValues[key] = it
        }
    }

    override suspend fun updateScoreValues(gameProps: MergedGameProps, scoreValues: PersistentPlayerScoreValues, previousValues: PersistentPlayerScoreValues): PersistentPlayerScoreValues {
        val newValue = computeValue(gameProps, scoreValues)
        return scoreValues.putting(key, newValue)
    }

    private fun computeValue(gameProps: MergedGameProps, scoreValues: PlayerScoreValues): ScoreValue? {
        if (gameProps[key]?.format != "str") {
            Log.e(TAG, "SteppedValueElement '${key}': no matching 'str' game prop")
            return null
        }

        // Note: no warning/error if source type is invalid
        val value = (scoreValues[source] as? IntScoreValue)?.value ?: return null
        return steps.floorEntry(value)?.let { StringScoreValue(it.value) }
    }
}

/**
 * Get a value by matching an image, using a hash
 */
@Serializable
@SerialName("imageMatching")
class ImageMatchingElement(
    val key: String,
    val values: List<Item>,
    val imageRect: List<ScreenRect>,
    val maxDistance: Int,
    val defaultValue: ScoreValue? = null,
) : ScreenElement {
    @Serializable
    class Item(
        val hash: Long,
        val value: ScoreValue,
        @Serializable(with = PackedBitmaskSerializer::class)
        val mask: ByteArray?,  // 32x32
    ) {
        fun maskToMat(): Mat = Mat(32, 32, CvType.CV_8UC1).apply { put(0, 0, mask) }
    }

    override suspend fun collectInitialValues(data: CollectInitialValuesData, gameProps: MergedGameProps, scoreValues: MutablePlayerScoreValues) {
        // Do nothing if value is already known
        if (scoreValues.contains(key)) return

        // Extract the image to search
        val width = data.image.width()
        val height = data.image.height()
        val searchRect = imageRect[minOf(data.playerIndex, imageRect.size - 1)]
        val x0 = (searchRect.x0 * width).toInt().coerceIn(0, width)
        val x1 = (searchRect.x1 * width).toInt().coerceIn(0, width)
        val y0 = (searchRect.y0 * height).toInt().coerceIn(0, height)
        val y1 = (searchRect.y1 * height).toInt().coerceIn(0, height)

        Log.d(TAG, "Match image against ${values.size} candidates")
        var bestValue: ScoreValue? = null
        var minDistance = maxDistance + 1
        data.image.submat(y0, y1, x0, x1).use { PHash.prepare(it) }.use { preparedImage ->
            for (item in values) {
                val hash = item.maskToMat().use { PHash.computePrepared(preparedImage, it) }
                val distance = PHash.compare(hash, item.hash)
                if (distance < minDistance) {
                    Log.d(TAG, "Found close hash at distance ${distance}")
                    minDistance = distance
                    bestValue = item.value
                }
            }
        }

        if (bestValue == null) {
            Log.d(TAG, "No suitable hash found, use default: ${defaultValue}")
            scoreValues[key] = defaultValue
        } else {
            Log.d(TAG, "Best hash at distance ${minDistance}, value ${bestValue}")
            scoreValues[key] = bestValue
        }
    }
}

/**
 * Element to search in a database
 */
@Serializable
sealed interface DatabaseSearchElement : ScreenElement {
    val database: String
    val table: String
    val idField: String
    val resultFields: List<String>

    /**
     * Set player score values from an entry ID
     *
     * Database can be passed as a parameter to avoid reloading it. It must be `search.database`.
     */
    fun setScoreValuesFromId(entryId: Long, gameProps: MergedGameProps, scoreValues: MutablePlayerScoreValues, db: SQLiteDatabase? = null) {
        val db = db ?: GameManager.openGameDatabase(database)
        Log.i(TAG, "Load score values for database entry ${entryId}")

        val cursor = db.query(table, resultFields.toTypedArray(), "${idField} = ${entryId}", null, null, null, null, "1")
        cursor.use {
            if (it.moveToNext()) {
                collectDatabaseResults(cursor, gameProps, resultFields) { key, value ->
                    scoreValues[key] = value
                }
            }
        }
    }
}

/**
 * Get values by matching an image with a database, using a hash
 */
@Serializable
@SerialName("databaseImageMatching")
class DatabaseImageMatchingElement(
    override val database: String,
    override val table: String,
    override val idField: String,
    override val resultFields: List<String>,
    val imageField: String,
    val imageRect: List<ScreenRect>,
) : DatabaseSearchElement {
    /**
     * Maximum distance for an image hash to match
     */
    val maxImageHashDistance: Int = 16

    override suspend fun collectInitialValues(data: CollectInitialValuesData, gameProps: MergedGameProps, scoreValues: MutablePlayerScoreValues) {
        // Extract the image to search and get its hash
        val width = data.image.width()
        val height = data.image.height()
        val searchRect = imageRect[minOf(data.playerIndex, imageRect.size - 1)]
        val x0 = (searchRect.x0 * width).toInt().coerceIn(0, width)
        val x1 = (searchRect.x1 * width).toInt().coerceIn(0, width)
        val y0 = (searchRect.y0 * height).toInt().coerceIn(0, height)
        val y1 = (searchRect.y1 * height).toInt().coerceIn(0, height)
        val hash = data.image.submat(y0, y1, x0, x1).use {
            PHash.compute(it)
        }

        Log.i(TAG, "Search image with hash ${hash}")
        val db = GameManager.openGameDatabase(database)
        val cursor = db.query(table, arrayOf(idField, imageField), "${imageField} IS NOT NULL", null, null, null, null)
        var minDistance = maxImageHashDistance + 1
        var bestId: Long? = null
        cursor.use {
            while (it.moveToNext()) {
                val distance = PHash.compare(hash, it.getLong(1))
                if (distance < minDistance) {
                    Log.d(TAG, "Found close hash at distance ${distance}")
                    minDistance = distance
                    bestId = it.getLong(0)
                }
            }
        }
        if (bestId == null) {
            Log.d(TAG, "No suitable hash found")
        } else {
            Log.d(TAG, "Best hash at distance ${minDistance}, id ${bestId}")
            setScoreValuesFromId(bestId, gameProps, scoreValues, db = db)
        }
    }
}

/**
 * Search field, match in database
 */
@Serializable
@SerialName("databaseTextSearch")
class DatabaseTextSearchElement(
    override val database: String,
    override val table: String,
    override val idField: String,
    override val resultFields: List<String>,
    val textField: String,
    val textDisplay: String,
) : DatabaseSearchElement {
    data class SearchItem(val id: Long, val text: String)

    /**
     * Load and return search items
     */
    fun loadTextItems(): List<SearchItem> {
        val database = GameManager.openGameDatabase(database)
        val cursor = database.query(table, arrayOf(idField, textField), null, null, null, null, textField)
        val results = mutableListOf<SearchItem>()
        cursor.use {
            while (it.moveToNext()) {
                results.add(SearchItem(id = it.getLong(0), text = it.getString(1)))
            }
        }
        return results
    }
}

/**
 * Find value in database from other fields
 */
@Serializable
@SerialName("databaseValues")
class DatabaseValuesElement(
    val database: String,
    val table: String,
    val resultFields: List<String>,
    val whereFields: List<String>,
) : ScreenElement {
    override suspend fun updateScoreValues(gameProps: MergedGameProps, scoreValues: PersistentPlayerScoreValues, previousValues: PersistentPlayerScoreValues): PersistentPlayerScoreValues {
        if (whereFields.all { scoreValues[it] == previousValues[it] }) {
            Log.d(TAG, "DatabaseValuesElement: skip search because where values didn't changed")
        }

        val selectionArgs = whereFields.map { scoreValues[it]?.toString() }
        if (selectionArgs.any { it == null }) {
            Log.d(TAG, "DatabaseValuesElement: skip search because some 'where' fields are null")
            return scoreValues  // Missing some required score values
        }

        val selection = whereFields.joinToString(" AND ") { "${it} = ?" }
        val database = GameManager.openGameDatabase(database)
        // Use "LIMIT 2" to detect if there was two results, in which case, ignore the results
        val cursor = database.query(table, resultFields.toTypedArray(), selection, selectionArgs.toTypedArray(), null, null, null, "2")
        var newValues = scoreValues
        cursor.use {
            if (!it.moveToNext()) {
                Log.d(TAG, "DatabaseValuesElement: not matching row found")
            } else if (!it.isLast) {
                Log.d(TAG, "DatabaseValuesElement: multiple matching rows found, skip")
            } else {
                collectDatabaseResults(cursor, gameProps, resultFields) { key, value ->
                    Log.d(TAG, "DatabaseValuesElement: set ${key} = ${value}")
                    newValues = newValues.putting(key, value)
                }
            }
        }

        return newValues
    }
}

/**
 * Warning message for a given set of score values
 */
@Serializable
class GameScreenMessage(
    val message: String,
    val key: String? = null,
)


/**
 * A game screen description
 */
@Serializable
class GameScreen(
    val id: String,
    val name: String,
    val gameId: String,
    val featuresId: String,
    val playerCount: Int,
    val props: Map<String, GameProp>,
    val elements: List<ScreenElement>,
    val messagesCode: String? = null,
) {
    init {
        assert(playerCount > 0)
    }

    val game: Game
        get() = GameManager.games[gameId] ?: error("No game with id '${gameId}'")

    fun getMergedGameProps() = MergedGameProps(game, this)

    /**
     * Collect the initial map of score values from screen elements
     */
    suspend fun collectInitialPlayerScoreValues(image: Mat, playerIndex: Int): PlayerScoreValues {
        if (playerIndex !in 0..<playerCount) {
            throw IllegalArgumentException("Invalid player index")
        }

        Log.d(TAG, "Collect score values for player ${playerIndex}")
        val scoreValues = mutableMapOf<String, ScoreValue?>()
        val data = CollectInitialValuesData(image, playerIndex)
        val mergedGameProps = getMergedGameProps()
        for (element in elements) {
            element.collectInitialValues(data, mergedGameProps, scoreValues)
        }
        return scoreValues
    }

    /**
     * Compute messages for this screen
     */
    suspend fun computeMessages(scoreValues: PlayerScoreValues): List<GameScreenMessage> {
        Log.d(TAG, "Recompute screen messages")
        val code = messagesCode ?: return listOf()
        return JavaScriptProvider.createIsolate().use {
            it.setScoreValues(scoreValues)
            it.computeGameScreenMessages(code)
        }
    }
}


/**
 * Parse text into a score value
 */
private fun parseScoreValueText(text: String?, format: String, choices: Map<String, String>?): ScoreValue? {
    return if (text == null) {
        null
    } else if (format == "int") {
        val numText =text
            // Replace easy mistakes
            .replace("O", "0")
            .replace("I", "1")
            // Ignore small characters sometimes found between digits
            .filter { it !in ",.'_" }
            // Ignore obviously invalid character at the edges
            // Don't ignore letters: they can be mis-recognized digits
            .trim { !it.isLetterOrDigit() }
        try {
            IntScoreValue(numText.toInt())
        } catch (_: NumberFormatException) {
            null
        }
    } else if (format == "bool") {
        Log.w(TAG, "Invalid attempt to parse a 'bool' value from text")
        null
    } else if (choices != null) {
        var best: String? = null
        var limit = (text.length / 2).coerceAtLeast(1)
        for ((key, value) in choices) {
            val diff = levenshteinDistance(text, value, limit)
            if (diff == 0) {
                best = key
                break
            } else if (diff < limit) {
                best = key
                limit = diff
            }
        }
        best?.let { StringScoreValue(it) }
    } else {
        StringScoreValue(text)
    }
}


/**
 * Regex used for `stageFormat` evaluation
 */
private val templateFormatRegex = """\$\{(\w*)\}""".toRegex()

/**
 * Apply a template format string using given values
 *
 * If a value to format is missing, return null.
 */
private fun formatTemplate(template: String, values: PlayerScoreValues): String? {
    return try {
        templateFormatRegex.replace(template) {
            val key = it.groupValues[1]
            values[key]?.toString() ?: error("Missing ${key} value")
        }
    } catch (e: IllegalStateException) {
        Log.d(TAG, "Stage formatting failed: ${e}")
        null
    }
}

/**
 * Wrapper that merges all props: builtin ones, from game and from screen, without actually copying content
 */
class MergedGameProps(val game: Game, val screen: GameScreen) : Iterable<Map.Entry<String, GameProp>> {
    operator fun get(key: String): GameProp? = COMMON[key] ?: game.props[key] ?: screen.props[key]

    override operator fun iterator(): Iterator<Map.Entry<String, GameProp>> = iterator {
        yieldAll(COMMON.iterator())
        yieldAll(game.props.iterator())
        yieldAll(screen.props.iterator())
    }

    companion object {
        val COMMON = mapOf(
            // Used for display, only `format` is actually needed
            "stage_display" to GameProp("Stage", "str", true),
        )
    }
}


/**
 * Manage games and their screens
 */
object GameManager {
    private lateinit var assetManager: AssetManager
    private lateinit var cacheDir: File

    /**
     * Games, indexed by game ID, loaded fully at init
     */
    var games = sortedMapOf<String, Game>()
        private set
    /**
     * Game screens, indexed by screen ID, loaded fully at init
     */
    var screens = mapOf<String, GameScreen>()
        private set

    private var cachedFeatures = AtomicReference<Pair<String, ImageFeatures>?>(null)
    private var cachedGameDatabase = AtomicReference<Pair<String, SQLiteDatabase>?>(null)

    /**
     * Initialize the screen manager, load games and screens
     */
    suspend fun initialize(context: Context) {
        assetManager = context.assets
        cacheDir = context.cacheDir

        val module = SerializersModule {
            polymorphic(ScreenElement::class) {
                subclassesOfSealed<ScreenElement>()
            }
        }

        val format = Json { serializersModule = module }

        Log.i(TAG, "Loading games and screens")
        withContext(Dispatchers.IO) {
            val assets = assetManager.list("games")
            if (assets == null) {
                Log.e(TAG, "Cannot list screens from assets")
                return@withContext
            }

            // Collect files 
            val gameNames = mutableSetOf<String>()
            val screenNames = mutableSetOf<String>()
            val featuresNames = mutableSetOf<String>()
            for (path in assets) {
                val (name, suffix) = splitAssetPath(path)
                when (suffix) {
                    ".game.json" -> { gameNames.add(name) }
                    ".screen.json" -> { screenNames.add(name) }
                    ".features" -> { featuresNames.add(name) }
                    "" -> {}  // Assume directory named after game
                    else -> { Log.w(TAG, "Unexpected asset path: ${path}") }
                }
            }

            // Load games
            val loadedGames = mutableMapOf<String, Game>()
            for (name in gameNames) {
              Log.d(TAG, "Loading game '${name}'")
              val game = assetManager.open("games/${name}.game.json").use {
                format.decodeFromStream<Game>(it)
              }
              loadedGames[game.id] = game
            }

            // Load screens
            val loadedScreens = mutableMapOf<String, GameScreen>()
            for (name in screenNames) {
                Log.d(TAG, "Loading screen '${name}'")
                val screen = assetManager.open("games/${name}.screen.json").use {
                    format.decodeFromStream<GameScreen>(it)
                }
                if (!gameNames.contains(screen.gameId)) {
                    Log.e(TAG, "'${name}.screen.json' uses unknown game '${screen.gameId}', skip it")
                } else if (!featuresNames.contains(screen.featuresId)) {
                    Log.e(TAG, "'${name}.screen.json' uses unknown features '${screen.featuresId}', skip it")
                } else {
                    loadedScreens[screen.id] = screen
                }
            }

            // Warn about screen/features mismatch
            for (name in featuresNames.subtract(loadedScreens.values.map { it.featuresId }.toSet())) {
                Log.w(TAG, "'${name}.features' is not used by any screen")
            }

            // Finalize
            games = loadedGames.toSortedMap()
            screens = loadedScreens
            Log.i(TAG, "Games loaded (games: ${games.size}, screens: ${screens.size})")
        }
    }

    @VisibleForTesting
    fun testSetup(context: Context, games: List<Game>, screens: List<GameScreen>) {
        assetManager = context.assets
        cacheDir = context.cacheDir
        this.games = games.associateBy { it.id }.toSortedMap()
        this.screens = screens.associateBy { it.id }
    }

    @VisibleForTesting
    fun testTeardown() {
        this.games = sortedMapOf()
        this.screens = mapOf()
    }

    /**
     * Get game's full name, fallback to ID if not found
     */
    fun gameFullName(gameId: String): String {
        return games[gameId]?.fullName ?: gameId
    }

    /**
     * Get game's short name, fallback to ID if not found
     */
    fun gameShortName(gameId: String): String = games[gameId]?.shortName ?: gameId

    /**
     * Get screens of given game, in order
     */
    fun gameScreens(gameId: String): List<GameScreen> {
        return games[gameId]?.screens?.map { screens[it]!! } ?: listOf()
    }

    /**
     * Load features for a screen, cache the last loaded features
     */
    suspend fun loadScreenImageFeatures(featuresId: String): ImageFeatures {
        cachedFeatures.load()?.takeIf { it.first == featuresId }?.let { return it.second }
        val features = loadScreenImageFeaturesInternal(featuresId)
        cachedFeatures.store(featuresId to features)
        return features
    }

    /**
     * Open and return a game database, cache the opened loaded database
     */
    fun openGameDatabase(name: String): SQLiteDatabase {
        if (name.indexOf('/') != -1) {
            throw IllegalArgumentException("Invalid game database name: ${name}")
        }
        cachedGameDatabase.load()?.takeIf { it.first == name }?.let { return it.second }

        val path = getReadableDatabasePath(name)
        Log.i(TAG, "Open game database ${name}")
        val db = SQLiteDatabase.openDatabase(path.toString(), null, SQLiteDatabase.OPEN_READONLY)
        cachedGameDatabase.store(name to db)

        return db
    }

    private suspend fun loadScreenImageFeaturesInternal(featuresId: String): ImageFeatures {
        return withContext(Dispatchers.IO) {
            Log.i(TAG, "Loading image features ${featuresId}")
            val features = assetManager.open("games/${featuresId}.features").use {
                val features = ImageFeatures.decodeFromStream(it)
                if (it.read() != -1) {
                    Log.e(TAG, "Trailing data after ${featuresId}.features")
                }
                features
            }
            Log.d(TAG, "Features: ${features.width}x${features.height}, ${features.keypoints.size} keypoints")
            features
        }
    }

    /**
     * Extract basename and split it into a `(name, suffix)` pair
     */
    fun splitAssetPath(path: String): Pair<String, String> {
      val basenameIndex = path.lastIndexOf('/') + 1  // 0 if not found
      val dotIndex = path.indexOf('.')
      return if (dotIndex == -1) {
        path.substring(basenameIndex) to ""
      } else {
        path.substring(basenameIndex, dotIndex) to path.substring(dotIndex)
      }
    }

    /**
     * Get an SQLite database, copy it from assets to cache directory if needed
     *
     * Assets can only be streamed, so we need this copy
     *
     * Note: databases requiring an update should include a version number in their name.
     */
    private fun getReadableDatabasePath(name: String): File {
        assert(name.indexOf('/') == -1)
        val targetPath = File(cacheDir, "games-${name}")
        if (!targetPath.isFile) {
            Log.i(TAG, "Copy database '${name}' from assets to cache directory")
            assetManager.open("games/${name}").use { input ->
                FileOutputStream(targetPath).use { output -> input.copyTo(output) }
            }
        }
        return targetPath
    }
}


// Multiple JavaScript computations may be queued. Use a mutex to ensure timeout is properly accounted for.
private val javaScriptMutex = Mutex()
private val javaScriptTimeout = 3.seconds

/**
 * Set global variable `V` from score values, use a 3s timeout
 */
suspend fun JavaScriptIsolate.setScoreValues(scoreValues: PlayerScoreValues) {
    val code = "globalThis.V = ${Json.encodeToString(scoreValues)};"
    safeEvaluateJavascript(code)
}

/**
 * Compute a score value using JS code, use a 3s timeout
 *
 * JavaScript code must return a string.
 */
suspend fun JavaScriptIsolate.computeScoreValue(code: String, format: String): ScoreValue? {
    val result = safeEvaluateJavascript(code) ?: return null
    return parseScoreValueText(result, format, null)
}

/**
 * Compute messages using given JS code, use a 3s timeout
 *
 * JavaScript code must return a string (JSON serialization).
 */
suspend fun JavaScriptIsolate.computeGameScreenMessages(code: String): List<GameScreenMessage> {
    var result = safeEvaluateJavascript(code) ?: ""
    if (result.isEmpty()) {
        return listOf()
    }
    try {
        return Json.decodeFromString<List<GameScreenMessage>>(result)
    } catch(e: IllegalArgumentException) {
        Log.e(TAG, "Failed to decode 'messagesCode' result: ${e}")
        return listOf()
    }
}

/**
 * Execute JavaScript code, internal method with all the wrapping
 */
private suspend fun JavaScriptIsolate.safeEvaluateJavascript(code: String): String? {
    return try {
        javaScriptMutex.withLock {
            withTimeout(javaScriptTimeout) {
                evaluateJavaScriptAsync(code).await()
            }
        }
    } catch (e: SandboxDeadException) {
        Log.e(TAG, "Failed to compute score value: sandbox died")
        null
    } catch (e: EvaluationFailedException) {
        Log.e(TAG, "Failed to compute score value, evaluation failed: ${e.message}")
        null
    } catch(_: TimeoutCancellationException) {
        Log.e(TAG, "Failed to compute score value: timeout")
        null
    }
}

object StepsMapSerializer : KSerializer<NavigableMap<Int, String>> {
    private val delegate = MapSerializer(Int.serializer(), String.serializer())
    override val descriptor: SerialDescriptor = delegate.descriptor
    override fun serialize(encoder: Encoder, value: NavigableMap<Int, String>) = delegate.serialize(encoder, value)
    override fun deserialize(decoder: Decoder): NavigableMap<Int, String> = TreeMap(delegate.deserialize(decoder))
}


/**
 * Iterate on database results and convert them to ScoreValue
 */
private fun collectDatabaseResults(cursor: Cursor, gameProps: MergedGameProps, resultFields: List<String>, onValue: (String, ScoreValue?) -> Unit) {
    for ((i, key) in resultFields.withIndex()) {
        if (cursor.isNull(i)) {
            onValue(key, null)
        } else {
            when (gameProps[key]?.format) {
                "str" -> onValue(key, StringScoreValue(cursor.getString(i)))
                "int" -> onValue(key, IntScoreValue(cursor.getInt(i)))
                "bool" -> onValue(key, BoolScoreValue(cursor.getInt(i) == 0))
                null -> Log.e(TAG, "Database result field '${key}' is not a game prop field")
                else -> Log.e(TAG, "Unexpected format for screen value '${key}'")
            }
        }
    }
}

