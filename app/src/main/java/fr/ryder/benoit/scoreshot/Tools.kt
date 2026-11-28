package fr.ryder.benoit.scoreshot

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import androidx.javascriptengine.EvaluationFailedException
import androidx.javascriptengine.JavaScriptIsolate
import androidx.javascriptengine.JavaScriptSandbox
import androidx.javascriptengine.SandboxDeadException
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.min
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.toJavaInstant
import kotlin.time.toKotlinInstant


/**
 * Create a stream to write to a "Download" file
 */
fun writeDownloadFile(fileName: String): FileOutputStream {
    val downloadDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    val file = File(downloadDir, fileName)
    return FileOutputStream(file)
}

/**
 * Compute the Levenshtein distance between two strings
 */
fun levenshteinDistance(a: String, b: String, limit: Int): Int {
    if (a == b) {
        return 0
    } else if (a.isEmpty()) {
        return b.length
    } else if (b.isEmpty()) {
        return a.length
    }

    var v0 = IntArray(b.length + 1) { it }
    var v1 = IntArray(b.length + 1)

    for (i in a.indices) {
        v1[0] = i
        var minCost = i
        for (j in b.indices) {
            val delCost = v0[j + 1] + 1
            val insCost = v1[j] + 1
            val subCost = if (a[i] == b[j]) v0[j] else v0[j] + 1
            v1[j + 1] = minOf(delCost, insCost, subCost)
            minCost = min(minCost, v1[j + 1])
        }
        if (minCost >= limit) {
            return limit
        }
        v0 = v1.also { v1 = v0 }
    }
    return v0.last()
}

/**
 * Get instant at which a photo was taken
 */
fun getExifDate(stream: InputStream): Instant? {
    val exif = ExifInterface(stream)
    val date = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: return null
    return LocalDateTime
        .parse(date, DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss"))
        // Assume photo take in local timezone
        .atZone(ZoneId.systemDefault())
        .toInstant()
        .toKotlinInstant()
}


object SessionTools {
    val SESSION_GAP: Duration = 3.hours
    val TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm")!!

    private val fullDateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd, HH:mm")
    private val dayOfWeekFormatter = DateTimeFormatter.ofPattern("cccc, HH:mm")
    private val yesterdayFormatter = DateTimeFormatter.ofPattern("'yesterday', HH:mm")
    private val todayFormatter = DateTimeFormatter.ofPattern("'today', HH:mm")

    /**
     * Format a session time
     */
    fun formatSessionDateTime(start: Instant, now: Instant): String {
        if (start >= now - SESSION_GAP) {
            return "current session"
        }
        val javaStart = start.toJavaInstant().atZone(ZoneId.systemDefault())

        val dateStart = javaStart.toLocalDate()
        val dateNow = now.toJavaInstant().atZone(ZoneId.systemDefault()).toLocalDate()
        val days = ChronoUnit.DAYS.between(dateStart, dateNow)
        val formatter = if (days > 6) {
            fullDateFormatter
        } else if (days > 1) {
            dayOfWeekFormatter
        } else if (days > 0) {
            yesterdayFormatter
        } else {
            todayFormatter
        }
        return formatter.format(javaStart)
    }

    fun formatTime(instant: Instant): String = TIME_FORMATTER.format(instant.toJavaInstant().atZone(ZoneId.systemDefault()))
}

/**
 * Manage the JavaScriptSandbox
 */
object JavaScriptProvider {
    private lateinit var app: Application
    private lateinit var sandboxFuture: ListenableFuture<JavaScriptSandbox>

    fun initialize(context: Context) {
        app = context.applicationContext as Application
        require(JavaScriptSandbox.isSupported()) { "JavaScriptSandbox is not supported" }
        sandboxFuture = JavaScriptSandbox.createConnectedInstanceAsync(app)
    }

    suspend fun createIsolate(): JavaScriptIsolate = getSandbox().createIsolate()

    private suspend fun getSandbox(): JavaScriptSandbox = sandboxFuture.await()
}

// Multiple JavaScript computations may be queued. Use a mutex to ensure timeout is properly accounted for.
private val javaScriptMutex = Mutex()
private val javaScriptTimeout = 3.seconds

/**
 * Execute JavaScript code, internal method with all the wrapping
 */
suspend fun JavaScriptIsolate.safeEvaluateJavascript(code: String): String? {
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


val writeExternalStorageSupported: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

/**
 * Save the bitmap of a photo to the system gallery
 *
 * Throw if it cannot be saved
 */
suspend fun saveBitmapToGallery(context: Context, bitmap: Bitmap, instant: Instant) = withContext(Dispatchers.IO) {
    if (!writeExternalStorageSupported) {
        throw RuntimeException("Saving photo not supported on this version")
    }

    val filename = cameraFilenameFormatter.format(instant.toJavaInstant())

    val contentValues = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/Camera")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }

    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
        ?: throw IOException("Cannot build URI to save to")
    Log.d(TAG, "Save bitmap to ${uri} with filename ${filename}")
    try {
        resolver.openOutputStream(uri)?.use { outputStream ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 95, outputStream)
        }
        contentValues.clear()
        contentValues.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, contentValues, null, null)
    } catch (_: Exception) {
        resolver.delete(uri, null, null)
    }
}

//XXX This format is not the default one on all devices
private val cameraFilenameFormatter = DateTimeFormatter
    .ofPattern("'IMG'yyyyMMddHHmmss'.jpg'")
    .withZone(ZoneId.systemDefault())

