package com.sarim.studio.device

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaCodecList
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import android.hardware.display.DisplayManager
import android.view.Display
import java.util.Locale

data class CodecCapability(
    val name: String,
    val mimeType: String,
    val encoder: Boolean,
    val hardwareAccelerated: Boolean?,
    val maxWidth: Int?,
    val maxHeight: Int?,
)

data class DeviceCapabilityReport(
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val sdkInt: Int,
    val abis: List<String>,
    val cpuCores: Int,
    val memoryTotalBytes: Long,
    val memoryAvailableBytes: Long,
    val appHeapMaxBytes: Long,
    val storageAvailableBytes: Long,
    val glEsVersion: String?,
    val refreshRatesHz: List<Float>,
    val displayWidthPx: Int?,
    val displayHeightPx: Int?,
    val batteryTemperatureC: Float?,
    val thermalStatus: String,
    val thermalHeadroom: Float?,
    val codecs: List<CodecCapability>,
    val renderPolicy: AdaptiveRenderPolicy,
)

data class AdaptiveRenderPolicy(
    val tier: String,
    val previewLongEdgePx: Int,
    val previewFrameRate: Int,
    val maxConcurrentVideoDecoders: Int,
    val recommendedSegmentMinutes: Int,
    val reason: String,
)


object AdaptiveRenderPolicySelector {
    fun select(
        availableRamBytes: Long,
        lowMemory: Boolean,
        thermalStatus: Int,
        benchmark: WorkloadBenchmarkResult?,
    ): AdaptiveRenderPolicy {
        val benchmarkConstrained = benchmark?.let {
            it.thermalStop || it.canvasFramesPerSecond < 18.0 || it.yuvFramesPerSecond < 12.0 ||
                (it.encoderFramesPerSecond != null && it.encoderFramesPerSecond < 18.0) ||
                (it.decoderFramesPerSecond != null && it.decoderFramesPerSecond < 18.0)
        } == true
        val deviceConstrained = lowMemory || availableRamBytes < 1_536L * 1024L * 1024L || thermalStatus >= 3
        val highHeadroom = availableRamBytes >= 2_500L * 1024L * 1024L &&
            benchmark != null && benchmark.encoderFramesPerSecond != null &&
            benchmark.decoderFramesPerSecond != null && !benchmarkConstrained &&
            !benchmark.thermalStop && thermalStatus < 2
        val conservative = deviceConstrained || benchmarkConstrained || benchmark == null
        return AdaptiveRenderPolicy(
            tier = when { conservative -> "Conservative"; highHeadroom -> "Performance"; else -> "Balanced" },
            previewLongEdgePx = when { conservative -> 960; highHeadroom -> 1600; else -> 1280 },
            previewFrameRate = if (conservative) 24 else 30,
            maxConcurrentVideoDecoders = if (deviceConstrained || availableRamBytes < 2L * 1024L * 1024L * 1024L) 1 else if (highHeadroom) 2 else 1,
            recommendedSegmentMinutes = if (conservative) 3 else 5,
            reason = buildString {
                append(if (lowMemory) "Android reports low memory. " else "Memory headroom is acceptable. ")
                append("Thermal state: ").append(when (thermalStatus) {
                    0 -> "None"; 1 -> "Light"; 2 -> "Moderate"; 3 -> "Severe"; 4 -> "Critical"; 5 -> "Emergency"; 6 -> "Shutdown"; else -> "Unknown"
                }).append(". ")
                append(when {
                    benchmark == null -> "No Studio workload benchmark yet; using a conservative device-based default."
                    benchmarkConstrained -> "Recent Studio workload benchmark indicates a constrained render path."
                    else -> "Recent Studio workload benchmark is within the measured performance envelope."
                })
            },
        )
    }
}

object DeviceCapabilityProfiler {
    fun currentRenderPolicy(context: Context): AdaptiveRenderPolicy {
        val app = context.applicationContext
        val activityManager = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo().also(activityManager::getMemoryInfo)
        val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        val thermal = if (Build.VERSION.SDK_INT >= 29) power.currentThermalStatus else 0
        return AdaptiveRenderPolicySelector.select(
            availableRamBytes = memory.availMem.coerceAtLeast(0L),
            lowMemory = memory.lowMemory,
            thermalStatus = thermal,
            benchmark = loadBenchmark(app),
        )
    }

    fun inspect(context: Context): DeviceCapabilityReport {
        val app = context.applicationContext
        val activityManager = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo().also(activityManager::getMemoryInfo)
        val runtime = Runtime.getRuntime()
        val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        val thermalStatus = if (Build.VERSION.SDK_INT >= 29) power.currentThermalStatus else 0
        val thermalLabel = thermalLabel(thermalStatus)
        val thermalHeadroom = if (Build.VERSION.SDK_INT >= 30) {
            runCatching { power.getThermalHeadroom(10) }.getOrNull()?.takeIf { it.isFinite() && it >= 0f }
        } else null

        val batteryIntent = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val batteryTemp = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)
            ?.takeIf { it > 0 }?.div(10f)

        val displayManager = app.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val display = displayManager.getDisplay(Display.DEFAULT_DISPLAY)
        val modes = display?.supportedModes.orEmpty()
        val refreshRates = modes.map { it.refreshRate }.filter { it.isFinite() && it > 0f }.distinct().sorted()
        val currentMode = display?.mode
        val stat = StatFs(app.filesDir.absolutePath)

        val codecs = runCatching {
            MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.flatMap { info ->
                info.supportedTypes.mapNotNull { rawType ->
                    val mime = rawType.lowercase(Locale.ROOT)
                    if (mime !in TARGET_MIME_TYPES) return@mapNotNull null
                    val video = runCatching { info.getCapabilitiesForType(rawType).videoCapabilities }.getOrNull()
                    CodecCapability(
                        name = info.name,
                        mimeType = mime,
                        encoder = info.isEncoder,
                        hardwareAccelerated = if (Build.VERSION.SDK_INT >= 29) info.isHardwareAccelerated else null,
                        maxWidth = video?.supportedWidths?.upper,
                        maxHeight = video?.supportedHeights?.upper,
                    )
                }
            }
        }.getOrDefault(emptyList())

        val availableRam = memory.availMem.coerceAtLeast(0L)
        val totalRam = memory.totalMem.coerceAtLeast(0L)
        val severeThermal = thermalStatus >= if (Build.VERSION.SDK_INT >= 29) PowerManager.THERMAL_STATUS_SEVERE else Int.MAX_VALUE
        val constrained = memory.lowMemory || availableRam < 1_536L * 1024L * 1024L || severeThermal
        val benchmark = loadBenchmark(app)
        val policy = AdaptiveRenderPolicySelector.select(
            availableRamBytes = availableRam,
            lowMemory = memory.lowMemory,
            thermalStatus = thermalStatus,
            benchmark = benchmark,
        )

        return DeviceCapabilityReport(
            manufacturer = Build.MANUFACTURER.orEmpty(),
            model = Build.MODEL.orEmpty(),
            androidVersion = Build.VERSION.RELEASE.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            abis = Build.SUPPORTED_ABIS.toList(),
            cpuCores = Runtime.getRuntime().availableProcessors(),
            memoryTotalBytes = totalRam,
            memoryAvailableBytes = availableRam,
            appHeapMaxBytes = runtime.maxMemory(),
            storageAvailableBytes = stat.availableBytes,
            glEsVersion = activityManager.deviceConfigurationInfo?.glEsVersion,
            refreshRatesHz = refreshRates,
            displayWidthPx = currentMode?.physicalWidth,
            displayHeightPx = currentMode?.physicalHeight,
            batteryTemperatureC = batteryTemp,
            thermalStatus = thermalLabel,
            thermalHeadroom = thermalHeadroom,
            codecs = codecs.sortedWith(compareBy<CodecCapability> { it.mimeType }.thenBy { !it.encoder }.thenBy { it.name }),
            renderPolicy = policy,
        )
    }

    fun saveBenchmark(context: Context, result: WorkloadBenchmarkResult) {
        context.applicationContext.getSharedPreferences("studio_device_profile", Context.MODE_PRIVATE)
            .edit()
            .putFloat("canvas_fps", result.canvasFramesPerSecond.toFloat())
            .putFloat("yuv_fps", result.yuvFramesPerSecond.toFloat())
            .putFloat("encoder_fps", (result.encoderFramesPerSecond ?: -1.0).toFloat())
            .putFloat("decoder_fps", (result.decoderFramesPerSecond ?: -1.0).toFloat())
            .putString("encoder_name", result.encoderName)
            .putInt("encoded_frames", result.encodedFrames)
            .putLong("elapsed_ms", result.elapsedMs)
            .putBoolean("thermal_stop", result.thermalStop)
            .putLong("completed_at", result.completedAtEpochMs)
            .apply()
    }

    fun loadBenchmark(context: Context): WorkloadBenchmarkResult? {
        val prefs = context.applicationContext.getSharedPreferences("studio_device_profile", Context.MODE_PRIVATE)
        if (!prefs.contains("completed_at")) return null
        val encoderFps = prefs.getFloat("encoder_fps", -1f).takeIf { it >= 0f }?.toDouble()
        val decoderFps = prefs.getFloat("decoder_fps", -1f).takeIf { it >= 0f }?.toDouble()
        return WorkloadBenchmarkResult(
            canvasFramesPerSecond = prefs.getFloat("canvas_fps", 0f).toDouble(),
            yuvFramesPerSecond = prefs.getFloat("yuv_fps", 0f).toDouble(),
            encoderFramesPerSecond = encoderFps,
            decoderFramesPerSecond = decoderFps,
            encoderName = prefs.getString("encoder_name", null),
            encodedFrames = prefs.getInt("encoded_frames", 0),
            elapsedMs = prefs.getLong("elapsed_ms", 0L),
            thermalStop = prefs.getBoolean("thermal_stop", false),
            completedAtEpochMs = prefs.getLong("completed_at", 0L),
        )
    }

    private fun thermalLabel(status: Int): String = when (status) {
        0 -> "None"
        1 -> "Light"
        2 -> "Moderate"
        3 -> "Severe"
        4 -> "Critical"
        5 -> "Emergency"
        6 -> "Shutdown"
        else -> "Unknown"
    }

    private val TARGET_MIME_TYPES = setOf(
        "video/avc", "video/hevc", "video/x-vnd.on2.vp9", "video/av01",
    )
}
