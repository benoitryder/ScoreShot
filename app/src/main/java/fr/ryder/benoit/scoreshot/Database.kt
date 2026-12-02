package fr.ryder.benoit.scoreshot

import androidx.paging.PagingSource
import androidx.room3.AutoMigration
import androidx.room3.ColumnInfo
import androidx.room3.ColumnTypeConverter
import androidx.room3.ColumnTypeConverters
import androidx.room3.Dao
import androidx.room3.DaoReturnTypeConverters
import androidx.room3.Database
import androidx.room3.DeleteColumn
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.RoomDatabase
import androidx.room3.Update
import androidx.room3.migration.AutoMigrationSpec
import androidx.room3.paging.PagingSourceDaoReturnTypeConverter
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlin.time.ExperimentalTime
import kotlin.time.Instant


/**
 * Validated score data
 */
@Entity(
    indices = [
        Index(value = ["playedAt"]),
        Index(value = ["game", "stage", "score"]),
    ],
)
@ColumnTypeConverters(Converters::class)
data class Score(
    @PrimaryKey(autoGenerate = true) val id: Long,
    val playedAt: Instant,
    val game: String,  // Game ID
    val score: Int?,  // Score value
    val stage: String?,  // Values on which scores are grouped (1 highscore per stage)
    val values: PlayerScoreValues,
    val validated: Boolean,
    @ColumnInfo(defaultValue = "0")
    val favorite: Boolean,
    val screen: String?,  // Note: should match `game`
    val playerIndex: Int?,
)

@ColumnTypeConverters(Converters::class)
data class RecentScoreInfo(
    val id: Long,
    val playedAt: Instant,
    val game: String,
    val score: Int?,
    val stage: String?,
    // Note: for now, values are only used for `title`
    // This is a bit overkill but performance should be fine
    val values: PlayerScoreValues,
    val validated: Boolean,
    val favorite: Boolean,
)

@ColumnTypeConverters(Converters::class)
data class UpdateScoreScreenAndPlayerData(
    val id: Long,
    val screen: String?,
    val playerIndex: Int?,
)

@ColumnTypeConverters(Converters::class)
data class UpdateScoreValuesData(
    val id: Long,
    val score: Int?,
    val stage: String?,
    val values: PlayerScoreValues,
)

@Serializable
@ColumnTypeConverters(Converters::class)
data class ExportedScore(
    @Serializable(with = InstantSerializer::class)
    val playedAt: Instant,
    val game: String,
    val values: PlayerScoreValues,
    val validated: Boolean,
    val favorite: Boolean,
    val screen: String?,
    val playerIndex: Int?,
)


@Dao
@DaoReturnTypeConverters(PagingSourceDaoReturnTypeConverter::class)
interface ScoreDao {
    @Query("""
        SELECT id, playedAt, game, score, stage, `values`, validated, favorite FROM Score
        WHERE (:game IS NULL OR game = :game)
          AND (:filterStages = 0 OR stage IN (:stages))
      ORDER BY playedAt DESC
    """)
    fun pagedRecentScores(game: String?, stages: List<String>, filterStages: Boolean = stages.isNotEmpty()): PagingSource<Int, RecentScoreInfo>

    @Query("SELECT * FROM Score WHERE id = :id")
    suspend fun getScore(id: Long): Score?

    @Query("SELECT EXISTS(SELECT 1 FROM Score WHERE game = :game AND playedAt = :playedAt)")
    suspend fun existsAtTime(game: String, playedAt: Instant): Boolean

    @Query("SELECT validated FROM Score WHERE id = :id")
    suspend fun isValidated(id: Long): Boolean

    @Query("SELECT COUNT(*) FROM Score WHERE validated = 0")
    suspend fun pendingCount(): Int

    @Query("SELECT id FROM Score WHERE validated = 0 ORDER BY playedAt")
    suspend fun pendingIds(): List<Long>

    @Query("SELECT MIN(playedAt) FROM Score WHERE validated = 0")
    suspend fun firstPendingDate(): Instant?

    // Note: end is exclusive, required to filter on `firstPendingDate()`
    @Query("""
        SELECT playedAt, game, `values`, validated, favorite, screen, playerIndex FROM Score
        WHERE (:game IS NULL OR game = :game)
          AND (:filterScreens = 0 OR screen IN (:screens))
          AND (:validatedOnly = 0 OR validated = 1)
          AND (:begin IS NULL OR playedAt >= :begin)
          AND (:end IS NULL OR playedAt < :end)
        ORDER BY playedAt
    """)
    fun filteredScores(game: String?, screens: List<String>, validatedOnly: Boolean, begin: Instant?, end: Instant?, filterScreens: Boolean = screens.isNotEmpty()): List<ExportedScore>

    // Note: end is exclusive, required to filter on `firstPendingDate()`
    @Query("""
        SELECT COUNT(*) FROM Score
        WHERE (:game IS NULL OR game = :game)
          AND (:filterScreens = 0 OR screen IN (:screens))
          AND (:validatedOnly = 0 OR validated = 1)
          AND (:begin IS NULL OR playedAt >= :begin)
          AND (:end IS NULL OR playedAt < :end)
        ORDER BY playedAt
    """)
    suspend fun filteredScoresCount(game: String?, screens: List<String>, validatedOnly: Boolean, begin: Instant?, end: Instant?, filterScreens: Boolean = screens.isNotEmpty()): Int

    @Insert
    suspend fun insertScore(score: Score): Long

    @Update(entity = Score::class)
    suspend fun updateScoreScreenAndPlayer(data: UpdateScoreScreenAndPlayerData)

    @Update(entity = Score::class)
    suspend fun updateScoreValues(data: UpdateScoreValuesData)

    @Query("UPDATE Score SET playedAt = :playedAt WHERE id = :id")
    suspend fun updateScorePlayedAt(id: Long, playedAt: Instant)

    @Query("UPDATE Score SET favorite = :favorite WHERE id = :id")
    suspend fun updateScoreFavorite(id: Long, favorite: Boolean)

    @Query("UPDATE Score SET validated = :validated WHERE id = :id")
    suspend fun setValidated(id: Long, validated: Boolean)

    @Query("DELETE FROM Score WHERE id = :id")
    suspend fun deleteScore(id: Long)
}


@Database(
    entities = [Score::class],
    version = 3,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 2, to = 3, spec = ScoreDatabase.MigrationSpec2To3::class)],
)
@ColumnTypeConverters(Converters::class)
abstract class ScoreDatabase : RoomDatabase() {
    abstract val dao: ScoreDao

    @DeleteColumn(tableName = "Score", columnName = "exported")
    class MigrationSpec2To3 : AutoMigrationSpec
}


object Converters {
    private val scoreJson: Json = Json { explicitNulls = true }

    @ColumnTypeConverter
    fun timestampToInstant(value: Long?): Instant? {
        return value?.let { Instant.fromEpochSeconds(it) }
    }

    @ColumnTypeConverter
    fun instantToTimestamp(instant: Instant?): Long? {
        return instant?.epochSeconds
    }

    @ColumnTypeConverter
    fun parsePlayerScoreValues(value: String?): PlayerScoreValues? {
        return value?.let { scoreJson.decodeFromString<PlayerScoreValues>(value) }
    }

    @ColumnTypeConverter
    fun serializePlayerScoreValues(values: PlayerScoreValues?): String? {
        return values?.let { scoreJson.encodeToString(values) }
    }
}


object InstantSerializer : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("Instant", PrimitiveKind.LONG)

    override fun serialize(encoder: Encoder, value: Instant) {
        encoder.encodeLong(value.toEpochMilliseconds())
    }

    override fun deserialize(decoder: Decoder): Instant {
        return Instant.fromEpochMilliseconds(decoder.decodeLong())
    }
}
