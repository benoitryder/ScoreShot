@file:OptIn(ExperimentalSerializationApi::class)

package fr.ryder.benoit.scoreshot

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Environment
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToStream
import org.junit.Test
import org.junit.runner.RunWith
import org.opencv.android.OpenCVLoader
import java.io.File
import java.io.FileOutputStream
import java.util.zip.GZIPOutputStream


/**
 * Test class used to generate various data, not an actual test
 *
 * Process images from `/assets/train/`.
 */
@RunWith(AndroidJUnit4::class)
class GenerateTrainingData {
    /**
     * Generate `*.text.json` files.
     */
    @Test
    fun generateTextData() = runTest {
        val context = InstrumentationRegistry.getInstrumentation().context
        context.assets.list("train")?.forEach { assetName ->
            Log.i(TAG, "Process 'train/${assetName}'")
            val bitmap = context.assets.open("train/${assetName}").use {
                BitmapFactory.decodeStream(it)
            }
            val name = GameManager.splitAssetPath(assetName).first

            // Text data
            val textItems = bitmapToMat(bitmap).use { image ->
                TextRecognizer.detect(image).mapNotNull { box ->
                    TextRecognizer.recognize(image, box)?.let { (text, confidence) ->
                        val points = box.points.map { TextPoint(it.x.toInt(), it.y.toInt()) }
                        Log.i(TAG, "Text at ${points} → ${text}")
                        TextItem(text, confidence, points)
                    }
                }
            }

            writeDownloadFile("${name}.text.json").use {
                Json.encodeToStream(textItems, it)
            }
        }
    }

    /**
     * Generate `*.features.gz` files.
     */
    @Test
    fun generateImageData() = runTest {
        val context = InstrumentationRegistry.getInstrumentation().context
        context.assets.list("train")?.forEach { assetName ->
            Log.i(TAG, "Process 'train/${assetName}'")
            val bitmap = context.assets.open("train/${assetName}").use {
                BitmapFactory.decodeStream(it)
            }
            val name = GameManager.splitAssetPath(assetName).first

            // Image features
            val imageFeatures = bitmapToMat(bitmap).use { ImageFeatures.compute(it) }
                ?: throw Exception("Failed to compute image features")
            GZIPOutputStream(writeDownloadFile("${name}.features.gz")).use {
                imageFeatures.encodeToStream(it)
            }
        }
    }

    /**
     * Collect initial score values from a source image.
     */
    @Test
    fun collectInitialScoreValues() = runTest {
        // Pictures for which to generate score values
        val pictureNames = (1..2).map { "ddra_stage_2p_%02d.jpg".format(it) }
        // Prefix for warped image to generate in downloads directory, optional
        val warpedPrefix: String? = "_fixed."
        // Screen to collect values for
        val screenId = "ddr_a_vs"

        require(OpenCVLoader.initLocal())
        val context = InstrumentationRegistry.getInstrumentation().context
        TextRecognizer.initialize(context)

        GameManager.initialize(context)
        val screen = GameManager.screens[screenId]
            ?: throw Exception("Screen not found: ${screenId}")
        val features = GameManager.loadScreenImageFeatures(screen.featuresId)

        for (pictureName in pictureNames) {
            val bitmap = context.assets.open(pictureName).use {
                BitmapFactory.decodeStream(it)
            }
            val warped = bitmapToMat(bitmap).use { findAndWarp(it, features) }
            if (warped == null) {
                Log.i(TAG, "  NOT FOUND")
                continue
            }

            warped.use { warped ->
                if (warpedPrefix != null) {
                    val downloadDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    val bitmap = matToBitmap(warped)
                    val file = File(downloadDir, warpedPrefix + replaceExtension(pictureName, "png"))
                    FileOutputStream(file).use {
                        bitmap.compress(Bitmap.CompressFormat.PNG, 0, it)
                    }
                }

                for (playerIndex in 0..<screen.playerCount) {
                    val scoreValues = screen.collectInitialPlayerScoreValues(warped, playerIndex)
                    for ((key, value) in scoreValues) {
                        Log.i(TAG, "slot ${playerIndex}: ${key} = ${value}")
                    }
                }
            }
        }
    }
}


private fun replaceExtension(fileName: String, newExtension: String): String {
    val dotIndex = fileName.lastIndexOf('.')
    val baseName = if (dotIndex == -1) fileName else fileName.substring(0, dotIndex)
    return "${baseName}.${newExtension}"
}

