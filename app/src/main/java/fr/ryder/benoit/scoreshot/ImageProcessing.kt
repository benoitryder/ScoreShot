package fr.ryder.benoit.scoreshot

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.util.Log
import androidx.camera.core.ImageProxy
import androidx.core.graphics.createBitmap
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.KeyPoint
import org.opencv.core.Mat
import org.opencv.core.MatOfDMatch
import org.opencv.core.MatOfKeyPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.features.FlannBasedMatcher
import org.opencv.features.SIFT
import org.opencv.geometry.Geometry
import org.opencv.imgproc.Imgproc
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import kotlin.io.encoding.Base64


/**
 * Image information used to match and warp images
 *
 * Instance data can be encoded/decoded to/from binary data.
 *
 * Binary format (big-endian):
 * - image width (u2)
 * - image height (u2)
 * - count (u4)
 * - keypoint data ("count" items)
 *   - x (f32)
 *   - y (f32)
 *   - size (f32)
 *   - angle (f32)
 *   - response (f32)
 *   - octave (i4)
 * - descriptor data ("count" items)
 *   - data: (128 * 4 * f32)
 *
 * Notes:
 * - keypoint's `classId` is always -1.
 * - descriptor data can be put directly in a (count, 128, 4) matrix with f32 elements
 */
class ImageFeatures(
    val width: Int,
    val height: Int,
    val keypoints: List<KeyPoint>,
    val descriptors: FloatArray,
) {
    companion object {
        fun decodeFromStream(input: InputStream): ImageFeatures {
            val i = DataInputStream(input)
            val width = i.readInt()
            val height = i.readInt()
            val count = i.readInt()

            val keypoints = (1..count).map {
                KeyPoint(
                    i.readFloat(),
                    i.readFloat(),
                    i.readFloat(),
                    i.readFloat(),
                    i.readFloat(),
                    i.readInt(),
                    -1,
                )
            }.toList()

            val descBytes = ByteArray(count * 128 * 4)
            i.readFully(descBytes)
            val descFloats = FloatArray(count * 128)
            ByteBuffer
                .wrap(descBytes)
                .asFloatBuffer()
                .get(descFloats)

            return ImageFeatures(
                width = width,
                height = height,
                keypoints = keypoints,
                descriptors = descFloats,
            )
        }
    }

    fun encodeToStream(output: OutputStream) {
        val o = DataOutputStream(output)
        o.writeShort(width)
        o.writeShort(height)
        o.writeInt(keypoints.size)
        for (kp in keypoints) {
            o.writeFloat(kp.pt.x.toFloat())
            o.writeFloat(kp.pt.y.toFloat())
            o.writeFloat(kp.size)
            o.writeFloat(kp.angle)
            o.writeFloat(kp.response)
            o.writeInt(kp.octave)
            assert(kp.class_id == -1)
        }

        val descBytes = ByteArray(keypoints.size * 128 * 4)
        ByteBuffer
            .wrap(descBytes)
            .asFloatBuffer()
            .put(descriptors)

        o.write(descBytes)
    }

    /**
     * Return internal features; the 
     */
    internal fun internalFeatures(): InternalImageFeatures {
        val count = descriptors.size / 128
        val mat = Mat(count, 128, CvType.CV_32F)
        mat.put(0, 0, descriptors)
        return InternalImageFeatures(keypoints, mat)
    }
}

/**
 * Image information to find homography
 *
 * Similar to ImageFeatures, but with less fields, and using Mat directly.
 */
internal class InternalImageFeatures(
    val keypoints: List<KeyPoint>,
    val descriptors: Mat,
) : AutoCloseable {
    override fun close() {
        descriptors.release()
    }

    companion object {
        /**
         * Compute information from an image
         */
        fun compute(image: Mat): InternalImageFeatures? {
            Log.d(TAG, "Compute features for image: ${image.width()}x${image.height()}")
            val mask = Mat()
            if (image.channels() == 4) {
                Core.extractChannel(image, mask, 3)
            }
            return MatOfKeyPoint().use { keypoints ->
                val descriptors = Mat()
                val sift = SIFT.create()
                sift.detectAndCompute(image, mask, keypoints, descriptors)
                if (keypoints.empty()) {
                    Log.w(TAG, "No keypoints in image")
                    descriptors.release()
                    null
                } else {
                    Log.d(TAG, "Found ${keypoints.size()} keypoints")
                    InternalImageFeatures(
                        keypoints.toList(),
                        descriptors,
                    )
                }
            }
        }
    }
}


/**
 * Configuration values for image processing
 */
private data class ImageProcessingConf(
    /**
     * Scaling applied to input pictures, to compute their features
     */
    val pictureSiftScale: Float = 0.3f,
    /**
     * Minimum width of rescaled input pictures, to compute their features
     */
    val pictureMinSiftWidth: Int = 1080,
    /**
     * Scaling applied to input pictures, to get the warped picture size
     */
    val pictureWarpScale: Float = 0.7f,
    /**
     * Maximum width of warped picture
     */
    val pictureMaxWarpWidth: Int = 1080,
)

// Keep it a variable in case it's made configurable
private val imageProcessingConf = ImageProcessingConf()


/**
 * Find a screen in picture, return homography matrix
 */
private fun findReferenceHomography(reference: InternalImageFeatures, picture: InternalImageFeatures): Mat? {
    val minMatchedPoints = 20
    if (picture.keypoints.size < minMatchedPoints) {
        Log.w(TAG, "Not enough keypoints points in picture (${picture.keypoints.size})")
        return null
    }

    val matcher = FlannBasedMatcher.create()
    val knnMatches = mutableListOf<MatOfDMatch>()
    try {
        matcher.knnMatch(reference.descriptors, picture.descriptors, knnMatches, 2)

        // Filter matched points
        val queryPoints = mutableListOf<Point>()
        val trainPoints = mutableListOf<Point>()
        for (m in knnMatches) {
            val matches = m.toArray()
            if (matches.size < 2) {
                continue
            }
            if (matches[0].distance > 0.7 * matches[1].distance) {
                continue
            }
            queryPoints.add(reference.keypoints[matches[0].queryIdx].pt)
            trainPoints.add(picture.keypoints[matches[0].trainIdx].pt)
        }
        Log.d(TAG, "Homography: ${queryPoints.size} good points out of ${reference.keypoints.size},${picture.keypoints.size} (ref,pic)")
        if (queryPoints.size < minMatchedPoints) {
            Log.w(TAG, "Not enough matching keypoints (${queryPoints.size}), reference image not found")
            return null
        }

        // Find homography
        val sourcePoints = MatOfPoint2f(*trainPoints.toTypedArray())
        val targetPoints = MatOfPoint2f(*queryPoints.toTypedArray())
        val homography = Geometry.findHomography(sourcePoints, targetPoints, Geometry.RANSAC)
        sourcePoints.release()
        targetPoints.release()
        return homography
    } finally {
        knnMatches.forEach(MatOfDMatch::release)
    }
}


/**
 * Transform picture to given size using homography
 */
fun applyHomography(picture: Mat, homography: Mat, size: Size): Mat {
    val result = Mat(size, picture.type())
    Imgproc.warpPerspective(picture, result, homography, size)
    return result
}

/**
 * Rescale the homography in place, to account for source or destination scaling
 */
fun rescaleHomography(homography: Mat, refScale: Double, picScale: Double) {
    if (refScale != 1.0) {
        val scale = Mat.eye(3, 3, CvType.CV_64F)
        scale.put(0, 0, refScale)
        scale.put(1, 1, refScale)
        Core.gemm(scale, homography, 1.0, Mat(), 0.0, homography)
        scale.release()
    }
    if (picScale != 1.0) {
        val scale = Mat.eye(3, 3, CvType.CV_64F)
        scale.put(0, 0, picScale)
        scale.put(1, 1, picScale)
        Core.gemm(homography, scale, 1.0, Mat(), 0.0, homography)
        scale.release()
    }
}

/**
 * Find and apply homography for given bitmap
 *
 * Provided image is rescaled using `GameManager.conf`.
 */
fun findAndWarp(image: Mat, features: ImageFeatures): Mat? {
    val conf = imageProcessingConf

    val siftWidth = (image.width() * conf.pictureSiftScale).coerceAtLeast(conf.pictureMinSiftWidth.toFloat())
    val siftScale = (siftWidth / image.width()).toDouble()

    // Find homography
    val picFeatures = Mat().use { siftImage ->
        Imgproc.resize(image, siftImage, Size(), siftScale, siftScale, Imgproc.INTER_NEAREST)
        InternalImageFeatures.compute(siftImage)
    } ?: return null

    return features.internalFeatures().use { refFeatures ->
        findReferenceHomography(refFeatures, picFeatures)?.use { homography ->
            val warpWidth = (image.width() * conf.pictureWarpScale).coerceAtMost(conf.pictureMaxWarpWidth.toFloat())
            val refScale = (warpWidth / features.width).toDouble()
            rescaleHomography(homography, refScale, siftScale)

            // Apply homography
            val warpedSize = Size(features.width * refScale, features.height * refScale)
            applyHomography(image, homography, warpedSize)
        }
    }
}

/**
 * Find a homography, return the reference image corners in coordinates
 *
 * Image is not rescaled.
 */
fun findCorners(image: Mat, features: ImageFeatures): Array<Point>? {
    val homography = features.internalFeatures().use { refFeatures ->
        InternalImageFeatures.compute(image)?.use { picFeatures ->
            findReferenceHomography(refFeatures, picFeatures)
        }
    } ?: return null
    Core.invert(homography, homography)  // Invert in place for easier memory management

    val width = features.width.toDouble()
    val height = features.height.toDouble()
    val refCorners = MatOfPoint2f(
        Point(0.0, 0.0),
        Point(width, 0.0),
        Point(width, height),
        Point(0.0, height)
    )
    val picCorners = MatOfPoint2f()
    Core.perspectiveTransform(refCorners, picCorners, homography)
    val result = picCorners.toArray()

    homography.release()
    refCorners.release()
    picCorners.release()
    return result
}


/**
 * Convert an Android bitmap to an OpenCV matrix
 *
 * @param toBgr If true, convert from Bitmap's RGB to OpenCV's BGR.
 */
fun bitmapToMat(bitmap: Bitmap, toBgr: Boolean = true): Mat {
    val mat = Mat()
    Utils.bitmapToMat(bitmap, mat)
    if (toBgr) {
        Imgproc.cvtColor(mat, mat, Imgproc.COLOR_RGBA2BGR)
    }
    return mat
}

/**
 * Convert an OpenCV matrix to an Android bitmap
 *
 * @param fromBgr If true, convert from OpenCV's BGR to Bitmap's RGB.
 * @note `mat` is updated in place if `fromBgr` is set.
 */
fun matToBitmap(mat: Mat, fromBgr: Boolean = true): Bitmap {
    if (fromBgr) {
        Imgproc.cvtColor(mat, mat, Imgproc.COLOR_BGR2RGB)
    }
    val bitmap = createBitmap(mat.width(), mat.height())
    Utils.matToBitmap(mat, bitmap)
    return bitmap
}


/**
 * Convert a camera image into an OpenCV matrix
 */
fun imageProxyToMat(image: ImageProxy): Mat {
    Log.d(TAG, "IMAGE FORMAT: ${image.format}")
    require(image.format == ImageFormat.YUV_420_888)

    val width = image.width
    val height = image.height
    val nv21 = yuv420888ToNv21(image)

    val yuv = Mat(height + height / 2, width, CvType.CV_8UC1)
    yuv.put(0, 0, nv21)

    val bgra = Mat()
    Imgproc.cvtColor(yuv, bgra, Imgproc.COLOR_YUV2BGRA_NV21)
    yuv.release()

    return bgra
}

private fun yuv420888ToNv21(image: ImageProxy): ByteArray {
    val width = image.width
    val height = image.height

    val ySize = width * height
    val uvSize = width * height / 2

    val output = ByteArray(ySize + uvSize)

    val yPlane = image.planes[0]
    val uPlane = image.planes[1]
    val vPlane = image.planes[2]

    copyPlane(yPlane.buffer, width, height, yPlane.rowStride, yPlane.pixelStride, output, 0, 1)
    // NV21 = VU interleaved
    copyPlane(vPlane.buffer, width / 2, height / 2, vPlane.rowStride, vPlane.pixelStride, output, ySize, 2)
    copyPlane(uPlane.buffer, width / 2, height / 2, uPlane.rowStride, uPlane.pixelStride, output, ySize + 1, 2)

    return output
}

private fun copyPlane(
    buffer: ByteBuffer,
    width: Int,
    height: Int,
    rowStride: Int,
    pixelStride: Int,
    output: ByteArray,
    offset: Int,
    outputStride: Int
) {
    val row = ByteArray(rowStride)
    var outputPos = offset
    buffer.rewind()
    if (pixelStride == 1 && outputStride == 1) {
        // Simple case, optimize
        for (y in 0..<height) {
            buffer.get(output, outputPos, width)
            outputPos += width
            if (y < height - 1) {
                buffer.position(buffer.position() + rowStride - width)
            }
        }
    } else {
        for (y in 0..<height) {
            buffer.get(row, 0, rowStride)
            var inputPos = 0
            repeat(width) {
                output[outputPos] = row[inputPos]
                outputPos += outputStride
                inputPos += pixelStride
            }
        }
    }
}


fun yuvImageProxyToYMat(image: ImageProxy): Mat {
    val yPlane = image.planes[0]
    val width = image.width
    val height = image.height

    val yBuffer = yPlane.buffer
    val rowStride = yPlane.rowStride
    val pixelStride = yPlane.pixelStride

    require(pixelStride == 1) { "Unexpected pixel stride for Y plane: ${pixelStride}" }

    val mat = Mat(height, width, CvType.CV_8UC1)

    // Note: in our case, we always have `rowStride == width`
    if (rowStride == width) {
        // Fast path: no row padding
        val data = ByteArray(width * height)
        yBuffer.get(data)
        mat.put(0, 0, data)
    } else {
        // Slow path: remove row padding
        val row = ByteArray(rowStride)

        for (y in 0 until height) {
            yBuffer.position(y * rowStride)
            yBuffer.get(row, 0, rowStride)
            mat.put(y, 0, row.copyOf(width))
        }
    }

    return mat
}


/**
 * pHash implementation, identical to OpenCV's implementation
 *
 * Adapted from: https://github.com/opencv/opencv_contrib/blob/5.x/modules/img_hash/src/phash.cpp
 */
object PHash {
    /**
     * Prepare an image, ready to be hashed
     *
     * The image can be used with `computedPrepared()`
     */
    fun prepare(image: Mat): Mat {
        require(!image.empty()) { "Input image is empty" }

        require(
            image.type() == CvType.CV_8UC4 ||
            image.type() == CvType.CV_8UC3 ||
            image.type() == CvType.CV_8UC1
        ) {
            "Invalid image format for pHash"
        }

        val resized = Mat()
        Imgproc.resize(image, resized, Size(32.0, 32.0), 0.0, 0.0, Imgproc.INTER_LINEAR_EXACT)

        var gray = Mat()
        if (image.channels() > 1) {
            Imgproc.cvtColor(resized, gray, Imgproc.COLOR_BGR2GRAY)
        } else {
            gray = resized
        }

        val grayFloat = Mat()
        gray.convertTo(grayFloat, CvType.CV_32F)

        resized.release()
        gray.release()
        return grayFloat
    }

    /**
     * Compute and return pHash, image is prepared by the method
     */
    fun compute(image: Mat): Long = prepare(image).use { computePrepared(it) }

    /**
     * Compute and return pHash, apply optional mask, image must prepared beforehand
     */
    fun computePrepared(prepared: Mat, mask: Mat? = null): Long {
        val dct = if (mask == null) {
            Mat().apply { Core.dct(prepared, this) }
        } else {
            Mat().apply { Core.bitwise_and(prepared, prepared, this, mask) }.use { masked ->
                Mat().apply { Core.dct(masked, this) }
            }
        }

        val topLeftDct = dct.use { dct ->
            Mat().apply { dct.submat(0, 8, 0, 8).copyTo(this) }
        }
        topLeftDct.put(0, 0, 0.0)
        val mean = Core.mean(topLeftDct).`val`[0].toFloat()

        // Don't use `cv::compare()`, compare in the loop
        // Compute an integer directly (not bytes)
        var hash: Long = 0
        for (byteIndex in 0..<8) {
            for (bitIndex in 0..<8) {
                val value = topLeftDct.get(byteIndex, 7 - bitIndex)[0]
                hash = hash shl 1
                if (value > mean) {
                    hash = hash or 1
                }
            }
        }

        topLeftDct.release()
        return hash
    }

    /**
     * Return the distance between two hashes (Hamming distance)
     */
    fun compare(hash1: Long, hash2: Long): Int {
        var diff = hash1 xor hash2
        var bits = 0
        while (diff != 0L) {
            bits += 1
            diff = diff and (diff - 1)
        }
        return bits
    }
}


/**
 * Decode bytes into a bitmask ByteArray, ready to be put in a Mat
 */
fun decodeMask(
    packed: ByteArray,
    height: Int,
    width: Int
): ByteArray {
    val pixelCount = height * width
    val pixels = ByteArray(pixelCount)
    require(packed.size == (pixelCount + 7) / 8)

    // Decode from big-endian bit order
    for (i in 0 until pixelCount) {
        val byteIndex = i / 8
        val bitIndex = 7 - (i % 8)
        val bit = (packed[byteIndex].toInt() ushr bitIndex) and 1
        pixels[i] = if (bit == 1) 0xFF.toByte() else 0.toByte()
    }

    return pixels
}


/**
 * Custom serializer for bitmask, limited to 32x32 currently
 */
object PackedBitmaskSerializer : KSerializer<ByteArray> {
    private const val ROWS = 32
    private const val COLS = 32

    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("PackedBitmaskMat", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: ByteArray) {
        throw UnsupportedOperationException("Serialization not implemented")
    }

    override fun deserialize(decoder: Decoder): ByteArray {
        val base64String = decoder.decodeString()
        return decodeMask(Base64.decode(base64String), COLS, ROWS)
    }
}


inline fun <T : Mat, R> T.use(block: (T) -> R): R {
    try {
        return block(this)
    } finally {
        this.release()
    }
}

