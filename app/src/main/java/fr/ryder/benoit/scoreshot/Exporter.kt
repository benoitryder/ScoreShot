@file:OptIn(ExperimentalSerializationApi::class)

package fr.ryder.benoit.scoreshot

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToStream
import java.io.OutputStream
import java.io.OutputStreamWriter


sealed interface Exporter {
    /**
     * Export scores, return the number of exported scores
     *
     * This methods does not filter on `gameId` but does filter on `filterValues`.
     */
    suspend fun export(stream: OutputStream, scores: Iterable<ExportedScore>): Int
}


/**
 * Default export, export almost everything to JSON
 */
object DefaultExporter : Exporter {
    override suspend fun export(stream: OutputStream, scores: Iterable<ExportedScore>): Int {
        val json = Json
        stream.write("[".toByteArray(Charsets.UTF_8))
        var exported = 0
        //XXX values are not iterated on but collected all at once.
        // Alternative is to use pagination under the hood.
        // Current behavior should be fine for actual use cases.
        for (score in scores) {
            if (exported != 0) {
                stream.write(",".toByteArray(Charsets.UTF_8))
            }
            json.encodeToStream(score, stream)
            exported += 1
        }
        stream.write("]".toByteArray(Charsets.UTF_8))
        return exported
    }
}


/**
 * Exporter associated to a game, from asset data.
 */
@Serializable
data class GameExporter(
    val id: String,
    val name: String,
    val gameId: String,
    val filterValues: Map<String, ScoreValue>,
    val header: String,
    val footer: String,
    val scoreSeparator: String,
    val scoreCode: String,
) : Exporter {
    override suspend fun export(stream: OutputStream, scores: Iterable<ExportedScore>): Int {
        val writer = OutputStreamWriter(stream, Charsets.UTF_8)
        writer.write(header)
        var exported = 0
        for (@Suppress("DestructuringDeclaration") score in scores) {
            if (!filterValues.all { (k, v) -> score.values[k] == v }) {
                continue
            }
            if (exported != 0) {
                writer.write(scoreSeparator)
            }
            JavaScriptProvider.createIsolate().use {
                it.safeEvaluateJavascript("globalThis.S = {playedAt:${score.playedAt.toEpochMilliseconds()}}")
                it.setScoreValues(score.values)
                it.safeEvaluateJavascript(scoreCode)
            }?.let {
                writer.write(it)
                exported += 1
            }
        }
        writer.write(footer)
        writer.flush()
        return exported
    }
}

