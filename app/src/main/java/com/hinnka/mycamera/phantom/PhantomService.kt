package com.hinnka.mycamera.phantom

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Bitmap
import com.hinnka.mycamera.ml.DepthModelManager
import com.hinnka.mycamera.processor.BokehStyle
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.camera2.CameraManager
import android.hardware.display.DisplayManager
import android.util.Log
import androidx.core.view.doOnPreDraw
import kotlinx.coroutines.channels.Channel
import android.net.Uri
import com.hinnka.mycamera.ml.AiEnhanceModelManager
import com.hinnka.mycamera.ml.AiModel
import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.os.PowerManager
import android.os.Build
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.compositionContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.hinnka.mycamera.MainActivity
import com.hinnka.mycamera.MyCameraApplication
import com.hinnka.mycamera.R
import com.hinnka.mycamera.Routes
import com.hinnka.mycamera.data.ContentRepository
import com.hinnka.mycamera.screencapture.PhantomPipPreviewCoordinator
import com.hinnka.mycamera.screencapture.ScreenCaptureForegroundServiceState
import com.hinnka.mycamera.screencapture.ScreenCapturePipState
import com.hinnka.mycamera.screencapture.ScreenCaptureRenderConfigStore
import com.hinnka.mycamera.data.UserPreferencesRepository
import com.hinnka.mycamera.gallery.ExifWriter
import com.hinnka.mycamera.gallery.GalleryManager
import com.hinnka.mycamera.gallery.GalleryManager.loadMetadata
import com.hinnka.mycamera.gallery.GalleryManager.saveMetadata
import com.hinnka.mycamera.livephoto.GoogleLivePhotoCreator
import com.hinnka.mycamera.livephoto.MotionPhotoWriter
import com.hinnka.mycamera.livephoto.VivoLivePhotoCreator
import com.hinnka.mycamera.model.ColorRecipeParams
import com.hinnka.mycamera.model.EffectParams
import com.hinnka.mycamera.ui.components.ColorRecipePanel
import com.hinnka.mycamera.ui.components.CurveChannel
import com.hinnka.mycamera.ui.components.LutSelector
import com.hinnka.mycamera.ui.icons.AppIcons
import com.hinnka.mycamera.utils.PLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.io.copyTo
import kotlin.io.inputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.use

class PhantomService(val context: Context) : LifecycleOwner, SavedStateRegistryOwner {

    private companion object {
        const val TAG = "GhostService"
        const val MIN_IMPORT_SIZE = 1024 * 1024L
        const val MIN_PHANTOM_SHORT_SIDE = 1080
        const val PHANTOM_PROCESS_DELAY_MS = 200L
        const val RAW_PROCESS_DELAY_MS = 1200L
        const val MIN_FINAL_RAW_SIZE = 8 * 1024 * 1024L
        const val RAW_JPEG_PAIR_WAIT_MS = 1200L
        const val RAW_JPEG_PAIR_WINDOW_MS = 3000L
        const val SAMSUNG_PAIR_WINDOW_MS = 15000L
        const val PHANTOM_EXPORT_PREFIX = "PhotonCamera_"
        val RAW_FILE_EXTENSIONS = setOf(
            ".dng",
            ".rw2",
            ".arw",
            ".cr3",
            ".cr2",
            ".nef",
            ".orf",
            ".raf",
            ".pef",
            ".srw",
            ".3fr"
        )
    }

    private data class ImageResolution(
        val width: Int,
        val height: Int
    ) {
        val shortSide: Int = min(width, height)
    }

    data class ProcessingInfo(
        val uri: Uri,
        val name: String,
        val relativePath: String,
        val photoId: String,
        val thumbnail: Bitmap? = null,
        val size: Long,
        val sourceWidth: Int = 0,
        val sourceHeight: Int = 0,
        val newUri: Uri? = null,
        val newName: String = "",
        val sourceVersion: SamsungFrame? = null,
        val newSize: Long = 0L
    )

    private var registry = LifecycleRegistry(this)

    override val lifecycle: Lifecycle
        get() = registry

    private val overlayContext: Context by lazy { createOverlayContext() }
    private lateinit var windowManager: WindowManager
    private var composeView: ComposeView? = null
    private lateinit var windowParams: WindowManager.LayoutParams
    private var isWindowShown = false
    private var buttonHidden: Boolean? = null
    private var cameraBusyAt = 0L
    private var cameraDetectedAt = 0L
    private var isObserverRegistered = false
    private var pipStateJob: Job? = null

    private var savedStateRegistryController = SavedStateRegistryController.create(this)

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    private val userPreferencesRepository = UserPreferencesRepository(context)

    private val processPhotoTaskMap = androidx.compose.runtime.mutableStateMapOf<String, Job>()
    private val journal = PhantomJournal(context)
    private var currentPath by mutableStateOf<String?>(null)
    private var stage by mutableStateOf(R.string.phantom_prepare)
    private val pendingUris = mutableMapOf<String, Uri>()

    private fun resumePending() {
        for (uri in journal.entries().sortedBy { journal.read(it)?.optLong("taken") }) {
            val record = journal.read(uri) ?: continue
            if (!record.has("destination")) {
                contentObserver.onChange(false, uri)
                continue
            }
            val path = record.getString("path")
            if (path in processPhotoTaskMap) continue
            val task = lifecycleScope.launch(start = CoroutineStart.LAZY) {
                try {
                    val destination = Uri.parse(record.getString("destination"))
                    exports.runExport(SourceKey(uri, File(path).parent.orEmpty(), File(path).name)) {
                        currentPath = path
                        stage = R.string.phantom_writing
                        try {
                            withContext(Dispatchers.IO) {
                                journal.flush(uri, destination)
                                GalleryManager.updateMetadata(context, record.getString("photoId")) { old ->
                                    old.copy(exportedUris = old.exportedUris + destination.toString())
                                }
                                GalleryManager.notifyPhotoLibraryChanged()
                            }
                        } finally {
                            currentPath = null
                        }
                        null
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    PLog.e(TAG, "Phantom recovery failed for $path", e)
                } finally {
                    processPhotoTaskMap.remove(path)
                }
            }
            processPhotoTaskMap[path] = task
            task.start()
        }
    }
    private val pendingSecondaryPaths = mutableMapOf<String, String>()
    private val recentPreferredDetections = mutableMapOf<String, Long>()
    private val activePhotoProcessJobs = mutableMapOf<String, Job>()

    private data class SourceKey(val uri: Uri, val folder: String, val name: String)
    private val exports = PhantomExportQueue<SourceKey, ProcessingInfo>()
    private var processingInfo: ProcessingInfo? by mutableStateOf(null)
    private val phantomPrefs = context.getSharedPreferences("phantom_controls", Context.MODE_PRIVATE)
    private enum class PhantomAi(val models: Set<AiModel>) {
        FACES(setOf(AiModel.FACES)),
        NOISE(setOf(AiModel.DENOISE)),
        BOTH(setOf(AiModel.DENOISE, AiModel.FACES))
    }

    private var showAiPicker by mutableStateOf(false)
    private var aiEnabled by mutableStateOf(phantomPrefs.getBoolean("ai_enabled", false))
    private var aiMode by mutableStateOf(
        PhantomAi.values().firstOrNull { it.name == phantomPrefs.getString("ai_mode", null) }
            ?: PhantomAi.FACES
    )

    private fun setAi(mode: PhantomAi, enabled: Boolean) {
        if (enabled && !mode.models.all { AiEnhanceModelManager.isInstalled(context, it) }) {
            showAiPicker = true
            android.widget.Toast.makeText(context, R.string.phantom_ai_missing, android.widget.Toast.LENGTH_LONG).show()
            return
        }
        aiMode = mode
        aiEnabled = enabled
        phantomPrefs.edit().putString("ai_mode", mode.name).putBoolean("ai_enabled", enabled).apply()
        showAiPicker = false
    }

    private var showApertures by mutableStateOf(false)
    private var portraitFStop by mutableStateOf(phantomPrefs.getFloat("portrait_f_stop", 0f))
    private val apertures = listOf(1f, 1.2f, 1.4f, 1.8f, 2f, 2.8f, 4f, 5.6f, 8f, 11f, 16f)

    private fun apertureLabel(value: Float) = "f/" + value.toString().removeSuffix(".0")

    private var portraitEnabled by mutableStateOf(phantomPrefs.getBoolean("portrait", false))
    private val samsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true)
    private var secureCamera by mutableStateOf(false)
    private var cameraVisible = false
    private var visibilityJob: Job? = null

    private var expanded by mutableStateOf(false)
    private var showFilterPicker by mutableStateOf(false)
    private var showRecipeEditor by mutableStateOf(false)
    private var floatingWindowYBeforeEditor: Int? = null

    private var catchUp: PhantomCatchUp? = null
    private var catchUpJob: Job? = null

    private val contentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            super.onChange(selfChange, uri)
            // Collection notifications are covered by the scan. Never write to a collection URI.
            if (uri == null || uri.lastPathSegment?.toLongOrNull() == null) {
                catchUp?.requestScan()
                return
            }
            if (selfChange) return
            val saved = journal.read(uri)
            if (saved?.has("destination") == true) return
            val shotAi = saved?.let { record ->
                val names = record.getString("models").split(",")
                AiModel.values().filter { it.name in names }.toSet()
            } ?: if (aiEnabled) aiMode.models else emptySet<AiModel>()
            val shotAperture = if (saved != null) {
                saved.optDouble("aperture").takeIf { it.isFinite() }?.toFloat()
            } else if (portraitEnabled) portraitFStop else null
            val projection = arrayOf(
                OpenableColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.DATA,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_TAKEN,
                MediaStore.MediaColumns.IS_PENDING,
                MediaStore.MediaColumns.IS_TRASHED,
                MediaStore.MediaColumns.RELATIVE_PATH,
                MediaStore.MediaColumns.WIDTH,
                MediaStore.MediaColumns.HEIGHT,
                MediaStore.MediaColumns.MIME_TYPE,
            )

            try {
                context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                    if (!cursor.moveToFirst()) return

                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val pendingIndex = cursor.getColumnIndex(MediaStore.Images.Media.IS_PENDING)
                    val sizeIndex = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val dateTakenIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
                    val dataIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                    val isTrashedIndex = cursor.getColumnIndex(MediaStore.MediaColumns.IS_TRASHED)
                    val relativePathIndex =
                        cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                    val widthIndex = cursor.getColumnIndex(MediaStore.MediaColumns.WIDTH)
                    val heightIndex = cursor.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
                    val mimeTypeIndex = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)

                    val name = if (nameIndex != -1) cursor.getString(nameIndex) else "Unknown"
                    val isPending = if (pendingIndex != -1) cursor.getInt(pendingIndex) else 0
                    val size = if (sizeIndex != -1) cursor.getLong(sizeIndex) else 0L
                    val dateTaken = if (dateTakenIndex != -1) cursor.getLong(dateTakenIndex) else 0L
                    val data = if (dataIndex != -1) cursor.getString(dataIndex) else ""
                    val isTrashed = if (isTrashedIndex != -1) cursor.getInt(isTrashedIndex) else 0
                    val relativePath =
                        if (relativePathIndex != -1) cursor.getString(relativePathIndex) else ""
                    val width = if (widthIndex != -1) cursor.getInt(widthIndex) else 0
                    val height = if (heightIndex != -1) cursor.getInt(heightIndex) else 0
                    val mimeType = if (mimeTypeIndex != -1) cursor.getString(mimeTypeIndex) else null

                    if (isPending != 0) return
                    if (isTrashed != 0) return
                    if (size <= 0 || (!samsung && shotAperture == null && size <= MIN_IMPORT_SIZE)) return
                    if (saved == null && dateTaken < System.currentTimeMillis() - 300 * 1000L) return
                    if (!relativePath.contains(
                            "DCIM/Camera",
                            ignoreCase = true
                        ) && !relativePath.contains("DCIM/100IMAGE", ignoreCase = true)
                    ) return
                    if (name.startsWith("PhotonCamera")) {
                        catchUp?.scheduled(uri, dateTaken)
                        return
                    }

                    val path = data.ifEmpty {
                        val dir = File(Environment.getExternalStorageDirectory(), relativePath)
                        File(dir, name).absolutePath
                    }
                    catchUp?.scheduled(uri, dateTaken)
                    if (saved != null && (saved.getString("path") != path || saved.getLong("taken") != dateTaken)) return
                    val rawJpegPairKey = buildRawJpegPairKey(relativePath, name)
                    val isRawCandidate = isRawMedia(name, mimeType)
                    val isJpegCandidate = isJpegMedia(name, mimeType)
                    val rendered = isJpegCandidate || name.endsWith(".heic", true) ||
                        name.endsWith(".heif", true) || mimeType.equals("image/heic", true) ||
                        mimeType.equals("image/heif", true)
                    val source = if (samsung && rendered) {
                        SamsungSource(context.contentResolver, uri, path, name)
                    } else null
                    val preferred = if (samsung) rendered else isRawCandidate
                    val secondary = if (samsung) isRawCandidate else isJpegCandidate
                    val detectedAtMs = SystemClock.elapsedRealtime()
                    pruneRecentPreferredDetections(detectedAtMs)
                    if (isRawCandidate && size < MIN_FINAL_RAW_SIZE) {
                        PLog.d(TAG, "Ignore provisional RAW $path because size $size < $MIN_FINAL_RAW_SIZE")
                        return
                    }
                    if (preferred && rawJpegPairKey != null) {
                        recentPreferredDetections[rawJpegPairKey] = detectedAtMs
                        cancelPendingSecondary(rawJpegPairKey, path)
                    } else if (secondary &&
                        rawJpegPairKey != null &&
                        hasRecentPreferredDetection(rawJpegPairKey, detectedAtMs)
                    ) {
                        journal.forget(uri)
                        PLog.d(TAG, "Ignore secondary image $path because preferred image was detected recently")
                        return
                    }
                    PLog.d(
                        TAG,
                        "Content changed detected: ${uri.lastPathSegment} $name size=$size resolution=${width}x${height} mime=$mimeType"
                    )
                    val activeJob = activePhotoProcessJobs[path]
                    if (activeJob != null) {
                        if (!isRawCandidate) {
                            PLog.d(TAG, "Ignore change for $path because phantom export is already running")
                            return
                        }
                        PLog.d(TAG, "Cancel active RAW phantom export for $path because a newer RAW update arrived")
                        activeJob.cancel()
                    }
                    // Repeated notifications must not reset stabilization or queue position.
                    if ((source != null || journal.read(uri)?.has("destination") == true) && processPhotoTaskMap[path]?.isActive == true) return
                    processPhotoTaskMap[path]?.cancel()
                    if (secondary && rawJpegPairKey != null) {
                        pendingSecondaryPaths[rawJpegPairKey] = path
                    }
                    if (saved == null) journal.enqueue(uri, path, dateTaken, shotAi, shotAperture)
                    pendingUris[path] = uri
                    val task = lifecycleScope.launch(start = CoroutineStart.LAZY) {
                        try {
                            val processDelayMs = resolvePhantomProcessDelayMs(
                                isRawCandidate = isRawCandidate,
                                isJpegCandidate = isJpegCandidate,
                                rawJpegPairKey = rawJpegPairKey,
                                size = size
                            )
                            if (source == null) delay(if (samsung && isRawCandidate) 4000L else processDelayMs)
                            if (!isActive) return@launch
                            if (secondary &&
                                rawJpegPairKey != null &&
                                hasRecentPreferredDetection(rawJpegPairKey, SystemClock.elapsedRealtime())
                            ) {
                                journal.forget(uri)
                                PLog.d(TAG, "Ignore secondary image $path because preferred image won the priority window")
                                return@launch
                            }

                            var retryId: String? = null
                            repeat(8) { attempt ->
                                if (attempt > 0) delay(minOf(30_000L, 1000L shl attempt))
                                val frame = if (source != null) {
                                    withContext(Dispatchers.IO) { source.awaitReady() } ?: run {
                                        PLog.w(TAG, "Samsung image still pending or unstable: $name")
                                        return@repeat
                                    }
                                } else null
                                val sourceBytes = frame?.bytes ?: size
                                try {
                                    val resolution = withContext(Dispatchers.IO) {
                                        resolveImageResolution(uri, frame?.width ?: width, frame?.height ?: height)
                                    }
                                    if (!isActive) return@launch
                                    if (!PhantomPortrait.eligible(
                                            sourceBytes, resolution?.shortSide, shotAperture != null,
                                            if (frame != null && resolution != null) 0L else MIN_IMPORT_SIZE,
                                            MIN_PHANTOM_SHORT_SIDE
                                        )
                                    ) {
                                        journal.forget(uri)
                                        PLog.d(TAG, "Skip small image: size=$sourceBytes side=${resolution?.shortSide}")
                                        return@launch
                                    }

                                    exports.runExport(SourceKey(uri, relativePath, name)) { info ->
                                        if (info != null
                                            && info.relativePath == relativePath
                                            && info.name == name
                                            && (if (frame != null) info.sourceVersion == frame else info.size >= sourceBytes)
                                            && info.hasSameSourceResolution(resolution)
                                        ) {
                                            PLog.d(TAG, "Ignore change for $path as it matches current state (sourceBytes $sourceBytes)")
                                            return@runExport null
                                        }
                                        if (info != null
                                            && info.relativePath == relativePath
                                            && info.newName == name
                                            && (if (frame != null) info.newSize == sourceBytes else info.newSize >= sourceBytes)
                                            && info.hasSameSourceResolution(resolution)
                                        ) {
                                            PLog.d(TAG, "Ignore change for $path as it matches current state (sourceBytes $sourceBytes)")
                                            return@runExport null
                                        }

                                        coroutineContext[Job]?.let { currentJob ->
                                            activePhotoProcessJobs[path] = currentJob
                                        }
                                        currentPath = path
                                        stage = R.string.phantom_prepare
                                        try {
                                            photoProcessTask(
                                                previous = info,
                                                source = source,
                                                frame = frame,
                                                retryId = retryId,
                                                shotAi = shotAi,
                                                shotAperture = shotAperture,
                                                uri = uri,
                                                name = name,
                                                size = sourceBytes,
                                                relativePath = relativePath,
                                                mimeType = mimeType,
                                                sourceWidth = resolution?.width ?: width,
                                                sourceHeight = resolution?.height ?: height
                                            )
                                        } finally {
                                            currentPath = null
                                            activePhotoProcessJobs.remove(path)
                                        }
                                    }
                                    journal.forget(uri)
                                    return@launch
                                } catch (changed: SourceRewritten) {
                                    retryId = changed.importedId ?: retryId
                                    PLog.d(TAG, "Samsung rewrote $name; waiting for the new version")
                                } catch (failure: PreparationFailed) {
                                    retryId = failure.photoId ?: retryId
                                    PLog.w(TAG, "Phantom preparation failed for $name: ${failure.message}")
                                }
                            }
                            PLog.w(TAG, "Phantom retries exhausted: $name")
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            PLog.e(TAG, "Phantom processing failed for $path", e)
                        } finally {
                            if (processPhotoTaskMap[path] === coroutineContext[Job]) {
                                if (secondary && rawJpegPairKey != null) {
                                    pendingSecondaryPaths.remove(rawJpegPairKey, path)
                                }
                                pendingUris.remove(path)
                                processPhotoTaskMap.remove(path)
                            }
                        }
                    }
                    processPhotoTaskMap[path] = task
                    task.start()
                }
            } catch (e: Exception) {
                PLog.e(TAG, "Error querying content: $uri", e)
            }
        }
    }

    private fun buildRawJpegPairKey(relativePath: String, fileName: String): String? {
        val baseName = fileName.substringBefore('.').trim()
        if (baseName.isEmpty()) return null
        return "${relativePath.trimEnd('/').lowercase()}/${baseName.lowercase()}"
    }

    private fun ProcessingInfo.hasSameSourceResolution(resolution: ImageResolution?): Boolean {
        resolution ?: return true
        if (sourceWidth <= 0 || sourceHeight <= 0) return true
        return sourceWidth == resolution.width && sourceHeight == resolution.height
    }

    private fun resolvePhantomProcessDelayMs(
        isRawCandidate: Boolean,
        isJpegCandidate: Boolean,
        rawJpegPairKey: String?,
        size: Long
    ): Long {
        return when {
            isJpegCandidate && rawJpegPairKey != null -> RAW_JPEG_PAIR_WAIT_MS
            isRawCandidate -> RAW_PROCESS_DELAY_MS
            else -> PHANTOM_PROCESS_DELAY_MS
        }
    }

    private fun cancelPendingSecondary(pairKey: String, preferredPath: String) {
        val secondaryPath = pendingSecondaryPaths.remove(pairKey) ?: return
        if (secondaryPath == preferredPath) return
        pendingUris[secondaryPath]?.let { journal.forget(it) }
        processPhotoTaskMap[secondaryPath]?.cancel()
        PLog.d(TAG, "Cancel secondary image $secondaryPath because preferred image was detected")
    }

    private fun hasRecentPreferredDetection(pairKey: String, nowMs: Long): Boolean {
        val preferredAtMs = recentPreferredDetections[pairKey] ?: return false
        return nowMs - preferredAtMs <= (if (samsung) SAMSUNG_PAIR_WINDOW_MS else RAW_JPEG_PAIR_WINDOW_MS)
    }

    private fun pruneRecentPreferredDetections(nowMs: Long) {
        recentPreferredDetections.entries.removeAll { (_, detectedAtMs) ->
            nowMs - detectedAtMs > (if (samsung) SAMSUNG_PAIR_WINDOW_MS else RAW_JPEG_PAIR_WINDOW_MS)
        }
    }

    private fun resolveImageResolution(
        uri: Uri,
        mediaStoreWidth: Int,
        mediaStoreHeight: Int
    ): ImageResolution? {
        if (mediaStoreWidth > 0 && mediaStoreHeight > 0) {
            return ImageResolution(mediaStoreWidth, mediaStoreHeight)
        }

        return try {
            val options = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                BitmapFactory.decodeStream(inputStream, null, options)
            }
            if (options.outWidth > 0 && options.outHeight > 0) {
                ImageResolution(options.outWidth, options.outHeight)
            } else {
                PLog.d(TAG, "Image resolution unavailable for $uri")
                null
            }
        } catch (e: Exception) {
            PLog.e(TAG, "Failed to read image resolution: $uri", e)
            null
        }
    }

    init {
        savedStateRegistryController.performRestore(null)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    fun start() {
        if (registry.currentState == Lifecycle.State.DESTROYED) {
            registry = LifecycleRegistry(this)
            savedStateRegistryController = SavedStateRegistryController.create(this)
            savedStateRegistryController.performRestore(null)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        }
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        windowManager = overlayContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        initWindowParams()
        buttonHidden = null
        initComposeView()
        resumePending()
        visibilityJob?.cancel()
        cameraVisible = false
        if (samsung) {
            val signal = PhantomWindowService.signal
            signal.configure(true, System.currentTimeMillis())
            PhantomWindowService.requestCheck()
            visibilityJob = lifecycleScope.launch {
                val tracker = SamsungCameraTracker(context)
                val wakeJob = coroutineContext[Job]!!
                val wake = Channel<Unit>(Channel.CONFLATED)
                cameraBusyAt = 0L
                val cameras = context.getSystemService(CameraManager::class.java)
                // Availability alone never opens Phantom. Track actual busy -> free
                // transitions so the initial list of available cameras cannot hide it.
                val busyIds = mutableSetOf<String>()
                val monitorScope = this
                var releaseJob: Job? = null
                val callback = object : CameraManager.AvailabilityCallback() {
                    override fun onCameraUnavailable(cameraId: String) {
                        if (wakeJob.isCancelled) return
                        if (busyIds.isEmpty()) PhantomTiming.timeline.sensor(true)
                        busyIds.add(cameraId)
                        releaseJob?.cancel()
                        signal.sensorStarted(System.currentTimeMillis())
                        PhantomWindowService.requestCheck()
                        wake.trySend(Unit)
                        if (!cameraVisible && (cameraBusyAt == 0L || SystemClock.elapsedRealtime() - cameraBusyAt > 15000L)) {
                            cameraBusyAt = SystemClock.elapsedRealtime()
                        }
                    }

                    override fun onCameraAvailable(cameraId: String) {
                        if (wakeJob.isCancelled || !busyIds.remove(cameraId) || busyIds.isNotEmpty()) return
                        wake.trySend(Unit)
                        PhantomTiming.timeline.sensor(false)
                        val releasedAt = System.currentTimeMillis()
                        releaseJob = monitorScope.launch {
                            // One UI may briefly release all cameras when switching lenses.
                            delay(signal.releaseDelayMs(releasedAt))
                            if (busyIds.isEmpty()) {
                                if (signal.visible.value?.camera == true) PhantomTiming.timeline.mark(TracePoint.RELEASE)
                                signal.confirmRelease(releasedAt)
                            }
                        }
                    }
                }
                val lockedGate = LockedCameraGate()
                fun applyVisibility(normalVisible: Boolean, viaUsage: Boolean = false) {
                    val interactive = context.getSystemService(PowerManager::class.java)?.isInteractive == true
                    val locked = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false
                    if (!interactive) signal.camerasReleased(System.currentTimeMillis())
                    val allowed = lockedGate.allow(signal.visible.value, interactive && locked,
                        busyIds.isNotEmpty(), System.currentTimeMillis())
                    val visible = interactive && (if (locked) allowed else normalVisible)
                    if (secureCamera != locked) {
                        secureCamera = locked
                        if (locked) removeFloatingWindow()
                    }
                    // Retry a rejected or detached overlay even without a new activity event.
                    val missing = visible && shouldTreatAppAsStopped() &&
                        (!isWindowShown || composeView?.parent == null)
                    if (missing) isWindowShown = false
                    if (visible != cameraVisible || missing) {
                        if (visible && !cameraVisible) {
                            PhantomTiming.timeline.signal(if (viaUsage) TracePoint.USAGE else TracePoint.DETECTED)
                            if (!shouldTreatAppAsStopped()) PhantomTiming.timeline.mark(TracePoint.DEFER)
                            cameraDetectedAt = SystemClock.elapsedRealtime()
                            val lag = cameraDetectedAt - cameraBusyAt
                            Log.i(TAG, "Phantom detected, sensorToDetectionMs=${lag.takeIf { cameraBusyAt > 0 && it in 0L..15000L }}")
                        }
                        if (!visible) {
                            PhantomTiming.timeline.mark(when {
                                !interactive || locked -> TracePoint.HIDE_LOCK
                                viaUsage -> TracePoint.HIDE_USAGE
                                else -> TracePoint.HIDE_WINDOW
                            })
                            cameraBusyAt = 0L
                        }
                        cameraVisible = visible
                        syncWindowAndObserver()
                    }
                }

                // A fresh window event can arrive while UsageStats is still querying One UI.
                // Keep tracker state on the polling coroutine and check the lock independently.
                launch {
                    signal.visible.collect { window ->
                        wake.trySend(Unit)
                        if (window != null && System.currentTimeMillis() - window.at in 0L..800L) {
                            applyVisibility(window.camera)
                        }
                    }
                }
                // Replay the validated launch before waiting on a cold UsageStats query.
                if (signal.visible.value?.camera == true) applyVisibility(true)
                val registered = try {
                    cameras?.registerAvailabilityCallback(callback, Handler(Looper.getMainLooper()))
                    cameras != null
                } catch (e: RuntimeException) {
                    Log.w(TAG, "Phantom camera callback unavailable", e)
                    false
                }
                try {
                    while (isActive) {
                        // Restart checks after a screen wake or a slow Samsung launch,
                        // even when One UI sends no second accessibility event.
                        if (busyIds.isNotEmpty() && !cameraVisible) PhantomWindowService.requestCheck()
                        val before = signal.visible.value
                        val usage = withContext(Dispatchers.IO) { tracker.isVisible() }
                        val visible = tracker.unlocked && signal.resolve(
                            usage, tracker.lastTransition, tracker.cameraPaused,
                            busyIds.isNotEmpty() || releaseJob?.isActive == true
                        )
                        if (signal.visible.value != before) continue
                        applyVisibility(visible, tracker.unlocked && tracker.lastTransition > (before?.at ?: 0L))
                        val interval = when {
                            secureCamera && visible -> 200L
                            visible && before != null && composeView?.isAttachedToWindow == true -> 1200L
                            !visible && tracker.unlocked && cameraBusyAt > 0L &&
                                SystemClock.elapsedRealtime() - cameraBusyAt < 1500L -> 100L
                            else -> 400L
                        }
                        withTimeoutOrNull(interval) { wake.receive() }
                    }
                } finally {
                    releaseJob?.cancel()
                    if (registered) cameras?.unregisterAvailabilityCallback(callback)
                    wake.close()
                }
            }
        }
        ProcessLifecycleOwner.get().lifecycle.addObserver(appLifecycleObserver)
        pipStateJob?.cancel()
        pipStateJob = lifecycleScope.launch {
            ScreenCapturePipState.isInPipMode.collect {
                syncWindowAndObserver()
            }
        }

        syncWindowAndObserver()

        lifecycleScope.launch {
            userPreferencesRepository.userPreferences
                .map { it.phantomPipPreview }
                .distinctUntilChanged()
                .collect { enable ->
                    if (enable) {
                        val captureAlreadyRunning =
                            ScreenCapturePipState.isInPipMode.value || ScreenCaptureForegroundServiceState.isRunning.value
                        if (!captureAlreadyRunning) {
                            PhantomPipPreviewCoordinator.requestStart(context)
                        }
                    } else {
                        PhantomPipPreviewCoordinator.requestStop(context)
                    }
                }
        }

        lifecycleScope.launch {
            userPreferencesRepository.userPreferences
                .map { it.phantomButtonHidden }
                .distinctUntilChanged()
                .collect { hidden ->
                    buttonHidden = hidden
                    if (isWindowShown) {
                        updateWindowParams(hidden)
                        composeView?.let { windowManager.updateViewLayout(it, windowParams) }
                    } else if (shouldTreatAppAsStopped()) {
                        showFloatingWindow()
                    }
                }
        }
    }

    private val appLifecycleObserver = LifecycleEventObserver { _, event ->
        when (event) {
            Lifecycle.Event.ON_START -> {
                syncWindowAndObserver()
            }

            Lifecycle.Event.ON_STOP -> {
                syncWindowAndObserver()
            }

            else -> {}
        }
    }

    private fun shouldTreatAppAsStopped(): Boolean {
        return ScreenCapturePipState.isInPipMode.value ||
            !ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    }

    private fun syncWindowAndObserver() {
        if (shouldTreatAppAsStopped()) {
            showFloatingWindow()
            registerObserver()
        } else {
            removeFloatingWindow()
            unregisterObserver()
        }
    }

    private fun registerObserver() {
        if (!isObserverRegistered) {
            context.contentResolver.registerContentObserver(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                true,
                contentObserver
            )
            isObserverRegistered = true
            val session = PhantomCatchUp(context.contentResolver)
            catchUp = session
            catchUpJob = lifecycleScope.launch {
                while (isActive) {
                    session.awaitScan()
                    try {
                        session.scan { contentObserver.onChange(false, it) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        PLog.w(TAG, "Phantom catch-up failed: ${e.message}")
                    }
                }
            }
        }
    }

    private fun unregisterObserver() {
        if (isObserverRegistered) {
            context.contentResolver.unregisterContentObserver(contentObserver)
            catchUpJob?.cancel()
            catchUpJob = null
            catchUp = null
            isObserverRegistered = false
        }
    }

    private class PreparationFailed(val photoId: String?, stage: String) : Exception(stage)

    private suspend fun photoProcessTask(
        previous: ProcessingInfo?,
        source: SamsungSource?,
        frame: SamsungFrame?,
        retryId: String?,
        shotAi: Set<AiModel>,
        shotAperture: Float?,
        uri: Uri,
        name: String,
        size: Long,
        relativePath: String,
        mimeType: String?,
        sourceWidth: Int,
        sourceHeight: Int
    ): ProcessingInfo? = withContext(Dispatchers.IO) {
        val userPreferencesRepository =
            ContentRepository.getInstance(context).userPreferencesRepository
        val availableLutList = ContentRepository.getInstance(context).getAvailableLuts()
        val photoProcessor = ContentRepository.getInstance(context).photoProcessor
        val preferences = userPreferencesRepository.userPreferences.firstOrNull()
        val lutId = preferences?.lutId
            ?: availableLutList.firstOrNull { it.isDefault }?.id
        val saveAsNew = preferences?.phantomSaveAsNew ?: false
        val phantomFrameId = preferences?.phantomFrameId
        val computationalAperture = shotAperture?.let { value ->
            value.takeIf { it > 0f } ?: preferences?.defaultVirtualAperture?.takeIf { it > 0f } ?: 2.8f
        }
        if (source != null && source.snapshot() != frame) throw SourceRewritten()
        val existingPhotoId = retryId ?: previous?.photoId
        val isRawSource = isRawMedia(name, mimeType)
        val photoId =
            GalleryManager.importPhoto(
                context,
                uri,
                lutId,
                computationalAperture,
                existingPhotoId
            ) ?: throw PreparationFailed(existingPhotoId, "import")
        if (source != null && source.snapshot() != frame) throw SourceRewritten(photoId)
        val creativeColorRecipeParams = lutId?.let {
            ContentRepository.getInstance(context).lutManager.loadColorRecipeParams(it)
        } ?: ColorRecipeParams.DEFAULT
        val effectiveCreativeColorRecipeParams = preferences
            ?.activeEffectParams
            ?.applyTo(creativeColorRecipeParams)
            ?: creativeColorRecipeParams
        val metadataCreativeColorRecipeParams = effectiveCreativeColorRecipeParams
            .takeUnless { it.isDefault() }

        var updatedMetadata = GalleryManager.updateMetadata(context, photoId) { current ->
            current.copy(
                lutId = lutId,
                computationalAperture = computationalAperture,
                frameId = phantomFrameId,
                colorRecipeParams = metadataCreativeColorRecipeParams,
                baselineTarget = null,
                baselineLutId = null,
                baselineColorRecipeParams = null,
            )
        } ?: throw PreparationFailed(photoId, "metadata")
        if (!isActive) return@withContext null

        val sourceInfo = ProcessingInfo(
            uri = uri, photoId = photoId, name = name, size = size, sourceVersion = frame,
            sourceWidth = sourceWidth, sourceHeight = sourceHeight, relativePath = relativePath
        )

        val tempExportFile = File(context.cacheDir, "temp_export_${System.nanoTime()}.jpg")
        try {
            // 读取照片
            var portraitFailed = false
            // Render once before the LUT, keeping the aperture on the saved metadata.
            val renderMetadata = updatedMetadata.copy(computationalAperture = null)
            stage = R.string.phantom_render
            val processedBitmap = photoProcessor.processWithEnhancement(
                context, photoId, renderMetadata,
                0f, 0f, 0f,
                onRawMetadata = { raw ->
                    updatedMetadata = updatedMetadata.merge(raw)
                },
                enhance = { source ->
                    if (shotAi.isNotEmpty()) stage = R.string.ai_enhance_section
                    val input = if (shotAi.isEmpty() || updatedMetadata.hasAiDenoisedBase) source else
                        AiEnhanceModelManager.enhancePhantom(context, source, updatedMetadata.iso, shotAi)
                    if (computationalAperture == null) input else {
                        stage = R.string.virtual_aperture
                        val renderer = ContentRepository.getInstance(context).depthBokehProcessor
                        val installed = DepthModelManager.isInstalled(context)
                        val portrait = if (!installed) null else PhantomPortrait.render(input) {
                            renderer.applyHighQualityBokeh(
                                context, photoId, input, updatedMetadata.focusPointX,
                                updatedMetadata.focusPointY, computationalAperture,
                                BokehStyle.fromPersistedName(updatedMetadata.computationalBokehStyle)
                            )
                        }
                        if (portrait != null) {
                            GalleryManager.saveBokehPhoto(context, photoId, portrait)
                            portrait
                        } else {
                            portraitFailed = true
                            PLog.w(TAG, "Phantom portrait unavailable for $photoId, model=$installed")
                            withContext(Dispatchers.Main) {
                                android.widget.Toast.makeText(
                                    context,
                                    if (installed) R.string.phantom_bokeh_failed else R.string.phantom_depth_missing,
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                            }
                            input
                        }
                    }
                }
            ) ?: throw PreparationFailed(photoId, "render")
            if (!isActive) return@withContext null

            val videoFile = GalleryManager.getVideoFile(context, photoId)
            val photoFile = GalleryManager.getPhotoFile(context, photoId)
            val shouldSaveAsNew = portraitFailed || saveAsNew || isRawSource || AiModel.DENOISE in shotAi

            val exportedWidth = processedBitmap.width
            val exportedHeight = processedBitmap.height
            val thumbnail = createOverlayThumbnail(processedBitmap)

            FileOutputStream(tempExportFile).use { outputStream ->
                check(processedBitmap.compress(Bitmap.CompressFormat.JPEG, 97, outputStream))
            }

            ExifWriter.writeExif(
                tempExportFile, updatedMetadata.toCaptureInfo().copy(
                    imageWidth = exportedWidth,
                    imageHeight = exportedHeight
                )
            )
            if (!isActive) return@withContext null

            var newSize = 0L
            var newName = name

            if (shouldSaveAsNew) {
                val lutName =
                    updatedMetadata.lutId?.let { ContentRepository.getInstance(context).lutManager.getLutInfo(it)?.getName() }
                newName = buildPhantomExportName(name, lutName)
            }

            if (source != null && source.snapshot() != frame) throw SourceRewritten(photoId)
            stage = R.string.phantom_writing
            val writeUri = if (shouldSaveAsNew) {
                previous?.newUri?.takeIf { it != uri }
                    ?: createPhantomExportUri(relativePath, newName) ?: throw PreparationFailed(photoId, "destination")
            } else {
                uri
            }

            if (videoFile.exists()) {
                val tempMotionPhotoFile = File(context.cacheDir, "temp_motion_${System.nanoTime()}.jpg")
                try {

                    val creator = if (Build.MANUFACTURER.lowercase().contains("vivo") && videoFile.exists()) {
                        // Vivo Live Photo 照片中没有内嵌视频文件，存在视频文件说明非 Vivo Live Photo
                        // 而是 Google Live Photo，需要特殊处理
                        GoogleLivePhotoCreator()
                    } else null

                    // 重新从磁盘加载最新元数据，以获取可能刚写回的 presentationTimestampUs
                    val latestMetadata = GalleryManager.loadMetadata(context, photoId) ?: updatedMetadata
                    val success = MotionPhotoWriter.write(
                        tempExportFile.absolutePath,
                        videoFile.absolutePath,
                        tempMotionPhotoFile.absolutePath,
                        latestMetadata.presentationTimestampUs ?: 0L,
                        context,
                        creator
                    )

                    newSize = if (success) tempMotionPhotoFile.length() else tempExportFile.length()

                    journal.publish(uri, writeUri, photoId, if (success) tempMotionPhotoFile else tempExportFile)
                } finally {
                    tempMotionPhotoFile.delete()
                }
            } else if (VivoLivePhotoCreator.isVivoPhoto(photoFile.absolutePath)) {
                // 如果是 Vivo Photo，特殊处理
                val vivoMetadata = VivoLivePhotoCreator.extractVivoMetadata(photoFile.absolutePath)
                newSize = tempExportFile.length() + (vivoMetadata?.size?.toLong() ?: 0L)

                journal.publish(uri, writeUri, photoId, tempExportFile, vivoMetadata)
            } else {
                newSize = tempExportFile.length()
                journal.publish(uri, writeUri, photoId, tempExportFile)
            }

            GalleryManager.updateMetadata(context, photoId) { current ->
                current.copy(
                    exportedUris = current.exportedUris + writeUri.toString()
                )
            }
            PLog.d(TAG, "Exported URI saved: ${writeUri.lastPathSegment} $newName $newSize for photo $photoId")
            val completed = sourceInfo.copy(newUri = writeUri, newName = newName, newSize = newSize)
            processingInfo = completed.copy(thumbnail = thumbnail)
            MyCameraApplication.updateWidgets(context)
            GalleryManager.notifyPhotoLibraryChanged()
            completed
        } finally {
            tempExportFile.delete()
        }
    }

    private fun isRawMimeType(mimeType: String?): Boolean {
        return mimeType?.contains("raw", ignoreCase = true) == true ||
            mimeType?.contains("dng", ignoreCase = true) == true
    }

    private fun isRawMedia(fileName: String, mimeType: String?): Boolean {
        return isRawMimeType(mimeType) || isRawFileName(fileName)
    }

    private fun isRawFileName(fileName: String): Boolean {
        val lowerName = fileName.lowercase()
        return RAW_FILE_EXTENSIONS.any { lowerName.endsWith(it) }
    }

    private fun isJpegMedia(fileName: String, mimeType: String?): Boolean {
        return mimeType.equals("image/jpeg", ignoreCase = true) ||
            mimeType.equals("image/jpg", ignoreCase = true) ||
            fileName.endsWith(".jpg", ignoreCase = true) ||
            fileName.endsWith(".jpeg", ignoreCase = true)
    }

    private fun buildPhantomExportName(sourceName: String, lutName: String?): String {
        val baseName = sourceName.substringBeforeLast('.', sourceName)
        val lutSuffix = lutName?.takeIf { it.isNotBlank() }?.let { ".$it" } ?: ""
        return "$PHANTOM_EXPORT_PREFIX$baseName$lutSuffix.jpg"
    }

    private fun createPhantomExportUri(
        relativePath: String,
        displayName: String
    ): Uri? {
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
        }
        return context.contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            contentValues
        ).also { newUri ->
            if (newUri == null) {
                PLog.e(TAG, "Failed to create Phantom export URI for $displayName")
            }
        }
    }

    private fun createOverlayThumbnail(source: Bitmap): Bitmap? {
        if (source.isRecycled || source.width <= 0 || source.height <= 0) return null

        return try {
            val thumbnailSize = 512
            val scale = max(
                thumbnailSize.toFloat() / source.width.toFloat(),
                thumbnailSize.toFloat() / source.height.toFloat()
            )
            val scaledWidth = source.width * scale
            val scaledHeight = source.height * scale
            val left = (thumbnailSize - scaledWidth) / 2f
            val top = (thumbnailSize - scaledHeight) / 2f
            val output = Bitmap.createBitmap(thumbnailSize, thumbnailSize, Bitmap.Config.ARGB_8888)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            Canvas(output).drawBitmap(
                source,
                null,
                RectF(left, top, left + scaledWidth, top + scaledHeight),
                paint
            )
            output
        } catch (e: Exception) {
            PLog.e(TAG, "Failed to create overlay thumbnail", e)
            null
        }
    }

    private fun initWindowParams() {
        val displayBounds = getOverlayDisplayBounds()
        windowParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            val density = overlayContext.resources.displayMetrics.density
            y = (displayBounds.height() * 0.71f - 24 * density).toInt().coerceAtLeast(0)
        }
    }

    private fun updateWindowParams(hidden: Boolean) {
        val editorVisible = showRecipeEditor
        if (hidden) {
            windowParams.width = 1
            windowParams.height = 1
            windowParams.flags = windowParams.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            windowParams.alpha = 0f
        } else {
            if (editorVisible) {
                if (floatingWindowYBeforeEditor == null) {
                    floatingWindowYBeforeEditor = windowParams.y
                }
                windowParams.gravity = Gravity.BOTTOM or Gravity.END
                windowParams.y = 0
            } else {
                windowParams.gravity = Gravity.TOP or Gravity.START
                floatingWindowYBeforeEditor?.let {
                    windowParams.y = it
                    floatingWindowYBeforeEditor = null
                }
            }
            windowParams.x = if (editorVisible || expanded) 0 else
                (getOverlayDisplayBounds().width() * 0.035f).toInt()
            windowParams.width = when {
                editorVisible -> getOverlayDisplayBounds().width()
                showFilterPicker -> WindowManager.LayoutParams.WRAP_CONTENT
                expanded -> WindowManager.LayoutParams.WRAP_CONTENT
                else -> WindowManager.LayoutParams.WRAP_CONTENT
            }
            windowParams.height = WindowManager.LayoutParams.WRAP_CONTENT
            windowParams.flags =
                windowParams.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            windowParams.alpha = 1f
        }
    }

    private fun getOverlayDisplayBounds(): Rect {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.maximumWindowMetrics.bounds
        } else {
            Rect(
                0,
                0,
                overlayContext.resources.displayMetrics.widthPixels,
                overlayContext.resources.displayMetrics.heightPixels
            )
        }
    }

    @Composable
    private fun PhantomCapsule(aperture: Float, filter: String?, remaining: Int) {
        val mode = stringResource(if (portraitEnabled) R.string.capture_mode_portrait else R.string.capture_mode_photo)
        val ai = if (aiEnabled) stringResource(R.string.ai_enhance_chip) else null
        val title = listOfNotNull(mode, ai).joinToString(" · ")
        val detail = listOfNotNull(
            if (portraitEnabled) apertureLabel(aperture) else null,
            filter?.takeIf { it.isNotBlank() }
        ).joinToString(" · ")
        val screenWidth = getOverlayDisplayBounds().width() / overlayContext.resources.displayMetrics.density
        Row(
            modifier = Modifier.widthIn(max = (screenWidth * 0.32f).dp)
                .defaultMinSize(minHeight = 32.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            androidx.compose.foundation.Canvas(Modifier.size(16.dp)) {
                val d = size.minDimension
                val stroke = Stroke(width = 1.2.dp.toPx())
                for (center in listOf(Offset(.5f, .32f), Offset(.32f, .62f), Offset(.68f, .62f))) {
                    drawCircle(Color.White, d * .26f, center * d, style = stroke)
                }
            }
            Column(Modifier.weight(1f, fill = false)) {
                Text(title, color = Color.White, fontWeight = FontWeight.Medium,
                    fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (detail.isNotEmpty()) {
                    Text(detail, color = Color.White, fontSize = 10.sp, lineHeight = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            val yellow = Color(0xFFFFCE45)
            if (remaining > 0) {
                Text(remaining.toString(), color = yellow, fontSize = 11.sp, maxLines = 1)
            } else {
                Box(Modifier.size(5.dp).background(yellow, CircleShape))
            }
        }
    }

    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    private fun initComposeView() {
        composeView = ComposeView(overlayContext).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val phantomButtonHiddenFlow = remember {
                    userPreferencesRepository.userPreferences.map { it.phantomButtonHidden }
                }
                val phantomButtonHidden by phantomButtonHiddenFlow.collectAsState(initial = false)

                if (phantomButtonHidden) return@setContent

                val scope = rememberCoroutineScope()
                val processingInfo = if (secureCamera) null else processingInfo
                val currentLutIdFlow = remember {
                    userPreferencesRepository.userPreferences.map {
                        it.lutId
                    }
                }
                val currentLutId by currentLutIdFlow.collectAsState(initial = null)
                val currentEffectParamsFlow = remember {
                    userPreferencesRepository.userPreferences.map {
                        it.activeEffectParams
                    }
                }
                val currentEffectParams by currentEffectParamsFlow.collectAsState(
                    initial = EffectParams.DEFAULT
                )
                var recipePreviewParams by remember(currentLutId) {
                    mutableStateOf<ColorRecipeParams?>(null)
                }
                val fallback by remember {
                    userPreferencesRepository.userPreferences.map {
                        it.defaultVirtualAperture.takeIf { f -> f > 0f } ?: 2.8f
                    }
                }.collectAsState(initial = 2.8f)
                val aperture = portraitFStop.takeIf { it > 0f } ?: fallback
                LaunchedEffect(expanded, portraitEnabled, aiEnabled, showFilterPicker, showApertures, showAiPicker, showRecipeEditor) {
                    if (expanded && !showFilterPicker && !showApertures && !showAiPicker && !showRecipeEditor) {
                        delay(2000L)
                        expanded = false
                    }
                }

                if (!showRecipeEditor) {
                    Row(
                        modifier = Modifier
                            .padding(horizontal = 4.dp, vertical = if (expanded) 4.dp else 6.dp)
                            .onSizeChanged {
                                composeView?.let { view ->
                                    if (view.isAttachedToWindow) {
                                        updateWindowParams(false)
                                        windowManager.updateViewLayout(view, windowParams)
                                    }
                                }
                            }
                            .background(
                                if (expanded) Color(0xE61A1C1E) else Color(0x4D000000),
                                RoundedCornerShape(24.dp)
                            )
                            .padding(horizontal = 4.dp, vertical = if (expanded) 4.dp else 2.dp)
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        windowParams.y += dragAmount.y.toInt()
                                        windowManager.updateViewLayout(this@apply, windowParams)
                                    }
                                )
                            }
                            .clip(RoundedCornerShape(24.dp))
                            .clickable {
                                if (!expanded) {
                                    expanded = true
                                } else {
                                    if (secureCamera || (samsung && !isScreenUnlocked(context))) {
                                        expanded = false
                                        return@clickable
                                    }
                                    context.startActivity(
                                        Intent(
                                            context,
                                            MainActivity::class.java
                                        ).apply {
                                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                            if (processingInfo?.thumbnail?.isRecycled == false) {
                                                val photoId = processingInfo.photoId
                                                putExtra("photoId", photoId)
                                                putExtra("route", Routes.photoDetail(photoId = photoId))
                                            }
                                        })
                                }
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!expanded) {
                            val luts by remember { ContentRepository.getInstance(context).availableLuts }
                                .collectAsState(initial = emptyList<com.hinnka.mycamera.lut.LutInfo>())
                            val filter = if (currentLutId == null) luts.firstOrNull { it.isDefault }
                                else luts.firstOrNull { it.id == currentLutId }
                            PhantomCapsule(aperture, filter?.getName(), processPhotoTaskMap.size)
                        } else if (!showFilterPicker && !showApertures && !showAiPicker) {
                            val remaining = processPhotoTaskMap.size
                            if (remaining > 0) {
                                Column(modifier = Modifier.padding(horizontal = 8.dp)) {
                                    if (currentPath != null) Text(stringResource(stage), color = Color.White, fontSize = 12.sp)
                                    Text(stringResource(R.string.phantom_remaining_count, remaining),
                                        color = Color.White, fontSize = 12.sp)
                                }
                            }
                            val thumbnail = processingInfo?.thumbnail?.takeIf { !it.isRecycled }
                            if (thumbnail != null) {
                                Image(
                                    bitmap = thumbnail.asImageBitmap(),
                                    contentDescription = stringResource(R.string.app_name),
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF252525)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        painter = painterResource(id = R.drawable.ic_launcher_foreground),
                                        contentDescription = stringResource(R.string.app_name),
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }

                        if (expanded) {
                            if (showAiPicker) {
                                Column(Modifier.width(256.dp).padding(horizontal = 12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(stringResource(R.string.ai_enhance_section),
                                            color = Color.White, modifier = Modifier.weight(1f))
                                        IconButton(onClick = { showAiPicker = false }) {
                                            Icon(Icons.Default.Close, stringResource(R.string.close), tint = Color.White)
                                        }
                                    }
                                    PhantomAi.values().forEach { mode ->
                                        val label = when (mode) {
                                            PhantomAi.FACES -> R.string.ai_enhance_model_faces_name
                                            PhantomAi.NOISE -> R.string.ai_enhance_model_denoise_name
                                            PhantomAi.BOTH -> R.string.phantom_ai_both
                                        }
                                        val active = aiEnabled && mode == aiMode
                                        Text(
                                            stringResource(label),
                                            color = if (active) Color.Green else Color.White,
                                            modifier = Modifier.fillMaxWidth()
                                                .semantics { selected = active }
                                                .clickable { setAi(mode, true) }
                                                .padding(vertical = 14.dp)
                                        )
                                    }
                                    Text(stringResource(R.string.phantom_ai_copy),
                                        color = Color.LightGray, fontSize = 12.sp,
                                        modifier = Modifier.padding(bottom = 8.dp))
                                }
                            } else if (showApertures) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(stringResource(R.string.virtual_aperture), color = Color.White)
                                    apertures.chunked(4).forEach { group ->
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            group.forEach { value ->
                                                val active = aperture == value
                                                Box(
                                                    modifier = Modifier.size(60.dp, 48.dp)
                                                        .semantics { selected = active }
                                                        .clickable {
                                                            portraitFStop = value
                                                            portraitEnabled = true
                                                            phantomPrefs.edit()
                                                                .putFloat("portrait_f_stop", value)
                                                                .putBoolean("portrait", true).apply()
                                                            showApertures = false
                                                        },
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(apertureLabel(value),
                                                        color = if (active) Color.Green else Color.White,
                                                        fontSize = 14.sp)
                                                }
                                            }
                                            if (group.size < 4) {
                                                IconButton(onClick = { showApertures = false },
                                                    modifier = Modifier.width(60.dp)) {
                                                    Icon(Icons.Default.Close, stringResource(R.string.close),
                                                        tint = Color.White)
                                                }
                                            }
                                        }
                                    }
                                }
                            } else if (showFilterPicker) {
                            val sortedLutsFlow = remember {
                                ContentRepository.getInstance(context).availableLuts.combine(
                                    userPreferencesRepository.userPreferences.map {
                                        it.filterOrder to it.categoryOrder
                                    }
                                ) { luts, (filterOrder, categoryOrder) ->
                                    val sortedLuts = if (filterOrder.isEmpty()) {
                                        luts
                                    } else {
                                        val orderMap = filterOrder.withIndex().associate { it.value to it.index }
                                        luts.sortedBy { orderMap[it.id] ?: Int.MAX_VALUE }
                                    }
                                    sortedLuts to categoryOrder
                                }
                            }
                            val sortedLutData by sortedLutsFlow.collectAsState(
                                initial = emptyList<com.hinnka.mycamera.lut.LutInfo>() to emptyList()
                            )
                            val availableLuts = sortedLutData.first
                            val categoryOrder = sortedLutData.second
                            Box(
                                modifier = Modifier
                                    .heightIn(max = 220.dp)
                                    .width(340.dp)
                                    .padding(8.dp)
                            ) {
                                fun closeFilterPicker() {
                                    showFilterPicker = false
                                    updateWindowParams(false)
                                    composeView?.let { windowManager.updateViewLayout(it, windowParams) }
                                }

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 32.dp)
                                ) {
                                    LutSelector(
                                        availableLuts = availableLuts,
                                        currentLutId = currentLutId,
                                        thumbnail = processingInfo?.thumbnail?.takeIf { !it.isRecycled },
                                        onLutSelected = { lutId ->
                                            scope.launch {
                                                userPreferencesRepository.saveLutConfig(lutId)
                                                syncScreenCaptureRenderConfig(lutId)
                                                closeFilterPicker()
                                            }
                                        },
                                        categoryOrder = categoryOrder,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }

                                Row(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(28.dp)
                                        .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                                ) {
                                    IconButton(
                                        onClick = { closeFilterPicker() },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = stringResource(R.string.close),
                                            tint = Color.White.copy(alpha = 0.72f),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.padding(start = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier.size(48.dp)
                                        .semantics { selected = aiEnabled }
                                        .combinedClickable(
                                            onLongClickLabel = stringResource(R.string.ai_enhance_section),
                                            onLongClick = { showAiPicker = true },
                                            onClick = { setAi(aiMode, !aiEnabled) }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(stringResource(R.string.ai_enhance_chip),
                                        color = if (aiEnabled) Color.Green else Color.White)
                                }
                                val apertureTitle = stringResource(R.string.virtual_aperture)
                                Column(
                                    modifier = Modifier.width(88.dp)
                                        .semantics { selected = portraitEnabled }
                                        .combinedClickable(
                                            onLongClickLabel = apertureTitle,
                                            onLongClick = { showApertures = true },
                                            onClick = {
                                                portraitEnabled = !portraitEnabled
                                                phantomPrefs.edit().putBoolean("portrait", portraitEnabled).apply()
                                            }
                                        ).padding(vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        stringResource(if (portraitEnabled) R.string.phantom_portrait_on
                                            else R.string.phantom_portrait_off),
                                        color = if (portraitEnabled) Color.Green else Color.White,
                                        fontSize = 12.sp
                                    )
                                    Text(apertureLabel(aperture), color = Color.White, fontSize = 12.sp)
                                }

                                Box(
                                    modifier = Modifier.width(48.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    IconButton(
                                        onClick = {
                                            showFilterPicker = true
                                            updateWindowParams(false)
                                            composeView?.let {
                                                windowManager.updateViewLayout(it, windowParams)
                                            }
                                        },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = AppIcons.AutoAwesome,
                                            contentDescription = "LUT",
                                            tint = Color.White
                                        )
                                    }
                                }

                                Box(
                                    modifier = Modifier.width(48.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    IconButton(
                                        onClick = {
                                            if (currentLutId != null) {
                                                if (!secureCamera && (!samsung || isScreenUnlocked(context))) showRecipeEditor = true
                                                updateWindowParams(false)
                                                composeView?.let {
                                                    windowManager.updateViewLayout(it, windowParams)
                                                }
                                            }
                                        },
                                        enabled = currentLutId != null,
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = AppIcons.Tune,
                                            contentDescription = stringResource(R.string.edit),
                                            tint = if (currentLutId != null) {
                                                Color.White
                                            } else {
                                                Color.White.copy(alpha = 0.3f)
                                            }
                                        )
                                    }
                                }

                                Box(
                                    modifier = Modifier.width(48.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    IconButton(
                                        onClick = {
                                            scope.launch {
                                                userPreferencesRepository.savePhantomMode(false)
                                            }
                                        },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = AppIcons.Stop,
                                            contentDescription = "Stop",
                                            tint = Color.Red
                                        )
                                    }
                                }
                            }
                            }
                        }
                    }
                }

                val editingLutId = currentLutId
                if (showRecipeEditor && editingLutId != null) {
                    var editingParams by remember(editingLutId) {
                        mutableStateOf(ColorRecipeParams.DEFAULT)
                    }

                    fun updateRecipeParams(params: ColorRecipeParams) {
                        editingParams = params
                        recipePreviewParams = params
                        scope.launch {
                            ContentRepository.getInstance(context).lutManager.saveColorRecipeParams(
                                editingLutId,
                                params
                            )
                            syncScreenCaptureRenderConfig(
                                lutId = editingLutId,
                                creativeRecipeParamsOverride = params
                            )
                        }
                    }

                    fun closeRecipeEditor() {
                        showRecipeEditor = false
                        val finalPreviewParams = recipePreviewParams
                        recipePreviewParams = null
                        scope.launch {
                            if (finalPreviewParams != null) {
                                ContentRepository.getInstance(context).lutManager.saveColorRecipeParams(
                                    editingLutId,
                                    finalPreviewParams
                                )
                            }
                            syncScreenCaptureRenderConfig(
                                lutId = editingLutId,
                                creativeRecipeParamsOverride = finalPreviewParams
                            )
                            updateWindowParams(false)
                            composeView?.let { windowManager.updateViewLayout(it, windowParams) }
                        }
                    }

                    LaunchedEffect(editingLutId) {
                        val params = recipePreviewParams
                            ?: ContentRepository.getInstance(context)
                                .lutManager
                                .loadColorRecipeParams(editingLutId)
                        editingParams = params
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.88f))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        PhantomEditorHeader(
                            title = stringResource(R.string.edit),
                            onClose = { closeRecipeEditor() }
                        )
                        ColorRecipePanel(
                            currentParams = editingParams,
                            onParamChange = { param, value ->
                                updateRecipeParams(param.setValue(editingParams, value))
                            },
                            onParamsChange = { newParams ->
                                updateRecipeParams(newParams)
                            },
                            onRemarksChange = {
                                updateRecipeParams(editingParams.copy(remarks = it))
                            },
                            onCurveChange = { channel, points ->
                                updateRecipeParams(
                                    when (channel) {
                                        CurveChannel.MASTER -> editingParams.copy(masterCurvePoints = points)
                                        CurveChannel.RED -> editingParams.copy(redCurvePoints = points)
                                        CurveChannel.GREEN -> editingParams.copy(greenCurvePoints = points)
                                        CurveChannel.BLUE -> editingParams.copy(blueCurvePoints = points)
                                    }
                                )
                            },
                            showLutIntensity = true,
                            currentEffects = currentEffectParams,
                            onEffectsChange = { effects ->
                                scope.launch {
                                    userPreferencesRepository.saveActiveEffectParams(effects)
                                    syncScreenCaptureRenderConfig(
                                        lutId = currentLutId,
                                        creativeRecipeParamsOverride = editingParams,
                                        effectParamsOverride = effects
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }.also { view ->
            view.setViewTreeLifecycleOwner(this)
            view.setViewTreeSavedStateRegistryOwner(this)

            // 使用 AndroidUiDispatcher.Main 提供的 MonotonicFrameClock 来驱动重组
            val recomposer = Recomposer(lifecycleScope.coroutineContext + AndroidUiDispatcher.Main)
            view.compositionContext = recomposer
            lifecycleScope.launch(AndroidUiDispatcher.Main) {
                recomposer.runRecomposeAndApplyChanges()
            }
        }
    }

    @Composable
    private fun PhantomEditorHeader(
        title: String,
        onClose: () -> Unit
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onClose,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.close),
                    tint = Color.White.copy(alpha = 0.72f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }

    private fun showFloatingWindow() {
        if (samsung && !cameraVisible) {
            removeFloatingWindow(keepAttached = true)
            return
        }
        if (!Settings.canDrawOverlays(context)) {
            if (samsung) PhantomTiming.timeline.mark(TracePoint.BLOCKED)
            return
        }
        if (isWindowShown) return
        val attempt = if (samsung) PhantomTiming.timeline.request() else 0L

        lifecycleScope.launch {
            val hidden = buttonHidden ?: userPreferencesRepository.userPreferences.map { it.phantomButtonHidden }
                .firstOrNull() ?: false
            if (!shouldTreatAppAsStopped() || (samsung && !cameraVisible)) {
                if (samsung) PhantomTiming.timeline.mark(TracePoint.CANCEL)
                return@launch
            }
            if (samsung && hidden) PhantomTiming.timeline.mark(TracePoint.DISABLED)
            updateWindowParams(hidden)

            // 关键：将状态标记与实际 addView 放在同一个调度周期或确保同步
            composeView?.let { view ->
                try {
                    if (view.parent != null) {
                        windowManager.updateViewLayout(view, windowParams)
                        view.visibility = android.view.View.VISIBLE
                        isWindowShown = true
                        if (samsung) PhantomTiming.timeline.mark(TracePoint.REUSE)
                    } else {
                        view.visibility = android.view.View.VISIBLE
                        isWindowShown = true // 确定要添加后再设为 true
                        windowManager.addView(view, windowParams)
                        if (samsung) PhantomTiming.timeline.mark(TracePoint.ADD)
                    }
                    // Measure both initial attachment and reuse of the hidden capsule.
                    if (samsung && !hidden) {
                        val detected = cameraDetectedAt
                        val sensor = cameraBusyAt
                        view.doOnPreDraw {
                            if (cameraVisible && detected == cameraDetectedAt) {
                                PhantomTiming.timeline.frame(attempt, TracePoint.DRAW)
                                if (view.isHardwareAccelerated) {
                                    view.viewTreeObserver.registerFrameCommitCallback {
                                        PhantomTiming.timeline.frame(attempt, TracePoint.FRAME)
                                    }
                                }
                                PhantomTiming.sensorDelay = (detected - sensor)
                                    .takeIf { sensor > 0L && it in 0L..15000L }
                                PhantomTiming.drawDelay = SystemClock.elapsedRealtime() - detected
                            }
                        }
                    }
                } catch (e: Exception) {
                    isWindowShown = false
                    if (samsung) PhantomTiming.timeline.mark(TracePoint.ERROR)
                    PLog.e(TAG, "Error adding floating window", e)
                }
            }
        }
    }

    private fun removeFloatingWindow(keepAttached: Boolean = false) {
        if (isWindowShown || (!keepAttached && composeView?.parent != null)) {
            composeView?.let {
                // addView can already own the view before the first frame attaches it.
                if (it.parent != null) {
                    try {
                        if (keepAttached) {
                            it.visibility = android.view.View.GONE
                            updateWindowParams(true)
                            windowManager.updateViewLayout(it, windowParams)
                        } else {
                            windowManager.removeViewImmediate(it)
                        }
                    } catch (e: Exception) {
                        PLog.e(TAG, "Error removing window", e)
                    }
                }
            }
            if (samsung && isWindowShown) PhantomTiming.timeline.mark(TracePoint.HIDDEN)
            isWindowShown = false
            expanded = false
            showAiPicker = false
            showApertures = false
            showFilterPicker = false
            showRecipeEditor = false
            floatingWindowYBeforeEditor = null
        }
    }

    private suspend fun syncScreenCaptureRenderConfig(
        lutId: String?,
        creativeRecipeParamsOverride: ColorRecipeParams? = null,
        effectParamsOverride: EffectParams? = null
    ) {
        ScreenCaptureRenderConfigStore.syncFromPreferences(
            context = context,
            lutIdOverride = lutId,
            creativeRecipeParamsOverride = creativeRecipeParamsOverride,
            effectParamsOverride = effectParamsOverride
        )
    }

    fun stop() {
        if (samsung) {
            PhantomTiming.timeline.mark(TracePoint.STOP)
            PhantomWindowService.signal.configure(false, System.currentTimeMillis())
        }
        visibilityJob?.cancel()
        visibilityJob = null
        if (registry.currentState == Lifecycle.State.DESTROYED) return
        registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)

        pipStateJob?.cancel()
        pipStateJob = null
        ProcessLifecycleOwner.get().lifecycle.removeObserver(appLifecycleObserver)
        removeFloatingWindow()
        unregisterObserver()
        composeView = null
    }

    private fun createOverlayContext(): Context {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val displayManager = context.getSystemService(DisplayManager::class.java)
            val defaultDisplay = displayManager?.getDisplay(android.view.Display.DEFAULT_DISPLAY)
            val displayContext = defaultDisplay?.let { context.createDisplayContext(it) } ?: context
            displayContext.createWindowContext(
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                null
            )
        } else {
            context
        }
    }
}

private fun isScreenUnlocked(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java)?.isInteractive == true &&
        context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false

/** Keep only the foreground flag. Never retain a history of other apps. */
private class SamsungCameraTracker(private val context: Context) {
    private var cursor = 0L
    private val state = PhantomForeground()
    val lastTransition get() = state.at
    val cameraPaused get() = state.cameraPaused
    var unlocked = false
        private set

    fun isVisible(): Boolean {
        return try {
            unlocked = isScreenUnlocked(context)
            if (!unlocked) return reset()
            val ops = context.getSystemService(AppOpsManager::class.java) ?: return reset()
            if (ops.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), context.packageName
                ) != AppOpsManager.MODE_ALLOWED) return reset()

            val now = System.currentTimeMillis()
            if (cursor > now) reset()
            // Replay a short overlap for events delivered late by One UI.
            val start = if (cursor == 0L) now - 300_000L else cursor - 30_000L
            val events = context.getSystemService(UsageStatsManager::class.java)
                ?.queryEvents(start, now) ?: return reset()
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val time = event.timeStamp
                if (time < state.at) continue
                when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED ->
                        state.resume(event.packageName, event.className, time)
                    UsageEvents.Event.ACTIVITY_PAUSED ->
                        state.leave(event.packageName, event.className, time, paused = true)
                    UsageEvents.Event.ACTIVITY_STOPPED ->
                        state.leave(event.packageName, event.className, time)
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE -> state.clear(time)
                }
            }
            cursor = now
            state.camera
        } catch (_: SecurityException) {
            reset()
        }
    }

    private fun reset(): Boolean {
        cursor = 0L
        state.clear(0L)
        return false
    }
}
