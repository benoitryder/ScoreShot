package fr.ryder.benoit.scoreshot

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PointF
import android.util.Log
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.PaddleOCRConfig
import com.paddle.ocr.engine.ORTSessionManager
import com.paddle.ocr.model.ModelConfig
import com.paddle.ocr.model.OCRBox
import com.paddle.ocr.postprocess.CTCDecoder
import com.paddle.ocr.postprocess.DBPostProcessor
import com.paddle.ocr.postprocess.QuadTextCrop
import com.paddle.ocr.preprocess.DetPreprocessor
import com.paddle.ocr.preprocess.RecPreprocessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.opencv.core.Mat


/**
 * Position of a text in an image (integer)
 */
@Serializable
data class TextPoint(
    val x: Int,
    val y: Int,
)

/**
 * Recognized text item
 */
@Serializable
data class TextItem(
    val text: String,
    val confidence: Float,
    val corners: List<TextPoint>,
)


object TextRecognizer {
    // Use the high-level config, even if we use the low-level API
    // This is a nice class to group all the configuration values
    private val ocrConfig = PaddleOCRConfig()
    private val engineConfig = EngineConfig()
    @SuppressLint("StaticFieldLeak")  // Storing an ApplicationContext is fine
    private lateinit var ortManager: ORTSessionManager
    private var recModelConfig = ModelConfig(listOf())  // Note: could be lateinit

    /**
     * Initialize the TextRecognizer
     *
     * Must be called after OpenCV initialization.
     */
    suspend fun initialize(context: Context) {
        check(!::ortManager.isInitialized) { "TextRecognizer.initialize() already called" }
        val appContext = context.applicationContext
        withContext(Dispatchers.IO) {
            ortManager = ORTSessionManager(appContext, engineConfig)
            ortManager.loadModels("models/det/inference.onnx", "models/rec/inference.onnx")
            recModelConfig = ModelConfig.parse(appContext, "models/rec/inference.yml")
        }
    }

    /**
     * Detect text in image
     */
    fun detect(image: Mat): List<OCRBox> {
        Log.d(TAG, "Detect text in image with size ${image.width()}x${image.height()}")
        val preResult = DetPreprocessor.preprocess(
            image,
            ocrConfig.detLimitSideLen,
            ocrConfig.detLimitType,
            ocrConfig.detMaxSideLimit,
            ocrConfig.detImgMode,
        )
        val (outputData, outputShape) = ortManager.runDetection(preResult.tensorData, preResult.shape)
        return DBPostProcessor.process(
            pred = outputData,
            predShape = outputShape,
            thresh = ocrConfig.detThresh,
            boxThresh = ocrConfig.detBoxThresh,
            unclipRatio = ocrConfig.detUnclipRatio,
            maxCandidates = ocrConfig.detMaxCandidates,
            useDilation = ocrConfig.detUseDilation,
            scoreMode = ocrConfig.detScoreMode,
            boxType = ocrConfig.detBoxType,
            originalH = preResult.originalH,
            originalW = preResult.originalW,
        )
    }

    /**
     * Find text in an OCRBox
     *
     * Return a `(text, confidence)` pair.
     */
    fun recognize(image: Mat, box: OCRBox): Pair<String, Float>? {
        // Note: don't use batching, it's actually slower
        val crop = QuadTextCrop.crop(image, box)
        if (crop.width() <= 0 && crop.height() <= 0) {
            crop.release()
            return null
        }

        val preResult = RecPreprocessor.preprocessBatch(listOf(crop))
        val (outputData, outputShape) = ortManager.runRecognition(preResult.tensorData, preResult.shape)
        val batchResult = CTCDecoder.decode(outputData, outputShape, recModelConfig.characterList)
        assert(batchResult.size == 1)
        return batchResult[0]
    }
}

fun OCRBox.center(): PointF {
    val x = points.map { it.x }.sum() / points.size
    val y = points.map { it.y }.sum() / points.size
    return PointF(x, y)
}
