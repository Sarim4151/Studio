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
import android.view.Display
import android.hardware.display.DisplayManager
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

object DeviceCapabilityProfiler {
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
        val policy = AdaptiveRenderPolicy(
            tier = if (constrained) "Conservative" else "Balanced",
            previewLongEdgePx = if (constrained) 960 else 1280,
            previewFrameRate = 30,
            maxConcurrentVideoDecoders = if (constrained || availableRam < 2L * 1024L * 1024L * 1024L) 1 else 2,
            recommendedSegmentMinutes = if (constrained) 3 else 5,
            reason = buildString {
                append(if (memory.lowMemory) "Android reports low memory. " else "Memory headroom is acceptable. ")
                append("Thermal state: ").append(thermalLabel).append(". ")
                append("This is a safe starting policy; Studio workload benchmarks will refine it.")
            },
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
