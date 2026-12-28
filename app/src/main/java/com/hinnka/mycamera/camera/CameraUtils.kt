package com.hinnka.mycamera.camera

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.Log
import android.util.Size
import com.hinnka.mycamera.utils.PLog
import kotlin.math.abs

/**
 * 相机工具类
 */
object CameraUtils {

    /**
     * 获取固定的预览尺寸
     * 使用固定尺寸可以避免切换画面比例时频繁重新配置相机会话，
     * 不同的画面比例通过 UI 裁切实现
     */
    fun getFixedPreviewSize(
        context: Context,
        cameraId: String,
        aspectRatio: AspectRatio
    ): Size {
        return try {
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val characteristics = cameraManager.getCameraCharacteristics(cameraId)
            getFixedPreviewSize(characteristics, aspectRatio)
        } catch (e: Exception) {
            PLog.d("CameraUtils", "getFixedPreviewSize: ${e.message}")
            Size(1440, 1080)
        }
    }

    fun getFixedPreviewSize(
        characteristics: CameraCharacteristics,
        aspectRatio: AspectRatio
    ): Size {
        return try {
            val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                ?: return Size(1440, 1080)

            // 首先获取最大的拍照尺寸，以此作为传感器的原生比例
            val sensorRatio = aspectRatio.getValue(true)

            val previewSizes = map.getOutputSizes(SurfaceTexture::class.java)?.toList() ?: emptyList()

            // 寻找比例最匹配传感器原生比例且高度不超过 1080 的预览尺寸
            val matchingSizes = previewSizes.filter {
                val ratio = it.width.toFloat() / it.height
                abs(ratio - sensorRatio) < 0.01
            }

            // 优先选择匹配比例中，高度最接近 1080 的尺寸
            val bestMatching = matchingSizes.filter { it.height <= 1080 }.maxByOrNull { it.width * it.height }
                ?: matchingSizes.minByOrNull { it.width * it.height }

            if (bestMatching != null) return bestMatching

            // 没有精确匹配的比例时（如 XPAN 65:24），需要选择一个能覆盖目标比例的预览尺寸。
            // 关键：必须与 getBestCaptureSize 使用相同的选择策略（选择最宽的尺寸），
            // 否则预览和拍摄从不同基础比例裁切到目标比例时，FOV 会不一致。
            // 
            // 例如 XPAN (2.708:1)：如果预览选了 1:1 (1080x1080)，拍照选了 4:3 (4096x3072)，
            // 两者裁切到 65:24 时，4:3 的水平 FOV 更大，导致拍到的画面比预览多。
            //
            // 策略：找到 getBestCaptureSize 会选择的比例，然后选择该比例的预览尺寸
            val captureSizes = map.getOutputSizes(android.graphics.ImageFormat.YUV_420_888)?.toList() ?: emptyList()
            val bestCaptureSize = captureSizes.maxByOrNull { it.width * it.height }
            
            if (bestCaptureSize != null) {
                val captureRatio = bestCaptureSize.width.toFloat() / bestCaptureSize.height
                val captureMatchingSizes = previewSizes.filter {
                    val ratio = it.width.toFloat() / it.height
                    abs(ratio - captureRatio) < 0.01
                }
                val bestCaptureMatching = captureMatchingSizes
                    .filter { it.height <= 1080 }
                    .maxByOrNull { it.width * it.height }
                    ?: captureMatchingSizes.minByOrNull { it.width * it.height }
                
                if (bestCaptureMatching != null) return bestCaptureMatching
            }

            // 最终回退：选择高度 >= 1080 中最小的一个
            return previewSizes.filter { it.height >= 1080 }.minByOrNull { it.width } ?: Size(1440, 1080)
        } catch (e: Exception) {
            PLog.d("CameraUtils", "getFixedPreviewSize: ${e.message}")
            return Size(1440, 1080)
        }
    }

    /**
     * 获取最佳拍照尺寸
     */
    fun getBestCaptureSize(
        context: Context,
        cameraId: String,
        aspectRatio: AspectRatio,
        format: Int = ImageFormat.YUV_420_888
    ): Size {
        return try {
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val characteristics = cameraManager.getCameraCharacteristics(cameraId)
            getBestCaptureSize(characteristics, aspectRatio, format)
        } catch (e: Exception) {
//            PLog.e(TAG, "Failed to get capture size", e)
            Size(1920, 1080)
        }
    }

    fun getBestCaptureSize(
        characteristics: CameraCharacteristics,
        aspectRatio: AspectRatio,
        format: Int = ImageFormat.YUV_420_888,
        targetMegapixels: Int = 50
    ): Size {
        return try {
            val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            // getOutputSizes() exclut les tailles « haute résolution » (24 / 50 Mpx) : on les ajoute.
            val sizes = (map?.getOutputSizes(format)
                ?: map?.getOutputSizes(ImageFormat.YUV_420_888)
                ?: arrayOf(Size(1920, 1080))).toMutableList().apply {
                map?.getHighResolutionOutputSizes(format)?.let { addAll(it) }
            }.distinct()
            val sensorRatio = aspectRatio.getValue(true)

            // 寻找比例最匹配传感器原生比例
            val matchingSizes = sizes.filter {
                val ratio = it.width.toFloat() / it.height
                abs(ratio - sensorRatio) < 0.01
            }

            // La plus grande taille qui ne dépasse pas la définition demandée (marge de 15 %).
            val limit = targetMegapixels * 1_000_000L * 115 / 100
            fun Size.area() = width.toLong() * height
            val bestMatching = matchingSizes.filter { it.height >= 2160 && it.area() <= limit }
                .maxByOrNull { it.area() }
                ?: matchingSizes.filter { it.area() <= limit }.maxByOrNull { it.area() }

            if (bestMatching != null) return bestMatching

            // 选择最大的尺寸
            sizes.maxByOrNull { it.width * it.height } ?: Size(1920, 1080)
        } catch (e: Exception) {
//            PLog.e(TAG, "Failed to get capture size", e)
            Size(1920, 1080)
        }
    }
    
    /** Separate Camera2 stream table for unbinned still capture on Android 12+. */
    fun maximumResolution50Size(
        characteristics: CameraCharacteristics,
        aspectRatio: AspectRatio,
        format: Int,
    ): Size? {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) return null
        if (characteristics.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                ?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR) != true
        ) return null
        val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION)
            ?: return null
        val ratio = aspectRatio.getValue(true)
        return (map.getOutputSizes(format).orEmpty().toList() +
                map.getHighResolutionOutputSizes(format).orEmpty().toList())
            .filter { it.width.toLong() * it.height in 45_000_000L..57_500_000L }
            .filter { abs(it.width.toFloat() / it.height - ratio) < 0.01 }
            .maxByOrNull { it.width.toLong() * it.height }
    }

    val MegapixelChoices = listOf(12, 24, 50)

    /** Définitions (Mpx) réellement distinctes que ce capteur peut fournir pour ce format. */
    fun availableMegapixels(
        characteristics: CameraCharacteristics,
        aspectRatio: AspectRatio,
        format: Int = ImageFormat.YUV_420_888
    ): List<Int> {
        val result = mutableListOf<Int>()
        var lastSize: Size? = null
        for (target in MegapixelChoices) {
            val size = getBestCaptureSize(characteristics, aspectRatio, format, target)
            val megapixels = size.width.toLong() * size.height / 1_000_000.0
            val matchesTarget = if (target == 50) megapixels in 45.0..57.5 else megapixels >= target * 0.7
            if (size != lastSize && matchesTarget) {
                result.add(target)
                lastSize = size
            }
        }
        return result
    }

    /** Ce que le capteur expose réellement comme tailles de photo (pour expliquer l'absence de 24 / 50 Mpx). */
    // Samsung vendor metadata uses HAL BLOB (33), while ImageReader expects JPEG (256).
    enum class FoldOutput(val vendorCode: Int, val imageFormat: Int) {
        JPEG(33, ImageFormat.JPEG), RAW(32, ImageFormat.RAW_SENSOR)
    }

    enum class FoldMode { AVAILABLE, TRYING, RECEIVED, REJECTED, CAPTURE_FAILED, SAVE_FAILED, OTHER_SIZE }

    enum class JpegStage { WRITE, INVALID, INDEX, PRIVATE, EXPORT_FAILED, EXPORTED }
    data class JpegReport(
        val stage: JpegStage,
        val bytes: Long = 0,
        val width: Int = 0,
        val height: Int = 0,
    ) {
        val fullSize: Boolean get() = maxOf(width, height) == 8160 && minOf(width, height) == 6120
    }

    data class ResolutionDiagnostic(
        val foldMode: FoldMode? = null,
        val foldFormats: List<Int> = emptyList(),
        val foldOutput: FoldOutput? = null,
        val foldResults: Map<FoldOutput, FoldMode> = emptyMap(),
        val foldGeneration: Long = 0,
        val jpegReport: JpegReport? = null,
        val foldCameraId: String? = null,
        val pixelArray: Size?,
        val yuvStandardMax: Size?,
        val yuvHighResMax: Size?,
        val jpegMax: Size?,
        val ultraHighResCapability: Boolean,
        val maxResolutionModeMax: Size?,
        val maximumYuv: Size?,
        val maximumJpeg: Size?,
        val vendorMax: Size?,
    )

    fun describeResolutionSupport(characteristics: CameraCharacteristics): ResolutionDiagnostic {
        fun List<Size>?.largest() = this?.maxByOrNull { it.width.toLong() * it.height }
        val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val yuv = ImageFormat.YUV_420_888
        var ultraHigh = false
        var maximumYuv: Size? = null
        var maximumJpeg: Size? = null
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            ultraHigh = characteristics.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                ?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR) == true
            val maxMap = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION)
            fun largestOutput(format: Int) = listOfNotNull(
                maxMap?.getOutputSizes(format)?.toList().largest(),
                maxMap?.getHighResolutionOutputSizes(format)?.toList().largest(),
            ).largest()
            maximumYuv = largestOutput(yuv)
            maximumJpeg = largestOutput(ImageFormat.JPEG)
        }
        return ResolutionDiagnostic(
            pixelArray = characteristics.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE),
            yuvStandardMax = map?.getOutputSizes(yuv)?.toList().largest(),
            yuvHighResMax = map?.getHighResolutionOutputSizes(yuv)?.toList().largest(),
            jpegMax = listOfNotNull(
                map?.getOutputSizes(ImageFormat.JPEG)?.toList().largest(),
                map?.getHighResolutionOutputSizes(ImageFormat.JPEG)?.toList().largest(),
            ).maxByOrNull { it.width.toLong() * it.height },
            ultraHighResCapability = ultraHigh,
            maxResolutionModeMax = listOfNotNull(maximumYuv, maximumJpeg).largest(),
            maximumYuv = maximumYuv,
            maximumJpeg = maximumJpeg,
            // Clés privées du constructeur (Samsung, Xiaomi, OPPO…) : là où se cachent souvent 24 / 50 Mpx.
            vendorMax = runCatching {
                HighResolutionHelper.getHighResolutionConfigs(characteristics, HighResolutionHelper.MP_12)
                    .map { it.size }.largest()
            }.getOrNull(),
        )
    }

    /**
     * 获取 RAW 拍照尺寸
     * 
     * RAW 格式通常只有一个尺寸（传感器原生尺寸）
     */
    fun getRawCaptureSize(context: Context, cameraId: String): Size? {
        return try {
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val characteristics = cameraManager.getCameraCharacteristics(cameraId)
            getRawCaptureSize(characteristics)
        } catch (e: Exception) {
            PLog.e("CameraUtils", "Failed to get RAW capture size: ${e.message}")
            null
        }
    }

    data class RawCaptureOutput(val format: Int, val size: Size)

    /** Prefer unpacked sensor output, but accept packed RAW10 independently of the RAW capability flag. */
    fun getRawCaptureOutput(
        characteristics: CameraCharacteristics,
        isFormatAllowed: (Int) -> Boolean = { true },
    ): RawCaptureOutput? {
        for (format in intArrayOf(ImageFormat.RAW_SENSOR, ImageFormat.RAW10)) {
            if (!isFormatAllowed(format)) continue
            val size = getRawCaptureSize(characteristics, format) ?: continue
            return RawCaptureOutput(format, size)
        }
        return null
    }

    fun getRawCaptureSize(characteristics: CameraCharacteristics): Size? =
        getRawCaptureOutput(characteristics)?.size

    private fun getRawCaptureSize(characteristics: CameraCharacteristics, format: Int): Size? {
        return try {
            val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val sizes = map?.getOutputSizes(format)?.filter {
                it.width > 0 && it.height > 0 &&
                        (format != ImageFormat.RAW10 || (it.width % 4 == 0 && it.height % 2 == 0))
            } ?: return null
            
            if (sizes.isEmpty()) return null

            val pixelArraySize = characteristics.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
            val preCorrectionSize = characteristics.get(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE)

            // Try to find a size that matches DngCreator's requirements (PixelArray or PreCorrectionActiveArray)
            val bestMatch = sizes.find {
                (it.width == pixelArraySize?.width && it.height == pixelArraySize.height) ||
                (it.width == preCorrectionSize?.width() && it.height == preCorrectionSize.height())
            }

            // Return the best match if found, otherwise fall back to the largest available size
            bestMatch ?: sizes.maxByOrNull { it.width * it.height }
        } catch (e: Exception) {
            PLog.e("CameraUtils", "Failed to get RAW capture size for format=$format: ${e.message}")
            null
        }
    }
    
    /**
     * 格式化快门速度显示
     */
    fun formatShutterSpeed(exposureTimeNanos: Long): String {
        return when {
            exposureTimeNanos >= 1_000_000_000L -> {
                val seconds = exposureTimeNanos / 1_000_000_000.0
                String.format("%.1f\"", seconds)
            }
            else -> {
                val fraction = (1_000_000_000.0 / exposureTimeNanos).toInt()
                "1/$fraction"
            }
        }
    }
    
    /**
     * 格式化曝光补偿显示
     */
    fun formatExposureCompensation(value: Int, step: Float): String {
        val ev = value * step
        return when {
            ev > 0 -> "+${String.format("%.1f", ev)}"
            ev < 0 -> String.format("%.1f", ev)
            else -> "0"
        }
    }
}
